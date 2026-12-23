package com.ska.phone.core.webrtc

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.ska.phone.core.webrtc.network.PeerAvailability
import com.ska.phone.core.webrtc.network.RestSendOutcome
import com.ska.phone.core.webrtc.network.SendMessageRestRequest
import com.ska.phone.core.webrtc.network.SignalingConnectionStatus
import com.ska.phone.core.webrtc.network.SignalingEnvelope
import com.ska.phone.core.webrtc.network.SignalingRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.webrtc.EglBase
import org.webrtc.PeerConnection
import org.webrtc.VideoTrack
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

enum class VoipCallPhase {
    IDLE,
    RINGING_INCOMING,
    DIALING,
    CONNECTING,
    ACTIVE,
    HOLD,
    ENDED
}

data class VoipCallState(
    val phase: VoipCallPhase = VoipCallPhase.IDLE,
    val peerNumber: String = "",
    val peerName: String = "",
    val isMuted: Boolean = false,
    val isSpeaker: Boolean = false,
    val isOnHold: Boolean = false,
    val isVideoCall: Boolean = false,
    val isCameraEnabled: Boolean = false,
    val isFrontCamera: Boolean = true,
    val isOutgoing: Boolean = false,
    val startedAtMillis: Long = 0L,
    val statusNote: String? = null
)

data class VoipSendResult(
    val status: WebRtcMessageStatus,
    val peerAvailability: PeerAvailability? = null
)

@Singleton
class WebRtcCoordinator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesDataStore: AppPreferencesDataStore,
    private val localDataRepository: LocalDataRepository,
    private val signalingRepository: SignalingRepository,
    private val webRtcEngine: WebRtcCallEngine,
    private val networkMonitor: NetworkMonitor,
    private val callAudioCuePlayer: CallAudioCuePlayer
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _callState = MutableStateFlow(VoipCallState())
    val callState: StateFlow<VoipCallState> = _callState.asStateFlow()

    private val _errorEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val errorEvents: SharedFlow<String> = _errorEvents.asSharedFlow()

    private val _peerStatusEvents = MutableSharedFlow<Pair<String, PeerAvailability>>(extraBufferCapacity = 16)
    val peerStatusEvents: SharedFlow<Pair<String, PeerAvailability>> = _peerStatusEvents.asSharedFlow()

    val localVideoTrack: StateFlow<VideoTrack?> = webRtcEngine.localVideoTrack
    val remoteVideoTrack: StateFlow<VideoTrack?> = webRtcEngine.remoteVideoTrack
    val connectionStatus: StateFlow<SignalingConnectionStatus> = signalingRepository.connectionStatus
    val lastError: StateFlow<String?> = signalingRepository.lastError
    val isInternetOnline: StateFlow<Boolean> = networkMonitor.isOnline

    private var pendingRemoteOfferSdp: String? = null
    private var pendingRemoteOfferVideo: Boolean = false
    private var initialized = false

    fun getEglBaseContext(): EglBase.Context? = webRtcEngine.getEglBaseContext()

    fun initialize() {
        if (initialized) return
        initialized = true
        networkMonitor.startMonitoring()
        scope.launch {
            val prefs = preferencesDataStore.ensureProvisioned()
            observeSignalingEvents()
            observeWebRtcEngineEvents()
            observeNetworkChanges()
            connectAndSync(prefs)
        }
    }

    fun reconnect() {
        scope.launch {
            val prefs = preferencesDataStore.ensureProvisioned()
            connectAndSync(prefs, replaceExisting = false)
        }
    }

    fun regenerateAndRegister() {
        scope.launch {
            signalingRepository.disconnectSocket()
            preferencesDataStore.regenerateVirtualNumber()
            val updatedPrefs = preferencesDataStore.ensureProvisioned()
            connectAndSync(updatedPrefs, replaceExisting = true)
        }
    }

    suspend fun checkPeerAvailability(peerNumber: String): PeerAvailability {
        val cleaned = peerNumber.trim()
        if (cleaned.isBlank() || !networkMonitor.checkCurrentlyOnline()) {
            return PeerAvailability.UNKNOWN
        }
        val prefs = preferencesDataStore.ensureProvisioned()
        val normalizedPeer = IndianVirtualNumberGenerator.normalizeToE164(cleaned)
        return signalingRepository.checkPeerStatus(prefs.signalingRestUrl, normalizedPeer)
            .map { it.toAvailability() }
            .getOrDefault(PeerAvailability.UNKNOWN)
    }

    fun updateFcmToken(token: String) {
        val cleaned = token.trim()
        if (cleaned.isEmpty()) return
        scope.launch {
            preferencesDataStore.setFcmToken(cleaned)
            val prefs = preferencesDataStore.ensureProvisioned()
            if (networkMonitor.checkCurrentlyOnline()) {
                signalingRepository.registerNumber(
                    restBaseUrl = prefs.signalingRestUrl,
                    virtualNumber = prefs.virtualNumber,
                    deviceId = prefs.deviceId,
                    fcmToken = cleaned,
                    replaceExisting = false
                )
            }
        }
    }

    suspend fun handleFcmChatMessage(
        id: String,
        fromNumber: String,
        body: String,
        timestampMillis: Long,
        mediaBase64: String? = null,
        mediaMimeType: String? = null
    ) {
        if (body.isBlank() && mediaBase64.isNullOrBlank()) return
        val normalizedFrom = IndianVirtualNumberGenerator.normalizeToE164(fromNumber)
        val savedMediaUri = mediaBase64?.takeIf { it.isNotBlank() }?.let {
            saveIncomingMedia(it, mediaMimeType)
        }
        localDataRepository.saveWebRtcMessage(
            WebRtcMessageEntity(
                id = id.ifBlank { UUID.randomUUID().toString() },
                peerNumber = normalizedFrom,
                body = body,
                isOutgoing = false,
                status = WebRtcMessageStatus.DELIVERED.name,
                isRead = false,
                timestampMillis = if (timestampMillis > 0L) timestampMillis else System.currentTimeMillis(),
                mediaUri = savedMediaUri,
                mediaMimeType = if (savedMediaUri != null) mediaMimeType ?: "image/jpeg" else null
            )
        )
    }

    fun isInternetAvailable(): Boolean = networkMonitor.checkCurrentlyOnline()

    suspend fun testHealth(restUrl: String): Result<String> {
        return signalingRepository.checkHealth(restUrl).map { "Online (${it.status})" }
    }

    private fun observeNetworkChanges() {
        scope.launch {
            networkMonitor.networkChanged.collect { online ->
                if (online && connectionStatus.value != SignalingConnectionStatus.CONNECTED) {
                    val prefs = preferencesDataStore.ensureProvisioned()
                    connectAndSync(prefs)
                }
            }
        }
    }

    private suspend fun connectAndSync(prefs: AppPreferencesState, replaceExisting: Boolean = false) {
        if (!networkMonitor.checkCurrentlyOnline()) return
        var activeNumber = prefs.virtualNumber
        signalingRepository.registerNumber(
            restBaseUrl = prefs.signalingRestUrl,
            virtualNumber = activeNumber,
            deviceId = prefs.deviceId,
            fcmToken = prefs.fcmToken.ifBlank { null },
            replaceExisting = replaceExisting
        ).onSuccess { response ->
            val serverNumber = response.virtualNumber.trim()
            if (response.restored && serverNumber.isNotBlank() && serverNumber != activeNumber) {
                preferencesDataStore.setVirtualNumber(serverNumber)
                activeNumber = IndianVirtualNumberGenerator.normalizeToE164(serverNumber)
            }
        }
        signalingRepository.connectSocket(prefs.signalingWsUrl, activeNumber)
        refreshIceServers(prefs.signalingRestUrl)
        syncPendingMessages(prefs.copy(virtualNumber = activeNumber))
    }

    private suspend fun refreshIceServers(restUrl: String) {
        signalingRepository.fetchIceServers(restUrl).onSuccess { list ->
            val converted = list.mapNotNull { dto ->
                val validUrls = dto.urls.filter { it.isNotBlank() }
                if (validUrls.isEmpty()) {
                    null
                } else {
                    val builder = PeerConnection.IceServer.builder(validUrls)
                    if (!dto.username.isNullOrBlank()) {
                        builder.setUsername(dto.username)
                    }
                    if (!dto.credential.isNullOrBlank()) {
                        builder.setPassword(dto.credential)
                    }
                    builder.createIceServer()
                }
            }
            if (converted.isNotEmpty()) {
                webRtcEngine.setIceServers(converted)
            }
        }
    }

    private suspend fun syncPendingMessages(prefs: AppPreferencesState) {
        signalingRepository.fetchPendingMessages(prefs.signalingRestUrl, prefs.virtualNumber)
            .onSuccess { list ->
                list.forEach { dto ->
                    val savedMediaUri = dto.mediaBase64?.takeIf { it.isNotBlank() }?.let {
                        saveIncomingMedia(it, dto.mediaMimeType)
                    }
                    localDataRepository.saveWebRtcMessage(
                        WebRtcMessageEntity(
                            id = dto.id,
                            peerNumber = IndianVirtualNumberGenerator.normalizeToE164(dto.fromNumber),
                            body = dto.body,
                            isOutgoing = false,
                            status = WebRtcMessageStatus.DELIVERED.name,
                            isRead = false,
                            timestampMillis = dto.timestamp,
                            mediaUri = savedMediaUri,
                            mediaMimeType = if (savedMediaUri != null) dto.mediaMimeType ?: "image/jpeg" else null
                        )
                    )
                }
            }
    }

    fun isSignalingOnline(): Boolean {
        return connectionStatus.value == SignalingConnectionStatus.CONNECTED
    }

    private fun playAudioCue(cueKey: String, loop: Boolean = false, asRingtone: Boolean = false) {
        scope.launch {
            val prefs = preferencesDataStore.ensureProvisioned()
            callAudioCuePlayer.playCue(
                restBaseUrl = prefs.signalingRestUrl,
                cueKey = cueKey,
                loop = loop,
                asRingtone = asRingtone
            )
        }
    }

    fun startOutgoingCall(peerNumber: String, peerName: String = "", withVideo: Boolean = false): Boolean {
        if (!networkMonitor.checkCurrentlyOnline() || !isSignalingOnline()) {
            playAudioCue("not_connecting")
            return false
        }
        val normalizedPeer = IndianVirtualNumberGenerator.normalizeToE164(peerNumber)
        _callState.value = VoipCallState(
            phase = VoipCallPhase.DIALING,
            peerNumber = normalizedPeer,
            peerName = peerName.ifBlank { IndianVirtualNumberGenerator.formatDisplay(normalizedPeer) },
            isOutgoing = true,
            isVideoCall = withVideo,
            isCameraEnabled = withVideo,
            isSpeaker = withVideo,
            statusNote = if (withVideo) "Starting Video Call..." else "Connecting VoIP Call..."
        )
        playAudioCue("ringing", loop = true)
        scope.launch {
            val prefs = preferencesDataStore.ensureProvisioned()
            val availability = checkPeerAvailability(normalizedPeer)
            when (availability) {
                PeerAvailability.UNREGISTERED, PeerAvailability.INACTIVE -> {
                    _callState.update { it.copy(statusNote = "Number not registered") }
                    playAudioCue("not_registered")
                    return@launch
                }
                PeerAvailability.OFFLINE -> {
                    _callState.update { it.copy(statusNote = "User is offline") }
                    playAudioCue("switched_off")
                    return@launch
                }
                else -> Unit
            }
            if (_callState.value.phase != VoipCallPhase.DIALING) {
                return@launch
            }
            refreshIceServers(prefs.signalingRestUrl)
            webRtcEngine.createOffer(withVideo)
        }
        return true
    }

    fun answerIncomingCall() {
        callAudioCuePlayer.stop()
        val offerSdp = pendingRemoteOfferSdp
        val isVideo = pendingRemoteOfferVideo
        if (offerSdp != null) {
            _callState.update {
                it.copy(
                    phase = VoipCallPhase.CONNECTING,
                    isVideoCall = isVideo,
                    isCameraEnabled = isVideo,
                    isSpeaker = isVideo,
                    statusNote = "Establishing connection..."
                )
            }
            webRtcEngine.handleRemoteOfferAndCreateAnswer(offerSdp, isVideo)
            pendingRemoteOfferSdp = null
            pendingRemoteOfferVideo = false
        } else {
            _callState.update {
                it.copy(phase = VoipCallPhase.ACTIVE, startedAtMillis = System.currentTimeMillis())
            }
        }
    }

    fun endOrDeclineCall() {
        val current = _callState.value
        if (current.phase == VoipCallPhase.IDLE) return
        val shouldPlayEnded = current.phase != VoipCallPhase.RINGING_INCOMING
        callAudioCuePlayer.stop()
        val duration = if (current.startedAtMillis > 0L) {
            ((System.currentTimeMillis() - current.startedAtMillis) / 1000L).coerceAtLeast(0L)
        } else {
            0L
        }
        scope.launch {
            val prefs = preferencesDataStore.ensureProvisioned()
            signalingRepository.sendSignal(
                SignalingEnvelope(
                    type = "hangup",
                    from = prefs.virtualNumber,
                    to = current.peerNumber
                )
            )
            val direction = when {
                current.isOutgoing -> "OUTGOING"
                current.phase == VoipCallPhase.RINGING_INCOMING -> "MISSED"
                else -> "INCOMING"
            }
            if (current.peerNumber.isNotBlank()) {
                localDataRepository.recordVirtualCall(
                    peerNumber = current.peerNumber,
                    peerName = current.peerName,
                    direction = direction,
                    durationSeconds = duration
                )
            }
        }
        pendingRemoteOfferSdp = null
        pendingRemoteOfferVideo = false
        webRtcEngine.closeSession()
        _callState.value = VoipCallState(phase = VoipCallPhase.IDLE)
        if (shouldPlayEnded) {
            playAudioCue("call_ended")
        }
    }

    fun toggleMute() {
        val next = !_callState.value.isMuted
        webRtcEngine.setMuted(next)
        _callState.update { it.copy(isMuted = next) }
    }

    fun toggleSpeaker() {
        val next = !_callState.value.isSpeaker
        webRtcEngine.setSpeaker(next)
        _callState.update { it.copy(isSpeaker = next) }
    }

    fun toggleHold() {
        val next = !_callState.value.isOnHold
        webRtcEngine.setHold(next)
        _callState.update {
            it.copy(
                isOnHold = next,
                phase = if (next) VoipCallPhase.HOLD else VoipCallPhase.ACTIVE
            )
        }
    }

    fun toggleCamera() {
        val next = !_callState.value.isCameraEnabled
        webRtcEngine.setCameraEnabled(next)
        _callState.update {
            it.copy(
                isCameraEnabled = next,
                isVideoCall = it.isVideoCall || next
            )
        }
    }

    fun switchCamera() {
        webRtcEngine.switchCamera()
        _callState.update { it.copy(isFrontCamera = !it.isFrontCamera) }
    }

    suspend fun sendVoipMessage(
        peerNumber: String,
        body: String,
        mediaUri: String? = null,
        mediaBase64: String? = null,
        mediaMimeType: String? = null,
        mediaSizeBytes: Int = 0
    ): VoipSendResult {
        val trimmed = body.trim()
        val hasMedia = !mediaUri.isNullOrBlank()
        if (trimmed.isEmpty() && !hasMedia) return VoipSendResult(WebRtcMessageStatus.FAILED)
        val prefs = preferencesDataStore.ensureProvisioned()
        val normalizedPeer = IndianVirtualNumberGenerator.normalizeToE164(peerNumber)
        val messageId = UUID.randomUUID().toString()
        val timestamp = System.currentTimeMillis()

        localDataRepository.saveWebRtcMessage(
            WebRtcMessageEntity(
                id = messageId,
                peerNumber = normalizedPeer,
                body = trimmed,
                isOutgoing = true,
                status = WebRtcMessageStatus.SENDING.name,
                isRead = true,
                timestampMillis = timestamp,
                mediaUri = mediaUri,
                mediaMimeType = if (hasMedia) mediaMimeType ?: "image/jpeg" else null,
                mediaSizeBytes = mediaSizeBytes
            )
        )

        if (!hasMedia) {
            val sentOverDataChannel = webRtcEngine.sendDataChannelMessage(trimmed)
            if (sentOverDataChannel) {
                localDataRepository.updateWebRtcMessageStatus(messageId, WebRtcMessageStatus.SENT)
                return VoipSendResult(WebRtcMessageStatus.SENT, PeerAvailability.ONLINE)
            }
        }

        val sentOverSocket = if (isSignalingOnline()) {
            signalingRepository.sendSignal(
                SignalingEnvelope(
                    type = "chat_message",
                    id = messageId,
                    from = prefs.virtualNumber,
                    to = normalizedPeer,
                    body = trimmed,
                    mediaBase64 = mediaBase64,
                    mediaMimeType = if (hasMedia) mediaMimeType ?: "image/jpeg" else null,
                    timestamp = timestamp
                )
            )
        } else {
            false
        }

        if (sentOverSocket) {
            localDataRepository.updateWebRtcMessageStatus(messageId, WebRtcMessageStatus.SENT)
            return VoipSendResult(WebRtcMessageStatus.SENT)
        }

        val restOutcome = signalingRepository.sendRestMessage(
            prefs.signalingRestUrl,
            SendMessageRestRequest(
                id = messageId,
                fromNumber = prefs.virtualNumber,
                toNumber = normalizedPeer,
                body = trimmed,
                timestamp = timestamp,
                mediaBase64 = mediaBase64,
                mediaMimeType = if (hasMedia) mediaMimeType ?: "image/jpeg" else null
            )
        )

        val result = when (restOutcome) {
            RestSendOutcome.DELIVERED -> VoipSendResult(WebRtcMessageStatus.SENT, PeerAvailability.ONLINE)
            RestSendOutcome.QUEUED -> VoipSendResult(WebRtcMessageStatus.QUEUED, PeerAvailability.OFFLINE)
            RestSendOutcome.UNREGISTERED -> {
                _peerStatusEvents.tryEmit(normalizedPeer to PeerAvailability.UNREGISTERED)
                VoipSendResult(WebRtcMessageStatus.FAILED, PeerAvailability.UNREGISTERED)
            }
            RestSendOutcome.INACTIVE -> {
                _peerStatusEvents.tryEmit(normalizedPeer to PeerAvailability.INACTIVE)
                VoipSendResult(WebRtcMessageStatus.FAILED, PeerAvailability.INACTIVE)
            }
            RestSendOutcome.NETWORK_ERROR -> VoipSendResult(WebRtcMessageStatus.QUEUED, PeerAvailability.UNKNOWN)
        }
        localDataRepository.updateWebRtcMessageStatus(messageId, result.status)
        return result
    }

    suspend fun queueVoipMessage(
        peerNumber: String,
        body: String,
        mediaUri: String? = null,
        mediaMimeType: String? = null,
        mediaSizeBytes: Int = 0
    ) {
        val trimmed = body.trim()
        val hasMedia = !mediaUri.isNullOrBlank()
        if (trimmed.isEmpty() && !hasMedia) return
        val normalizedPeer = IndianVirtualNumberGenerator.normalizeToE164(peerNumber)
        localDataRepository.saveWebRtcMessage(
            WebRtcMessageEntity(
                id = UUID.randomUUID().toString(),
                peerNumber = normalizedPeer,
                body = trimmed,
                isOutgoing = true,
                status = WebRtcMessageStatus.QUEUED.name,
                isRead = true,
                timestampMillis = System.currentTimeMillis(),
                mediaUri = mediaUri,
                mediaMimeType = if (hasMedia) mediaMimeType ?: "image/jpeg" else null,
                mediaSizeBytes = mediaSizeBytes
            )
        )
    }

    private fun saveIncomingMedia(base64Data: String, mimeType: String?): String? {
        return runCatching {
            val clean = base64Data.substringAfter("base64,", base64Data).trim()
            val bytes = Base64.decode(clean, Base64.DEFAULT)
            if (bytes.isEmpty()) return@runCatching null
            val ext = if (mimeType?.contains("png", ignoreCase = true) == true) "png" else "jpg"
            val dir = File(context.filesDir, "media_messages").apply { mkdirs() }
            val outFile = File(dir, "rx_${UUID.randomUUID()}.$ext")
            FileOutputStream(outFile).use { fos ->
                fos.write(bytes)
                fos.flush()
            }
            Uri.fromFile(outFile).toString()
        }.getOrNull()
    }

    private fun observeSignalingEvents() {
        scope.launch {
            signalingRepository.incomingEvents.collect { envelope ->
                when (envelope.type) {
                    "offer" -> {
                        val blocked = localDataRepository.blockedNumbers.first()
                        val normalizedFrom = IndianVirtualNumberGenerator.normalizeToE164(envelope.from)
                        if (blocked.any { it.normalizedNumber == normalizedFrom }) {
                            val prefs = preferencesDataStore.preferencesFlow.first()
                            signalingRepository.sendSignal(
                                SignalingEnvelope(type = "busy", from = prefs.virtualNumber, to = envelope.from)
                            )
                            return@collect
                        }
                        pendingRemoteOfferSdp = envelope.sdp
                        pendingRemoteOfferVideo = envelope.video
                        _callState.value = VoipCallState(
                            phase = VoipCallPhase.RINGING_INCOMING,
                            peerNumber = normalizedFrom,
                            peerName = IndianVirtualNumberGenerator.formatDisplay(normalizedFrom),
                            isOutgoing = false,
                            isVideoCall = envelope.video,
                            isCameraEnabled = envelope.video,
                            statusNote = if (envelope.video) "Incoming Video Call" else "Incoming VoIP Call"
                        )
                        playAudioCue("incoming_ring", loop = true, asRingtone = true)
                    }
                    "answer" -> {
                        callAudioCuePlayer.stop()
                        envelope.sdp?.let { webRtcEngine.handleRemoteAnswer(it) }
                    }
                    "ice_candidate" -> {
                        envelope.candidate?.let {
                            webRtcEngine.addIceCandidate(it, envelope.sdpMid, envelope.sdpMLineIndex ?: 0)
                        }
                    }
                    "hangup" -> {
                        val wasInCall = _callState.value.phase != VoipCallPhase.IDLE
                        callAudioCuePlayer.stop()
                        pendingRemoteOfferSdp = null
                        pendingRemoteOfferVideo = false
                        webRtcEngine.closeSession()
                        _callState.value = VoipCallState(phase = VoipCallPhase.IDLE)
                        if (wasInCall) {
                            playAudioCue("call_ended")
                        }
                    }
                    "busy" -> {
                        callAudioCuePlayer.stop()
                        pendingRemoteOfferSdp = null
                        pendingRemoteOfferVideo = false
                        webRtcEngine.closeSession()
                        _callState.value = VoipCallState(phase = VoipCallPhase.IDLE)
                        _errorEvents.tryEmit("Line busy")
                        playAudioCue("busy")
                    }
                    "chat_message" -> {
                        val body = envelope.body.orEmpty()
                        val mediaBase64 = envelope.mediaBase64
                        if (body.isNotBlank() || !mediaBase64.isNullOrBlank()) {
                            val normalizedFrom = IndianVirtualNumberGenerator.normalizeToE164(envelope.from)
                            val msgId = envelope.id.ifBlank { UUID.randomUUID().toString() }
                            val savedMediaUri = mediaBase64?.takeIf { it.isNotBlank() }?.let {
                                saveIncomingMedia(it, envelope.mediaMimeType)
                            }
                            localDataRepository.saveWebRtcMessage(
                                WebRtcMessageEntity(
                                    id = msgId,
                                    peerNumber = normalizedFrom,
                                    body = body,
                                    isOutgoing = false,
                                    status = WebRtcMessageStatus.DELIVERED.name,
                                    isRead = false,
                                    timestampMillis = envelope.timestamp,
                                    mediaUri = savedMediaUri,
                                    mediaMimeType = if (savedMediaUri != null) envelope.mediaMimeType ?: "image/jpeg" else null
                                )
                            )
                            val prefs = preferencesDataStore.preferencesFlow.first()
                            signalingRepository.sendSignal(
                                SignalingEnvelope(
                                    type = "delivery_ack",
                                    id = msgId,
                                    from = prefs.virtualNumber,
                                    to = envelope.from,
                                    status = WebRtcMessageStatus.DELIVERED.name
                                )
                            )
                        }
                    }
                    "delivery_ack" -> {
                        if (envelope.id.isNotBlank()) {
                            localDataRepository.updateWebRtcMessageStatus(
                                envelope.id,
                                WebRtcMessageStatus.DELIVERED
                            )
                        }
                    }
                    "delivery_error" -> {
                        if (envelope.id.isNotBlank()) {
                            localDataRepository.updateWebRtcMessageStatus(
                                envelope.id,
                                WebRtcMessageStatus.FAILED
                            )
                        }
                        val peerNumber = IndianVirtualNumberGenerator.normalizeToE164(envelope.from)
                        val availability = if (envelope.body.equals("inactive", ignoreCase = true)) {
                            PeerAvailability.INACTIVE
                        } else {
                            PeerAvailability.UNREGISTERED
                        }
                        if (peerNumber.isNotBlank()) {
                            _peerStatusEvents.tryEmit(peerNumber to availability)
                        }
                    }
                }
            }
        }
    }

    private fun observeWebRtcEngineEvents() {
        scope.launch {
            webRtcEngine.events.collect { event ->
                val prefs = preferencesDataStore.preferencesFlow.first()
                val currentPeer = _callState.value.peerNumber
                when (event) {
                    is WebRtcEngineEvent.LocalSdpReady -> {
                        signalingRepository.sendSignal(
                            SignalingEnvelope(
                                type = event.type,
                                from = prefs.virtualNumber,
                                to = currentPeer,
                                sdp = event.sdp,
                                video = event.video
                            )
                        )
                    }
                    is WebRtcEngineEvent.IceCandidateReady -> {
                        signalingRepository.sendSignal(
                            SignalingEnvelope(
                                type = "ice_candidate",
                                from = prefs.virtualNumber,
                                to = currentPeer,
                                candidate = event.candidate,
                                sdpMid = event.sdpMid,
                                sdpMLineIndex = event.sdpMLineIndex
                            )
                        )
                    }
                    WebRtcEngineEvent.Connected -> {
                        callAudioCuePlayer.stop()
                        _callState.update {
                            it.copy(
                                phase = VoipCallPhase.ACTIVE,
                                startedAtMillis = if (it.startedAtMillis == 0L) System.currentTimeMillis() else it.startedAtMillis,
                                statusNote = "Connected"
                            )
                        }
                    }
                    WebRtcEngineEvent.Disconnected -> {
                        if (_callState.value.phase != VoipCallPhase.IDLE) {
                            endOrDeclineCall()
                        }
                    }
                    is WebRtcEngineEvent.DataMessageReceived -> {
                        if (currentPeer.isNotBlank()) {
                            localDataRepository.saveWebRtcMessage(
                                WebRtcMessageEntity(
                                    id = UUID.randomUUID().toString(),
                                    peerNumber = currentPeer,
                                    body = event.text,
                                    isOutgoing = false,
                                    status = WebRtcMessageStatus.DELIVERED.name,
                                    isRead = false,
                                    timestampMillis = System.currentTimeMillis()
                                )
                            )
                        }
                    }
                    is WebRtcEngineEvent.Error -> {
                        _errorEvents.tryEmit(event.message)
                        _callState.update { it.copy(statusNote = event.message) }
                        playAudioCue("not_connecting")
                    }
                }
            }
        }
    }
}
