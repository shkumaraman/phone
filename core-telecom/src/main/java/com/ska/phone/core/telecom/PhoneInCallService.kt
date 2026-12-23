package com.ska.phone.core.telecom

import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService

class PhoneInCallService : InCallService() {
    private val serviceCallCallback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            updateNotificationForCall(call, state, launchIfRinging = false)
        }

        override fun onDetailsChanged(call: Call, details: Call.Details) {
            updateNotificationForCall(call, CallSessionBridge.currentCallState(call), launchIfRinging = false)
        }
    }

    override fun onCreate() {
        super.onCreate()
        CallSessionBridge.attachService(this)
    }

    override fun onDestroy() {
        CallSessionBridge.detachService(this)
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        call.registerCallback(serviceCallCallback)
        CallSessionBridge.onCallAdded(call)
        updateNotificationForCall(
            call = call,
            state = CallSessionBridge.currentCallState(call),
            launchIfRinging = true
        )
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        runCatching { call.unregisterCallback(serviceCallCallback) }
        CallSessionBridge.onCallRemoved(call)
        if (CallSessionBridge.callState.value.phase == CallPhase.IDLE) {
            CallForegroundService.stop(this)
        }
    }

    private fun updateNotificationForCall(call: Call, state: Int, launchIfRinging: Boolean) {
        val (number, name) = CallSessionBridge.resolveDisplayForCall(call)
        val title = name.ifBlank { number }.ifBlank { "Phone" }
        when (state) {
            Call.STATE_RINGING -> {
                CallForegroundService.startIncoming(
                    context = this,
                    title = title,
                    subtitle = "Incoming call",
                    isVideo = false,
                    isVoip = false,
                    launchScreen = launchIfRinging
                )
            }
            Call.STATE_DIALING, Call.STATE_SELECT_PHONE_ACCOUNT, Call.STATE_CONNECTING -> {
                CallForegroundService.start(
                    context = this,
                    title = title,
                    subtitle = "Calling...",
                    isVideo = false,
                    isVoip = false
                )
            }
            Call.STATE_ACTIVE -> {
                CallForegroundService.start(
                    context = this,
                    title = title,
                    subtitle = "On call",
                    isVideo = false,
                    isVoip = false
                )
            }
            Call.STATE_HOLDING -> {
                CallForegroundService.start(
                    context = this,
                    title = title,
                    subtitle = "On hold",
                    isVideo = false,
                    isVoip = false
                )
            }
            Call.STATE_DISCONNECTED, Call.STATE_DISCONNECTING -> {
                if (CallSessionBridge.callState.value.phase == CallPhase.IDLE) {
                    CallForegroundService.stop(this)
                }
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onCallAudioStateChanged(audioState: CallAudioState) {
        super.onCallAudioStateChanged(audioState)
        CallSessionBridge.onAudioStateChanged(audioState)
    }
}
