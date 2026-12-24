package com.example

import android.app.Application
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
        MessageNotificationHelper.ensureChannels(applicationContext)
        configureFirebase()
        CoroutineScope(Dispatchers.IO).launch {
            AppStorageDirs.initializeHierarchy(applicationContext)
        }
        webRtcCoordinator.onRequestFcmTokenRefresh = { fetchFcmToken() }
        webRtcCoordinator.initialize()
    }

    private fun configureFirebase() {
        runCatching {
            FirebaseCrashlytics.getInstance().isCrashlyticsCollectionEnabled = true
        }
        fetchFcmToken()
    }

    private fun fetchFcmToken() {
        runCatching {
            FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    val token = task.result
                    if (!token.isNullOrBlank()) {
                        webRtcCoordinator.updateFcmToken(token)
                    } else {
                        webRtcCoordinator.reportFcmTokenError("Empty FCM token")
                    }
                } else {
                    webRtcCoordinator.reportFcmTokenError(task.exception?.message ?: "Token fetch failed")
                }
            }
        }.onFailure { err ->
            webRtcCoordinator.reportFcmTokenError(err.message ?: "FCM unavailable")
        }
    }
}
