package com.example

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.ska.phone.core.webrtc.IndianVirtualNumberGenerator
import com.ska.phone.core.webrtc.WebRtcCoordinator
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

@AndroidEntryPoint
class PhoneFirebaseMessagingService : FirebaseMessagingService() {

    @Inject
    lateinit var webRtcCoordinator: WebRtcCoordinator

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Suppress("DEPRECATION")
    @Deprecated("Deprecated in Java")
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        webRtcCoordinator.updateFcmToken(token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data
        val type = data["type"].orEmpty().lowercase()

        when (type) {
            "incoming_call", "call_offer" -> {
                val from = data["from"].orEmpty().ifBlank { data["from_number"].orEmpty() }
                val to = data["to"].orEmpty()
                val isVideo = data["video"].equals("true", ignoreCase = true)
                webRtcCoordinator.reconnect()
                postIncomingCallNotification(from, to, isVideo)
            }
            "chat_message" -> {
                val id = data["id"].orEmpty()
                val from = data["from"].orEmpty().ifBlank { data["from_number"].orEmpty() }
                val to = data["to"].orEmpty()
                val body = data["body"].orEmpty()
                val timestamp = data["timestamp"]?.toLongOrNull() ?: System.currentTimeMillis()
                val mediaBase64 = data["media_base64"]
                val mediaMimeType = data["media_mime_type"]
                val photoTimerMode = data["photo_timer_mode"]
                val disappearingTtl = data["disappearing_ttl_seconds"]?.toLongOrNull() ?: 0L
                runBlocking {
                    withTimeoutOrNull(FCM_PERSIST_TIMEOUT_MS) {
                        webRtcCoordinator.handleFcmChatMessage(
                            id = id,
                            fromNumber = from,
                            toNumber = to,
                            body = body,
                            timestampMillis = timestamp,
                            mediaBase64 = mediaBase64,
                            mediaMimeType = mediaMimeType,
                            photoTimerModeRaw = photoTimerMode,
                            disappearingTtlSeconds = disappearingTtl
                        )
                    }
                }
                val isMedia = !mediaBase64.isNullOrBlank() || !mediaMimeType.isNullOrBlank()
                val preview = when {
                    isMedia && photoTimerMode.equals("ONCE", ignoreCase = true) -> "View-once photo"
                    isMedia && photoTimerMode.equals("SEC_10", ignoreCase = true) -> "Timed photo (10s)"
                    isMedia && photoTimerMode.equals("SEC_30", ignoreCase = true) -> "Timed photo (30s)"
                    isMedia && body.isNotBlank() -> "Photo · $body"
                    isMedia -> "Photo"
                    else -> body.ifBlank { "New SMSIP message" }
                }
                MessageNotificationHelper.postChatMessage(
                    context = this,
                    fromNumber = from,
                    preview = preview,
                    rawBody = body
                )
            }
            "delete_message" -> {
                val id = data["id"].orEmpty()
                if (id.isNotBlank()) {
                    serviceScope.launch {
                        webRtcCoordinator.handleFcmDeleteMessage(id)
                    }
                }
            }
            "voicemail" -> {
                val from = data["from"].orEmpty().ifBlank { data["from_number"].orEmpty() }
                val duration = data["duration_seconds"]?.toIntOrNull() ?: 0
                serviceScope.launch {
                    webRtcCoordinator.syncVoicemailInbox()
                }
                val displayFrom = MessageNotificationHelper.resolveDisplayName(this, from, "VoIP caller")
                val label = if (duration > 0) "New voicemail (${duration}s) from $displayFrom" else "New voicemail from $displayFrom"
                MessageNotificationHelper.postGeneric(this, "VoIP Voicemail", label)
            }
            "space_event", "space_message_deleted" -> {
                runBlocking {
                    withTimeoutOrNull(FCM_PERSIST_TIMEOUT_MS) {
                        webRtcCoordinator.syncSpaces()
                    }
                }
            }
            "space_message" -> {
                val spaceId = data["space_id"].orEmpty()
                val spaceName = data["space_name"].orEmpty().ifBlank { "Space" }
                val senderNumber = data["from"].orEmpty().ifBlank { data["from_number"].orEmpty() }
                val senderName = data["sender_name"].orEmpty().ifBlank { "Member" }
                val preview = data["body"].orEmpty().ifBlank { "New message" }
                runBlocking {
                    withTimeoutOrNull(FCM_PERSIST_TIMEOUT_MS) {
                        webRtcCoordinator.syncSpaces()
                    }
                }
                MessageNotificationHelper.postSpaceMessage(
                    context = this,
                    spaceId = spaceId,
                    spaceName = spaceName,
                    senderNumber = senderNumber,
                    senderName = senderName,
                    preview = preview
                )
            }
            else -> {
                val title = message.notification?.title ?: data["title"].orEmpty().ifBlank { getString(R.string.app_name) }
                val body = message.notification?.body ?: data["body"].orEmpty()
                if (body.isNotBlank()) {
                    MessageNotificationHelper.postGeneric(this, title, body)
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun postIncomingCallNotification(fromNumber: String, toNumber: String, isVideo: Boolean) {
        if (!MessageNotificationHelper.canPostNotifications(this)) return
        MessageNotificationHelper.ensureChannels(this)
        val displayFrom = MessageNotificationHelper.resolveDisplayName(this, fromNumber, "Unknown caller")
        val contentText = if (toNumber.isNotBlank()) {
            "$displayFrom · Via ${IndianVirtualNumberGenerator.formatDisplay(toNumber)}"
        } else {
            displayFrom
        }
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(EXTRA_INCOMING_CALL_FROM, fromNumber)
            putExtra(EXTRA_INCOMING_CALL_VIDEO, isVideo)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            NOTIFICATION_ID_CALL,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, MessageNotificationHelper.CHANNEL_INCOMING_CALLS)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle(if (isVideo) "Incoming Video Call" else "Incoming VoIP Call")
            .setContentText(contentText)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setAutoCancel(true)
            .setFullScreenIntent(pendingIntent, true)
            .setContentIntent(pendingIntent)
            .build()
        NotificationManagerCompat.from(this).notify(NOTIFICATION_ID_CALL, notification)
    }

    companion object {
        const val EXTRA_INCOMING_CALL_FROM = "extra_incoming_call_from"
        const val EXTRA_INCOMING_CALL_VIDEO = "extra_incoming_call_video"
        const val EXTRA_SMS_ADDRESS = MessageNotificationHelper.EXTRA_SMS_ADDRESS
        const val EXTRA_SMS_CHANNEL_VOIP = MessageNotificationHelper.EXTRA_SMS_CHANNEL_VOIP
        const val EXTRA_SPACE_ID = MessageNotificationHelper.EXTRA_SPACE_ID
        private const val NOTIFICATION_ID_CALL = 4101
        private const val FCM_PERSIST_TIMEOUT_MS = 8_000L
    }
}
