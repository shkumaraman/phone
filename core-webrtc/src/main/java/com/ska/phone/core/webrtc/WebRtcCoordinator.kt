package com.ska.phone.core.webrtc

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.ska.phone.core.webrtc.network.LeaveVoicemailRequest
import com.ska.phone.core.webrtc.network.PeerAvailability
import com.ska.phone.core.webrtc.network.ReceiptAckRequest
import com.ska.phone.core.webrtc.network.RestSendOutcome
import com.ska.phone.core.webrtc.network.SendMessageRestRequest
import com.ska.phone.core.webrtc.network.SignalingConnectionStatus
import com.ska.phone.core.webrtc.network.SignalingEnvelope
import com.ska.phone.core.webrtc.network.SignalingRepository
import com.ska.phone.core.webrtc.network.UploadGreetingRequest
import org.json.JSONObject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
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
import java.util.concurrent.atomic.AtomicBoolean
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

enum class VoipCallStartResult {
    STARTED,
    SELF_CALL_BLOCKED,
    INVALID_NUMBER,
    OFFLINE_OR_DISCONNECTED
}

data class VoicemailPromptEvent(
    val peerNumber: String,
    val peerName: String,
    val reason: String
)

@Singleton
class WebRtcCoordinator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesDataStore: AppPreferencesDataStore,
    private val localDataRepository: LocalDataRepository,
    private val signalingRepository: SignalingRepository,
    private val webRtcEngine: WebRtcCallEngine,
    private val networkMonitor: NetworkMonitor,
    private val callAudioCuePlayer: CallAudioCuePlayer,
    private val voicemailAudioManager: VoicemailAudioManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _callState = MutableStateFlow(VoipCallState())
    val callState: StateFlow<VoipCallState> = _callState.asStateFlow()

    private val _errorEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val errorEvents: SharedFlow<String> = _errorEvents.asSharedFlow()

    private val _voicemailPromptEvents = MutableSharedFlow<VoicemailPromptEvent>(extraBufferCapacity = 4)
    val voicemailPromptEvents: SharedFlow<VoicemailPromptEvent> = _voicemailPromptEvents.asSharedFlow()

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
    @Volatile
    private var cachedOwnNumber: String = ""
    @Volatile
    private var activeOpenChatPeer: String = ""
    private var ringTimeoutJob: Job? = null
    private val endingInFlight = AtomicBoolean(false)

    fun getEglBaseContext(): EglBase.Context? = webRtcEngine.getEglBaseContext()

    fun initialize() {
        if (initialized) return
        initialized = true
        networkMonitor.startMonitoring()
        scope.launch {
            val prefs = preferencesDataStore.ensureProvisioned()
            cachedOwnNumber = IndianVirtualNumberGenerator.normalizeToE164(prefs.virtualNumber)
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
            cachedOwnNumber = IndianVirtualNumberGenerator.normalizeToE164(updatedPrefs.virtualNumber)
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
        val serverNumber = activeNumber
        cachedOwnNumber = IndianVirtualNumberGenerator.normalizeToE164(serverNumber)
        signalingRepository.connectSocket(prefs.signalingWsUrl, serverNumber)
        refreshIceServers(prefs.signalingRestUrl)
        val syncedPrefs = prefs.copy(virtualNumber = serverNumber)
        syncPendingMessages(syncedPrefs)
        syncPendingReceipts(syncedPrefs)
        flushQueuedMessages(syncedPrefs)
        syncVoicemailInbox(syncedPrefs)
    }

    fun setActiveOpenChatPeer(peerNumber: String) {
        activeOpenChatPeer = if (peerNumber.isBlank()) {
            ""
        } else {
            IndianVirtualNumberGenerator.normalizeToE164(peerNumber)
        }
    }

    suspend fun markConversationReadAndNotify(peerNumber: String) {
        val normalizedPeer = IndianVirtualNumberGenerator.normalizeToE164(peerNumber)
        if (normalizedPeer.isBlank()) return
        val unreadIds = localDataRepository.getUnreadIncomingIds(normalizedPeer)
        localDataRepository.markWebRtcConversationRead(normalizedPeer)
        unreadIds.forEach { msgId ->
            sendReceipt(
                receiptType = "read_receipt",
                messageId = msgId,
                peerNumber = normalizedPeer,
                status = WebRtcMessageStatus.READ
            )
        }
    }

    private suspend fun sendReceipt(
        receiptType: String,
        messageId: String,
        peerNumber: String,
        status: WebRtcMessageStatus
    ) {
        val cleanId = messageId.trim()
        val normPeer = IndianVirtualNumberGenerator.normalizeToE164(peerNumber)
        if (cleanId.isBlank() || normPeer.isBlank()) return
        val prefs = preferencesDataStore.ensureProvisioned()
        val now = System.currentTimeMillis()
        val sentWs = if (isSignalingOnline()) {
            signalingRepository.sendSignal(
                SignalingEnvelope(
                    type = receiptType,
                    id = cleanId,
                    from = prefs.virtualNumber,
                    to = normPeer,
                    status = status.name,
                    timestamp = now
                )
            )
        } else {
            false
        }
        if (!sentWs && networkMonitor.checkCurrentlyOnline()) {
            signalingRepository.sendReceiptAck(
                restBaseUrl = prefs.signalingRestUrl,
                request = ReceiptAckRequest(
                    receiptType = receiptType,
                    messageId = cleanId,
                    fromNumber = prefs.virtualNumber,
                    toNumber = normPeer,
                    status = status.name,
                    timestamp = now
                )
            )
        }
    }

    private suspend fun syncPendingReceipts(prefs: AppPreferencesState) {
        if (!networkMonitor.checkCurrentlyOnline() || prefs.virtualNumber.isBlank()) return
        signalingRepository.fetchPendingReceipts(prefs.signalingRestUrl, prefs.virtualNumber)
            .onSuccess { list ->
                list.forEach { dto ->
                    val nextStatus = if (dto.type == "read_receipt" || dto.status.equals("READ", ignoreCase = true)) {
                        WebRtcMessageStatus.READ
                    } else {
                        WebRtcMessageStatus.DELIVERED
                    }
                    if (dto.id.isNotBlank()) {
                        localDataRepository.updateWebRtcMessageStatus(dto.id, nextStatus)
                    }
                }
            }
    }

    private suspend fun flushQueuedMessages(prefs: AppPreferencesState) {
        if (!networkMonitor.checkCurrentlyOnline() || prefs.virtualNumber.isBlank()) return
        val queued = localDataRepository.getQueuedMessages()
        queued.forEach { entity ->
            val hasMedia = !entity.mediaUri.isNullOrBlank()
            val encodedMedia = entity.mediaUri?.takeIf { it.isNotBlank() }?.let { uriStr ->
                runCatching {
                    val file = File(Uri.parse(uriStr).path ?: uriStr)
                    if (file.exists() && file.length() > 0L) {
                        Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
                    } else {
                        null
                    }
                }.getOrNull()
            }
            val normalizedPeer = IndianVirtualNumberGenerator.normalizeToE164(entity.peerNumber)
            val sentWs = if (isSignalingOnline()) {
                signalingRepository.sendSignal(
                    SignalingEnvelope(
                        type = "chat_message",
                        id = entity.id,
                        from = prefs.virtualNumber,
                        to = normalizedPeer,
                        body = entity.body,
                        mediaBase64 = encodedMedia,
                        mediaMimeType = if (hasMedia && encodedMedia != null) entity.mediaMimeType ?: "image/jpeg" else null,
                        timestamp = entity.timestampMillis
                    )
                )
            } else {
                false
            }
            if (sentWs) {
                localDataRepository.updateWebRtcMessageStatus(entity.id, WebRtcMessageStatus.SENT)
                return@forEach
            }
            val restOutcome = signalingRepository.sendRestMessage(
                prefs.signalingRestUrl,
                SendMessageRestRequest(
                    id = entity.id,
                    fromNumber = prefs.virtualNumber,
                    toNumber = normalizedPeer,
                    body = entity.body,
                    timestamp = entity.timestampMillis,
                    mediaBase64 = encodedMedia,
                    mediaMimeType = if (hasMedia && encodedMedia != null) entity.mediaMimeType ?: "image/jpeg" else null
                )
            )
            when (restOutcome) {
                RestSendOutcome.DELIVERED -> {
                    localDataRepository.updateWebRtcMessageStatus(entity.id, WebRtcMessageStatus.SENT)
                }
                RestSendOutcome.UNREGISTERED, RestSendOutcome.INACTIVE -> {
                    localDataRepository.updateWebRtcMessageStatus(entity.id, WebRtcMessageStatus.FAILED)
                }
                RestSendOutcome.QUEUED -> {
                    // Server accepted and queued it for the offline recipient, so mark SENT.
                    localDataRepository.updateWebRtcMessageStatus(entity.id, WebRtcMessageStatus.SENT)
                }
                RestSendOutcome.NETWORK_ERROR -> Unit // keep QUEUED for next reconnect
            }
        }
    }

    suspend fun syncVoicemailInbox(prefsOverride: AppPreferencesState? = null) {
        val prefs = prefsOverride ?: preferencesDataStore.ensureProvisioned()
        if (!networkMonitor.checkCurrentlyOnline() || prefs.virtualNumber.isBlank()) return
        signalingRepository.fetchVoicemailInbox(prefs.signalingRestUrl, prefs.virtualNumber)
            .onSuccess { list ->
                list.forEach { dto ->
                    val savedFile = voicemailAudioManager.saveBase64Audio(
                        fileName = "vm_${dto.id}.m4a",
                        base64 = dto.audioBase64
                    )
                    if (savedFile != null) {
                        val normFrom = IndianVirtualNumberGenerator.normalizeToE164(dto.fromNumber)
                        localDataRepository.saveVoicemail(
                            VoicemailEntity(
                                id = dto.id,
                                peerNumber = normFrom,
                                peerName = IndianVirtualNumberGenerator.formatDisplay(normFrom).ifBlank { normFrom },
                                audioUri = savedFile.absolutePath,
                                durationSeconds = dto.durationSeconds,
                                timestampMillis = if (dto.createdAt > 0L) dto.createdAt else System.currentTimeMillis(),
                                isRead = false,
                                isOutgoing = false
                            )
                        )
                        signalingRepository.deleteRemoteVoicemail(prefs.signalingRestUrl, dto.id)
                    }
                }
            }
    }

    suspend fun fetchCalleeGreeting(peerNumber: String): File? {
        val prefs = preferencesDataStore.ensureProvisioned()
        val normalized = IndianVirtualNumberGenerator.normalizeToE164(peerNumber)
        if (normalized.isBlank() || !networkMonitor.checkCurrentlyOnline()) return null
        val dto = signalingRepository.fetchVoicemailGreeting(prefs.signalingRestUrl, normalized).getOrNull()
            ?: return null
        return voicemailAudioManager.saveBase64Audio(
            fileName = "greeting_peer_${normalized.filter { it.isDigit() }}.m4a",
            base64 = dto.audioBase64
        )
    }

    suspend fun uploadCustomGreeting(file: File, durationSeconds: Int): Result<Unit> {
        val prefs = preferencesDataStore.ensureProvisioned()
        val encoded = voicemailAudioManager.encodeFileToBase64(file)
            ?: return Result.failure(IllegalStateException("Unable to read greeting audio"))
        if (!networkMonitor.checkCurrentlyOnline()) {
            return Result.failure(IllegalStateException("No internet connection"))
        }
        return signalingRepository.uploadVoicemailGreeting(
            restBaseUrl = prefs.signalingRestUrl,
            request = UploadGreetingRequest(
                ownerNumber = prefs.virtualNumber,
                audioBase64 = encoded,
                mimeType = "audio/mp4",
                durationSeconds = durationSeconds
            )
        ).onSuccess {
            preferencesDataStore.setCustomVoicemailGreeting(file.absolutePath, durationSeconds)
        }
    }

    suspend fun deleteCustomGreeting(): Result<Unit> {
        val prefs = preferencesDataStore.ensureProvisioned()
        if (prefs.customVoicemailGreetingPath.isNotBlank()) {
            runCatching { File(prefs.customVoicemailGreetingPath).delete() }
        }
        preferencesDataStore.setCustomVoicemailGreeting("", 0)
        return if (networkMonitor.checkCurrentlyOnline() && prefs.virtualNumber.isNotBlank()) {
            signalingRepository.deleteVoicemailGreeting(prefs.signalingRestUrl, prefs.virtualNumber)
        } else {
            Result.success(Unit)
        }
    }

    suspend fun sendVoicemailNote(
        peerNumber: String,
        peerName: String,
        audioFile: File,
        durationSeconds: Int
    ): Result<String> {
        val prefs = preferencesDataStore.ensureProvisioned()
        val normalizedTo = IndianVirtualNumberGenerator.normalizeToE164(peerNumber)
        if (normalizedTo.isBlank()) {
            return Result.failure(IllegalArgumentException("Invalid recipient number"))
        }
        if (!networkMonitor.checkCurrentlyOnline()) {
            return Result.failure(IllegalStateException("No internet connection"))
        }
        val encoded = voicemailAudioManager.encodeFileToBase64(audioFile)
            ?: return Result.failure(IllegalStateException("Unable to read voice note"))
        val vmId = "vm_${UUID.randomUUID()}"
        val now = System.currentTimeMillis()
        return signalingRepository.leaveVoicemail(
            restBaseUrl = prefs.signalingRestUrl,
            request = LeaveVoicemailRequest(
                id = vmId,
                fromNumber = prefs.virtualNumber,
                toNumber = normalizedTo,
                audioBase64 = encoded,
                mimeType = "audio/mp4",
                durationSeconds = durationSeconds,
                timestamp = now
            )
        ).onSuccess {
            localDataRepository.saveVoicemail(
                VoicemailEntity(
                    id = vmId,
                    peerNumber = normalizedTo,
                    peerName = peerName.ifBlank { IndianVirtualNumberGenerator.formatDisplay(normalizedTo) },
                    audioUri = audioFile.absolutePath,
                    durationSeconds = durationSeconds,
                    timestampMillis = now,
                    isRead = true,
                    isOutgoing = true
                )
            )
        }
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
                    val normalizedFrom = IndianVirtualNumberGenerator.normalizeToE164(dto.fromNumber)
                    val isCurrentlyOpen = activeOpenChatPeer.isNotBlank() && activeOpenChatPeer == normalizedFrom
                    localDataRepository.saveWebRtcMessage(
                        WebRtcMessageEntity(
                            id = dto.id,
                            peerNumber = normalizedFrom,
                            body = dto.body,
                            isOutgoing = false,
                            status = WebRtcMessageStatus.DELIVERED.name,
                            isRead = isCurrentlyOpen,
                            timestampMillis = dto.timestamp,
                            mediaUri = savedMediaUri,
                            mediaMimeType = if (savedMediaUri != null) dto.mediaMimeType ?: "image/jpeg" else null
                        )
                    )
                    sendReceipt(
                        receiptType = "delivery_ack",
                        messageId = dto.id,
                        peerNumber = normalizedFrom,
                        status = WebRtcMessageStatus.DELIVERED
                    )
                    if (isCurrentlyOpen) {
                        sendReceipt(
                            receiptType = "read_receipt",
                            messageId = dto.id,
                            peerNumber = normalizedFrom,
                            status = WebRtcMessageStatus.READ
                        )
                    }
                }
            }
    }

    fun isSignalingOnline(): Boolean {
        return connectionStatus.value == SignalingConnectionStatus.CONNECTED
    }

    private fun playAudioCue(
        cueKey: String,
        loop: Boolean = false,
        asRingtone: Boolean = false,
        onComplete: (() -> Unit)? = null
    ) {
        scope.launch {
            val prefs = preferencesDataStore.ensureProvisioned()
            callAudioCuePlayer.playCue(
                restBaseUrl = prefs.signalingRestUrl,
                cueKey = cueKey,
                loop = loop,
                asRingtone = asRingtone,
                onComplete = onComplete
            )
        }
    }

    private fun cancelRingTimeout() {
        ringTimeoutJob?.cancel()
        ringTimeoutJob = null
    }

    private fun startRingTimeout(isOutgoing: Boolean, peerNumber: String) {
        cancelRingTimeout()
        ringTimeoutJob = scope.launch {
            delay(RING_TIMEOUT_MILLIS)
            val current = _callState.value
            val stillRinging = if (isOutgoing) {
                current.phase == VoipCallPhase.DIALING && current.peerNumber == peerNumber
            } else {
                current.phase == VoipCallPhase.RINGING_INCOMING && current.peerNumber == peerNumber
            }
            if (!stillRinging) return@launch

            callAudioCuePlayer.stop()
            val prefs = preferencesDataStore.ensureProvisioned()
            if (isOutgoing && current.peerNumber.isNotBlank()) {
                signalingRepository.sendSignal(
                    SignalingEnvelope(
                        type = "hangup",
                        from = prefs.virtualNumber,
                        to = current.peerNumber
                    )
                )
            }
            if (current.peerNumber.isNotBlank()) {
                localDataRepository.recordVirtualCall(
                    peerNumber = current.peerNumber,
                    peerName = current.peerName,
                    direction = if (isOutgoing) "OUTGOING" else "MISSED",
                    durationSeconds = 0L
                )
            }
            pendingRemoteOfferSdp = null
            pendingRemoteOfferVideo = false
            webRtcEngine.closeSession()
            _callState.value = VoipCallState(phase = VoipCallPhase.IDLE)
            if (isOutgoing) {
                _errorEvents.tryEmit("No answer")
                playAudioCue("call_ended")
                if (current.peerNumber.isNotBlank()) {
                    _voicemailPromptEvents.tryEmit(
                        VoicemailPromptEvent(
                            peerNumber = current.peerNumber,
                            peerName = current.peerName,
                            reason = "No answer"
                        )
                    )
                }
            } else {
                _errorEvents.tryEmit("Missed VoIP call")
            }
        }
    }

    private fun finishUnreachableOutgoingCall(
        expectedPeer: String,
        peerName: String,
        userMessage: String
    ) {
        scope.launch {
            val current = _callState.value
            if (current.phase != VoipCallPhase.DIALING || current.peerNumber != expectedPeer) {
                return@launch
            }
            cancelRingTimeout()
            callAudioCuePlayer.stop()
            if (expectedPeer.isNotBlank()) {
                localDataRepository.recordVirtualCall(
                    peerNumber = expectedPeer,
                    peerName = peerName,
                    direction = "OUTGOING",
                    durationSeconds = 0L
                )
            }
            pendingRemoteOfferSdp = null
            pendingRemoteOfferVideo = false
            webRtcEngine.closeSession()
            _callState.value = VoipCallState(phase = VoipCallPhase.IDLE)
            _errorEvents.tryEmit(userMessage)
        }
    }

    private fun isOwnVirtualNumber(candidateRaw: String, ownRaw: String): Boolean {
        val candidateNorm = IndianVirtualNumberGenerator.normalizeToE164(candidateRaw)
        val ownNorm = IndianVirtualNumberGenerator.normalizeToE164(ownRaw)
        return candidateNorm.isNotBlank() && ownNorm.isNotBlank() && candidateNorm == ownNorm
    }

    fun startOutgoingCall(
        peerNumber: String,
        peerName: String = "",
        withVideo: Boolean = false
    ): VoipCallStartResult {
        val normalizedPeer = IndianVirtualNumberGenerator.normalizeToE164(peerNumber)
        if (normalizedPeer.count { it.isDigit() } < 4) {
            _errorEvents.tryEmit("Enter a valid phone number")
            return VoipCallStartResult.INVALID_NUMBER
        }
        if (isOwnVirtualNumber(normalizedPeer, cachedOwnNumber)) {
            _errorEvents.tryEmit("You can't call your own number")
            return VoipCallStartResult.SELF_CALL_BLOCKED
        }
        if (!networkMonitor.checkCurrentlyOnline() || !isSignalingOnline()) {
            playAudioCue("not_connecting")
            return VoipCallStartResult.OFFLINE_OR_DISCONNECTED
        }

        val resolvedDisplayName = peerName.trim().ifBlank {
            IndianVirtualNumberGenerator.formatDisplay(normalizedPeer).ifBlank { normalizedPeer }
        }
        _callState.value = VoipCallState(
            phase = VoipCallPhase.DIALING,
            peerNumber = normalizedPeer,
            peerName = resolvedDisplayName,
            isOutgoing = true,
            isVideoCall = withVideo,
            isCameraEnabled = withVideo,
            isSpeaker = withVideo,
            statusNote = if (withVideo) "Starting Video Call..." else "Ringing..."
        )
        playAudioCue("ringing", loop = true)
        startRingTimeout(isOutgoing = true, peerNumber = normalizedPeer)

        scope.launch {
            val prefs = preferencesDataStore.ensureProvisioned()
            cachedOwnNumber = IndianVirtualNumberGenerator.normalizeToE164(prefs.virtualNumber)
            if (isOwnVirtualNumber(normalizedPeer, prefs.virtualNumber)) {
                cancelRingTimeout()
                callAudioCuePlayer.stop()
                webRtcEngine.closeSession()
                _callState.value = VoipCallState(phase = VoipCallPhase.IDLE)
                _errorEvents.tryEmit("You can't call your own number")
                return@launch
            }
            val availability = checkPeerAvailability(normalizedPeer)
            if (_callState.value.phase != VoipCallPhase.DIALING || _callState.value.peerNumber != normalizedPeer) {
                return@launch
            }
            when (availability) {
                PeerAvailability.UNREGISTERED, PeerAvailability.INACTIVE -> {
                    cancelRingTimeout()
                    _callState.update { it.copy(statusNote = "Number not registered") }
                    playAudioCue(
                        cueKey = "not_registered",
                        loop = false,
                        onComplete = {
                            finishUnreachableOutgoingCall(
                                expectedPeer = normalizedPeer,
                                peerName = resolvedDisplayName,
                                userMessage = "Number is not registered on VoIP"
                            )
                        }
                    )
                    return@launch
                }
                PeerAvailability.OFFLINE -> {
                    cancelRingTimeout()
                    _callState.update { it.copy(statusNote = "User is offline") }
                    playAudioCue(
                        cueKey = "switched_off",
                        loop = false,
                        onComplete = {
                            finishUnreachableOutgoingCall(
                                expectedPeer = normalizedPeer,
                                peerName = resolvedDisplayName,
                                userMessage = "User is currently offline"
                            )
                            _voicemailPromptEvents.tryEmit(
                                VoicemailPromptEvent(
                                    peerNumber = normalizedPeer,
                                    peerName = resolvedDisplayName,
                                    reason = "User is offline"
                                )
                            )
                        }
                    )
                    return@launch
                }
                else -> Unit
            }
            if (_callState.value.phase != VoipCallPhase.DIALING || _callState.value.peerNumber != normalizedPeer) {
                return@launch
            }
            refreshIceServers(prefs.signalingRestUrl)
            webRtcEngine.createOffer(withVideo)
        }
        return VoipCallStartResult.STARTED
    }

    fun answerIncomingCall() {
        cancelRingTimeout()
        callAudioCuePlayer.stop()
        val offerSdp = pendingRemoteOfferSdp
        val isVideo = pendingRemoteOfferVideo
        val answeredAt = System.currentTimeMillis()
        if (offerSdp != null) {
            endingInFlight.set(false)
            _callState.update {
                it.copy(
                    phase = VoipCallPhase.ACTIVE,
                    startedAtMillis = if (it.startedAtMillis == 0L) answeredAt else it.startedAtMillis,
                    isVideoCall = isVideo,
                    isCameraEnabled = isVideo,
                    isSpeaker = isVideo,
                    statusNote = "Connecting audio..."
                )
            }
            webRtcEngine.handleRemoteOfferAndCreateAnswer(offerSdp, isVideo)
            pendingRemoteOfferSdp = null
            pendingRemoteOfferVideo = false
        } else {
            _callState.update {
                it.copy(
                    phase = VoipCallPhase.ACTIVE,
                    startedAtMillis = if (it.startedAtMillis == 0L) answeredAt else it.startedAtMillis,
                    statusNote = "Connected"
                )
            }
        }
    }

    fun declineAndSendQuickReply(peerNumber: String, message: String) {
        val targetPeer = peerNumber.trim().ifBlank { _callState.value.peerNumber.trim() }
        val trimmedMessage = message.trim()
        endOrDeclineCall()
        if (targetPeer.isBlank() || trimmedMessage.isEmpty()) return
        scope.launch {
            runCatching {
                val result = sendVoipMessage(peerNumber = targetPeer, body = trimmedMessage)
                when (result.status) {
                    WebRtcMessageStatus.SENT, WebRtcMessageStatus.DELIVERED -> {
                        _errorEvents.tryEmit("Reply sent")
                    }
                    WebRtcMessageStatus.QUEUED -> {
                        _errorEvents.tryEmit("Reply queued")
                    }
                    else -> {
                        _errorEvents.tryEmit("Couldn't send quick reply")
                    }
                }
            }.onFailure {
                _errorEvents.tryEmit("Couldn't send quick reply")
            }
        }
    }

    fun endOrDeclineCall() {
        finalizeVoipCall(
            sendRemoteHangup = true,
            playEndCue = _callState.value.phase != VoipCallPhase.RINGING_INCOMING
        )
    }

    private fun finalizeVoipCall(
        sendRemoteHangup: Boolean,
        playEndCue: Boolean,
        endCueKey: String = "call_ended",
        errorToast: String? = null,
        voicemailPrompt: VoicemailPromptEvent? = null
    ) {
        if (!endingInFlight.compareAndSet(false, true)) return
        try {
            cancelRingTimeout()
            val current = _callState.value
            if (current.phase == VoipCallPhase.IDLE) return
            callAudioCuePlayer.stop()
            val duration = if (current.startedAtMillis > 0L) {
                ((System.currentTimeMillis() - current.startedAtMillis) / 1000L).coerceAtLeast(0L)
            } else {
                0L
            }
            pendingRemoteOfferSdp = null
            pendingRemoteOfferVideo = false
            _callState.value = VoipCallState(phase = VoipCallPhase.IDLE)
            webRtcEngine.closeSession()

            scope.launch {
                val prefs = preferencesDataStore.ensureProvisioned()
                if (sendRemoteHangup && current.peerNumber.isNotBlank()) {
                    signalingRepository.sendSignal(
                        SignalingEnvelope(
                            type = "hangup",
                            from = prefs.virtualNumber,
                            to = current.peerNumber
                        )
                    )
                }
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
            if (!errorToast.isNullOrBlank()) {
                _errorEvents.tryEmit(errorToast)
            }
            if (playEndCue) {
                playAudioCue(endCueKey)
            }
            if (voicemailPrompt != null) {
                _voicemailPromptEvents.tryEmit(voicemailPrompt)
            }
        } finally {
            endingInFlight.set(false)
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
            val payload = JSONObject()
                .put("type", "chat_message")
                .put("id", messageId)
                .put("body", trimmed)
                .put("timestamp", timestamp)
                .toString()
            val sentOverDataChannel = webRtcEngine.sendDataChannelMessage(payload)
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
            RestSendOutcome.QUEUED -> VoipSendResult(WebRtcMessageStatus.SENT, PeerAvailability.OFFLINE)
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
                        val prefs = preferencesDataStore.preferencesFlow.first()
                        val normalizedFrom = IndianVirtualNumberGenerator.normalizeToE164(envelope.from)
                        if (isOwnVirtualNumber(normalizedFrom, prefs.virtualNumber)) {
                            return@collect
                        }
                        val blocked = localDataRepository.blockedNumbers.first()
                        if (normalizedFrom.isNotBlank() && blocked.any { it.normalizedNumber == normalizedFrom }) {
                            signalingRepository.sendSignal(
                                SignalingEnvelope(type = "busy", from = prefs.virtualNumber, to = envelope.from)
                            )
                            return@collect
                        }
                        val callerNumber = normalizedFrom.ifBlank { envelope.from.trim() }
                        val callerDisplay = if (callerNumber.isNotBlank()) {
                            IndianVirtualNumberGenerator.formatDisplay(callerNumber).ifBlank { callerNumber }
                        } else {
                            "VoIP Caller"
                        }
                        pendingRemoteOfferSdp = envelope.sdp
                        pendingRemoteOfferVideo = envelope.video
                        _callState.value = VoipCallState(
                            phase = VoipCallPhase.RINGING_INCOMING,
                            peerNumber = callerNumber,
                            peerName = callerDisplay,
                            isOutgoing = false,
                            isVideoCall = envelope.video,
                            isCameraEnabled = envelope.video,
                            statusNote = if (envelope.video) "Incoming Video Call" else "Incoming VoIP Call"
                        )
                        playAudioCue("incoming_ring", loop = true, asRingtone = true)
                        startRingTimeout(isOutgoing = false, peerNumber = callerNumber)
                    }
                    "answer" -> {
                        cancelRingTimeout()
                        callAudioCuePlayer.stop()
                        val answeredAt = System.currentTimeMillis()
                        _callState.update {
                            it.copy(
                                phase = VoipCallPhase.ACTIVE,
                                startedAtMillis = if (it.startedAtMillis == 0L) answeredAt else it.startedAtMillis,
                                statusNote = if (it.statusNote == "Connected") "Connected" else "Connecting audio..."
                            )
                        }
                        envelope.sdp?.let { webRtcEngine.handleRemoteAnswer(it) }
                    }
                    "ice_candidate" -> {
                        envelope.candidate?.let {
                            webRtcEngine.addIceCandidate(it, envelope.sdpMid, envelope.sdpMLineIndex ?: 0)
                        }
                    }
                    "hangup" -> {
                        val wasInCall = _callState.value.phase != VoipCallPhase.IDLE
                        finalizeVoipCall(
                            sendRemoteHangup = false,
                            playEndCue = wasInCall
                        )
                    }
                    "busy" -> {
                        val currentPeer = _callState.value.peerNumber
                        val currentName = _callState.value.peerName
                        val wasOutgoing = _callState.value.isOutgoing
                        val prompt = if (wasOutgoing && currentPeer.isNotBlank()) {
                            VoicemailPromptEvent(
                                peerNumber = currentPeer,
                                peerName = currentName,
                                reason = "Line is busy"
                            )
                        } else {
                            null
                        }
                        finalizeVoipCall(
                            sendRemoteHangup = false,
                            playEndCue = true,
                            endCueKey = "busy",
                            errorToast = "Line busy",
                            voicemailPrompt = prompt
                        )
                    }
                    "voicemail" -> {
                        val mediaBase64 = envelope.mediaBase64.orEmpty()
                        if (mediaBase64.isNotBlank()) {
                            val vmId = envelope.id.ifBlank { "vm_${UUID.randomUUID()}" }
                            val normFrom = IndianVirtualNumberGenerator.normalizeToE164(envelope.from)
                            val savedFile = voicemailAudioManager.saveBase64Audio("vm_$vmId.m4a", mediaBase64)
                            if (savedFile != null) {
                                val durationSec = envelope.body?.toIntOrNull() ?: 0
                                localDataRepository.saveVoicemail(
                                    VoicemailEntity(
                                        id = vmId,
                                        peerNumber = normFrom,
                                        peerName = IndianVirtualNumberGenerator.formatDisplay(normFrom).ifBlank { normFrom },
                                        audioUri = savedFile.absolutePath,
                                        durationSeconds = durationSec,
                                        timestampMillis = if (envelope.timestamp > 0L) envelope.timestamp else System.currentTimeMillis(),
                                        isRead = false,
                                        isOutgoing = false
                                    )
                                )
                                _errorEvents.tryEmit("New VoIP voicemail received")
                            }
                        }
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
                            val isCurrentlyOpen = activeOpenChatPeer.isNotBlank() && activeOpenChatPeer == normalizedFrom
                            localDataRepository.saveWebRtcMessage(
                                WebRtcMessageEntity(
                                    id = msgId,
                                    peerNumber = normalizedFrom,
                                    body = body,
                                    isOutgoing = false,
                                    status = WebRtcMessageStatus.DELIVERED.name,
                                    isRead = isCurrentlyOpen,
                                    timestampMillis = envelope.timestamp,
                                    mediaUri = savedMediaUri,
                                    mediaMimeType = if (savedMediaUri != null) envelope.mediaMimeType ?: "image/jpeg" else null
                                )
                            )
                            sendReceipt(
                                receiptType = "delivery_ack",
                                messageId = msgId,
                                peerNumber = normalizedFrom,
                                status = WebRtcMessageStatus.DELIVERED
                            )
                            if (isCurrentlyOpen) {
                                sendReceipt(
                                    receiptType = "read_receipt",
                                    messageId = msgId,
                                    peerNumber = normalizedFrom,
                                    status = WebRtcMessageStatus.READ
                                )
                            }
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
                    "read_receipt" -> {
                        if (envelope.id.isNotBlank()) {
                            localDataRepository.updateWebRtcMessageStatus(
                                envelope.id,
                                WebRtcMessageStatus.READ
                            )
                        }
                    }
                    "delivery_error" -> {
                        if (envelope.body.equals("self_call", ignoreCase = true)) {
                            if (_callState.value.phase == VoipCallPhase.DIALING) {
                                cancelRingTimeout()
                                callAudioCuePlayer.stop()
                                webRtcEngine.closeSession()
                                _callState.value = VoipCallState(phase = VoipCallPhase.IDLE)
                            }
                            _errorEvents.tryEmit("You can't call your own number")
                            return@collect
                        }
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
                        cancelRingTimeout()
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
                            val parsedJson = runCatching { JSONObject(event.text) }.getOrNull()
                            val jsonType = parsedJson?.optString("type").orEmpty()
                            when (jsonType) {
                                "delivery_ack" -> {
                                    val ackId = parsedJson?.optString("id").orEmpty()
                                    if (ackId.isNotBlank()) {
                                        localDataRepository.updateWebRtcMessageStatus(ackId, WebRtcMessageStatus.DELIVERED)
                                    }
                                }
                                "read_receipt" -> {
                                    val readId = parsedJson?.optString("id").orEmpty()
                                    if (readId.isNotBlank()) {
                                        localDataRepository.updateWebRtcMessageStatus(readId, WebRtcMessageStatus.READ)
                                    }
                                }
                                else -> {
                                    val msgId = if (jsonType == "chat_message") {
                                        parsedJson?.optString("id").orEmpty().ifBlank { UUID.randomUUID().toString() }
                                    } else {
                                        UUID.randomUUID().toString()
                                    }
                                    val msgBody = if (jsonType == "chat_message") {
                                        parsedJson?.optString("body").orEmpty()
                                    } else {
                                        event.text
                                    }
                                    val msgTs = if (jsonType == "chat_message") {
                                        parsedJson?.optLong("timestamp", System.currentTimeMillis()) ?: System.currentTimeMillis()
                                    } else {
                                        System.currentTimeMillis()
                                    }
                                    if (msgBody.isNotBlank()) {
                                        val isCurrentlyOpen = activeOpenChatPeer.isNotBlank() && activeOpenChatPeer == currentPeer
                                        localDataRepository.saveWebRtcMessage(
                                            WebRtcMessageEntity(
                                                id = msgId,
                                                peerNumber = currentPeer,
                                                body = msgBody,
                                                isOutgoing = false,
                                                status = WebRtcMessageStatus.DELIVERED.name,
                                                isRead = isCurrentlyOpen,
                                                timestampMillis = msgTs
                                            )
                                        )
                                        if (jsonType == "chat_message") {
                                            val ackPayload = JSONObject()
                                                .put("type", "delivery_ack")
                                                .put("id", msgId)
                                                .toString()
                                            if (!webRtcEngine.sendDataChannelMessage(ackPayload)) {
                                                sendReceipt("delivery_ack", msgId, currentPeer, WebRtcMessageStatus.DELIVERED)
                                            }
                                            if (isCurrentlyOpen) {
                                                sendReceipt("read_receipt", msgId, currentPeer, WebRtcMessageStatus.READ)
                                            }
                                        }
                                    }
                                }
                            }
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

    companion object {
        private const val RING_TIMEOUT_MILLIS = 45_000L
    }
}
