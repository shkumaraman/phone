package com.ska.phone.core.telecom

import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService

class PhoneInCallService : InCallService() {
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
        CallSessionBridge.onCallAdded(call)
        CallForegroundService.start(
            context = this,
            title = call.details?.callerDisplayName.orEmpty()
                .ifBlank { call.details?.handle?.schemeSpecificPart.orEmpty() }
                .ifBlank { "Ongoing Call" },
            subtitle = "SIM Call"
        )
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        CallSessionBridge.onCallRemoved(call)
        if (CallSessionBridge.callState.value.phase == CallPhase.IDLE) {
            CallForegroundService.stop(this)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onCallAudioStateChanged(audioState: CallAudioState) {
        super.onCallAudioStateChanged(audioState)
        CallSessionBridge.onAudioStateChanged(audioState)
    }
}
