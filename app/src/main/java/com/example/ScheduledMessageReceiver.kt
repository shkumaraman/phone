package com.example

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ska.phone.core.telecom.CallChannel
import com.ska.phone.core.telecom.SmsRepository
import com.ska.phone.core.webrtc.LocalDataRepository
import com.ska.phone.core.webrtc.ScheduledMessageScheduler
import com.ska.phone.core.webrtc.ScheduledMessageStatus
import com.ska.phone.core.webrtc.WebRtcCoordinator
import com.ska.phone.core.webrtc.WebRtcMessageStatus
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class ScheduledMessageReceiver : BroadcastReceiver() {

    @Inject
    lateinit var localDataRepository: LocalDataRepository

    @Inject
    lateinit var smsRepository: SmsRepository

    @Inject
    lateinit var webRtcCoordinator: WebRtcCoordinator

    @Inject
    lateinit var scheduler: ScheduledMessageScheduler

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                when (action) {
                    Intent.ACTION_BOOT_COMPLETED -> {
                        val now = System.currentTimeMillis()
                        val pending = localDataRepository.getPendingScheduledMessages()
                        pending.forEach { msg ->
                            if (msg.scheduledAtMillis <= now + 5_000L) {
                                dispatchScheduledMessage(msg.id)
                            } else {
                                scheduler.schedule(msg.id, msg.scheduledAtMillis)
                            }
                        }
                    }
                    ScheduledMessageScheduler.ACTION_SEND_SCHEDULED_MESSAGE -> {
                        val id = intent.getStringExtra(ScheduledMessageScheduler.EXTRA_SCHEDULED_MESSAGE_ID)
                            .orEmpty()
                        if (id.isNotBlank()) {
                            dispatchScheduledMessage(id)
                        }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun dispatchScheduledMessage(id: String) {
        val msg = localDataRepository.getScheduledMessageById(id) ?: return
        if (msg.status != ScheduledMessageStatus.SCHEDULED.name) return

        val channel = runCatching { CallChannel.valueOf(msg.channel) }.getOrDefault(CallChannel.SIM)
        if (channel == CallChannel.VOIP) {
            val result = webRtcCoordinator.sendVoipMessage(peerNumber = msg.peerAddress, body = msg.body)
            val status = when (result.status) {
                WebRtcMessageStatus.FAILED -> ScheduledMessageStatus.FAILED
                else -> ScheduledMessageStatus.SENT
            }
            localDataRepository.updateScheduledMessageStatus(
                id = msg.id,
                status = status,
                errorMessage = if (status == ScheduledMessageStatus.FAILED) "Recipient unreachable on SMSIP" else null
            )
        } else {
            val smsResult = smsRepository.sendSms(
                address = msg.peerAddress,
                body = msg.body,
                subscriptionId = msg.simSubscriptionId
            )
            if (smsResult.isSuccess) {
                localDataRepository.updateScheduledMessageStatus(id = msg.id, status = ScheduledMessageStatus.SENT)
            } else {
                localDataRepository.updateScheduledMessageStatus(
                    id = msg.id,
                    status = ScheduledMessageStatus.FAILED,
                    errorMessage = smsResult.exceptionOrNull()?.message ?: "SMS send failed"
                )
            }
        }
    }
}
