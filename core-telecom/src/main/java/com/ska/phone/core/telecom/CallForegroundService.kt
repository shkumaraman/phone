package com.ska.phone.core.telecom

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat

class CallForegroundService : Service() {
    private var hasEnteredForeground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannels()
        val action = intent?.action
        if (action == ACTION_STOP) {
            if (!hasEnteredForeground) {
                val minimal = buildSilentOngoingNotification("Phone", "Call ended")
                startForegroundSafely(minimal, isVoip = false, isVideo = false)
            }
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            hasEnteredForeground = false
            stopSelf()
            return START_NOT_STICKY
        }

        val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Phone" }
        val subtitle = intent?.getStringExtra(EXTRA_SUBTITLE).orEmpty().ifBlank { "Call in progress" }
        val isIncoming = action == ACTION_START_INCOMING
        val isVoip = intent?.getBooleanExtra(EXTRA_VOIP, false) == true
        val isVideo = intent?.getBooleanExtra(EXTRA_VIDEO, false) == true

        val notification = if (isIncoming) {
            buildIncomingCallNotification(title, subtitle, isVideo)
        } else {
            buildSilentOngoingNotification(title, subtitle)
        }
        startForegroundSafely(notification, isVoip = isVoip, isVideo = isVideo)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        hasEnteredForeground = false
        super.onDestroy()
    }

    private fun startForegroundSafely(notification: Notification, isVoip: Boolean, isVideo: Boolean) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                var serviceType = ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
                if (isVoip) {
                    val hasMic = ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    if (hasMic) {
                        serviceType = serviceType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    }
                    val hasCamera = ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.CAMERA
                    ) == PackageManager.PERMISSION_GRANTED
                    if (isVideo && hasCamera) {
                        serviceType = serviceType or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                    }
                }
                startForeground(NOTIFICATION_ID, notification, serviceType)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            hasEnteredForeground = true
        } catch (_: Exception) {
            runCatching {
                startForeground(NOTIFICATION_ID, notification)
                hasEnteredForeground = true
            }
        }
    }

    private fun buildSilentOngoingNotification(title: String, subtitle: String): Notification {
        val contentIntent = createLaunchPendingIntent(requestCode = 100)
        return NotificationCompat.Builder(this, CHANNEL_ONGOING_SILENT)
            .setSmallIcon(android.R.drawable.sym_call_outgoing)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(contentIntent)
            .build()
    }

    private fun buildIncomingCallNotification(title: String, subtitle: String, isVideo: Boolean): Notification {
        val fullScreenIntent = createLaunchPendingIntent(requestCode = 101)
        val answerIntent = Intent(this, IncomingCallActionReceiver::class.java).apply {
            action = IncomingCallActionReceiver.ACTION_ANSWER
        }
        val declineIntent = Intent(this, IncomingCallActionReceiver::class.java).apply {
            action = IncomingCallActionReceiver.ACTION_DECLINE
        }
        val answerPending = PendingIntent.getBroadcast(
            this,
            201,
            answerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val declinePending = PendingIntent.getBroadcast(
            this,
            202,
            declineIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val caller = Person.Builder()
            .setName(title)
            .setImportant(true)
            .build()

        val callStyle = NotificationCompat.CallStyle.forIncomingCall(
            caller,
            declinePending,
            answerPending
        ).setIsVideo(isVideo)

        return NotificationCompat.Builder(this, CHANNEL_INCOMING)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(fullScreenIntent)
            .setFullScreenIntent(fullScreenIntent, true)
            .setStyle(callStyle)
            .build()
    }

    private fun createLaunchPendingIntent(requestCode: Int): PendingIntent? {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            )
        }
        return launchIntent?.let {
            PendingIntent.getActivity(
                this,
                requestCode,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            runCatching { manager.deleteNotificationChannel(LEGACY_CHANNEL_ID) }
            if (manager.getNotificationChannel(CHANNEL_ONGOING_SILENT) == null) {
                val silentChannel = NotificationChannel(
                    CHANNEL_ONGOING_SILENT,
                    "Ongoing calls",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
                manager.createNotificationChannel(silentChannel)
            }
            if (manager.getNotificationChannel(CHANNEL_INCOMING) == null) {
                val incomingChannel = NotificationChannel(
                    CHANNEL_INCOMING,
                    "Incoming calls",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
                manager.createNotificationChannel(incomingChannel)
            }
        }
    }

    companion object {
        private const val LEGACY_CHANNEL_ID = "phone_active_call"
        const val CHANNEL_ONGOING_SILENT = "phone_ongoing_call_silent"
        const val CHANNEL_INCOMING = "phone_incoming_calls"
        private const val NOTIFICATION_ID = 4101
        private const val ACTION_START_ONGOING = "com.ska.phone.action.START_CALL_FGS"
        private const val ACTION_START_INCOMING = "com.ska.phone.action.START_INCOMING_FGS"
        private const val ACTION_STOP = "com.ska.phone.action.STOP_CALL_FGS"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_SUBTITLE = "extra_subtitle"
        private const val EXTRA_VOIP = "extra_voip"
        private const val EXTRA_VIDEO = "extra_video"

        fun start(
            context: Context,
            title: String,
            subtitle: String,
            isVideo: Boolean = false,
            isVoip: Boolean = false
        ) {
            val intent = Intent(context, CallForegroundService::class.java).apply {
                action = ACTION_START_ONGOING
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_SUBTITLE, subtitle)
                putExtra(EXTRA_VOIP, isVoip)
                putExtra(EXTRA_VIDEO, isVideo)
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun startIncoming(
            context: Context,
            title: String,
            subtitle: String,
            isVideo: Boolean = false,
            isVoip: Boolean = false,
            launchScreen: Boolean = true
        ) {
            val intent = Intent(context, CallForegroundService::class.java).apply {
                action = ACTION_START_INCOMING
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_SUBTITLE, subtitle)
                putExtra(EXTRA_VOIP, isVoip)
                putExtra(EXTRA_VIDEO, isVideo)
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
            if (launchScreen) {
                launchCallScreen(context)
            }
        }

        fun launchCallScreen(context: Context) {
            val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                )
            }
            if (launchIntent != null) {
                runCatching { context.startActivity(launchIntent) }
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, CallForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }
    }
}
