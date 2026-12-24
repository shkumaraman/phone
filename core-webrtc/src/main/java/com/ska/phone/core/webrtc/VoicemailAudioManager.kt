package com.ska.phone.core.webrtc

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.util.Base64
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class VoicemailPlaybackState(
    val activeUri: String? = null,
    val isPlaying: Boolean = false,
    val positionMillis: Int = 0,
    val durationMillis: Int = 0
)

data class RecordedAudioResult(
    val file: File,
    val durationSeconds: Int
)

@Singleton
class VoicemailAudioManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var recorder: MediaRecorder? = null
    private var recordingFile: File? = null
    private var recordingStartedAt: Long = 0L

    private var player: MediaPlayer? = null
    private var progressJob: Job? = null

    private val _playbackState = MutableStateFlow(VoicemailPlaybackState())
    val playbackState: StateFlow<VoicemailPlaybackState> = _playbackState.asStateFlow()

    val voicemailDir: File
        get() = PhoneStorageHelper.voicemailDir(context)

    fun createGreetingFile(): File {
        val target = File(voicemailDir, "custom_greeting.m4a")
        if (!target.exists()) {
            val legacy = File(File(context.filesDir, "voicemail"), "custom_greeting.m4a")
            if (legacy.exists() && legacy.length() > 0L) {
                runCatching { legacy.copyTo(target, overwrite = false) }
            }
        }
        return target
    }

    fun createTempRecordingFile(prefix: String = "vm_rec"): File {
        return File(voicemailDir, "${prefix}_${System.currentTimeMillis()}.m4a")
    }

    fun saveBase64Audio(fileName: String, base64: String): File? {
        return runCatching {
            val bytes = Base64.decode(base64.trim(), Base64.DEFAULT)
            if (bytes.isEmpty()) return@runCatching null
            val target = File(voicemailDir, fileName)
            target.writeBytes(bytes)
            target
        }.getOrNull()
    }

    fun encodeFileToBase64(file: File): String? {
        return runCatching {
            if (!file.exists() || file.length() <= 0L) return@runCatching null
            Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
        }.getOrNull()
    }

    fun startRecording(outputFile: File): Result<Unit> {
        stopPlayback()
        stopRecordingInternal(deleteIfEmpty = true)
        return runCatching {
            if (outputFile.exists()) outputFile.delete()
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
            mr.setAudioSamplingRate(16_000)
            mr.setOutputFile(outputFile.absolutePath)
            mr.prepare()
            mr.start()
            recorder = mr
            recordingFile = outputFile
            recordingStartedAt = System.currentTimeMillis()
        }.onFailure {
            stopRecordingInternal(deleteIfEmpty = true)
        }
    }

    fun stopRecording(): RecordedAudioResult? {
        val target = recordingFile ?: return null
        val elapsedSec = ((System.currentTimeMillis() - recordingStartedAt) / 1000L)
            .toInt()
            .coerceAtLeast(1)
        val stopped = runCatching {
            recorder?.stop()
        }.isSuccess
        runCatching { recorder?.reset() }
        runCatching { recorder?.release() }
        recorder = null
        recordingFile = null
        recordingStartedAt = 0L
        return if (stopped && target.exists() && target.length() > 128L) {
            RecordedAudioResult(file = target, durationSeconds = elapsedSec)
        } else {
            runCatching { target.delete() }
            null
        }
    }

    fun cancelRecording() {
        stopRecordingInternal(deleteIfEmpty = true)
    }

    private fun stopRecordingInternal(deleteIfEmpty: Boolean) {
        val existing = recorder
        val file = recordingFile
        recorder = null
        recordingFile = null
        recordingStartedAt = 0L
        if (existing != null) {
            runCatching { existing.stop() }
            runCatching { existing.reset() }
            runCatching { existing.release() }
        }
        if (deleteIfEmpty && file != null) {
            runCatching { file.delete() }
        }
    }

    fun togglePlayback(audioPath: String) {
        val cleaned = audioPath.trim()
        if (cleaned.isBlank()) return
        val current = _playbackState.value
        if (current.activeUri == cleaned && player != null) {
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
        playFile(cleaned)
    }

    fun playFile(audioPath: String, onFinished: (() -> Unit)? = null) {
        stopPlayback()
        val file = File(audioPath)
        if (!file.exists()) {
            onFinished?.invoke()
            return
        }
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
                    _playbackState.value = VoicemailPlaybackState(
                        activeUri = audioPath,
                        isPlaying = true,
                        positionMillis = 0,
                        durationMillis = ready.duration.coerceAtLeast(0)
                    )
                    startProgressLoop()
                }
                setOnCompletionListener {
                    progressJob?.cancel()
                    _playbackState.value = VoicemailPlaybackState(
                        activeUri = null,
                        isPlaying = false,
                        positionMillis = 0,
                        durationMillis = 0
                    )
                    stopPlayback()
                    onFinished?.invoke()
                }
                setOnErrorListener { _, _, _ ->
                    stopPlayback()
                    onFinished?.invoke()
                    true
                }
                prepareAsync()
            }
            player = mp
        }.onFailure {
            stopPlayback()
            onFinished?.invoke()
        }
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
        _playbackState.value = VoicemailPlaybackState()
    }

    private fun startProgressLoop() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (player != null) {
                val mp = player ?: break
                val pos = runCatching { mp.currentPosition }.getOrDefault(0)
                val dur = runCatching { mp.duration }.getOrDefault(0)
                val playing = runCatching { mp.isPlaying }.getOrDefault(false)
                _playbackState.value = _playbackState.value.copy(
                    positionMillis = pos.coerceAtLeast(0),
                    durationMillis = dur.coerceAtLeast(0),
                    isPlaying = playing
                )
                if (!playing) break
                delay(200L)
            }
        }
    }
}
