package com.ska.phone.core.telecom

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class IncomingCallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            ACTION_ANSWER -> {
                CallSessionBridge.answer()
                CallForegroundService.launchCallScreen(context)
            }
            ACTION_DECLINE -> {
                CallSessionBridge.declineOrEnd()
                if (!CallSessionBridge.hasActiveSimCall()) {
                    CallForegroundService.stop(context)
                }
            }
        }
    }

    companion object {
        const val ACTION_ANSWER = "com.ska.phone.action.ANSWER_CALL"
        const val ACTION_DECLINE = "com.ska.phone.action.DECLINE_CALL"
    }
}
