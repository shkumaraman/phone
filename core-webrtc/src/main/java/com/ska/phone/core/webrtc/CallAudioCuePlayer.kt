package com.ska.phone.core.webrtc

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CallAudioCuePlayer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val okHttpClient: OkHttpClient
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val generation = AtomicLong(0L)
    private var mediaPlayer: MediaPlayer? = null
    private var activeRingtone: Ringtone? = null
    private var activeCueKey: String? = null
    private var pendingFallbackRunnable: Runnable? = null

    init {
        ioScope.launch {
            runCatching {
                val cacheDir = PhoneStorageHelper.callAudioCuesDir(context)
                File(cacheDir, "incoming_ring.mp3").takeIf { it.exists() }?.delete()
                File(cacheDir, "incoming_ring.mp3.tmp").takeIf { it.exists() }?.delete()
            }
        }
    }

    fun playSystemRingtone() {
        val token = generation.incrementAndGet()
        mainHandler.post {
            if (generation.get() != token) return@post
            if (activeCueKey == SYSTEM_RINGTONE_KEY && (activeRingtone?.isPlaying == true || mediaPlayer != null)) {
                return@post
            }
            releaseInternal()

            val audioManager = context.getSystemService(AudioManager::class.java)
            if (audioManager != null && audioManager.ringerMode != AudioManager.RINGER_MODE_NORMAL) {
                return@post
            }

            val ringtoneUri = resolveSystemRingtoneUri() ?: return@post
            activeCueKey = SYSTEM_RINGTONE_KEY

            val ringtoneAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            // Prefer Ringtone on API 28+ where native looping is supported cleanly.
            val startedViaRingtone = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching {
                    val ringtone = RingtoneManager.getRingtone(context, ringtoneUri) ?: return@runCatching false
                    ringtone.audioAttributes = ringtoneAttributes
                    ringtone.isLooping = true
                    ringtone.play()
                    activeRingtone = ringtone
                    true
                }.getOrDefault(false)
            } else {
                false
            }

            if (startedViaRingtone) return@post

            val startedViaMediaPlayer = runCatching {
                val player = MediaPlayer().apply {
                    setAudioAttributes(ringtoneAttributes)
                    isLooping = true
                    setOnPreparedListener { mp ->
                        if (generation.get() == token) {
                            runCatching { mp.start() }
                        } else {
                            runCatching { mp.release() }
                        }
                    }
                    setOnCompletionListener { mp ->
                        if (generation.get() != token) {
                            runCatching { mp.release() }
                            return@setOnCompletionListener
                        }
                        runCatching {
                            mp.seekTo(0)
                            mp.start()
                        }
                    }
                    setOnErrorListener { mp, _, _ ->
                        runCatching { mp.release() }
                        if (mediaPlayer === mp) {
                            mediaPlayer = null
                            activeCueKey = null
                        }
                        true
                    }
                    setDataSource(context, ringtoneUri)
                    prepareAsync()
                }
                mediaPlayer = player
            }.isSuccess

            if (!startedViaMediaPlayer && generation.get() == token) {
                activeCueKey = null
                mediaPlayer = null
            }
        }
    }

    private fun resolveSystemRingtoneUri(): Uri? {
        return runCatching {
            RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_RINGTONE)
        }.getOrNull()
            ?: runCatching {
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            }.getOrNull()
            ?: Settings.System.DEFAULT_RINGTONE_URI
    }

    fun playCue(
        restBaseUrl: String,
        cueKey: String,
        loop: Boolean = false,
        asRingtone: Boolean = false,
        safetyTimeoutMillis: Long = DEFAULT_ONE_SHOT_TIMEOUT_MS,
        onComplete: (() -> Unit)? = null
    ) {
        val base = restBaseUrl.trim().trimEnd('/')
        val normalizedKey = cueKey.trim().lowercase()
        if (base.isBlank() || normalizedKey.isBlank()) {
            onComplete?.let { callback -> mainHandler.post { callback() } }
            return
        }

        val token = generation.incrementAndGet()
        val url = "$base/api/v1/audio/$normalizedKey"
        val completionFired = AtomicBoolean(false)
        val fireCompleteOnce: () -> Unit = {
            if (onComplete != null && generation.get() == token && completionFired.compareAndSet(false, true)) {
                cancelFallbackTimer()
                onComplete()
            }
        }

        mainHandler.post {
            if (generation.get() != token) return@post
            if (loop && activeCueKey == normalizedKey && mediaPlayer != null) {
                return@post
            }
            releaseInternal()
            activeCueKey = normalizedKey

            if (!loop && onComplete != null) {
                val runnable = Runnable {
                    if (generation.get() == token) {
                        releaseInternal()
                        fireCompleteOnce()
                    }
                }
                pendingFallbackRunnable = runnable
                mainHandler.postDelayed(runnable, safetyTimeoutMillis.coerceAtLeast(3_000L))
            }

            ioScope.launch {
                val cachedFile = resolveCachedCueFile(url, normalizedKey)
                mainHandler.post {
                    if (generation.get() != token) return@post
                    startPlayer(
                        token = token,
                        normalizedKey = normalizedKey,
                        localFile = cachedFile,
                        fallbackUrl = url,
                        loop = loop,
                        asRingtone = asRingtone,
                        onOneShotDone = fireCompleteOnce
                    )
                }
            }
        }
    }

    private fun resolveCachedCueFile(url: String, normalizedKey: String): File? {
        val cacheDir = PhoneStorageHelper.callAudioCuesDir(context)
        val target = File(cacheDir, "$normalizedKey.mp3")
        if (target.exists() && target.length() > 1024L) {
            return target
        }
        return runCatching {
            val request = Request.Builder().url(url).build()
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching null
                val body = response.body ?: return@runCatching null
                val tmp = File(cacheDir, "$normalizedKey.mp3.tmp")
                body.byteStream().use { input ->
                    FileOutputStream(tmp).use { output ->
                        input.copyTo(output)
                        output.flush()
                    }
                }
                if (tmp.length() > 1024L) {
                    if (target.exists()) target.delete()
                    if (tmp.renameTo(target)) target else tmp
                } else {
                    tmp.delete()
                    null
                }
            }
        }.getOrNull()
    }

    private fun startPlayer(
        token: Long,
        normalizedKey: String,
        localFile: File?,
        fallbackUrl: String,
        loop: Boolean,
        asRingtone: Boolean,
        onOneShotDone: () -> Unit
    ) {
        if (generation.get() != token) return
        val started = runCatching {
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(
                            if (asRingtone) AudioAttributes.USAGE_NOTIFICATION_RINGTONE
                            else AudioAttributes.USAGE_VOICE_COMMUNICATION
                        )
                        .setContentType(
                            if (asRingtone) AudioAttributes.CONTENT_TYPE_SONIFICATION
                            else AudioAttributes.CONTENT_TYPE_SPEECH
                        )
                        .build()
                )
                isLooping = loop
                setOnPreparedListener { mp ->
                    if (generation.get() == token) {
                        runCatching { mp.start() }.onFailure {
                            if (!loop) onOneShotDone()
                        }
                    } else {
                        runCatching { mp.release() }
                    }
                }
                setOnCompletionListener { mp ->
                    if (generation.get() != token) {
                        runCatching { mp.release() }
                        return@setOnCompletionListener
                    }
                    if (loop) {
                        // Backup restart in case a device drops isLooping on certain codecs
                        runCatching {
                            mp.seekTo(0)
                            mp.start()
                        }
                    } else {
                        runCatching { mp.release() }
                        if (mediaPlayer === mp) {
                            mediaPlayer = null
                            activeCueKey = null
                        }
                        onOneShotDone()
                    }
                }
                setOnErrorListener { mp, _, _ ->
                    runCatching { mp.release() }
                    if (mediaPlayer === mp) {
                        mediaPlayer = null
                        activeCueKey = null
                    }
                    if (!loop) {
                        onOneShotDone()
                    }
                    true
                }
                if (localFile != null && localFile.exists()) {
                    setDataSource(localFile.absolutePath)
                } else {
                    setDataSource(fallbackUrl)
                }
                prepareAsync()
            }
            activeCueKey = normalizedKey
            mediaPlayer = player
        }.isSuccess

        if (!started && generation.get() == token) {
            activeCueKey = null
            mediaPlayer = null
            if (!loop) {
                onOneShotDone()
            }
        }
    }

    fun stop() {
        val token = generation.incrementAndGet()
        mainHandler.post {
            if (generation.get() == token) {
                releaseInternal()
            }
        }
    }

    private fun cancelFallbackTimer() {
        pendingFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingFallbackRunnable = null
    }

    private fun releaseInternal() {
        cancelFallbackTimer()
        val ringtone = activeRingtone
        activeRingtone = null
        if (ringtone != null) {
            runCatching { ringtone.stop() }
        }
        val existing = mediaPlayer
        mediaPlayer = null
        activeCueKey = null
        if (existing != null) {
            runCatching { existing.stop() }
            runCatching { existing.reset() }
            runCatching { existing.release() }
        }
    }

    companion object {
        private const val SYSTEM_RINGTONE_KEY = "__system_ringtone__"
        const val DEFAULT_ONE_SHOT_TIMEOUT_MS = 12_000L
    }
}
