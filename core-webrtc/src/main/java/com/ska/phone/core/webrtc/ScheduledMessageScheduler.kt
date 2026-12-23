package com.ska.phone.core.webrtc

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ScheduledMessageScheduler @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun schedule(messageId: String, triggerAtMillis: Long) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val pendingIntent = buildPendingIntent(messageId)
        val safeTrigger = triggerAtMillis.coerceAtLeast(System.currentTimeMillis() + 5_000L)
        runCatching {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                safeTrigger,
                pendingIntent
            )
        }
    }

    fun cancel(messageId: String) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val pendingIntent = buildPendingIntent(messageId)
        runCatching { alarmManager.cancel(pendingIntent) }
    }

    private fun buildPendingIntent(messageId: String): PendingIntent {
        val intent = Intent(ACTION_SEND_SCHEDULED_MESSAGE).apply {
            setPackage(context.packageName)
            putExtra(EXTRA_SCHEDULED_MESSAGE_ID, messageId)
        }
        return PendingIntent.getBroadcast(
            context,
            messageId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        const val ACTION_SEND_SCHEDULED_MESSAGE = "com.ska.phone.action.SEND_SCHEDULED_MESSAGE"
        const val EXTRA_SCHEDULED_MESSAGE_ID = "extra_scheduled_message_id"
    }
}
