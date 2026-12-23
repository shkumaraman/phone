package com.ska.phone.core.webrtc

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CallAudioCuePlayer @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val generation = AtomicLong(0L)
    private var mediaPlayer: MediaPlayer? = null
    private var activeCueKey: String? = null

    fun playCue(
        restBaseUrl: String,
        cueKey: String,
        loop: Boolean = false,
        asRingtone: Boolean = false
    ) {
        val base = restBaseUrl.trim().trimEnd('/')
        if (base.isBlank() || cueKey.isBlank()) return
        val normalizedKey = cueKey.trim().lowercase()
        val url = "$base/api/v1/audio/$normalizedKey"

        mainHandler.post {
            if (activeCueKey == normalizedKey && mediaPlayer != null) {
                return@post
            }
            val token = generation.incrementAndGet()
            releaseInternal()
            activeCueKey = normalizedKey

            runCatching {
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
                            runCatching { mp.start() }
                        } else {
                            runCatching { mp.release() }
                        }
                    }
                    setOnCompletionListener { mp ->
                        if (!loop && generation.get() == token) {
                            runCatching { mp.release() }
                            if (mediaPlayer === mp) {
                                mediaPlayer = null
                                activeCueKey = null
                            }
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
                    setDataSource(url)
                    prepareAsync()
                }
                mediaPlayer = player
            }.onFailure {
                if (generation.get() == token) {
                    activeCueKey = null
                    mediaPlayer = null
                }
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

    private fun releaseInternal() {
        val existing = mediaPlayer
        mediaPlayer = null
        activeCueKey = null
        if (existing != null) {
            runCatching { existing.stop() }
            runCatching { existing.reset() }
            runCatching { existing.release() }
        }
    }
}
