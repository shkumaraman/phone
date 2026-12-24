package com.ska.phone.core.telecom

import android.os.Build
import android.os.Handler
import android.os.Looper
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
    private var preparedOutgoingNumber: String = ""
    private var preparedSimLabel: String? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var preparedClearRunnable: Runnable? = null

    @Volatile
    var voipAnswerHandler: (() -> Unit)? = null

    @Volatile
    var voipDeclineHandler: (() -> Unit)? = null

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

    private fun cancelPreparedTimeout() {
        preparedClearRunnable?.let { mainHandler.removeCallbacks(it) }
        preparedClearRunnable = null
    }

    fun prepareOutgoingCall(number: String, simSlotLabel: String?) {
        val cleaned = number.trim()
        if (cleaned.isEmpty()) return
        cancelPreparedTimeout()
        preparedOutgoingNumber = cleaned
        preparedSimLabel = simSlotLabel
        _callState.update {
            it.copy(
                phase = CallPhase.DIALING,
                channel = CallChannel.SIM,
                remoteNumber = cleaned,
                remoteName = cleaned,
                simSlotLabel = simSlotLabel ?: it.simSlotLabel ?: "SIM",
                isOnHold = false,
                startedAtMillis = 0L
            )
        }
        val runnable = Runnable {
            if (activeCall == null && preparedOutgoingNumber == cleaned) {
                clearPreparedCall()
            }
        }
        preparedClearRunnable = runnable
        mainHandler.postDelayed(runnable, 6_000L)
    }

    fun clearPreparedCall() {
        cancelPreparedTimeout()
        preparedOutgoingNumber = ""
        preparedSimLabel = null
        if (activeCall == null) {
            _callState.value = UnifiedCallState(phase = CallPhase.IDLE)
        }
    }

    private fun isTerminalState(state: Int): Boolean {
        return state == Call.STATE_DISCONNECTED || state == Call.STATE_DISCONNECTING
    }

    fun onCallAdded(call: Call) {
        if (isTerminalState(currentCallState(call))) {
            return
        }
        cancelPreparedTimeout()
        call.registerCallback(callCallback)
        val existingActive = activeCall
        if (existingActive == null || isTerminalState(currentCallState(existingActive))) {
            activeCall = call
        } else if (existingActive !== call) {
            secondaryCall = existingActive
            activeCall = call
        }
        syncFromCalls(call)
    }

    fun onCallRemoved(call: Call) {
        runCatching { call.unregisterCallback(callCallback) }
        if (activeCall === call) {
            val candidate = secondaryCall
            secondaryCall = null
            activeCall = candidate?.takeUnless { isTerminalState(currentCallState(it)) }
        } else if (secondaryCall === call) {
            secondaryCall = null
        }
        val remaining = activeCall
        if (remaining == null) {
            cancelPreparedTimeout()
            preparedOutgoingNumber = ""
            preparedSimLabel = null
            _callState.value = UnifiedCallState(phase = CallPhase.IDLE)
        } else {
            syncFromCalls(remaining)
        }
    }

    @Suppress("DEPRECATION")
    fun onAudioStateChanged(audioState: CallAudioState) {
        _callState.update {
            it.copy(
                isMuted = audioState.isMuted,
                isSpeaker = audioState.route == CallAudioState.ROUTE_SPEAKER
            )
        }
    }

    fun onAudioEndpointChanged(isSpeaker: Boolean) {
        _callState.update { it.copy(isSpeaker = isSpeaker) }
    }

    fun onMuteEndpointChanged(isMuted: Boolean) {
        _callState.update { it.copy(isMuted = isMuted) }
    }

    fun currentCallState(call: Call): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            call.details.state
        } else {
            @Suppress("DEPRECATION")
            call.state
        }
    }

    fun resolveDisplayForCall(call: Call): Pair<String, String> {
        val prev = _callState.value
        val handle = call.details?.handle?.schemeSpecificPart?.trim().orEmpty()
        val finalNumber = when {
            handle.isNotBlank() -> handle
            prev.remoteNumber.isNotBlank() -> prev.remoteNumber
            preparedOutgoingNumber.isNotBlank() -> preparedOutgoingNumber
            else -> ""
        }
        val displayFromDetails = call.details?.callerDisplayName?.trim().orEmpty()
        val finalName = when {
            displayFromDetails.isNotBlank() -> displayFromDetails
            prev.remoteName.isNotBlank() && prev.remoteName != prev.remoteNumber -> prev.remoteName
            finalNumber.isNotBlank() -> finalNumber
            prev.remoteName.isNotBlank() -> prev.remoteName
            else -> ""
        }
        return finalNumber to finalName
    }

    private fun syncFromCalls(call: Call) {
        val (resolvedNumber, resolvedName) = resolveDisplayForCall(call)
        val state = when (currentCallState(call)) {
            Call.STATE_RINGING -> CallPhase.RINGING_INCOMING
            Call.STATE_DIALING, Call.STATE_SELECT_PHONE_ACCOUNT -> CallPhase.DIALING
            Call.STATE_CONNECTING -> CallPhase.CONNECTING
            Call.STATE_ACTIVE -> CallPhase.ACTIVE
            Call.STATE_HOLDING -> CallPhase.HOLD
            Call.STATE_DISCONNECTED, Call.STATE_DISCONNECTING -> CallPhase.ENDED
            else -> CallPhase.IDLE
        }
        if (state == CallPhase.ENDED || state == CallPhase.IDLE) {
            preparedOutgoingNumber = ""
            preparedSimLabel = null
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
                remoteNumber = resolvedNumber,
                remoteName = resolvedName,
                isOnHold = state == CallPhase.HOLD,
                canSwap = secondaryCall != null,
                startedAtMillis = startedAt,
                simSlotLabel = preparedSimLabel ?: it.simSlotLabel ?: "SIM"
            )
        }
    }

    fun answer() {
        val call = activeCall
        if (call != null) {
            runCatching { call.answer(0) }
        } else {
            voipAnswerHandler?.invoke()
        }
    }

    fun declineOrEnd() {
        val call = activeCall
        if (call != null) {
            runCatching {
                if (currentCallState(call) == Call.STATE_RINGING) {
                    call.reject(false, null)
                } else {
                    call.disconnect()
                }
            }
        } else if (preparedOutgoingNumber.isNotBlank()) {
            clearPreparedCall()
        } else {
            voipDeclineHandler?.invoke()
        }
    }

    fun declineWithMessage(message: String) {
        val call = activeCall ?: return
        runCatching {
            if (currentCallState(call) == Call.STATE_RINGING) {
                call.reject(true, message)
            } else {
                call.disconnect()
            }
        }
    }

    fun toggleHold() {
        val call = activeCall ?: return
        runCatching {
            if (currentCallState(call) == Call.STATE_HOLDING) {
                call.unhold()
            } else {
                call.hold()
            }
        }
    }

    fun toggleMute(muted: Boolean) {
        runCatching { serviceRef?.get()?.setMuted(muted) }
        _callState.update { it.copy(isMuted = muted) }
    }

    @Suppress("DEPRECATION")
    fun toggleSpeaker(speaker: Boolean) {
        val service = serviceRef?.get()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && service is PhoneInCallService) {
            val switched = runCatching { service.switchSpeakerEndpoint(speaker) }.getOrDefault(false)
            if (!switched) {
                val route = if (speaker) CallAudioState.ROUTE_SPEAKER else CallAudioState.ROUTE_EARPIECE
                runCatching { service.setAudioRoute(route) }
            }
        } else {
            val route = if (speaker) CallAudioState.ROUTE_SPEAKER else CallAudioState.ROUTE_EARPIECE
            runCatching { service?.setAudioRoute(route) }
        }
        _callState.update { it.copy(isSpeaker = speaker) }
    }

    fun playDtmf(digit: Char) {
        val call = activeCall ?: return
        runCatching {
            call.playDtmfTone(digit)
            call.stopDtmfTone()
        }
    }

    fun swapCalls() {
        val current = activeCall ?: return
        val other = secondaryCall ?: return
        runCatching {
            current.hold()
            other.unhold()
            activeCall = other
            secondaryCall = current
            syncFromCalls(other)
        }
    }

    fun hasActiveSimCall(): Boolean = activeCall != null
}
