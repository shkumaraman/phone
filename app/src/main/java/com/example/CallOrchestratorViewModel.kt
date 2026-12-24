package com.example

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ska.phone.core.telecom.CallChannel
import com.ska.phone.core.telecom.CallForegroundService
import com.ska.phone.core.telecom.CallPhase
import com.ska.phone.core.telecom.CallSessionBridge
import com.ska.phone.core.telecom.ContactsRepository
import com.ska.phone.core.telecom.SimManager
import com.ska.phone.core.telecom.TelecomCallManager
import com.ska.phone.core.telecom.UnifiedCallState
import com.ska.phone.core.telecom.findByPhoneNumber
import com.ska.phone.core.telecom.phoneNumbersMatch
import com.ska.phone.core.webrtc.ActiveCallRecordingState
import com.ska.phone.core.webrtc.AppPreferencesDataStore
import com.ska.phone.core.webrtc.AppPreferencesState
import com.ska.phone.core.webrtc.CallRecordingManager
import com.ska.phone.core.webrtc.VoicemailAudioManager
import com.ska.phone.core.webrtc.VoicemailPlaybackState
import com.ska.phone.core.webrtc.VoicemailPromptEvent
import com.ska.phone.core.webrtc.VoipCallPhase
import com.ska.phone.core.webrtc.VoipCallStartResult
import com.ska.phone.core.webrtc.WebRtcCoordinator
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.webrtc.EglBase
import org.webrtc.VideoTrack
import java.io.File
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
    private val preferencesDataStore: AppPreferencesDataStore,
    private val contactsRepository: ContactsRepository,
    val voicemailAudioManager: VoicemailAudioManager,
    val callRecordingManager: CallRecordingManager
) : ViewModel() {

    val preferences: StateFlow<AppPreferencesState> = preferencesDataStore.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppPreferencesState())

    val localVideoTrack: StateFlow<VideoTrack?> = webRtcCoordinator.localVideoTrack
    val remoteVideoTrack: StateFlow<VideoTrack?> = webRtcCoordinator.remoteVideoTrack
    val voicemailPlaybackState: StateFlow<VoicemailPlaybackState> = voicemailAudioManager.playbackState
    val recordingState: StateFlow<ActiveCallRecordingState> = callRecordingManager.recordingState
    val liveNotificationEvents = webRtcCoordinator.liveNotificationEvents

    private var autoRecordAttemptedForCallKey: String = ""

    private val _pendingFallback = MutableStateFlow<PendingCallFallback?>(null)
    val pendingFallback: StateFlow<PendingCallFallback?> = _pendingFallback.asStateFlow()

    private val _pendingVoicemailPrompt = MutableStateFlow<VoicemailPromptEvent?>(null)
    val pendingVoicemailPrompt: StateFlow<VoicemailPromptEvent?> = _pendingVoicemailPrompt.asStateFlow()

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
                simSlotLabel = buildString {
                    append(if (voipCall.isVideoCall) "Video Call" else "VoIP Call")
                    if (!voipCall.receivedViaLine.isNullOrBlank()) {
                        append(" · on ")
                        append(voipCall.receivedViaLine)
                    }
                },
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
        CallSessionBridge.voipAnswerHandler = {
            webRtcCoordinator.answerIncomingCall()
        }
        CallSessionBridge.voipDeclineHandler = {
            webRtcCoordinator.endOrDeclineCall()
        }
        viewModelScope.launch {
            preferencesDataStore.ensureProvisioned()
            callRecordingManager.purgeExpiredRecordings()
        }
        viewModelScope.launch {
            activeCall.collect { call ->
                if (call.phase == CallPhase.IDLE || call.phase == CallPhase.ENDED) {
                    autoRecordAttemptedForCallKey = ""
                    if (callRecordingManager.recordingState.value.isRecording) {
                        callRecordingManager.stopRecording { saved ->
                            if (saved != null) {
                                _messageFeedback.value = "Call recording saved"
                            }
                        }
                    }
                } else if (call.phase == CallPhase.ACTIVE && call.remoteNumber.isNotBlank()) {
                    val callKey = "${call.channel.name}:${call.remoteNumber}:${call.startedAtMillis}"
                    if (autoRecordAttemptedForCallKey != callKey) {
                        autoRecordAttemptedForCallKey = callKey
                        evaluateAutoRecordRule(call)
                    }
                }
            }
        }
        viewModelScope.launch {
            webRtcCoordinator.callState.collect { voip ->
                val title = voip.peerName.ifBlank { voip.peerNumber }.ifBlank {
                    if (voip.isVideoCall) "Video Call" else "VoIP Call"
                }
                when (voip.phase) {
                    VoipCallPhase.RINGING_INCOMING -> {
                        val incomingSub = buildString {
                            append(if (voip.isVideoCall) "Incoming Video Call" else "Incoming VoIP Call")
                            if (!voip.receivedViaLine.isNullOrBlank()) {
                                append(" · on ")
                                append(voip.receivedViaLine)
                            }
                        }
                        CallForegroundService.startIncoming(
                            context = context,
                            title = title,
                            subtitle = incomingSub,
                            isVideo = voip.isVideoCall,
                            isVoip = true,
                            launchScreen = true
                        )
                    }
                    VoipCallPhase.DIALING, VoipCallPhase.CONNECTING, VoipCallPhase.ACTIVE, VoipCallPhase.HOLD -> {
                        val statusLabel = when (voip.phase) {
                            VoipCallPhase.DIALING -> "Calling..."
                            VoipCallPhase.CONNECTING -> "Connecting..."
                            VoipCallPhase.HOLD -> "On hold"
                            else -> if (voip.isVideoCall) "Video call" else "On call"
                        }
                        CallForegroundService.start(
                            context = context,
                            title = title,
                            subtitle = statusLabel,
                            isVideo = voip.isVideoCall,
                            isVoip = true
                        )
                    }
                    VoipCallPhase.IDLE, VoipCallPhase.ENDED -> {
                        if (CallSessionBridge.callState.value.phase == CallPhase.IDLE) {
                            CallForegroundService.stop(context)
                        }
                    }
                }
            }
        }
        viewModelScope.launch {
            webRtcCoordinator.errorEvents.collect { errorMsg ->
                _messageFeedback.value = errorMsg
            }
        }
        viewModelScope.launch {
            webRtcCoordinator.voicemailPromptEvents.collect { event ->
                _pendingVoicemailPrompt.value = event
            }
        }
    }

    override fun onCleared() {
        CallSessionBridge.voipAnswerHandler = null
        CallSessionBridge.voipDeclineHandler = null
        super.onCleared()
    }

    fun getEglBaseContext(): EglBase.Context? = webRtcCoordinator.getEglBaseContext()

    fun syncSimIdentities() {
        webRtcCoordinator.syncSimIdentities()
    }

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
        when (webRtcCoordinator.startOutgoingCall(number, withVideo = withVideo)) {
            VoipCallStartResult.STARTED -> Unit
            VoipCallStartResult.SELF_CALL_BLOCKED,
            VoipCallStartResult.INVALID_NUMBER -> Unit
            VoipCallStartResult.OFFLINE_OR_DISCONNECTED -> {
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

    fun declineWithMessage(message: String, targetNumberOverride: String = "") {
        val current = activeCall.value
        if (current.channel == CallChannel.VOIP) {
            val targetNumber = targetNumberOverride.ifBlank { current.remoteNumber }
            webRtcCoordinator.declineAndSendQuickReply(targetNumber, message)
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

    suspend fun fetchCalleeGreeting(peerNumber: String): File? {
        return webRtcCoordinator.fetchCalleeGreeting(peerNumber)
    }

    suspend fun sendVoicemailNote(
        peerNumber: String,
        peerName: String,
        audioFile: File,
        durationSeconds: Int
    ): Result<String> {
        return webRtcCoordinator.sendVoicemailNote(
            peerNumber = peerNumber,
            peerName = peerName,
            audioFile = audioFile,
            durationSeconds = durationSeconds
        ).onSuccess {
            _messageFeedback.value = "Voicemail sent"
            _pendingVoicemailPrompt.value = null
        }.onFailure { err ->
            _messageFeedback.value = err.message ?: "Failed to send voicemail"
        }
    }

    fun toggleCallRecording(peerNameOverride: String = "") {
        val currentCall = activeCall.value
        if (callRecordingManager.recordingState.value.isRecording) {
            callRecordingManager.stopRecording { saved ->
                if (saved != null) {
                    _messageFeedback.value = "Call recording saved"
                }
            }
            return
        }
        if (currentCall.phase != CallPhase.ACTIVE && currentCall.phase != CallPhase.HOLD) {
            return
        }
        val peerNum = currentCall.remoteNumber
        val peerName = peerNameOverride.ifBlank { currentCall.remoteName }.ifBlank { peerNum }
        val result = if (currentCall.channel == CallChannel.VOIP) {
            callRecordingManager.startVoipRecording(peerNum, peerName)
        } else {
            callRecordingManager.startSimRecording(peerNum, peerName)
        }
        result.onFailure {
            _messageFeedback.value = "Unable to start call recording"
        }
    }

    private suspend fun evaluateAutoRecordRule(call: UnifiedCallState) {
        if (callRecordingManager.recordingState.value.isRecording) return
        val prefs = preferencesDataStore.preferencesFlow.first()
        val shouldRecordAll = prefs.alwaysRecordAll
        val matchSelected = if (!shouldRecordAll) {
            prefs.alwaysRecordNumbers.any { phoneNumbersMatch(it, call.remoteNumber) }
        } else {
            false
        }
        val shouldRecordUnknown = if (!shouldRecordAll && !matchSelected && prefs.alwaysRecordUnknown) {
            val contacts = runCatching { contactsRepository.getDeviceContacts() }.getOrDefault(emptyList())
            contacts.findByPhoneNumber(call.remoteNumber) == null
        } else {
            false
        }
        if (!shouldRecordAll && !matchSelected && !shouldRecordUnknown) return
        val res = if (call.channel == CallChannel.VOIP) {
            callRecordingManager.startVoipRecording(call.remoteNumber, call.remoteName)
        } else {
            callRecordingManager.startSimRecording(call.remoteNumber, call.remoteName)
        }
        res.onFailure {
            // Silently ignore if mic permission missing during auto-record trigger
        }
    }

    fun dismissVoicemailPrompt() {
        voicemailAudioManager.stopPlayback()
        voicemailAudioManager.cancelRecording()
        _pendingVoicemailPrompt.value = null
    }

    fun clearFeedback() {
        _messageFeedback.value = null
    }
}
