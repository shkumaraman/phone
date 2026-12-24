package com.ska.phone.core.telecom

import android.os.Build
import android.os.OutcomeReceiver
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.CallEndpoint
import android.telecom.CallEndpointException
import android.telecom.InCallService
import androidx.annotation.RequiresApi

class PhoneInCallService : InCallService() {
    private var latestEndpoints: List<Any> = emptyList()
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

    @Suppress("DEPRECATION")
    @Deprecated("Deprecated in Java")
    override fun onCallAudioStateChanged(audioState: CallAudioState) {
        super.onCallAudioStateChanged(audioState)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            CallSessionBridge.onAudioStateChanged(audioState)
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    override fun onCallEndpointChanged(callEndpoint: CallEndpoint) {
        super.onCallEndpointChanged(callEndpoint)
        CallSessionBridge.onAudioEndpointChanged(
            isSpeaker = callEndpoint.endpointType == CallEndpoint.TYPE_SPEAKER
        )
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    override fun onAvailableCallEndpointsChanged(availableEndpoints: List<CallEndpoint>) {
        super.onAvailableCallEndpointsChanged(availableEndpoints)
        latestEndpoints = availableEndpoints
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    override fun onMuteStateChanged(isMuted: Boolean) {
        super.onMuteStateChanged(isMuted)
        CallSessionBridge.onMuteEndpointChanged(isMuted)
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun switchSpeakerEndpoint(speaker: Boolean): Boolean {
        val endpoints = latestEndpoints.filterIsInstance<CallEndpoint>()
        val target = if (speaker) {
            endpoints.firstOrNull { it.endpointType == CallEndpoint.TYPE_SPEAKER }
        } else {
            endpoints.firstOrNull { it.endpointType == CallEndpoint.TYPE_WIRED_HEADSET }
                ?: endpoints.firstOrNull { it.endpointType == CallEndpoint.TYPE_BLUETOOTH }
                ?: endpoints.firstOrNull { it.endpointType == CallEndpoint.TYPE_EARPIECE }
        } ?: return false
        requestCallEndpointChange(
            target,
            mainExecutor,
            object : OutcomeReceiver<Void, CallEndpointException> {
                override fun onResult(result: Void?) = Unit
                override fun onError(error: CallEndpointException) = Unit
            }
        )
        return true
    }
}
