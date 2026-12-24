package com.ska.phone.core.webrtc

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class ActiveCallRecordingState(
    val isRecording: Boolean = false,
    val isTwoWay: Boolean = false,
    val startedAtMillis: Long = 0L,
    val peerNumber: String = "",
    val peerName: String = "",
    val channel: String = "SIM"
)

data class CallRecordingPlaybackState(
    val activeId: String? = null,
    val isPlaying: Boolean = false,
    val positionMillis: Int = 0,
    val durationMillis: Int = 0
)

@Singleton
class CallRecordingManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val localDataRepository: LocalDataRepository,
    private val preferencesDataStore: AppPreferencesDataStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _recordingState = MutableStateFlow(ActiveCallRecordingState())
    val recordingState: StateFlow<ActiveCallRecordingState> = _recordingState.asStateFlow()

    private val _playbackState = MutableStateFlow(CallRecordingPlaybackState())
    val playbackState: StateFlow<CallRecordingPlaybackState> = _playbackState.asStateFlow()

    private val recordingsDir: File
        get() = PhoneStorageHelper.callRecordingsDir(context)

    // Active recording metadata
    @Volatile
    private var activeId: String = ""
    @Volatile
    private var activeFile: File? = null
    @Volatile
    private var activeStartedAt: Long = 0L
    @Volatile
    private var activePeerNumber: String = ""
    @Volatile
    private var activePeerName: String = ""
    @Volatile
    private var activeChannel: String = "SIM"
    @Volatile
    private var activeIsTwoWay: Boolean = false

    // SIM mic MediaRecorder state
    private var mediaRecorder: MediaRecorder? = null

    // VoIP two-way PCM mixer state (16 kHz mono 16-bit signed PCM -> WAV)
    private val pcmLock = Any()
    private val localPcmQueue = ShortRingBuffer(MAX_QUEUE_SAMPLES)
    private val remotePcmQueue = ShortRingBuffer(MAX_QUEUE_SAMPLES)
    private var wavWriter: RandomAccessFile? = null
    private var wavTotalSamples: Long = 0L
    private var mixerExecutor: ScheduledExecutorService? = null
    private var mixerFuture: ScheduledFuture<*>? = null

    // Playback state
    private var player: MediaPlayer? = null
    private var progressJob: Job? = null

    fun startSimRecording(peerNumber: String, peerName: String): Result<Unit> {
        if (_recordingState.value.isRecording) {
            return Result.success(Unit)
        }
        val id = "rec_${UUID.randomUUID()}"
        val target = File(recordingsDir, "${id}.m4a")
        return runCatching {
            val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mr.setAudioEncodingBitRate(32_000)
            mr.setAudioSamplingRate(TARGET_SAMPLE_RATE)
            mr.setOutputFile(target.absolutePath)
            mr.prepare()
            mr.start()

            mediaRecorder = mr
            activeId = id
            activeFile = target
            activeStartedAt = System.currentTimeMillis()
            activePeerNumber = peerNumber
            activePeerName = peerName.ifBlank { peerNumber }
            activeChannel = "SIM"
            activeIsTwoWay = false
            _recordingState.value = ActiveCallRecordingState(
                isRecording = true,
                isTwoWay = false,
                startedAtMillis = activeStartedAt,
                peerNumber = activePeerNumber,
                peerName = activePeerName,
                channel = "SIM"
            )
        }.onFailure {
            runCatching { mediaRecorder?.reset() }
            runCatching { mediaRecorder?.release() }
            mediaRecorder = null
            runCatching { target.delete() }
        }
    }

    fun startVoipRecording(peerNumber: String, peerName: String): Result<Unit> {
        if (_recordingState.value.isRecording) {
            return Result.success(Unit)
        }
        val id = "rec_${UUID.randomUUID()}"
        val target = File(recordingsDir, "${id}.wav")
        return runCatching {
            val raf = RandomAccessFile(target, "rw")
            raf.setLength(0L)
            raf.write(ByteArray(WAV_HEADER_SIZE))

            synchronized(pcmLock) {
                localPcmQueue.clear()
                remotePcmQueue.clear()
                wavWriter = raf
                wavTotalSamples = 0L
            }

            activeId = id
            activeFile = target
            activeStartedAt = System.currentTimeMillis()
            activePeerNumber = peerNumber
            activePeerName = peerName.ifBlank { peerNumber }
            activeChannel = "VOIP"
            activeIsTwoWay = true

            val exec = Executors.newSingleThreadScheduledExecutor { r ->
                Thread(r, "CallRecMixer").apply { isDaemon = true }
            }
            mixerExecutor = exec
            mixerFuture = exec.scheduleAtFixedRate(
                { drainAndMixChunk(forceAll = false) },
                MIX_INTERVAL_MS,
                MIX_INTERVAL_MS,
                TimeUnit.MILLISECONDS
            )

            _recordingState.value = ActiveCallRecordingState(
                isRecording = true,
                isTwoWay = true,
                startedAtMillis = activeStartedAt,
                peerNumber = activePeerNumber,
                peerName = activePeerName,
                channel = "VOIP"
            )
        }.onFailure {
            cleanupVoipState(deleteFile = true)
        }
    }

    fun pushLocalPcm(pcm16Le: ByteArray, sampleRate: Int, channels: Int) {
        if (!_recordingState.value.isRecording || !activeIsTwoWay) return
        val monoResampled = decodeAndResampleTo16kMono(pcm16Le, pcm16Le.size, sampleRate, channels)
        if (monoResampled.isEmpty()) return
        synchronized(pcmLock) {
            localPcmQueue.writeAll(monoResampled)
        }
    }

    fun pushRemotePcm(buffer: ByteBuffer, bitsPerSample: Int, sampleRate: Int, channels: Int) {
        if (!_recordingState.value.isRecording || !activeIsTwoWay) return
        if (bitsPerSample != 16) return
        val dup = buffer.duplicate()
        val remaining = dup.remaining()
        if (remaining <= 0) return
        val bytes = ByteArray(remaining)
        dup.get(bytes)
        val monoResampled = decodeAndResampleTo16kMono(bytes, remaining, sampleRate, channels)
        if (monoResampled.isEmpty()) return
        synchronized(pcmLock) {
            remotePcmQueue.writeAll(monoResampled)
        }
    }

    fun stopRecording(onSaved: ((CallRecordingEntity?) -> Unit)? = null) {
        if (!_recordingState.value.isRecording) {
            onSaved?.invoke(null)
            return
        }
        val recId = activeId
        val file = activeFile
        val startedAt = activeStartedAt
        val peerNum = activePeerNumber
        val peerName = activePeerName
        val channel = activeChannel
        val isTwoWay = activeIsTwoWay

        // Reset UI state immediately so hang-up never feels sluggish
        _recordingState.value = ActiveCallRecordingState()

        scope.launch {
            val savedEntity: CallRecordingEntity? = if (isTwoWay) {
                finalizeVoipRecording(recId, file, startedAt, peerNum, peerName, channel)
            } else {
                finalizeSimRecording(recId, file, startedAt, peerNum, peerName, channel)
            }
            if (savedEntity != null) {
                localDataRepository.saveCallRecording(savedEntity)
            }
            mainScope.launch {
                onSaved?.invoke(savedEntity)
            }
        }
    }

    private fun finalizeSimRecording(
        id: String,
        file: File?,
        startedAt: Long,
        peerNumber: String,
        peerName: String,
        channel: String
    ): CallRecordingEntity? {
        val mr = mediaRecorder
        mediaRecorder = null
        val ok = runCatching { mr?.stop() }.isSuccess
        runCatching { mr?.reset() }
        runCatching { mr?.release() }
        activeFile = null
        if (!ok || file == null || !file.exists() || file.length() <= 128L) {
            runCatching { file?.delete() }
            return null
        }
        val durationSec = ((System.currentTimeMillis() - startedAt) / 1000L).toInt().coerceAtLeast(1)
        return CallRecordingEntity(
            id = id,
            peerNumber = peerNumber,
            peerName = peerName,
            channel = channel,
            filePath = file.absolutePath,
            durationSeconds = durationSec,
            fileSizeBytes = file.length(),
            timestampMillis = startedAt,
            isTwoWay = false
        )
    }

    private fun finalizeVoipRecording(
        id: String,
        file: File?,
        startedAt: Long,
        peerNumber: String,
        peerName: String,
        channel: String
    ): CallRecordingEntity? {
        mixerFuture?.cancel(false)
        mixerFuture = null
        mixerExecutor?.shutdown()
        runCatching { mixerExecutor?.awaitTermination(300L, TimeUnit.MILLISECONDS) }
        mixerExecutor = null

        drainAndMixChunk(forceAll = true)

        val totalSamples: Long
        val raf: RandomAccessFile?
        synchronized(pcmLock) {
            totalSamples = wavTotalSamples
            raf = wavWriter
            wavWriter = null
            wavTotalSamples = 0L
            localPcmQueue.clear()
            remotePcmQueue.clear()
        }
        activeFile = null
        activeIsTwoWay = false

        if (raf != null) {
            runCatching {
                writeWavHeader(raf, totalSamples * 2L, TARGET_SAMPLE_RATE, 1, 16)
                raf.close()
            }
        }
        if (file == null || !file.exists() || file.length() <= WAV_HEADER_SIZE + 320L) {
            runCatching { file?.delete() }
            return null
        }
        val computedDuration = (totalSamples / TARGET_SAMPLE_RATE).toInt()
        val elapsedFallback = ((System.currentTimeMillis() - startedAt) / 1000L).toInt()
        val durationSec = maxOf(computedDuration, elapsedFallback, 1)
        return CallRecordingEntity(
            id = id,
            peerNumber = peerNumber,
            peerName = peerName,
            channel = channel,
            filePath = file.absolutePath,
            durationSeconds = durationSec,
            fileSizeBytes = file.length(),
            timestampMillis = startedAt,
            isTwoWay = true
        )
    }

    private fun cleanupVoipState(deleteFile: Boolean) {
        mixerFuture?.cancel(true)
        mixerFuture = null
        mixerExecutor?.shutdownNow()
        mixerExecutor = null
        synchronized(pcmLock) {
            runCatching { wavWriter?.close() }
            wavWriter = null
            wavTotalSamples = 0L
            localPcmQueue.clear()
            remotePcmQueue.clear()
        }
        if (deleteFile) {
            runCatching { activeFile?.delete() }
        }
        activeFile = null
        activeIsTwoWay = false
    }

    private fun drainAndMixChunk(forceAll: Boolean) {
        val mixedBytes: ByteArray
        val raf: RandomAccessFile
        val sampleCount: Int
        synchronized(pcmLock) {
            val writer = wavWriter ?: return
            val available = maxOf(localPcmQueue.size, remotePcmQueue.size)
            if (available == 0) return
            sampleCount = if (forceAll) available else available.coerceAtMost(CHUNK_SAMPLES * 4)
            if (!forceAll && sampleCount < CHUNK_SAMPLES) return
            val buf = ByteBuffer.allocate(sampleCount * 2).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until sampleCount) {
                val l = localPcmQueue.pollOrZero().toInt()
                val r = remotePcmQueue.pollOrZero().toInt()
                val sum = (l + r).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                buf.putShort(sum)
            }
            mixedBytes = buf.array()
            raf = writer
            wavTotalSamples += sampleCount
        }
        runCatching { raf.write(mixedBytes) }
    }

    private fun decodeAndResampleTo16kMono(
        rawBytes: ByteArray,
        byteLen: Int,
        sampleRate: Int,
        channels: Int
    ): ShortArray {
        val safeChannels = channels.coerceAtLeast(1)
        val totalShorts = byteLen / 2
        val frameCount = totalShorts / safeChannels
        if (frameCount <= 0 || sampleRate <= 0) return ShortArray(0)

        val mono = ShortArray(frameCount)
        val bb = ByteBuffer.wrap(rawBytes, 0, frameCount * safeChannels * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frameCount) {
            var acc = 0
            for (c in 0 until safeChannels) {
                acc += bb.short.toInt()
            }
            mono[i] = (acc / safeChannels).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }

        if (sampleRate == TARGET_SAMPLE_RATE) return mono

        val outLen = ((frameCount.toLong() * TARGET_SAMPLE_RATE) / sampleRate).toInt().coerceAtLeast(1)
        val out = ShortArray(outLen)
        val ratio = sampleRate.toDouble() / TARGET_SAMPLE_RATE.toDouble()
        for (i in 0 until outLen) {
            val srcPos = i * ratio
            val idx = srcPos.toInt().coerceIn(0, frameCount - 1)
            val nextIdx = (idx + 1).coerceAtMost(frameCount - 1)
            val frac = srcPos - idx
            val sample = mono[idx] + (mono[nextIdx] - mono[idx]) * frac
            out[i] = sample.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    private fun writeWavHeader(
        raf: RandomAccessFile,
        dataLength: Long,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int
    ) {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val totalDataLen = dataLength + 36L
        val header = ByteBuffer.allocate(WAV_HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen.toInt())
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1) // PCM format
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort((channels * bitsPerSample / 8).toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataLength.toInt())
        }.array()
        raf.seek(0L)
        raf.write(header)
    }

    // Playback helpers shared by Recents inline player and Settings screen
    fun togglePlayback(recording: CallRecordingEntity) {
        val current = _playbackState.value
        if (current.activeId == recording.id && player != null) {
            if (current.isPlaying) {
                runCatching { player?.pause() }
                progressJob?.cancel()
                _playbackState.value = current.copy(isPlaying = false)
            } else {
                runCatching { player?.start() }
                _playbackState.value = current.copy(isPlaying = true)
                startProgressLoop()
            }
            return
        }
        stopPlayback()
        val file = File(recording.filePath)
        if (!file.exists()) return
        runCatching {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(file.absolutePath)
                setOnPreparedListener { ready ->
                    ready.start()
                    _playbackState.value = CallRecordingPlaybackState(
                        activeId = recording.id,
                        isPlaying = true,
                        positionMillis = 0,
                        durationMillis = ready.duration.coerceAtLeast(recording.durationSeconds * 1000)
                    )
                    startProgressLoop()
                }
                setOnCompletionListener {
                    stopPlayback()
                }
                setOnErrorListener { _, _, _ ->
                    stopPlayback()
                    true
                }
                prepareAsync()
            }
            player = mp
        }.onFailure {
            stopPlayback()
        }
    }

    fun seekTo(recordingId: String, positionMillis: Int) {
        val mp = player ?: return
        if (_playbackState.value.activeId != recordingId) return
        val safePos = positionMillis.coerceIn(0, _playbackState.value.durationMillis.coerceAtLeast(0))
        runCatching { mp.seekTo(safePos) }
        _playbackState.value = _playbackState.value.copy(positionMillis = safePos)
    }

    fun stopPlayback() {
        progressJob?.cancel()
        progressJob = null
        val existing = player
        player = null
        if (existing != null) {
            runCatching { existing.stop() }
            runCatching { existing.reset() }
            runCatching { existing.release() }
        }
        _playbackState.value = CallRecordingPlaybackState()
    }

    private fun startProgressLoop() {
        progressJob?.cancel()
        progressJob = mainScope.launch {
            while (player != null) {
                val mp = player ?: break
                val pos = runCatching { mp.currentPosition }.getOrDefault(0)
                val dur = runCatching { mp.duration }.getOrDefault(0)
                val playing = runCatching { mp.isPlaying }.getOrDefault(false)
                _playbackState.value = _playbackState.value.copy(
                    positionMillis = pos.coerceAtLeast(0),
                    durationMillis = dur.coerceAtLeast(_playbackState.value.durationMillis),
                    isPlaying = playing
                )
                if (!playing) break
                delay(150L)
            }
        }
    }

    fun deleteRecording(recording: CallRecordingEntity) {
        if (_playbackState.value.activeId == recording.id) {
            stopPlayback()
        }
        scope.launch {
            runCatching { File(recording.filePath).delete() }
            localDataRepository.deleteCallRecording(recording.id)
        }
    }

    fun deleteAllRecordings() {
        stopPlayback()
        scope.launch {
            runCatching {
                recordingsDir.listFiles()?.forEach { it.delete() }
                File(context.filesDir, "call_recordings").listFiles()?.forEach { it.delete() }
            }
            localDataRepository.clearAllCallRecordings()
        }
    }

    fun purgeExpiredRecordings() {
        scope.launch {
            val days = preferencesDataStore.preferencesFlow.first().callRecordingAutoDeleteDays
            if (days <= 0) return@launch // 0 = Never (default OFF)
            val cutoff = System.currentTimeMillis() - (days.toLong() * 86_400_000L)
            val expired = localDataRepository.getCallRecordingsOlderThan(cutoff)
            expired.forEach { rec ->
                if (_playbackState.value.activeId == rec.id) {
                    stopPlayback()
                }
                runCatching { File(rec.filePath).delete() }
                localDataRepository.deleteCallRecording(rec.id)
            }
        }
    }

    fun createShareIntent(recording: CallRecordingEntity): Intent? {
        val file = File(recording.filePath)
        if (!file.exists()) return null
        val uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull() ?: return null
        val mime = if (file.extension.equals("wav", ignoreCase = true)) "audio/wav" else "audio/mp4"
        return Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Call recording · ${recording.peerName}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private class ShortRingBuffer(private val capacity: Int) {
        private val data = ShortArray(capacity)
        private var head = 0
        private var tail = 0
        var size: Int = 0
            private set

        fun clear() {
            head = 0
            tail = 0
            size = 0
        }

        fun writeAll(samples: ShortArray) {
            for (s in samples) {
                if (size == capacity) {
                    head = (head + 1) % capacity
                    size--
                }
                data[tail] = s
                tail = (tail + 1) % capacity
                size++
            }
        }

        fun pollOrZero(): Short {
            if (size == 0) return 0
            val v = data[head]
            head = (head + 1) % capacity
            size--
            return v
        }
    }

    companion object {
        private const val TARGET_SAMPLE_RATE = 16_000
        private const val CHUNK_SAMPLES = 320 // 20 ms at 16 kHz
        private const val MAX_QUEUE_SAMPLES = 16_000 * 2 // 2s cap
        private const val MIX_INTERVAL_MS = 20L
        private const val WAV_HEADER_SIZE = 44
    }
}
