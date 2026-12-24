package com.ska.phone.core.webrtc

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.ska.phone.core.webrtc.network.DeleteMessageRequest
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
import kotlinx.coroutines.CoroutineExceptionHandler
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
    val statusNote: String? = null,
    val receivedViaLine: String? = null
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

data class PushDiagnosticStatus(
    val hasFcmToken: Boolean = false,
    val lastTokenError: String? = null,
    val serverFcmConfigured: Boolean? = null
)

sealed interface LiveNotificationEvent {
    data class ChatMessage(
        val id: String,
        val fromNumber: String,
        val preview: String,
        val rawBody: String
    ) : LiveNotificationEvent

    data class SpaceMessage(
        val spaceId: String,
        val spaceName: String,
        val senderNumber: String,
        val senderName: String,
        val preview: String
    ) : LiveNotificationEvent
}

@Singleton
class WebRtcCoordinator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesDataStore: AppPreferencesDataStore,
    private val localDataRepository: LocalDataRepository,
    private val signalingRepository: SignalingRepository,
    private val webRtcEngine: WebRtcCallEngine,
    private val networkMonitor: NetworkMonitor,
    private val callAudioCuePlayer: CallAudioCuePlayer,
    private val voicemailAudioManager: VoicemailAudioManager,
    private val simIdentityProvider: SimIdentityProvider,
    private val database: PhoneDatabase,
    private val spaceRepository: SpaceRepository
) {
    private val scopeExceptionHandler = CoroutineExceptionHandler { _, _ -> }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + scopeExceptionHandler)

    private val _callState = MutableStateFlow(VoipCallState())
    val callState: StateFlow<VoipCallState> = _callState.asStateFlow()

    private val _errorEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val errorEvents: SharedFlow<String> = _errorEvents.asSharedFlow()

    private val _voicemailPromptEvents = MutableSharedFlow<VoicemailPromptEvent>(extraBufferCapacity = 4)
    val voicemailPromptEvents: SharedFlow<VoicemailPromptEvent> = _voicemailPromptEvents.asSharedFlow()

    private val _peerStatusEvents = MutableSharedFlow<Pair<String, PeerAvailability>>(extraBufferCapacity = 16)
    val peerStatusEvents: SharedFlow<Pair<String, PeerAvailability>> = _peerStatusEvents.asSharedFlow()

    private val _liveNotificationEvents = MutableSharedFlow<LiveNotificationEvent>(extraBufferCapacity = 24)
    val liveNotificationEvents: SharedFlow<LiveNotificationEvent> = _liveNotificationEvents.asSharedFlow()

    private val _pushStatus = MutableStateFlow(PushDiagnosticStatus())
    val pushStatus: StateFlow<PushDiagnosticStatus> = _pushStatus.asStateFlow()

    @Volatile
    var onRequestFcmTokenRefresh: (() -> Unit)? = null

    val localVideoTrack: StateFlow<VideoTrack?> = webRtcEngine.localVideoTrack
    val remoteVideoTrack: StateFlow<VideoTrack?> = webRtcEngine.remoteVideoTrack
    val isP2pDataChannelOpen: StateFlow<Boolean> = webRtcEngine.isDataChannelOpen
    val connectionStatus: StateFlow<SignalingConnectionStatus> = signalingRepository.connectionStatus
    val lastError: StateFlow<String?> = signalingRepository.lastError
    val isInternetOnline: StateFlow<Boolean> = networkMonitor.isOnline

    private var pendingRemoteOfferSdp: String? = null
    private var pendingRemoteOfferVideo: Boolean = false
    private var initialized = false
    @Volatile
    private var cachedOwnNumbers: Set<String> = emptySet()
    @Volatile
    private var cachedDetectedSimLines: List<DetectedSimLine> = emptyList()
    @Volatile
    private var activeCallOwnNumber: String = ""
    @Volatile
    private var activeOpenChatPeer: String = ""
    private var lastSyncedSimNumbers: Set<String> = emptySet()
    private var simSyncJob: Job? = null
    private var ringTimeoutJob: Job? = null
    private val endingInFlight = AtomicBoolean(false)

    fun getEglBaseContext(): EglBase.Context? = webRtcEngine.getEglBaseContext()

    fun initialize() {
        if (initialized) return
        initialized = true
        runCatching { networkMonitor.startMonitoring() }
        scope.launch {
            runCatching { PhoneStorageHelper.initializeHierarchy(context) }
            runCatching { localDataRepository.purgeExpiredDisappearingMessages() }
            val prefs = runCatching { preferencesDataStore.ensureProvisioned() }.getOrElse { AppPreferencesState() }
            cachedOwnNumbers = prefs.ownVoipIdentities()
            observeSignalingEvents()
            observeWebRtcEngineEvents()
            observeNetworkChanges()
            observeSimSubscriptionChanges()
            startDisappearingCleanupLoop()
            runCatching { connectAndSync(prefs) }
            PhoneStorageHelper.syncDatabaseSnapshot(context, database)
            PhoneStorageHelper.syncPreferencesSnapshot(context)
        }
    }

    private fun startDisappearingCleanupLoop() {
        scope.launch {
            while (true) {
                delay(DISAPPEARING_SWEEP_INTERVAL_MS)
                runCatching { localDataRepository.purgeExpiredDisappearingMessages() }
            }
        }
    }

    fun reconnect() {
        scope.launch {
            val prefs = preferencesDataStore.ensureProvisioned()
            connectAndSync(prefs, replaceExisting = false)
        }
    }

    fun syncSimIdentities(forceReconnect: Boolean = false) {
        simSyncJob?.cancel()
        simSyncJob = scope.launch {
            delay(450L)
            val prefs = preferencesDataStore.ensureProvisioned()
            val detectedLines = runCatching { simIdentityProvider.getDetectedSimLines() }.getOrDefault(emptyList())
            cachedDetectedSimLines = detectedLines
            val detectedNumbers = extractDetectedSimNumbers(detectedLines, prefs.virtualNumber)
            cachedOwnNumbers = prefs.ownVoipIdentities() + detectedNumbers

            if (!networkMonitor.checkCurrentlyOnline()) return@launch
            if (forceReconnect || !isSignalingOnline() || detectedNumbers != lastSyncedSimNumbers) {
                connectAndSync(prefs, replaceExisting = false)
            }
        }
    }

    fun regenerateAndRegister() {
        scope.launch {
            signalingRepository.disconnectSocket()
            preferencesDataStore.regenerateVirtualNumber()
            val updatedPrefs = preferencesDataStore.ensureProvisioned()
            cachedOwnNumbers = updatedPrefs.ownVoipIdentities()
            connectAndSync(updatedPrefs, replaceExisting = true)
        }
    }

    suspend fun checkPeerAvailability(peerNumber: String): PeerAvailability {
        val cleaned = peerNumber.trim()
        if (cleaned.isBlank()) return PeerAvailability.UNKNOWN
        if (isOwnNumber(cleaned)) return PeerAvailability.ONLINE
        if (!networkMonitor.checkCurrentlyOnline()) {
            return PeerAvailability.UNKNOWN
        }
        val prefs = preferencesDataStore.ensureProvisioned()
        val normalizedPeer = IndianVirtualNumberGenerator.normalizeToE164(cleaned)
        return signalingRepository.checkPeerStatus(prefs.signalingRestUrl, normalizedPeer)
            .map { it.toAvailability() }
            .getOrDefault(PeerAvailability.UNKNOWN)
    }

    suspend fun isOwnNumber(peerNumber: String): Boolean {
        val candidateNorm = IndianVirtualNumberGenerator.normalizeToE164(peerNumber)
        if (candidateNorm.isBlank()) return false
        val prefs = runCatching { preferencesDataStore.ensureProvisioned() }.getOrNull()
        if (isOwnVoipIdentity(candidateNorm, prefs)) return true
        val detectedLines = cachedDetectedSimLines.ifEmpty {
            runCatching { simIdentityProvider.getDetectedSimLines() }.getOrDefault(emptyList())
        }
        val ownCandidates = buildSet {
            addAll(cachedOwnNumbers)
            if (prefs != null) addAll(prefs.ownVoipIdentities())
            detectedLines.forEach { line ->
                val norm = IndianVirtualNumberGenerator.normalizeToE164(line.number)
                if (norm.isNotBlank()) add(norm)
            }
        }
        if (candidateNorm in ownCandidates) return true
        val candidateDigits = candidateNorm.filter { it.isDigit() }
        if (candidateDigits.length >= 10) {
            val tail = candidateDigits.takeLast(10)
            return ownCandidates.any { own ->
                val ownDigits = own.filter { it.isDigit() }
                ownDigits.length >= 10 && ownDigits.endsWith(tail)
            }
        }
        return false
    }

    fun reportFcmTokenError(error: String?) {
        _pushStatus.update { it.copy(lastTokenError = error) }
    }

    fun updateFcmToken(token: String) {
        val cleaned = token.trim()
        if (cleaned.isEmpty()) return
        _pushStatus.update { it.copy(hasFcmToken = true, lastTokenError = null) }
        scope.launch {
            preferencesDataStore.setFcmToken(cleaned)
            val prefs = preferencesDataStore.ensureProvisioned()
            if (networkMonitor.checkCurrentlyOnline()) {
                val detectedLines = runCatching { simIdentityProvider.getDetectedSimLines() }.getOrDefault(emptyList())
                cachedDetectedSimLines = detectedLines
                val simNumbers = extractDetectedSimNumbers(detectedLines, prefs.virtualNumber).toList()
                signalingRepository.registerNumberAndAliases(
                    restBaseUrl = prefs.signalingRestUrl,
                    virtualNumber = prefs.virtualNumber,
                    deviceId = prefs.deviceId,
                    simNumbers = simNumbers,
                    fcmToken = cleaned,
                    replaceExisting = false
                ).onSuccess { response ->
                    lastSyncedSimNumbers = response.registeredSimNumbers.toSet()
                    preferencesDataStore.setRegisteredSimNumbers(response.registeredSimNumbers)
                }
            }
        }
    }

    suspend fun handleFcmChatMessage(
        id: String,
        fromNumber: String,
        toNumber: String = "",
        body: String,
        timestampMillis: Long,
        mediaBase64: String? = null,
        mediaMimeType: String? = null,
        photoTimerModeRaw: String? = null,
        disappearingTtlSeconds: Long = 0L
    ) {
        if (body.isBlank() && mediaBase64.isNullOrBlank()) return
        val normalizedFrom = IndianVirtualNumberGenerator.normalizeToE164(fromNumber)
        val prefs = preferencesDataStore.ensureProvisioned()
        rememberIncomingReplyIdentityIfOwn(normalizedFrom, toNumber, prefs)
        val photoMode = PhotoTimerMode.fromRaw(photoTimerModeRaw)
        val savedMediaUri = mediaBase64?.takeIf { it.isNotBlank() }?.let {
            saveIncomingMedia(it, mediaMimeType, photoMode)
        }
        val ts = if (timestampMillis > 0L) timestampMillis else System.currentTimeMillis()
        val effectiveTtl = resolveIncomingDisappearingTtl(normalizedFrom, disappearingTtlSeconds, prefs)
        localDataRepository.saveWebRtcMessage(
            WebRtcMessageEntity(
                id = id.ifBlank { UUID.randomUUID().toString() },
                peerNumber = normalizedFrom,
                body = body,
                isOutgoing = false,
                status = WebRtcMessageStatus.DELIVERED.name,
                isRead = false,
                timestampMillis = ts,
                mediaUri = savedMediaUri,
                mediaMimeType = if (savedMediaUri != null) mediaMimeType ?: "image/jpeg" else null,
                photoTimerMode = PhotoTimerMode.fromRaw(photoTimerModeRaw).name,
                disappearingTtlSeconds = effectiveTtl,
                expiresAtMillis = computeExpiresAtMillis(ts, effectiveTtl)
            )
        )
    }

    suspend fun handleFcmDeleteMessage(messageId: String) {
        val cleanId = messageId.trim()
        if (cleanId.isNotBlank()) {
            localDataRepository.markWebRtcMessageDeletedForEveryone(cleanId)
        }
    }

    fun isInternetAvailable(): Boolean = networkMonitor.checkCurrentlyOnline()

    suspend fun testHealth(restUrl: String): Result<String> {
        return signalingRepository.checkHealth(restUrl).map { response ->
            _pushStatus.update { it.copy(serverFcmConfigured = response.fcmConfigured) }
            val fcmLabel = when (response.fcmConfigured) {
                true -> "FCM Ready"
                false -> "FCM Missing"
                null -> "FCM Unknown"
            }
            "Online (${response.status}) · $fcmLabel"
        }
    }

    fun refreshServerHealthStatus() {
        scope.launch {
            val prefs = preferencesDataStore.ensureProvisioned()
            if (!networkMonitor.checkCurrentlyOnline()) return@launch
            signalingRepository.checkHealth(prefs.signalingRestUrl).onSuccess { response ->
                _pushStatus.update { it.copy(serverFcmConfigured = response.fcmConfigured) }
            }
        }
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

    private fun observeSimSubscriptionChanges() {
        scope.launch {
            simIdentityProvider.observeSimChanges().collect {
                syncSimIdentities()
            }
        }
    }

    private fun extractDetectedSimNumbers(
        lines: List<DetectedSimLine>,
        virtualNumber: String
    ): Set<String> {
        val normVirtual = IndianVirtualNumberGenerator.normalizeToE164(virtualNumber)
        return lines.mapNotNull { slot ->
            val norm = IndianVirtualNumberGenerator.normalizeToE164(slot.number)
            val digitCount = norm.count { it.isDigit() }
            if (digitCount >= 7 && norm != normVirtual) norm else null
        }.toSet()
    }

    private suspend fun connectAndSync(prefs: AppPreferencesState, replaceExisting: Boolean = false) {
        if (!networkMonitor.checkCurrentlyOnline()) return
        var activeNumber = prefs.virtualNumber
        val detectedLines = runCatching { simIdentityProvider.getDetectedSimLines() }.getOrDefault(emptyList())
        cachedDetectedSimLines = detectedLines
        val simNumbers = extractDetectedSimNumbers(detectedLines, activeNumber).toList()

        signalingRepository.registerNumberAndAliases(
            restBaseUrl = prefs.signalingRestUrl,
            virtualNumber = activeNumber,
            deviceId = prefs.deviceId,
            simNumbers = simNumbers,
            fcmToken = prefs.fcmToken.ifBlank { null },
            replaceExisting = replaceExisting
        ).onSuccess { response ->
            val serverNumber = response.virtualNumber.trim()
            if (response.restored && serverNumber.isNotBlank() && serverNumber != activeNumber) {
                preferencesDataStore.setVirtualNumber(serverNumber)
                activeNumber = IndianVirtualNumberGenerator.normalizeToE164(serverNumber)
            }
            val registeredSims = response.registeredSimNumbers
                .map { IndianVirtualNumberGenerator.normalizeToE164(it) }
                .filter { it.isNotBlank() }
                .toSet()
            lastSyncedSimNumbers = registeredSims
            preferencesDataStore.setRegisteredSimNumbers(registeredSims)
        }
        val serverNumber = activeNumber
        val latestPrefs = preferencesDataStore.ensureProvisioned()
        cachedOwnNumbers = latestPrefs.ownVoipIdentities() + simNumbers
        signalingRepository.connectSocket(latestPrefs.signalingWsUrl, serverNumber)
        refreshIceServers(latestPrefs.signalingRestUrl)
        val syncedPrefs = latestPrefs.copy(virtualNumber = serverNumber)
        syncPendingMessages(syncedPrefs)
        syncPendingDeletes(syncedPrefs)
        syncPendingReceipts(syncedPrefs)
        flushQueuedMessages(syncedPrefs)
        syncVoicemailInbox(syncedPrefs)
        if (prefs.fcmToken.isBlank()) {
            runCatching { onRequestFcmTokenRefresh?.invoke() }
        } else {
            _pushStatus.update { it.copy(hasFcmToken = true) }
        }
        signalingRepository.checkHealth(latestPrefs.signalingRestUrl).onSuccess { response ->
            _pushStatus.update { it.copy(serverFcmConfigured = response.fcmConfigured) }
        }
        runCatching { spaceRepository.syncPendingEventsAndSpaces() }
        runCatching { localDataRepository.purgeExpiredDisappearingMessages() }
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
        val fromIdentity = prefs.resolveOutgoingIdentity(normPeer)
        val now = System.currentTimeMillis()
        if (_callState.value.peerNumber == normPeer && isP2pDataChannelOpen.value) {
            val dcPayload = JSONObject()
                .put("type", receiptType)
                .put("id", cleanId)
                .put("status", status.name)
                .put("timestamp", now)
                .toString()
            if (webRtcEngine.sendDataChannelMessage(dcPayload)) {
                return
            }
        }
        val sentWs = if (isSignalingOnline()) {
            signalingRepository.sendSignal(
                SignalingEnvelope(
                    type = receiptType,
                    id = cleanId,
                    from = fromIdentity,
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
                    fromNumber = fromIdentity,
                    toNumber = normPeer,
                    status = status.name,
                    timestamp = now
                )
            )
        }
    }

    private suspend fun syncPendingReceipts(prefs: AppPreferencesState) {
        if (!networkMonitor.checkCurrentlyOnline() || prefs.virtualNumber.isBlank()) return
        signalingRepository.fetchPendingReceipts(prefs.signalingRestUrl, prefs.virtualNumber, prefs.deviceId)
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
            val fromIdentity = prefs.resolveOutgoingIdentity(normalizedPeer)
            val photoMode = PhotoTimerMode.fromRaw(entity.photoTimerMode).name
            val sentWs = if (isSignalingOnline()) {
                signalingRepository.sendSignal(
                    SignalingEnvelope(
                        type = "chat_message",
                        id = entity.id,
                        from = fromIdentity,
                        to = normalizedPeer,
                        body = entity.body,
                        mediaBase64 = encodedMedia,
                        mediaMimeType = if (hasMedia && encodedMedia != null) entity.mediaMimeType ?: "image/jpeg" else null,
                        photoTimerMode = photoMode,
                        disappearingTtlSeconds = entity.disappearingTtlSeconds,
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
                    fromNumber = fromIdentity,
                    toNumber = normalizedPeer,
                    body = entity.body,
                    timestamp = entity.timestampMillis,
                    mediaBase64 = encodedMedia,
                    mediaMimeType = if (hasMedia && encodedMedia != null) entity.mediaMimeType ?: "image/jpeg" else null,
                    photoTimerMode = photoMode,
                    disappearingTtlSeconds = entity.disappearingTtlSeconds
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

    suspend fun syncSpaces() {
        runCatching { spaceRepository.syncPendingEventsAndSpaces() }
        runCatching { spaceRepository.syncSpacePrivacy() }
    }

    suspend fun syncSpacePrivacy(): Result<SpaceAddPrivacy> {
        return spaceRepository.syncSpacePrivacy()
    }

    suspend fun updateSpacePrivacy(policy: SpaceAddPrivacy): Result<SpaceAddPrivacy> {
        return spaceRepository.updateSpacePrivacy(policy)
    }

    suspend fun syncVoicemailInbox(prefsOverride: AppPreferencesState? = null) {
        val prefs = prefsOverride ?: preferencesDataStore.ensureProvisioned()
        if (!networkMonitor.checkCurrentlyOnline() || prefs.virtualNumber.isBlank()) return
        signalingRepository.fetchVoicemailInbox(prefs.signalingRestUrl, prefs.virtualNumber, prefs.deviceId)
            .onSuccess { list ->
                list.forEach { dto ->
                    val savedFile = voicemailAudioManager.saveBase64Audio(
                        fileName = "vm_${dto.id}.m4a",
                        base64 = dto.audioBase64
                    )
                    if (savedFile != null) {
                        val normFrom = IndianVirtualNumberGenerator.normalizeToE164(dto.fromNumber)
                        rememberIncomingReplyIdentityIfOwn(normFrom, dto.toNumber, prefs)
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
        val fromIdentity = prefs.resolveOutgoingIdentity(normalizedTo)
        return signalingRepository.leaveVoicemail(
            restBaseUrl = prefs.signalingRestUrl,
            request = LeaveVoicemailRequest(
                id = vmId,
                fromNumber = fromIdentity,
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
        signalingRepository.fetchPendingMessages(prefs.signalingRestUrl, prefs.virtualNumber, prefs.deviceId)
            .onSuccess { list ->
                list.forEach { dto ->
                    val photoMode = PhotoTimerMode.fromRaw(dto.photoTimerMode)
                    val savedMediaUri = dto.mediaBase64?.takeIf { it.isNotBlank() }?.let {
                        saveIncomingMedia(it, dto.mediaMimeType, photoMode)
                    }
                    val normalizedFrom = IndianVirtualNumberGenerator.normalizeToE164(dto.fromNumber)
                    rememberIncomingReplyIdentityIfOwn(normalizedFrom, dto.toNumber, prefs)
                    val isCurrentlyOpen = activeOpenChatPeer.isNotBlank() && activeOpenChatPeer == normalizedFrom
                    val effectiveTtl = resolveIncomingDisappearingTtl(normalizedFrom, dto.disappearingTtlSeconds, prefs)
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
                            mediaMimeType = if (savedMediaUri != null) dto.mediaMimeType ?: "image/jpeg" else null,
                            photoTimerMode = PhotoTimerMode.fromRaw(dto.photoTimerMode).name,
                            disappearingTtlSeconds = effectiveTtl,
                            expiresAtMillis = computeExpiresAtMillis(dto.timestamp, effectiveTtl)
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

    private suspend fun syncPendingDeletes(prefs: AppPreferencesState) {
        if (!networkMonitor.checkCurrentlyOnline() || prefs.virtualNumber.isBlank()) return
        signalingRepository.fetchPendingDeletes(prefs.signalingRestUrl, prefs.virtualNumber, prefs.deviceId)
            .onSuccess { list ->
                list.forEach { dto ->
                    if (dto.id.isNotBlank()) {
                        localDataRepository.markWebRtcMessageDeletedForEveryone(dto.id)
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
                        from = activeCallOwnNumber.ifBlank { prefs.resolveOutgoingIdentity(current.peerNumber) },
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
            activeCallOwnNumber = ""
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
            activeCallOwnNumber = ""
            webRtcEngine.closeSession()
            _callState.value = VoipCallState(phase = VoipCallPhase.IDLE)
            _errorEvents.tryEmit(userMessage)
        }
    }

    private fun isOwnVoipIdentity(candidateRaw: String, prefs: AppPreferencesState? = null): Boolean {
        val candidateNorm = IndianVirtualNumberGenerator.normalizeToE164(candidateRaw)
        if (candidateNorm.isBlank()) return false
        if (candidateNorm in cachedOwnNumbers) return true
        return prefs != null && candidateNorm in prefs.ownVoipIdentities()
    }

    private suspend fun rememberIncomingReplyIdentityIfOwn(
        normalizedPeer: String,
        rawToNumber: String?,
        prefs: AppPreferencesState
    ): String? {
        val normTo = IndianVirtualNumberGenerator.normalizeToE164(rawToNumber.orEmpty())
        if (normalizedPeer.isBlank() || normTo.isBlank()) return null
        val ownSet = cachedOwnNumbers + prefs.ownVoipIdentities()
        if (normTo in ownSet) {
            preferencesDataStore.rememberReplyIdentity(normalizedPeer, normTo)
            return normTo
        }
        return null
    }

    private fun resolveReceivedViaLine(
        rawToNumber: String?,
        prefs: AppPreferencesState
    ): String? {
        val normTo = IndianVirtualNumberGenerator.normalizeToE164(rawToNumber.orEmpty())
        if (normTo.isBlank()) return null
        val simSlot = cachedDetectedSimLines.firstOrNull {
            IndianVirtualNumberGenerator.normalizeToE164(it.number) == normTo
        }
        if (simSlot != null) {
            return simSlot.shortLabel
        }
        val normVirtual = IndianVirtualNumberGenerator.normalizeToE164(prefs.virtualNumber)
        if (normTo == normVirtual) {
            return "Virtual"
        }
        if (normTo in prefs.registeredSimNumbers) {
            return IndianVirtualNumberGenerator.formatDisplay(normTo)
        }
        return null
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
        if (isOwnVoipIdentity(normalizedPeer)) {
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
            cachedOwnNumbers = cachedOwnNumbers + prefs.ownVoipIdentities()
            if (isOwnVoipIdentity(normalizedPeer, prefs)) {
                cancelRingTimeout()
                callAudioCuePlayer.stop()
                webRtcEngine.closeSession()
                activeCallOwnNumber = ""
                _callState.value = VoipCallState(phase = VoipCallPhase.IDLE)
                _errorEvents.tryEmit("You can't call your own number")
                return@launch
            }
            activeCallOwnNumber = prefs.resolveOutgoingIdentity(normalizedPeer)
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
            val callFromNumber = activeCallOwnNumber
            activeCallOwnNumber = ""
            _callState.value = VoipCallState(phase = VoipCallPhase.IDLE)
            webRtcEngine.closeSession()

            scope.launch {
                val prefs = preferencesDataStore.ensureProvisioned()
                if (sendRemoteHangup && current.peerNumber.isNotBlank()) {
                    signalingRepository.sendSignal(
                        SignalingEnvelope(
                            type = "hangup",
                            from = callFromNumber.ifBlank { prefs.resolveOutgoingIdentity(current.peerNumber) },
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
        mediaSizeBytes: Int = 0,
        photoTimerMode: PhotoTimerMode = PhotoTimerMode.ALWAYS
    ): VoipSendResult {
        val trimmed = body.trim()
        val hasMedia = !mediaUri.isNullOrBlank()
        if (trimmed.isEmpty() && !hasMedia) return VoipSendResult(WebRtcMessageStatus.FAILED)
        val prefs = preferencesDataStore.ensureProvisioned()
        val normalizedPeer = IndianVirtualNumberGenerator.normalizeToE164(peerNumber)
        val messageId = UUID.randomUUID().toString()
        val timestamp = System.currentTimeMillis()
        val effectiveTtl = localDataRepository.getEffectiveDisappearingSeconds(
            peerNumber = normalizedPeer,
            defaultSeconds = prefs.defaultDisappearingSeconds
        )
        val resolvedMode = if (hasMedia) photoTimerMode else PhotoTimerMode.ALWAYS

        val isSelf = isOwnNumber(normalizedPeer)
        localDataRepository.saveWebRtcMessage(
            WebRtcMessageEntity(
                id = messageId,
                peerNumber = normalizedPeer,
                body = trimmed,
                isOutgoing = true,
                status = if (isSelf) WebRtcMessageStatus.READ.name else WebRtcMessageStatus.SENDING.name,
                isRead = true,
                timestampMillis = timestamp,
                mediaUri = mediaUri,
                mediaMimeType = if (hasMedia) mediaMimeType ?: "image/jpeg" else null,
                mediaSizeBytes = mediaSizeBytes,
                photoTimerMode = resolvedMode.name,
                disappearingTtlSeconds = effectiveTtl,
                expiresAtMillis = computeExpiresAtMillis(timestamp, effectiveTtl)
            )
        )
        if (isSelf) {
            return VoipSendResult(WebRtcMessageStatus.READ, PeerAvailability.ONLINE)
        }

        val canUseP2pDataChannel = _callState.value.peerNumber == normalizedPeer &&
            isP2pDataChannelOpen.value &&
            (mediaBase64 == null || mediaBase64.length <= MAX_P2P_DC_MEDIA_BASE64_CHARS)
        if (canUseP2pDataChannel) {
            val payload = JSONObject()
                .put("type", "chat_message")
                .put("id", messageId)
                .put("body", trimmed)
                .put("timestamp", timestamp)
                .put("photo_timer_mode", resolvedMode.name)
                .put("disappearing_ttl_seconds", effectiveTtl)
            if (hasMedia && !mediaBase64.isNullOrBlank()) {
                payload.put("media_base64", mediaBase64)
                payload.put("media_mime_type", mediaMimeType ?: "image/jpeg")
            }
            val sentOverDataChannel = webRtcEngine.sendDataChannelMessage(payload.toString())
            if (sentOverDataChannel) {
                localDataRepository.updateWebRtcMessageStatus(messageId, WebRtcMessageStatus.SENT)
                return VoipSendResult(WebRtcMessageStatus.SENT, PeerAvailability.ONLINE)
            }
        }

        val fromIdentity = prefs.resolveOutgoingIdentity(normalizedPeer)
        val sentOverSocket = if (isSignalingOnline()) {
            signalingRepository.sendSignal(
                SignalingEnvelope(
                    type = "chat_message",
                    id = messageId,
                    from = fromIdentity,
                    to = normalizedPeer,
                    body = trimmed,
                    mediaBase64 = mediaBase64,
                    mediaMimeType = if (hasMedia) mediaMimeType ?: "image/jpeg" else null,
                    photoTimerMode = resolvedMode.name,
                    disappearingTtlSeconds = effectiveTtl,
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
                fromNumber = fromIdentity,
                toNumber = normalizedPeer,
                body = trimmed,
                timestamp = timestamp,
                mediaBase64 = mediaBase64,
                mediaMimeType = if (hasMedia) mediaMimeType ?: "image/jpeg" else null,
                photoTimerMode = resolvedMode.name,
                disappearingTtlSeconds = effectiveTtl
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
        mediaSizeBytes: Int = 0,
        photoTimerMode: PhotoTimerMode = PhotoTimerMode.ALWAYS
    ) {
        val trimmed = body.trim()
        val hasMedia = !mediaUri.isNullOrBlank()
        if (trimmed.isEmpty() && !hasMedia) return
        val prefs = preferencesDataStore.ensureProvisioned()
        val normalizedPeer = IndianVirtualNumberGenerator.normalizeToE164(peerNumber)
        val timestamp = System.currentTimeMillis()
        val effectiveTtl = localDataRepository.getEffectiveDisappearingSeconds(
            peerNumber = normalizedPeer,
            defaultSeconds = prefs.defaultDisappearingSeconds
        )
        val resolvedMode = if (hasMedia) photoTimerMode else PhotoTimerMode.ALWAYS
        localDataRepository.saveWebRtcMessage(
            WebRtcMessageEntity(
                id = UUID.randomUUID().toString(),
                peerNumber = normalizedPeer,
                body = trimmed,
                isOutgoing = true,
                status = if (isOwnNumber(normalizedPeer)) WebRtcMessageStatus.READ.name else WebRtcMessageStatus.QUEUED.name,
                isRead = true,
                timestampMillis = timestamp,
                mediaUri = mediaUri,
                mediaMimeType = if (hasMedia) mediaMimeType ?: "image/jpeg" else null,
                mediaSizeBytes = mediaSizeBytes,
                photoTimerMode = resolvedMode.name,
                disappearingTtlSeconds = effectiveTtl,
                expiresAtMillis = computeExpiresAtMillis(timestamp, effectiveTtl)
            )
        )
    }

    suspend fun deleteMessageForEveryone(messageId: String, peerNumber: String) {
        val cleanId = messageId.trim()
        val normalizedPeer = IndianVirtualNumberGenerator.normalizeToE164(peerNumber)
        if (cleanId.isBlank() || normalizedPeer.isBlank()) return
        localDataRepository.markWebRtcMessageDeletedForEveryone(cleanId)
        if (isOwnNumber(normalizedPeer)) return

        val prefs = preferencesDataStore.ensureProvisioned()
        val fromIdentity = prefs.resolveOutgoingIdentity(normalizedPeer)
        val now = System.currentTimeMillis()

        if (_callState.value.peerNumber == normalizedPeer && isP2pDataChannelOpen.value) {
            val payload = JSONObject()
                .put("type", "delete_message")
                .put("id", cleanId)
                .put("timestamp", now)
                .toString()
            if (webRtcEngine.sendDataChannelMessage(payload)) {
                return
            }
        }

        val sentWs = if (isSignalingOnline()) {
            signalingRepository.sendSignal(
                SignalingEnvelope(
                    type = "delete_message",
                    id = cleanId,
                    from = fromIdentity,
                    to = normalizedPeer,
                    timestamp = now
                )
            )
        } else {
            false
        }
        if (sentWs) return

        if (networkMonitor.checkCurrentlyOnline()) {
            signalingRepository.deleteMessageForEveryone(
                restBaseUrl = prefs.signalingRestUrl,
                request = DeleteMessageRequest(
                    messageId = cleanId,
                    fromNumber = fromIdentity,
                    toNumber = normalizedPeer,
                    timestamp = now
                )
            )
        }
    }

    private suspend fun resolveIncomingDisappearingTtl(
        normalizedPeer: String,
        incomingTtlSeconds: Long,
        prefs: AppPreferencesState
    ): Long {
        if (incomingTtlSeconds > 0L) return incomingTtlSeconds
        return localDataRepository.getEffectiveDisappearingSeconds(
            peerNumber = normalizedPeer,
            defaultSeconds = prefs.defaultDisappearingSeconds
        )
    }

    private fun computeExpiresAtMillis(timestampMillis: Long, ttlSeconds: Long): Long? {
        return if (ttlSeconds > 0L) {
            val base = if (timestampMillis > 0L) timestampMillis else System.currentTimeMillis()
            base + (ttlSeconds * 1000L)
        } else {
            null
        }
    }

    private fun saveIncomingMedia(
        base64Data: String,
        mimeType: String?,
        photoTimerMode: PhotoTimerMode = PhotoTimerMode.ALWAYS
    ): String? {
        return runCatching {
            val clean = base64Data.substringAfter("base64,", base64Data).trim()
            val bytes = Base64.decode(clean, Base64.DEFAULT)
            if (bytes.isEmpty()) return@runCatching null
            val normalizedMime = mimeType?.lowercase().orEmpty()
            val ext = resolveExtensionForMime(normalizedMime)
            val isAudio = normalizedMime.startsWith("audio/")
            val dir = when {
                photoTimerMode != PhotoTimerMode.ALWAYS -> PhoneStorageHelper.timedMediaDir(context)
                isAudio -> PhoneStorageHelper.voicemailDir(context)
                else -> PhoneStorageHelper.mediaDir(context)
            }
            val prefix = if (isAudio) "voice_rx_" else "rx_"
            val outFile = File(dir, "$prefix${UUID.randomUUID()}.$ext")
            FileOutputStream(outFile).use { fos ->
                fos.write(bytes)
                fos.flush()
            }
            Uri.fromFile(outFile).toString()
        }.getOrNull()
    }

    private fun resolveExtensionForMime(mime: String): String {
        return when {
            mime.contains("mp4") && mime.startsWith("audio/") -> "m4a"
            mime.contains("m4a") || mime.contains("aac") -> "m4a"
            mime.contains("mpeg") && mime.startsWith("audio/") -> "mp3"
            mime.contains("ogg") -> "ogg"
            mime.contains("wav") -> "wav"
            mime.contains("3gpp") -> "3gp"
            mime.contains("png") -> "png"
            mime.contains("webp") -> "webp"
            mime.contains("gif") -> "gif"
            mime.contains("pdf") -> "pdf"
            mime.contains("plain") -> "txt"
            mime.contains("csv") -> "csv"
            mime.contains("json") -> "json"
            mime.contains("zip") -> "zip"
            mime.contains("wordprocessingml") -> "docx"
            mime.contains("msword") -> "doc"
            mime.contains("spreadsheetml") -> "xlsx"
            mime.contains("ms-excel") -> "xls"
            mime.contains("presentationml") -> "pptx"
            mime.contains("ms-powerpoint") -> "ppt"
            mime.startsWith("image/") -> "jpg"
            mime.startsWith("audio/") -> "m4a"
            else -> "bin"
        }
    }

    private fun observeSignalingEvents() {
        scope.launch {
            signalingRepository.incomingEvents.collect { envelope ->
                when (envelope.type) {
                    "offer" -> {
                        val prefs = preferencesDataStore.preferencesFlow.first()
                        val normalizedFrom = IndianVirtualNumberGenerator.normalizeToE164(envelope.from)
                        if (isOwnVoipIdentity(normalizedFrom, prefs)) {
                            return@collect
                        }
                        val matchedOwnTo = rememberIncomingReplyIdentityIfOwn(normalizedFrom, envelope.to, prefs)
                        val blocked = localDataRepository.blockedNumbers.first()
                        if (normalizedFrom.isNotBlank() && blocked.any { it.normalizedNumber == normalizedFrom }) {
                            signalingRepository.sendSignal(
                                SignalingEnvelope(
                                    type = "busy",
                                    from = matchedOwnTo ?: prefs.virtualNumber,
                                    to = envelope.from
                                )
                            )
                            return@collect
                        }
                        activeCallOwnNumber = matchedOwnTo ?: prefs.virtualNumber
                        val lineLabel = resolveReceivedViaLine(envelope.to, prefs)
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
                            statusNote = if (envelope.video) "Incoming Video Call" else "Incoming VoIP Call",
                            receivedViaLine = lineLabel
                        )
                        callAudioCuePlayer.playSystemRingtone()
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
                            val prefs = preferencesDataStore.preferencesFlow.first()
                            val vmId = envelope.id.ifBlank { "vm_${UUID.randomUUID()}" }
                            val normFrom = IndianVirtualNumberGenerator.normalizeToE164(envelope.from)
                            rememberIncomingReplyIdentityIfOwn(normFrom, envelope.to, prefs)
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
                            val prefs = preferencesDataStore.preferencesFlow.first()
                            val normalizedFrom = IndianVirtualNumberGenerator.normalizeToE164(envelope.from)
                            rememberIncomingReplyIdentityIfOwn(normalizedFrom, envelope.to, prefs)
                            val msgId = envelope.id.ifBlank { UUID.randomUUID().toString() }
                            val photoMode = PhotoTimerMode.fromRaw(envelope.photoTimerMode)
                            val savedMediaUri = mediaBase64?.takeIf { it.isNotBlank() }?.let {
                                saveIncomingMedia(it, envelope.mediaMimeType, photoMode)
                            }
                            val isCurrentlyOpen = activeOpenChatPeer.isNotBlank() && activeOpenChatPeer == normalizedFrom
                            val effectiveTtl = resolveIncomingDisappearingTtl(
                                normalizedPeer = normalizedFrom,
                                incomingTtlSeconds = envelope.disappearingTtlSeconds ?: 0L,
                                prefs = prefs
                            )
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
                                    mediaMimeType = if (savedMediaUri != null) envelope.mediaMimeType ?: "image/jpeg" else null,
                                    photoTimerMode = PhotoTimerMode.fromRaw(envelope.photoTimerMode).name,
                                    disappearingTtlSeconds = effectiveTtl,
                                    expiresAtMillis = computeExpiresAtMillis(envelope.timestamp, effectiveTtl)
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
                            } else {
                                val hasMedia = !savedMediaUri.isNullOrBlank()
                                val preview = when {
                                    hasMedia && photoMode == PhotoTimerMode.ONCE -> "View-once photo"
                                    hasMedia && photoMode == PhotoTimerMode.SEC_10 -> "Timed photo (10s)"
                                    hasMedia && photoMode == PhotoTimerMode.SEC_30 -> "Timed photo (30s)"
                                    hasMedia && body.isNotBlank() -> "Photo · $body"
                                    hasMedia -> "Photo"
                                    else -> body.ifBlank { "New SMSIP message" }
                                }
                                _liveNotificationEvents.tryEmit(
                                    LiveNotificationEvent.ChatMessage(
                                        id = msgId,
                                        fromNumber = normalizedFrom,
                                        preview = preview,
                                        rawBody = body
                                    )
                                )
                            }
                        }
                    }
                    "delete_message" -> {
                        if (envelope.id.isNotBlank()) {
                            localDataRepository.markWebRtcMessageDeletedForEveryone(envelope.id)
                        }
                    }
                    "space_event", "space_message", "space_message_deleted" -> {
                        val notif = runCatching { spaceRepository.handleIncomingEnvelope(envelope) }.getOrNull()
                        if (notif != null) {
                            _liveNotificationEvents.tryEmit(notif)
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
                val fromOwn = activeCallOwnNumber.ifBlank { prefs.resolveOutgoingIdentity(currentPeer) }
                when (event) {
                    is WebRtcEngineEvent.LocalSdpReady -> {
                        signalingRepository.sendSignal(
                            SignalingEnvelope(
                                type = event.type,
                                from = fromOwn,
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
                                from = fromOwn,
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
                                "delete_message" -> {
                                    val delId = parsedJson?.optString("id").orEmpty()
                                    if (delId.isNotBlank()) {
                                        localDataRepository.markWebRtcMessageDeletedForEveryone(delId)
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
                                    val mediaBase64 = if (jsonType == "chat_message") {
                                        parsedJson?.optString("media_base64")?.takeIf { it.isNotBlank() }
                                    } else {
                                        null
                                    }
                                    val mediaMimeType = if (jsonType == "chat_message") {
                                        parsedJson?.optString("media_mime_type")?.takeIf { it.isNotBlank() }
                                    } else {
                                        null
                                    }
                                    val photoModeEnum = if (jsonType == "chat_message") {
                                        PhotoTimerMode.fromRaw(parsedJson?.optString("photo_timer_mode"))
                                    } else {
                                        PhotoTimerMode.ALWAYS
                                    }
                                    val savedMediaUri = mediaBase64?.let { saveIncomingMedia(it, mediaMimeType, photoModeEnum) }
                                    val photoMode = photoModeEnum.name
                                    val incomingTtl = if (jsonType == "chat_message") {
                                        parsedJson?.optLong("disappearing_ttl_seconds", 0L) ?: 0L
                                    } else {
                                        0L
                                    }
                                    if (msgBody.isNotBlank() || savedMediaUri != null) {
                                        val isCurrentlyOpen = activeOpenChatPeer.isNotBlank() && activeOpenChatPeer == currentPeer
                                        val effectiveTtl = resolveIncomingDisappearingTtl(currentPeer, incomingTtl, prefs)
                                        localDataRepository.saveWebRtcMessage(
                                            WebRtcMessageEntity(
                                                id = msgId,
                                                peerNumber = currentPeer,
                                                body = msgBody,
                                                isOutgoing = false,
                                                status = WebRtcMessageStatus.DELIVERED.name,
                                                isRead = isCurrentlyOpen,
                                                timestampMillis = msgTs,
                                                mediaUri = savedMediaUri,
                                                mediaMimeType = if (savedMediaUri != null) mediaMimeType ?: "image/jpeg" else null,
                                                photoTimerMode = photoMode,
                                                disappearingTtlSeconds = effectiveTtl,
                                                expiresAtMillis = computeExpiresAtMillis(msgTs, effectiveTtl)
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
                                            } else {
                                                val hasMedia = !savedMediaUri.isNullOrBlank()
                                                val preview = when {
                                                    hasMedia && photoModeEnum == PhotoTimerMode.ONCE -> "View-once photo"
                                                    hasMedia && photoModeEnum == PhotoTimerMode.SEC_10 -> "Timed photo (10s)"
                                                    hasMedia && photoModeEnum == PhotoTimerMode.SEC_30 -> "Timed photo (30s)"
                                                    hasMedia && msgBody.isNotBlank() -> "Photo · $msgBody"
                                                    hasMedia -> "Photo"
                                                    else -> msgBody.ifBlank { "New SMSIP message" }
                                                }
                                                _liveNotificationEvents.tryEmit(
                                                    LiveNotificationEvent.ChatMessage(
                                                        id = msgId,
                                                        fromNumber = currentPeer,
                                                        preview = preview,
                                                        rawBody = msgBody
                                                    )
                                                )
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
        private const val DISAPPEARING_SWEEP_INTERVAL_MS = 60_000L
        private const val MAX_P2P_DC_MEDIA_BASE64_CHARS = 48_000
    }
}
