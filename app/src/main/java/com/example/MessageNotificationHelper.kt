package com.example

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.ska.phone.core.telecom.OtpCopyActionReceiver
import com.ska.phone.core.telecom.SmartMessageParser
import com.ska.phone.core.webrtc.IndianVirtualNumberGenerator

object MessageNotificationHelper {
    const val CHANNEL_MESSAGES_HIGH = "phone_messages_high"
    const val CHANNEL_INCOMING_CALLS = "phone_incoming_calls"
    const val EXTRA_SMS_ADDRESS = "extra_sms_address"
    const val EXTRA_SMS_CHANNEL_VOIP = "extra_sms_channel_voip"
    const val EXTRA_SPACE_ID = "extra_space_id"

    private const val NOTIFICATION_ID_CHAT_BASE = 5100
    private const val NOTIFICATION_ID_SPACE_BASE = 6100
    private const val NOTIFICATION_ID_GENERIC = 4103

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val incomingCallChannel = NotificationChannel(
            CHANNEL_INCOMING_CALLS,
            context.getString(R.string.channel_incoming_calls),
            NotificationManager.IMPORTANCE_HIGH
        )

        val defaultSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val highMessagesChannel = NotificationChannel(
            CHANNEL_MESSAGES_HIGH,
            context.getString(R.string.channel_messages_high),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 180L, 100L, 180L)
            setShowBadge(true)
            setSound(defaultSound, audioAttrs)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }

        manager.createNotificationChannel(incomingCallChannel)
        manager.createNotificationChannel(highMessagesChannel)
    }

    fun canPostNotifications(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun resolveDisplayName(context: Context, phoneNumber: String, fallback: String = ""): String {
        val cleaned = phoneNumber.trim()
        if (cleaned.isBlank()) return fallback.ifBlank { "New message" }
        val hasContactsPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        if (hasContactsPerm) {
            val lookupName = runCatching {
                val uri = Uri.withAppendedPath(
                    ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                    Uri.encode(cleaned)
                )
                context.contentResolver.query(
                    uri,
                    arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
                }
            }.getOrNull()
            if (!lookupName.isNullOrBlank()) return lookupName
        }
        return IndianVirtualNumberGenerator.formatDisplay(cleaned).ifBlank {
            fallback.ifBlank { cleaned }
        }
    }

    private fun notificationIdForKey(base: Int, key: String): Int {
        val positiveHash = key.hashCode() and 0x0FFF_FFFF
        return base + (positiveHash % 900_000)
    }

    @SuppressLint("MissingPermission")
    fun postChatMessage(
        context: Context,
        fromNumber: String,
        preview: String,
        rawBody: String = preview
    ) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)
        val displayFrom = resolveDisplayName(context, fromNumber, "Unknown sender")
        val notifId = notificationIdForKey(NOTIFICATION_ID_CHAT_BASE, fromNumber.ifBlank { displayFrom })
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(EXTRA_SMS_ADDRESS, fromNumber)
            putExtra(EXTRA_SMS_CHANNEL_VOIP, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notifId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(context, CHANNEL_MESSAGES_HIGH)
            .setSmallIcon(android.R.drawable.sym_action_chat)
            .setContentTitle(displayFrom)
            .setContentText(preview)
            .setSubText("SMSIP")
            .setStyle(NotificationCompat.BigTextStyle().bigText(preview))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)

        val otp = SmartMessageParser.extractOtp(rawBody)
        if (!otp.isNullOrBlank()) {
            val copyIntent = Intent(context, OtpCopyActionReceiver::class.java).apply {
                action = OtpCopyActionReceiver.ACTION_COPY_OTP
                putExtra(OtpCopyActionReceiver.EXTRA_OTP, otp)
            }
            val copyPendingIntent = PendingIntent.getBroadcast(
                context,
                (notifId * 31) xor otp.hashCode(),
                copyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "Copy $otp", copyPendingIntent)
        }

        NotificationManagerCompat.from(context).notify(notifId, builder.build())
    }

    @SuppressLint("MissingPermission")
    fun postSpaceMessage(
        context: Context,
        spaceId: String,
        spaceName: String,
        senderNumber: String,
        senderName: String,
        preview: String
    ) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)
        val resolvedSender = if (senderNumber.isNotBlank()) {
            resolveDisplayName(context, senderNumber, senderName.ifBlank { "Member" })
        } else {
            senderName.ifBlank { "Member" }
        }
        val title = spaceName.ifBlank { "Space" }
        val text = if (resolvedSender.isNotBlank()) "$resolvedSender: $preview" else preview
        val notifId = notificationIdForKey(NOTIFICATION_ID_SPACE_BASE, spaceId.ifBlank { title })
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(EXTRA_SPACE_ID, spaceId)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notifId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_MESSAGES_HIGH)
            .setSmallIcon(android.R.drawable.sym_action_chat)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        NotificationManagerCompat.from(context).notify(notifId, notification)
    }

    @SuppressLint("MissingPermission")
    fun postGeneric(context: Context, title: String, body: String) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID_GENERIC,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_MESSAGES_HIGH)
            .setSmallIcon(android.R.drawable.sym_action_chat)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_GENERIC, notification)
    }
}
