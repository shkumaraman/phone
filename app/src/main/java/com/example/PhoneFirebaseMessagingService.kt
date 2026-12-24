package com.example

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.ska.phone.core.telecom.OtpCopyActionReceiver
import com.ska.phone.core.telecom.SmartMessageParser
import com.ska.phone.core.webrtc.IndianVirtualNumberGenerator
import com.ska.phone.core.webrtc.WebRtcCoordinator
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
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
                serviceScope.launch {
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
                val isTimedPhoto = !mediaBase64.isNullOrBlank() || !mediaMimeType.isNullOrBlank()
                val preview = when {
                    isTimedPhoto && photoTimerMode.equals("ONCE", ignoreCase = true) -> "View-once photo"
                    isTimedPhoto && photoTimerMode.equals("SEC_10", ignoreCase = true) -> "Timed photo (10s)"
                    isTimedPhoto && photoTimerMode.equals("SEC_30", ignoreCase = true) -> "Timed photo (30s)"
                    isTimedPhoto && body.isNotBlank() -> "Photo · $body"
                    isTimedPhoto -> "Photo"
                    else -> body.ifBlank { "New SMSIP message" }
                }
                postMessageNotification(from, preview, body)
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
                val displayFrom = if (from.isNotBlank()) {
                    IndianVirtualNumberGenerator.formatDisplay(from)
                } else {
                    "VoIP caller"
                }
                val label = if (duration > 0) "New voicemail (${duration}s) from $displayFrom" else "New voicemail from $displayFrom"
                postGenericNotification("VoIP Voicemail", label)
            }
            "space_event", "space_message_deleted" -> {
                serviceScope.launch {
                    webRtcCoordinator.syncSpaces()
                }
            }
            "space_message" -> {
                val senderName = data["sender_name"].orEmpty().ifBlank { "Space message" }
                val preview = data["body"].orEmpty().ifBlank { "New message in Space" }
                serviceScope.launch {
                    webRtcCoordinator.syncSpaces()
                }
                postGenericNotification(senderName, preview)
            }
            else -> {
                val title = message.notification?.title ?: data["title"].orEmpty().ifBlank { getString(R.string.app_name) }
                val body = message.notification?.body ?: data["body"].orEmpty()
                if (body.isNotBlank()) {
                    postGenericNotification(title, body)
                }
            }
        }
    }

    private fun canPostNotifications(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    @SuppressLint("MissingPermission")
    private fun postIncomingCallNotification(fromNumber: String, toNumber: String, isVideo: Boolean) {
        if (!canPostNotifications()) return
        val displayFrom = if (fromNumber.isNotBlank()) {
            IndianVirtualNumberGenerator.formatDisplay(fromNumber)
        } else {
            "Unknown caller"
        }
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
        val notification = NotificationCompat.Builder(this, "phone_incoming_calls")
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

    @SuppressLint("MissingPermission")
    private fun postMessageNotification(fromNumber: String, preview: String, rawBody: String = preview) {
        if (!canPostNotifications()) return
        val displayFrom = if (fromNumber.isNotBlank()) {
            IndianVirtualNumberGenerator.formatDisplay(fromNumber)
        } else {
            "SMSIP Message"
        }
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(EXTRA_SMS_ADDRESS, fromNumber)
            putExtra(EXTRA_SMS_CHANNEL_VOIP, true)
        }
        val requestCode = fromNumber.hashCode().takeIf { it != 0 } ?: NOTIFICATION_ID_MESSAGE
        val pendingIntent = PendingIntent.getActivity(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, "phone_messages")
            .setSmallIcon(android.R.drawable.sym_action_chat)
            .setContentTitle(displayFrom)
            .setContentText(preview)
            .setStyle(NotificationCompat.BigTextStyle().bigText(preview))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)

        val otp = SmartMessageParser.extractOtp(rawBody)
        if (!otp.isNullOrBlank()) {
            val copyIntent = Intent(this, OtpCopyActionReceiver::class.java).apply {
                action = OtpCopyActionReceiver.ACTION_COPY_OTP
                putExtra(OtpCopyActionReceiver.EXTRA_OTP, otp)
            }
            val copyPendingIntent = PendingIntent.getBroadcast(
                this,
                (requestCode * 31) xor otp.hashCode(),
                copyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "Copy $otp", copyPendingIntent)
        }

        NotificationManagerCompat.from(this).notify(requestCode, builder.build())
    }

    @SuppressLint("MissingPermission")
    private fun postGenericNotification(title: String, body: String) {
        if (!canPostNotifications()) return
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            NOTIFICATION_ID_GENERIC,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, "phone_messages")
            .setSmallIcon(android.R.drawable.sym_action_chat)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        NotificationManagerCompat.from(this).notify(NOTIFICATION_ID_GENERIC, notification)
    }

    companion object {
        const val EXTRA_INCOMING_CALL_FROM = "extra_incoming_call_from"
        const val EXTRA_INCOMING_CALL_VIDEO = "extra_incoming_call_video"
        const val EXTRA_SMS_ADDRESS = "extra_sms_address"
        const val EXTRA_SMS_CHANNEL_VOIP = "extra_sms_channel_voip"
        private const val NOTIFICATION_ID_CALL = 4101
        private const val NOTIFICATION_ID_MESSAGE = 4102
        private const val NOTIFICATION_ID_GENERIC = 4103
    }
}
