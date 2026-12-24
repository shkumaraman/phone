package com.example

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.google.firebase.messaging.FirebaseMessaging
import com.ska.phone.core.telecom.AppStorageDirs
import com.ska.phone.core.webrtc.WebRtcCoordinator
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class PhoneApplication : Application() {
    @Inject
    lateinit var webRtcCoordinator: WebRtcCoordinator

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        configureFirebase()
        CoroutineScope(Dispatchers.IO).launch {
            AppStorageDirs.initializeHierarchy(applicationContext)
        }
        webRtcCoordinator.initialize()
    }

    @Suppress("DEPRECATION")
    private fun configureFirebase() {
        runCatching {
            FirebaseCrashlytics.getInstance().isCrashlyticsCollectionEnabled = true
        }
        runCatching {
            FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    val token = task.result
                    if (!token.isNullOrBlank()) {
                        webRtcCoordinator.updateFcmToken(token)
                    }
                }
            }
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channels = listOf(
            NotificationChannel(
                "phone_active_call",
                getString(R.string.channel_active_call),
                NotificationManager.IMPORTANCE_HIGH
            ),
            NotificationChannel(
                "phone_incoming_calls",
                getString(R.string.channel_incoming_calls),
                NotificationManager.IMPORTANCE_HIGH
            ),
            NotificationChannel(
                "phone_messages",
                getString(R.string.channel_messages),
                NotificationManager.IMPORTANCE_DEFAULT
            )
        )
        channels.forEach { manager.createNotificationChannel(it) }
    }
}
