package com.example

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ska.phone.core.telecom.CallChannel
import com.ska.phone.core.telecom.CallForegroundService
import com.ska.phone.core.telecom.CallPhase
import com.ska.phone.core.telecom.CallSessionBridge
import com.ska.phone.core.telecom.SimManager
import com.ska.phone.core.telecom.TelecomCallManager
import com.ska.phone.core.telecom.UnifiedCallState
import com.ska.phone.core.webrtc.AppPreferencesDataStore
import com.ska.phone.core.webrtc.AppPreferencesState
import com.ska.phone.core.webrtc.VoipCallPhase
import com.ska.phone.core.webrtc.WebRtcCoordinator
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.webrtc.EglBase
import org.webrtc.VideoTrack
import javax.inject.Inject

data class PendingCallFallback(
    val number: String,
    val simSubscriptionId: Int?,
    val simLabel: String
)

@HiltViewModel
class CallOrchestratorViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val telecomCallManager: TelecomCallManager,
    private val simManager: SimManager,
    private val webRtcCoordinator: WebRtcCoordinator,
    private val preferencesDataStore: AppPreferencesDataStore
) : ViewModel() {

    val preferences: StateFlow<AppPreferencesState> = preferencesDataStore.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppPreferencesState())

    val localVideoTrack: StateFlow<VideoTrack?> = webRtcCoordinator.localVideoTrack
    val remoteVideoTrack: StateFlow<VideoTrack?> = webRtcCoordinator.remoteVideoTrack

    private val _pendingFallback = MutableStateFlow<PendingCallFallback?>(null)
    val pendingFallback: StateFlow<PendingCallFallback?> = _pendingFallback.asStateFlow()

    private val _messageFeedback = MutableStateFlow<String?>(null)
    val messageFeedback: StateFlow<String?> = _messageFeedback.asStateFlow()

    val activeCall: StateFlow<UnifiedCallState> = combine(
        CallSessionBridge.callState,
        webRtcCoordinator.callState
    ) { simCall, voipCall ->
        if (voipCall.phase != VoipCallPhase.IDLE) {
            UnifiedCallState(
                phase = when (voipCall.phase) {
                    VoipCallPhase.RINGING_INCOMING -> CallPhase.RINGING_INCOMING
                    VoipCallPhase.DIALING -> CallPhase.DIALING
                    VoipCallPhase.CONNECTING -> CallPhase.CONNECTING
                    VoipCallPhase.ACTIVE -> CallPhase.ACTIVE
                    VoipCallPhase.HOLD -> CallPhase.HOLD
                    VoipCallPhase.ENDED -> CallPhase.ENDED
                    VoipCallPhase.IDLE -> CallPhase.IDLE
                },
                channel = CallChannel.VOIP,
                simSlotLabel = if (voipCall.isVideoCall) "Video Call" else "VoIP Call",
                remoteNumber = voipCall.peerNumber,
                remoteName = voipCall.peerName,
                isMuted = voipCall.isMuted,
                isSpeaker = voipCall.isSpeaker,
                isOnHold = voipCall.isOnHold,
                isVideoCall = voipCall.isVideoCall,
                isCameraEnabled = voipCall.isCameraEnabled,
                isFrontCamera = voipCall.isFrontCamera,
                canSwap = false,
                startedAtMillis = voipCall.startedAtMillis,
                statusMessage = voipCall.statusNote
            )
        } else {
            simCall
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UnifiedCallState())

    init {
        viewModelScope.launch {
            preferencesDataStore.ensureProvisioned()
        }
        viewModelScope.launch {
            webRtcCoordinator.callState.collect { voip ->
                if (voip.phase != VoipCallPhase.IDLE && voip.phase != VoipCallPhase.ENDED) {
                    CallForegroundService.start(
                        context = context,
                        title = voip.peerName.ifBlank { voip.peerNumber }.ifBlank { if (voip.isVideoCall) "Video Call" else "VoIP Call" },
                        subtitle = if (voip.isVideoCall) "Video Call" else "VoIP Call",
                        isVideo = voip.isVideoCall
                    )
                } else if (CallSessionBridge.callState.value.phase == CallPhase.IDLE) {
                    CallForegroundService.stop(context)
                }
            }
        }
        viewModelScope.launch {
            webRtcCoordinator.errorEvents.collect { errorMsg ->
                _messageFeedback.value = errorMsg
            }
        }
    }

    fun getEglBaseContext(): EglBase.Context? = webRtcCoordinator.getEglBaseContext()

    fun placeSimCall(number: String, subscriptionId: Int?) {
        viewModelScope.launch {
            val result = telecomCallManager.placeSimCall(number, subscriptionId)
            result.onFailure { err ->
                _messageFeedback.value = err.message ?: "Unable to place call"
            }
        }
    }

    fun placeVoipCall(number: String, fallbackSimId: Int?, withVideo: Boolean = false) {
        if (!webRtcCoordinator.isInternetAvailable()) {
            _messageFeedback.value = "No internet connection for VoIP calling."
        }
        val started = webRtcCoordinator.startOutgoingCall(number, withVideo = withVideo)
        if (!started) {
            viewModelScope.launch {
                val sims = simManager.getActiveSimSlots()
                val label = simManager.getSlotLabel(sims, fallbackSimId) ?: "SIM"
                _pendingFallback.value = PendingCallFallback(
                    number = number,
                    simSubscriptionId = fallbackSimId,
                    simLabel = label
                )
            }
        }
    }

    fun confirmFallbackToSim() {
        val pending = _pendingFallback.value ?: return
        _pendingFallback.value = null
        placeSimCall(pending.number, pending.simSubscriptionId)
    }

    fun dismissFallback() {
        _pendingFallback.value = null
    }

    fun answer() {
        if (activeCall.value.channel == CallChannel.VOIP) {
            webRtcCoordinator.answerIncomingCall()
        } else {
            CallSessionBridge.answer()
        }
    }

    fun declineOrEnd() {
        if (activeCall.value.channel == CallChannel.VOIP) {
            webRtcCoordinator.endOrDeclineCall()
        } else {
            CallSessionBridge.declineOrEnd()
        }
    }

    fun declineWithMessage(message: String) {
        if (activeCall.value.channel == CallChannel.VOIP) {
            webRtcCoordinator.endOrDeclineCall()
        } else {
            CallSessionBridge.declineWithMessage(message)
        }
    }

    fun toggleMute() {
        if (activeCall.value.channel == CallChannel.VOIP) {
            webRtcCoordinator.toggleMute()
        } else {
            CallSessionBridge.toggleMute(!activeCall.value.isMuted)
        }
    }

    fun toggleSpeaker() {
        if (activeCall.value.channel == CallChannel.VOIP) {
            webRtcCoordinator.toggleSpeaker()
        } else {
            CallSessionBridge.toggleSpeaker(!activeCall.value.isSpeaker)
        }
    }

    fun toggleHold() {
        if (activeCall.value.channel == CallChannel.VOIP) {
            webRtcCoordinator.toggleHold()
        } else {
            CallSessionBridge.toggleHold()
        }
    }

    fun toggleCamera() {
        if (activeCall.value.channel == CallChannel.VOIP) {
            webRtcCoordinator.toggleCamera()
        }
    }

    fun switchCamera() {
        if (activeCall.value.channel == CallChannel.VOIP) {
            webRtcCoordinator.switchCamera()
        }
    }

    fun sendDtmf(digit: Char) {
        if (activeCall.value.channel == CallChannel.SIM) {
            CallSessionBridge.playDtmf(digit)
        }
    }

    fun swapCalls() {
        CallSessionBridge.swapCalls()
    }

    fun clearFeedback() {
        _messageFeedback.value = null
    }
}
