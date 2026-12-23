package com.ska.phone.core.telecom

import android.os.Build
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.lang.ref.WeakReference

object CallSessionBridge {
    private val _callState = MutableStateFlow(UnifiedCallState())
    val callState: StateFlow<UnifiedCallState> = _callState.asStateFlow()

    private var serviceRef: WeakReference<InCallService>? = null
    private var activeCall: Call? = null
    private var secondaryCall: Call? = null

    private val callCallback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            syncFromCalls(call)
        }

        override fun onDetailsChanged(call: Call, details: Call.Details) {
            syncFromCalls(call)
        }
    }

    fun attachService(service: InCallService) {
        serviceRef = WeakReference(service)
    }

    fun detachService(service: InCallService) {
        if (serviceRef?.get() === service) {
            serviceRef = null
        }
    }

    fun onCallAdded(call: Call) {
        call.registerCallback(callCallback)
        if (activeCall == null) {
            activeCall = call
        } else if (activeCall !== call) {
            secondaryCall = activeCall
            activeCall = call
        }
        syncFromCalls(call)
    }

    fun onCallRemoved(call: Call) {
        call.unregisterCallback(callCallback)
        if (activeCall === call) {
            activeCall = secondaryCall
            secondaryCall = null
        } else if (secondaryCall === call) {
            secondaryCall = null
        }
        val remaining = activeCall
        if (remaining == null) {
            _callState.value = UnifiedCallState(phase = CallPhase.IDLE)
        } else {
            syncFromCalls(remaining)
        }
    }

    fun onAudioStateChanged(audioState: CallAudioState) {
        _callState.update {
            it.copy(
                isMuted = audioState.isMuted,
                isSpeaker = audioState.route == CallAudioState.ROUTE_SPEAKER
            )
        }
    }

    private fun currentCallState(call: Call): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            call.details.state
        } else {
            @Suppress("DEPRECATION")
            call.state
        }
    }

    private fun syncFromCalls(call: Call) {
        val handle = call.details?.handle?.schemeSpecificPart.orEmpty()
        val display = call.details?.callerDisplayName.orEmpty().ifBlank { handle }
        val state = when (currentCallState(call)) {
            Call.STATE_RINGING -> CallPhase.RINGING_INCOMING
            Call.STATE_DIALING, Call.STATE_SELECT_PHONE_ACCOUNT -> CallPhase.DIALING
            Call.STATE_CONNECTING -> CallPhase.CONNECTING
            Call.STATE_ACTIVE -> CallPhase.ACTIVE
            Call.STATE_HOLDING -> CallPhase.HOLD
            Call.STATE_DISCONNECTED, Call.STATE_DISCONNECTING -> CallPhase.ENDED
            else -> CallPhase.IDLE
        }
        val existingStart = _callState.value.startedAtMillis
        val startedAt = if (state == CallPhase.ACTIVE && existingStart == 0L) {
            System.currentTimeMillis()
        } else if (state == CallPhase.IDLE || state == CallPhase.ENDED) {
            0L
        } else {
            existingStart
        }
        _callState.update {
            it.copy(
                phase = state,
                channel = CallChannel.SIM,
                remoteNumber = handle,
                remoteName = display,
                isOnHold = state == CallPhase.HOLD,
                canSwap = secondaryCall != null,
                startedAtMillis = startedAt,
                simSlotLabel = it.simSlotLabel ?: "SIM"
            )
        }
    }

    fun answer() {
        activeCall?.answer(0)
    }

    fun declineOrEnd() {
        val call = activeCall ?: return
        if (currentCallState(call) == Call.STATE_RINGING) {
            call.reject(false, null)
        } else {
            call.disconnect()
        }
    }

    fun declineWithMessage(message: String) {
        val call = activeCall ?: return
        if (currentCallState(call) == Call.STATE_RINGING) {
            call.reject(true, message)
        } else {
            call.disconnect()
        }
    }

    fun toggleHold() {
        val call = activeCall ?: return
        if (currentCallState(call) == Call.STATE_HOLDING) {
            call.unhold()
        } else {
            call.hold()
        }
    }

    fun toggleMute(muted: Boolean) {
        serviceRef?.get()?.setMuted(muted)
        _callState.update { it.copy(isMuted = muted) }
    }

    @Suppress("DEPRECATION")
    fun toggleSpeaker(speaker: Boolean) {
        val route = if (speaker) CallAudioState.ROUTE_SPEAKER else CallAudioState.ROUTE_EARPIECE
        serviceRef?.get()?.setAudioRoute(route)
        _callState.update { it.copy(isSpeaker = speaker) }
    }

    fun playDtmf(digit: Char) {
        val call = activeCall ?: return
        call.playDtmfTone(digit)
        call.stopDtmfTone()
    }

    fun swapCalls() {
        val current = activeCall ?: return
        val other = secondaryCall ?: return
        current.hold()
        other.unhold()
        activeCall = other
        secondaryCall = current
        syncFromCalls(other)
    }
}
