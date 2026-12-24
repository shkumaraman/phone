package com.example

import android.app.Application
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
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

    private fun ensureFirebaseInitialized(): String? {
        val errors = mutableListOf<String>()
        val alreadyInitialized = runCatching {
            FirebaseApp.getApps(applicationContext).isNotEmpty()
        }.onFailure { err ->
            errors.add("getApps: ${err.javaClass.simpleName}: ${err.message.orEmpty().ifBlank { "error" }}")
        }.getOrDefault(false)
        if (alreadyInitialized) return null

        val defaultApp = runCatching {
            FirebaseApp.initializeApp(applicationContext)
        }.onFailure { err ->
            errors.add("initDefault: ${err.javaClass.simpleName}: ${err.message.orEmpty().ifBlank { "error" }}")
        }.getOrNull()
        if (defaultApp != null) return null

        val resourceOptions = runCatching {
            FirebaseOptions.fromResource(applicationContext)
        }.onFailure { err ->
            errors.add("fromResource: ${err.javaClass.simpleName}: ${err.message.orEmpty().ifBlank { "error" }}")
        }.getOrNull()
        if (resourceOptions != null) {
            val resApp = runCatching {
                FirebaseApp.initializeApp(applicationContext, resourceOptions)
            }.onFailure { err ->
                errors.add("initFromResource: ${err.javaClass.simpleName}: ${err.message.orEmpty().ifBlank { "error" }}")
            }.getOrNull()
            if (resApp != null) return null
        }

        val appId = safeString(R.string.google_app_id)
        val apiKey = safeString(R.string.google_api_key)
        val senderId = safeString(R.string.gcm_defaultSenderId)
        val projectId = safeString(R.string.project_id)
        val storageBucket = safeString(R.string.google_storage_bucket)

        val missing = buildList {
            if (appId.isBlank()) add("google_app_id")
            if (apiKey.isBlank()) add("google_api_key")
            if (senderId.isBlank()) add("gcm_defaultSenderId")
            if (projectId.isBlank()) add("project_id")
        }
        if (missing.isEmpty()) {
            val builtOptions = FirebaseOptions.Builder()
                .setApplicationId(appId)
                .setApiKey(apiKey)
                .setGcmSenderId(senderId)
                .setProjectId(projectId)
                .apply {
                    if (storageBucket.isNotBlank()) {
                        setStorageBucket(storageBucket)
                    }
                }
                .build()
            val manualApp = runCatching {
                FirebaseApp.initializeApp(applicationContext, builtOptions)
            }.onFailure { err ->
                errors.add("initManual: ${err.javaClass.simpleName}: ${err.message.orEmpty().ifBlank { "error" }}")
            }.getOrNull()
            if (manualApp != null) return null
        } else {
            errors.add("missing resources: ${missing.joinToString(", ")}")
        }

        return if (errors.isNotEmpty()) {
            errors.joinToString(" | ")
        } else {
            "FirebaseApp.initializeApp returned null"
        }
    }

    private fun safeString(resId: Int): String {
        return runCatching { getString(resId).trim() }.getOrDefault("")
    }

    private fun configureFirebase() {
        val initError = ensureFirebaseInitialized()
        if (initError != null) {
            webRtcCoordinator.reportFcmTokenError(initError)
            return
        }
        fetchFcmToken()
    }

    private fun fetchFcmToken() {
        val initError = ensureFirebaseInitialized()
        if (initError != null) {
            webRtcCoordinator.reportFcmTokenError(initError)
            return
        }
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
                    val ex = task.exception
                    val detail = if (ex != null) {
                        "${ex.javaClass.simpleName}: ${ex.message.orEmpty().ifBlank { "Token fetch failed" }}"
                    } else {
                        "Token fetch failed"
                    }
                    webRtcCoordinator.reportFcmTokenError(detail)
                }
            }
        }.onFailure { err ->
            webRtcCoordinator.reportFcmTokenError(
                "${err.javaClass.simpleName}: ${err.message.orEmpty().ifBlank { "FCM unavailable" }}"
            )
        }
    }
}
