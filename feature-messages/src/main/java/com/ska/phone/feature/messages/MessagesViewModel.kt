package com.ska.phone.feature.messages

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ska.phone.core.telecom.CallChannel
import com.ska.phone.core.telecom.ContactStorageTarget
import com.ska.phone.core.telecom.ContactsRepository
import com.ska.phone.core.telecom.DeviceContact
import com.ska.phone.core.telecom.LabeledPhoneNumber
import com.ska.phone.core.telecom.MediaCompressionHelper
import com.ska.phone.core.telecom.MmsStatusEventBus
import com.ska.phone.core.telecom.SimManager
import com.ska.phone.core.telecom.SimSlotInfo
import com.ska.phone.core.telecom.SmsEventBus
import com.ska.phone.core.telecom.SmsRepository
import android.graphics.Bitmap
import com.ska.phone.core.telecom.ContactPhoneIndex
import com.ska.phone.core.telecom.SmartMessageParser
import com.ska.phone.core.telecom.findByPhoneNumber
import com.ska.phone.core.telecom.normalizePhoneNumber
import com.ska.phone.core.telecom.phoneNumbersMatch
import com.ska.phone.core.webrtc.AppPreferencesDataStore
import com.ska.phone.core.webrtc.LinkPreviewData
import com.ska.phone.core.webrtc.LinkPreviewFetcher
import com.ska.phone.core.webrtc.LocalDataRepository
import com.ska.phone.core.webrtc.PhotoTimerMode
import com.ska.phone.core.webrtc.ScheduledMessageEntity
import com.ska.phone.core.webrtc.ScheduledMessageScheduler
import com.ska.phone.core.webrtc.ScheduledMessageStatus
import com.ska.phone.core.webrtc.SpaceRepository
import com.ska.phone.core.webrtc.WebRtcCoordinator
import com.ska.phone.core.webrtc.allNumberPairs
import com.ska.phone.core.webrtc.WebRtcMessageStatus
import com.ska.phone.core.webrtc.network.PeerAvailability
import com.ska.phone.core.webrtc.network.SignalingConnectionStatus
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.provider.Telephony
import kotlin.math.abs
import com.ska.phone.core.webrtc.PhoneStorageHelper
import com.ska.phone.core.webrtc.VoicemailAudioManager
import com.ska.phone.core.webrtc.VoicemailPlaybackState
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PendingMediaAttachment(
    val localUri: String,
    val mimeType: String,
    val sizeBytes: Int,
    val width: Int,
    val height: Int,
    val displayName: String? = null
)

data class PendingMmsFallback(
    val address: String,
    val caption: String,
    val attachment: PendingMediaAttachment,
    val reason: String
)

data class UnifiedThreadItem(
    val peerAddress: String,
    val displayName: String,
    val snippet: String,
    val timestampMillis: Long,
    val unreadCount: Int,
    val channel: CallChannel,
    val simLabel: String? = null,
    val photoUri: String? = null,
    val isSpace: Boolean = false,
    val spaceId: String? = null,
    val memberCount: Int = 0,
    val avatarTintIndex: Int = 0
)

data class UnifiedMessageItem(
    val id: String,
    val body: String,
    val timestampMillis: Long,
    val isOutgoing: Boolean,
    val channel: CallChannel,
    val status: String,
    val simLabel: String? = null,
    val mediaUri: String? = null,
    val mediaMimeType: String? = null,
    val photoTimerMode: PhotoTimerMode = PhotoTimerMode.ALWAYS,
    val photoExpired: Boolean = false,
    val expiresAtMillis: Long? = null,
    val deletedForEveryone: Boolean = false
)

data class MessagesUiState(
    val threads: List<UnifiedThreadItem> = emptyList(),
    val contacts: List<DeviceContact> = emptyList(),
    val searchQuery: String = "",
    val activePeerAddress: String = "",
    val activePeerName: String = "",
    val activePeerPhotoUri: String? = null,
    val activePeerAvailability: PeerAvailability = PeerAvailability.UNKNOWN,
    val activeMessages: List<UnifiedMessageItem> = emptyList(),
    val simSlots: List<SimSlotInfo> = emptyList(),
    val selectedSimId: Int? = null,
    val composerChannel: CallChannel = CallChannel.SIM,
    val signalingStatus: SignalingConnectionStatus = SignalingConnectionStatus.DISCONNECTED,
    val isP2pDataChannelOpen: Boolean = false,
    val hasReadSms: Boolean = false,
    val hasSendSms: Boolean = false,
    val pendingAttachment: PendingMediaAttachment? = null,
    val photoTimerMode: PhotoTimerMode = PhotoTimerMode.ALWAYS,
    val activeDisappearingSeconds: Long = 0L,
    val messageTextZoomScale: Float = 1.0f,
    val isCompressingMedia: Boolean = false,
    val isRecordingVoice: Boolean = false,
    val voiceRecordingSeconds: Int = 0,
    val voicePlaybackState: VoicemailPlaybackState = VoicemailPlaybackState(),
    val pendingFallbackBody: String? = null,
    val pendingFallbackAttachment: PendingMediaAttachment? = null,
    val pendingFallbackPhotoTimerMode: PhotoTimerMode = PhotoTimerMode.ALWAYS,
    val pendingMmsFallback: PendingMmsFallback? = null,
    val isReadOnlyThread: Boolean = false,
    val isCallableThread: Boolean = true,
    val isSelfChat: Boolean = false,
    val linkPreviews: Map<String, LinkPreviewData> = emptyMap(),
    val scheduledMessages: List<ScheduledMessageEntity> = emptyList(),
    val statusMessage: String? = null
)

@HiltViewModel
class MessagesViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val smsRepository: SmsRepository,
    private val simManager: SimManager,
    private val contactsRepository: ContactsRepository,
    private val localDataRepository: LocalDataRepository,
    private val preferencesDataStore: AppPreferencesDataStore,
    private val webRtcCoordinator: WebRtcCoordinator,
    private val linkPreviewFetcher: LinkPreviewFetcher,
    private val scheduledMessageScheduler: ScheduledMessageScheduler,
    private val spaceRepository: SpaceRepository,
    private val voicemailAudioManager: VoicemailAudioManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(MessagesUiState())
    val uiState: StateFlow<MessagesUiState> = _uiState.asStateFlow()

    private val smsThreadsFlow = MutableStateFlow<List<UnifiedThreadItem>>(emptyList())
    private val smsThreadMessagesFlow = MutableStateFlow<List<UnifiedMessageItem>>(emptyList())
    private val pendingLocalSmsFlow = MutableStateFlow<List<PendingLocalSms>>(emptyList())
    private val baseThreadsFlow = MutableStateFlow<List<UnifiedThreadItem>>(emptyList())
    private val spaceThreadsFlow = MutableStateFlow<List<UnifiedThreadItem>>(emptyList())
    private val deviceContactsFlow = MutableStateFlow<List<DeviceContact>>(emptyList())
    private val activePeerFlow = MutableStateFlow("")
    private var peerLookupJob: Job? = null
    private var voiceTimerJob: Job? = null
    private var smsObserverJob: Job? = null
    private var smsContentObserver: ContentObserver? = null
    private val requestedPreviewUrls = mutableSetOf<String>()

    init {
        registerSmsContentObserver()
        viewModelScope.launch {
            voicemailAudioManager.playbackState.collect { playback ->
                _uiState.update { it.copy(voicePlaybackState = playback) }
            }
        }
        refreshInbox()
        viewModelScope.launch {
            combine(
                spaceRepository.allSpaces,
                spaceRepository.allSpaceMessages,
                spaceRepository.allSpaceMembers
            ) { spaces, messages, members ->
                val msgsBySpace = messages.groupBy { it.spaceId }
                val membersBySpace = members.groupBy { it.spaceId }
                spaces.map { space ->
                    val sMsgs = msgsBySpace[space.spaceId].orEmpty()
                    val latest = sMsgs.maxByOrNull { it.timestampMillis }
                    val unread = sMsgs.count { !it.isOutgoing && !it.isSystemEvent && !it.isRead }
                    val memberCount = membersBySpace[space.spaceId]?.size ?: 0
                    val snippet = when {
                        latest == null -> if (space.description.isNotBlank()) space.description else "$memberCount members"
                        latest.deletedForEveryone -> "This message was deleted"
                        latest.isSystemEvent -> latest.body
                        !latest.mediaUri.isNullOrBlank() && latest.body.isNotBlank() ->
                            "${if (latest.isOutgoing) "You" else latest.senderName}: Photo · ${latest.body}"
                        !latest.mediaUri.isNullOrBlank() ->
                            "${if (latest.isOutgoing) "You" else latest.senderName}: Photo"
                        else -> "${if (latest.isOutgoing) "You" else latest.senderName.ifBlank { latest.senderNumber }}: ${latest.body}"
                    }
                    UnifiedThreadItem(
                        peerAddress = space.spaceId,
                        displayName = space.name,
                        snippet = snippet,
                        timestampMillis = latest?.timestampMillis ?: space.updatedAtMillis,
                        unreadCount = unread,
                        channel = CallChannel.VOIP,
                        photoUri = space.avatarLocalUri,
                        isSpace = true,
                        spaceId = space.spaceId,
                        memberCount = memberCount,
                        avatarTintIndex = space.avatarTintIndex
                    )
                }
            }.flowOn(Dispatchers.Default).collect { items ->
                spaceThreadsFlow.value = items
            }
        }
        viewModelScope.launch {
            combine(baseThreadsFlow, spaceThreadsFlow) { baseThreads, spaceThreads ->
                (baseThreads + spaceThreads).sortedByDescending { it.timestampMillis }
            }.flowOn(Dispatchers.Default).collect { mergedAll ->
                _uiState.update { state -> state.copy(threads = mergedAll) }
            }
        }
        viewModelScope.launch {
            localDataRepository.scheduledMessages.collect { items ->
                _uiState.update { it.copy(scheduledMessages = items) }
            }
        }
        viewModelScope.launch {
            webRtcCoordinator.isP2pDataChannelOpen.collect { open ->
                _uiState.update { it.copy(isP2pDataChannelOpen = open) }
            }
        }
        viewModelScope.launch {
            combine(
                activePeerFlow,
                preferencesDataStore.preferencesFlow,
                localDataRepository.chatDisappearingSettings
            ) { peer, prefs, overrides ->
                val effective = if (peer.isBlank()) {
                    prefs.defaultDisappearingSeconds
                } else {
                    overrides.firstOrNull { phoneNumbersMatch(it.normalizedPeerNumber, peer) }?.durationSeconds
                        ?: prefs.defaultDisappearingSeconds
                }
                prefs.messageTextZoomScale.coerceIn(1.0f, 2.0f) to effective.coerceAtLeast(0L)
            }.collect { (zoomScale, disappearingSec) ->
                _uiState.update {
                    it.copy(
                        messageTextZoomScale = zoomScale,
                        activeDisappearingSeconds = disappearingSec
                    )
                }
            }
        }
        viewModelScope.launch {
            webRtcCoordinator.peerStatusEvents.collect { (peer, availability) ->
                val active = _uiState.value.activePeerAddress
                if (active.isNotBlank() && phoneNumbersMatch(active, peer)) {
                    applyPeerAvailability(availability, notifyIfDisabled = true)
                }
            }
        }
        viewModelScope.launch {
            SmsEventBus.incomingSms.collect {
                refreshInbox()
                val active = activePeerFlow.value
                if (active.isNotBlank()) {
                    loadSmsThread(active)
                }
            }
        }
        viewModelScope.launch {
            MmsStatusEventBus.results.collect { result ->
                if (result.success) {
                    _uiState.update { it.copy(statusMessage = "MMS image sent") }
                } else {
                    _uiState.update {
                        it.copy(
                            pendingMmsFallback = PendingMmsFallback(
                                address = result.address,
                                caption = result.caption,
                                attachment = PendingMediaAttachment(
                                    localUri = result.mediaUri,
                                    mimeType = result.mimeType,
                                    sizeBytes = 0,
                                    width = 0,
                                    height = 0
                                ),
                                reason = result.errorMessage ?: "Carrier rejected the MMS image."
                            )
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            combine(
                smsThreadsFlow,
                localDataRepository.allWebRtcMessages,
                localDataRepository.virtualContacts,
                deviceContactsFlow,
                webRtcCoordinator.connectionStatus
            ) { smsThreads, webrtcMessages, virtualContacts, devContacts, status ->
                val mappedVirtualContacts = virtualContacts.map { entity ->
                    DeviceContact(
                        id = entity.id,
                        rawContactId = null,
                        firstName = entity.firstName,
                        lastName = entity.lastName,
                        displayName = entity.displayName,
                        numbers = entity.allNumberPairs(defaultLabel = "SMSIP")
                            .map { (num, lbl) -> LabeledPhoneNumber(num, lbl) },
                        email = entity.email,
                        note = entity.note,
                        storageTarget = ContactStorageTarget.VoipVirtual
                    )
                }

                val allContacts = (devContacts + mappedVirtualContacts)
                    .sortedBy { it.displayName.lowercase() }
                val callableContacts = allContacts.filter { it.numbers.isNotEmpty() }
                val contactIndex = ContactPhoneIndex(allContacts)

                val webrtcGroups = webrtcMessages.groupBy { normalizePhoneNumber(it.peerNumber) }
                val webrtcThreads = webrtcGroups.map { (_, list) ->
                    val latest = list.maxByOrNull { it.timestampMillis } ?: list.first()
                    val matched = contactIndex.find(latest.peerNumber)
                    val mode = PhotoTimerMode.fromRaw(latest.photoTimerMode)
                    val mimeLower = latest.mediaMimeType?.lowercase().orEmpty()
                    val mediaLabel = when {
                        mimeLower.startsWith("audio/") -> "Voice message"
                        !latest.mediaUri.isNullOrBlank() && !mimeLower.startsWith("image/") && mimeLower.isNotBlank() -> "File"
                        else -> "Photo"
                    }
                    val snippetText = when {
                        latest.deletedForEveryone -> "This message was deleted"
                        latest.photoExpired -> "Photo expired"
                        !latest.mediaUri.isNullOrBlank() && mode != PhotoTimerMode.ALWAYS ->
                            if (mode == PhotoTimerMode.ONCE) "View-once photo" else "Timed photo (${mode.shortBadge})"
                        !latest.mediaUri.isNullOrBlank() && latest.body.isNotBlank() -> "$mediaLabel · ${latest.body}"
                        !latest.mediaUri.isNullOrBlank() -> mediaLabel
                        else -> latest.body
                    }
                    UnifiedThreadItem(
                        peerAddress = latest.peerNumber,
                        displayName = matched?.displayName ?: latest.peerNumber,
                        snippet = snippetText,
                        timestampMillis = latest.timestampMillis,
                        unreadCount = list.count { !it.isOutgoing && !it.isRead },
                        channel = CallChannel.VOIP,
                        photoUri = matched?.photoUri
                    )
                }

                val mergedMap = linkedMapOf<String, UnifiedThreadItem>()
                (smsThreads + webrtcThreads)
                    .sortedByDescending { it.timestampMillis }
                    .forEach { item ->
                        val normKey = normalizePhoneNumber(item.peerAddress).ifBlank { item.peerAddress }
                        val matched = contactIndex.find(item.peerAddress)
                        val resolved = item.copy(
                            displayName = matched?.displayName ?: item.peerAddress,
                            photoUri = matched?.photoUri ?: item.photoUri
                        )
                        val existing = mergedMap[normKey]
                        if (existing == null || resolved.timestampMillis > existing.timestampMillis) {
                            val totalUnread = (existing?.unreadCount ?: 0) + resolved.unreadCount
                            mergedMap[normKey] = resolved.copy(unreadCount = totalUnread)
                        }
                    }

                Quadruple(mergedMap.values.toList(), status, contactIndex, callableContacts)
            }.flowOn(Dispatchers.Default).collect { (threads, status, contactIndex, callableContacts) ->
                baseThreadsFlow.value = threads
                _uiState.update { state ->
                    val activeMatched = if (state.activePeerAddress.isNotBlank()) {
                        contactIndex.find(state.activePeerAddress)
                    } else {
                        null
                    }
                    state.copy(
                        contacts = callableContacts,
                        signalingStatus = status,
                        activePeerName = if (state.activePeerAddress.isNotBlank()) {
                            activeMatched?.displayName ?: state.activePeerAddress
                        } else {
                            ""
                        },
                        activePeerPhotoUri = if (state.activePeerAddress.isNotBlank()) {
                            activeMatched?.photoUri
                        } else {
                            null
                        }
                    )
                }
            }
        }
        viewModelScope.launch {
            combine(
                activePeerFlow,
                smsThreadMessagesFlow,
                pendingLocalSmsFlow,
                localDataRepository.allWebRtcMessages
            ) { peer, smsMsgs, pendingLocal, allVoip ->
                if (peer.isBlank()) {
                    emptyList()
                } else {
                    val matchingVoip = allVoip.filter {
                        phoneNumbersMatch(it.peerNumber, peer)
                    }.map { entity ->
                        UnifiedMessageItem(
                            id = entity.id,
                            body = entity.body,
                            timestampMillis = entity.timestampMillis,
                            isOutgoing = entity.isOutgoing,
                            channel = CallChannel.VOIP,
                            status = entity.status,
                            mediaUri = entity.mediaUri,
                            mediaMimeType = entity.mediaMimeType,
                            photoTimerMode = PhotoTimerMode.fromRaw(entity.photoTimerMode),
                            photoExpired = entity.photoExpired,
                            expiresAtMillis = entity.expiresAtMillis,
                            deletedForEveryone = entity.deletedForEveryone
                        )
                    }
                    val unconfirmedLocal = pendingLocal
                        .filter { phoneNumbersMatch(it.peerAddress, peer) }
                        .filterNot { local ->
                            smsMsgs.any { dbMsg ->
                                dbMsg.isOutgoing &&
                                    dbMsg.body.trim() == local.item.body.trim() &&
                                    abs(dbMsg.timestampMillis - local.item.timestampMillis) <= 120_000L
                            }
                        }
                        .map { it.item }
                    (smsMsgs + unconfirmedLocal + matchingVoip).sortedBy { it.timestampMillis }
                }
            }.flowOn(Dispatchers.Default).collect { merged ->
                _uiState.update { it.copy(activeMessages = merged) }
                requestLinkPreviewsFor(merged)
            }
        }
    }

    private fun registerSmsContentObserver() {
        if (smsContentObserver != null) return
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                smsObserverJob?.cancel()
                smsObserverJob = viewModelScope.launch {
                    delay(200L)
                    refreshInbox()
                    val active = activePeerFlow.value
                    if (active.isNotBlank()) {
                        loadSmsThread(active)
                    }
                }
            }
        }
        val registered = runCatching {
            context.contentResolver.registerContentObserver(
                Telephony.Sms.CONTENT_URI,
                true,
                observer
            )
            true
        }.getOrDefault(false)
        if (registered) {
            smsContentObserver = observer
        }
    }

    private fun requestLinkPreviewsFor(messages: List<UnifiedMessageItem>) {
        val urlsToFetch = messages
            .flatMap { SmartMessageParser.extractUrls(it.body) }
            .map { it.value }
            .distinct()
            .filter { url ->
                synchronized(requestedPreviewUrls) {
                    requestedPreviewUrls.add(url)
                }
            }
        if (urlsToFetch.isEmpty()) return
        urlsToFetch.forEach { url ->
            viewModelScope.launch {
                val preview = linkPreviewFetcher.fetchPreview(url)
                if (preview != null) {
                    _uiState.update { state ->
                        state.copy(linkPreviews = state.linkPreviews + (url to preview))
                    }
                }
            }
        }
    }

    suspend fun loadPreviewBitmap(imageUrl: String): Bitmap? {
        return linkPreviewFetcher.fetchPreviewBitmap(imageUrl)
    }

    fun refreshInbox() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { webRtcCoordinator.syncSpaces() }
        }
        viewModelScope.launch {
            val hasRead = smsRepository.hasReadSms()
            val hasSend = smsRepository.hasSendSms()
            val sims = simManager.getActiveSimSlots()
            val devContacts = contactsRepository.getDeviceContacts()
            deviceContactsFlow.value = devContacts

            val summaries = smsRepository.getThreadSummaries()
            smsThreadsFlow.value = summaries.map { summary ->
                val matched = devContacts.findByPhoneNumber(summary.address)
                UnifiedThreadItem(
                    peerAddress = summary.address,
                    displayName = matched?.displayName ?: summary.address,
                    snippet = summary.snippet,
                    timestampMillis = summary.timestampMillis,
                    unreadCount = summary.unreadCount,
                    channel = CallChannel.SIM,
                    simLabel = simManager.getSlotLabel(sims, summary.subscriptionId),
                    photoUri = matched?.photoUri
                )
            }

            preferencesDataStore.preferencesFlow.collect { prefs ->
                _uiState.update { state ->
                    val defaultSim = state.selectedSimId?.takeIf { id -> sims.any { it.subscriptionId == id } }
                        ?: prefs.defaultSmsSimId.takeIf { id -> sims.any { it.subscriptionId == id } }
                        ?: sims.firstOrNull()?.subscriptionId
                    state.copy(
                        simSlots = sims,
                        selectedSimId = defaultSim,
                        hasReadSms = hasRead,
                        hasSendSms = hasSend
                    )
                }
                return@collect
            }
        }
    }

    fun updateSearch(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun openThread(address: String, preferredChannel: CallChannel? = null) {
        val cleaned = address.trim()
        if (cleaned.isBlank()) return
        activePeerFlow.value = cleaned
        val existingThread = _uiState.value.threads.firstOrNull {
            phoneNumbersMatch(it.peerAddress, cleaned)
        }
        val matchedContact = _uiState.value.contacts.findByPhoneNumber(cleaned)
        val isLocalSelfSim = _uiState.value.simSlots.any { slot ->
            slot.number.isNotBlank() && phoneNumbersMatch(slot.number, cleaned)
        }
        val isReadOnly = SmartMessageParser.isReadOnlySender(cleaned)
        val isCallable = SmartMessageParser.isCallableSender(cleaned)
        _uiState.update { state ->
            state.copy(
                activePeerAddress = cleaned,
                activePeerName = matchedContact?.displayName ?: existingThread?.displayName ?: cleaned,
                activePeerPhotoUri = matchedContact?.photoUri ?: existingThread?.photoUri,
                activePeerAvailability = when {
                    isLocalSelfSim -> PeerAvailability.ONLINE
                    isReadOnly -> PeerAvailability.UNREGISTERED
                    else -> PeerAvailability.CHECKING
                },
                composerChannel = when {
                    isLocalSelfSim -> CallChannel.VOIP
                    isReadOnly -> CallChannel.SIM
                    else -> preferredChannel ?: existingThread?.channel ?: state.composerChannel
                },
                photoTimerMode = PhotoTimerMode.ALWAYS,
                isReadOnlyThread = isReadOnly,
                isCallableThread = isCallable,
                isSelfChat = isLocalSelfSim
            )
        }
        peerLookupJob?.cancel()
        if (!isReadOnly) {
            peerLookupJob = viewModelScope.launch {
                val isSelf = isLocalSelfSim || webRtcCoordinator.isOwnNumber(cleaned)
                if (isSelf && phoneNumbersMatch(activePeerFlow.value, cleaned)) {
                    _uiState.update {
                        it.copy(
                            isSelfChat = true,
                            activePeerAvailability = PeerAvailability.ONLINE,
                            composerChannel = CallChannel.VOIP
                        )
                    }
                    return@launch
                }
                val availability = webRtcCoordinator.checkPeerAvailability(cleaned)
                if (phoneNumbersMatch(activePeerFlow.value, cleaned)) {
                    applyPeerAvailability(availability, notifyIfDisabled = false)
                }
            }
        }
        viewModelScope.launch {
            runCatching { localDataRepository.purgeExpiredDisappearingMessages() }
            loadSmsThread(cleaned)
            smsRepository.markThreadRead(cleaned)
            if (!isReadOnly) {
                webRtcCoordinator.setActiveOpenChatPeer(cleaned)
                webRtcCoordinator.markConversationReadAndNotify(cleaned)
            } else {
                webRtcCoordinator.setActiveOpenChatPeer("")
                localDataRepository.markWebRtcConversationRead(cleaned)
            }
        }
    }

    fun closeThread() {
        cancelVoiceRecording()
        voicemailAudioManager.stopPlayback()
        peerLookupJob?.cancel()
        peerLookupJob = null
        activePeerFlow.value = ""
        webRtcCoordinator.setActiveOpenChatPeer("")
        smsThreadMessagesFlow.value = emptyList()
        _uiState.update {
            it.copy(
                activePeerAddress = "",
                activePeerName = "",
                activePeerPhotoUri = null,
                activePeerAvailability = PeerAvailability.UNKNOWN,
                isReadOnlyThread = false,
                isCallableThread = true,
                isSelfChat = false,
                pendingAttachment = null,
                pendingFallbackBody = null,
                pendingFallbackAttachment = null,
                pendingMmsFallback = null
            )
        }
    }

    private fun applyPeerAvailability(availability: PeerAvailability, notifyIfDisabled: Boolean) {
        _uiState.update { state ->
            val disabled = availability == PeerAvailability.UNREGISTERED || availability == PeerAvailability.INACTIVE
            val nextChannel = if (disabled && state.composerChannel == CallChannel.VOIP) {
                CallChannel.SIM
            } else {
                state.composerChannel
            }
            val nextMessage = if (notifyIfDisabled && disabled) {
                if (availability == PeerAvailability.INACTIVE) {
                    "Number inactive on SMSIP — switched to SIM"
                } else {
                    "Not on SMSIP — switched to SIM"
                }
            } else {
                state.statusMessage
            }
            state.copy(
                activePeerAvailability = availability,
                composerChannel = nextChannel,
                statusMessage = nextMessage
            )
        }
    }

    private suspend fun loadSmsThread(address: String) {
        val sims = _uiState.value.simSlots
        val sms = smsRepository.getMessagesForAddress(address).map { record ->
            UnifiedMessageItem(
                id = "sms_${record.id}",
                body = record.body,
                timestampMillis = record.timestampMillis,
                isOutgoing = record.isOutgoing,
                channel = CallChannel.SIM,
                status = if (record.isOutgoing) "SENT" else "DELIVERED",
                simLabel = simManager.getSlotLabel(sims, record.subscriptionId),
                mediaUri = record.mediaUri,
                mediaMimeType = record.mediaMimeType
            )
        }
        smsThreadMessagesFlow.value = sms
        pendingLocalSmsFlow.update { current ->
            current.filterNot { local ->
                phoneNumbersMatch(local.peerAddress, address) &&
                    sms.any { dbMsg ->
                        dbMsg.isOutgoing &&
                            dbMsg.body.trim() == local.item.body.trim() &&
                            abs(dbMsg.timestampMillis - local.item.timestampMillis) <= 120_000L
                    }
            }
        }
    }

    fun selectSim(subscriptionId: Int) {
        _uiState.update { it.copy(selectedSimId = subscriptionId) }
    }

    fun selectComposerChannel(channel: CallChannel) {
        if (channel == CallChannel.VOIP) {
            val availability = _uiState.value.activePeerAvailability
            if (availability == PeerAvailability.UNREGISTERED || availability == PeerAvailability.INACTIVE) {
                return
            }
        }
        _uiState.update { it.copy(composerChannel = channel) }
    }

    fun cyclePhotoTimerMode() {
        _uiState.update { it.copy(photoTimerMode = it.photoTimerMode.nextMode()) }
    }

    fun setPhotoTimerMode(mode: PhotoTimerMode) {
        _uiState.update { it.copy(photoTimerMode = mode) }
    }

    fun updateTextZoomScale(scale: Float) {
        val clamped = scale.coerceIn(1.0f, 2.0f)
        if (kotlin.math.abs(_uiState.value.messageTextZoomScale - clamped) > 0.005f) {
            _uiState.update { it.copy(messageTextZoomScale = clamped) }
        }
    }

    fun commitTextZoomScale(scale: Float) {
        val clamped = scale.coerceIn(1.0f, 2.0f)
        _uiState.update { it.copy(messageTextZoomScale = clamped) }
        viewModelScope.launch {
            preferencesDataStore.setMessageTextZoomScale(clamped)
        }
    }

    fun consumeTimedPhoto(messageId: String) {
        if (messageId.isBlank()) return
        viewModelScope.launch {
            localDataRepository.markWebRtcPhotoExpired(messageId)
        }
    }

    fun attachImage(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isCompressingMedia = true) }
            val current = _uiState.value
            val isEphemeral = !current.isSelfChat &&
                current.composerChannel == CallChannel.VOIP &&
                current.photoTimerMode != PhotoTimerMode.ALWAYS
            val result = MediaCompressionHelper.compressAndSave(
                context = context,
                sourceUri = uri,
                maxDimension = 1280,
                maxBytes = 350_000,
                isEphemeral = isEphemeral
            )
            result.onSuccess { compressed ->
                val previous = _uiState.value.pendingAttachment?.localUri
                if (previous != null && previous != compressed.localUriString) {
                    MediaCompressionHelper.deleteLocalFileIfOwned(context, previous)
                }
                _uiState.update {
                    it.copy(
                        isCompressingMedia = false,
                        pendingAttachment = PendingMediaAttachment(
                            localUri = compressed.localUriString,
                            mimeType = compressed.mimeType,
                            sizeBytes = compressed.sizeBytes,
                            width = compressed.width,
                            height = compressed.height
                        )
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isCompressingMedia = false,
                        statusMessage = err.message ?: "Unable to prepare image"
                    )
                }
            }
        }
    }

    fun attachFile(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isCompressingMedia = true) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val resolver = context.contentResolver
                    val mimeType = resolver.getType(uri)?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
                    var displayName = "Document"
                    var reportedSize = -1L
                    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                        if (c.moveToFirst()) {
                            val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (nameIdx >= 0) {
                                c.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                            }
                            val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                            if (sizeIdx >= 0 && !c.isNull(sizeIdx)) {
                                reportedSize = c.getLong(sizeIdx)
                            }
                        }
                    }
                    val maxBytes = 600_000
                    if (reportedSize > maxBytes) {
                        throw IllegalArgumentException("File too large (max 600 KB for SMSIP)")
                    }
                    val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_").takeLast(64)
                    val isAudio = mimeType.startsWith("audio/", ignoreCase = true)
                    val targetDir = if (isAudio) {
                        PhoneStorageHelper.voicemailDir(context)
                    } else {
                        PhoneStorageHelper.mediaDir(context)
                    }
                    val outFile = File(targetDir, "file_${System.currentTimeMillis()}_$safeName")
                    var totalCopied = 0L
                    resolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(outFile).use { output ->
                            val buf = ByteArray(8192)
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                totalCopied += read
                                if (totalCopied > maxBytes) {
                                    output.close()
                                    outFile.delete()
                                    throw IllegalArgumentException("File too large (max 600 KB for SMSIP)")
                                }
                                output.write(buf, 0, read)
                            }
                            output.flush()
                        }
                    } ?: throw IllegalArgumentException("Unable to read selected file")
                    if (totalCopied <= 0L) {
                        outFile.delete()
                        throw IllegalArgumentException("Selected file is empty")
                    }
                    PendingMediaAttachment(
                        localUri = Uri.fromFile(outFile).toString(),
                        mimeType = mimeType,
                        sizeBytes = totalCopied.toInt(),
                        width = 0,
                        height = 0,
                        displayName = displayName
                    )
                }
            }
            result.onSuccess { fileAttachment ->
                val previous = _uiState.value.pendingAttachment?.localUri
                if (previous != null && previous != fileAttachment.localUri) {
                    MediaCompressionHelper.deleteLocalFileIfOwned(context, previous)
                }
                _uiState.update {
                    val smsipAllowed = it.isSelfChat || (
                        it.activePeerAvailability != PeerAvailability.UNREGISTERED &&
                            it.activePeerAvailability != PeerAvailability.INACTIVE
                        )
                    it.copy(
                        isCompressingMedia = false,
                        pendingAttachment = fileAttachment,
                        composerChannel = if (!it.isSelfChat && !fileAttachment.mimeType.startsWith("image/") && smsipAllowed) {
                            CallChannel.VOIP
                        } else {
                            it.composerChannel
                        }
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isCompressingMedia = false,
                        statusMessage = err.message ?: "Unable to attach file"
                    )
                }
            }
        }
    }

    fun startVoiceRecording() {
        val state = _uiState.value
        if (state.isRecordingVoice) return
        val smsipAllowed = state.isSelfChat || (
            state.activePeerAvailability != PeerAvailability.UNREGISTERED &&
                state.activePeerAvailability != PeerAvailability.INACTIVE
            )
        if (!smsipAllowed) {
            _uiState.update { it.copy(statusMessage = "Voice messages work on SMSIP chats") }
            return
        }
        val outFile = voicemailAudioManager.createTempRecordingFile(prefix = "msg_voice")
        val res = voicemailAudioManager.startRecording(outFile)
        res.onSuccess {
            voiceTimerJob?.cancel()
            _uiState.update { it.copy(isRecordingVoice = true, voiceRecordingSeconds = 0) }
            voiceTimerJob = viewModelScope.launch {
                while (true) {
                    delay(1000L)
                    val next = _uiState.value.voiceRecordingSeconds + 1
                    _uiState.update { it.copy(voiceRecordingSeconds = next) }
                    if (next >= 120) {
                        stopAndSendVoiceNote()
                        break
                    }
                }
            }
        }.onFailure {
            _uiState.update { it.copy(statusMessage = "Unable to start microphone recording") }
        }
    }

    fun cancelVoiceRecording() {
        voiceTimerJob?.cancel()
        voiceTimerJob = null
        if (_uiState.value.isRecordingVoice) {
            voicemailAudioManager.cancelRecording()
            _uiState.update { it.copy(isRecordingVoice = false, voiceRecordingSeconds = 0) }
        }
    }

    fun stopAndSendVoiceNote() {
        voiceTimerJob?.cancel()
        voiceTimerJob = null
        if (!_uiState.value.isRecordingVoice) return
        val recorded = voicemailAudioManager.stopRecording()
        _uiState.update { it.copy(isRecordingVoice = false, voiceRecordingSeconds = 0) }
        if (recorded == null) {
            _uiState.update { it.copy(statusMessage = "Recording too short") }
            return
        }
        val sizeBytes = recorded.file.length().toInt()
        if (sizeBytes > 600_000) {
            runCatching { recorded.file.delete() }
            _uiState.update { it.copy(statusMessage = "Voice note too large (max 600 KB)") }
            return
        }
        val peer = _uiState.value.activePeerAddress
        if (peer.isBlank()) {
            runCatching { recorded.file.delete() }
            return
        }
        val attachment = PendingMediaAttachment(
            localUri = Uri.fromFile(recorded.file).toString(),
            mimeType = "audio/mp4",
            sizeBytes = sizeBytes,
            width = 0,
            height = 0,
            displayName = "Voice note (${formatVoiceDuration(recorded.durationSeconds)})"
        )
        val isSelf = _uiState.value.isSelfChat
        if (isSelf) {
            sendViaSmsip(peer, "", attachment, PhotoTimerMode.ALWAYS, isSelfChat = true)
            return
        }
        _uiState.update { it.copy(composerChannel = CallChannel.VOIP) }
        if (!webRtcCoordinator.isSignalingOnline() && !webRtcCoordinator.isP2pDataChannelOpen.value) {
            viewModelScope.launch {
                webRtcCoordinator.queueVoipMessage(
                    peerNumber = peer,
                    body = "",
                    mediaUri = attachment.localUri,
                    mediaMimeType = attachment.mimeType,
                    mediaSizeBytes = attachment.sizeBytes,
                    photoTimerMode = PhotoTimerMode.ALWAYS
                )
                _uiState.update { it.copy(statusMessage = "Voice note queued for SMSIP") }
            }
            return
        }
        sendViaSmsip(peer, "", attachment, PhotoTimerMode.ALWAYS)
    }

    fun toggleVoicePlayback(uriOrPath: String) {
        val raw = uriOrPath.trim()
        if (raw.isBlank()) return
        val path = if (raw.startsWith("file://", ignoreCase = true)) {
            Uri.parse(raw).path.orEmpty()
        } else {
            raw
        }
        if (path.isNotBlank()) {
            voicemailAudioManager.togglePlayback(path)
        }
    }

    private fun formatVoiceDuration(seconds: Int): String {
        val m = seconds / 60
        val s = seconds % 60
        return String.format("%d:%02d", m, s)
    }

    fun clearAttachment() {
        val previous = _uiState.value.pendingAttachment?.localUri
        _uiState.update { it.copy(pendingAttachment = null) }
        if (previous != null) {
            MediaCompressionHelper.deleteLocalFileIfOwned(context, previous)
        }
    }

    fun sendMessage(body: String) {
        val trimmed = body.trim()
        val peer = _uiState.value.activePeerAddress
        val attachment = _uiState.value.pendingAttachment
        if ((trimmed.isEmpty() && attachment == null) || peer.isBlank()) return
        if (_uiState.value.isReadOnlyThread || SmartMessageParser.isReadOnlySender(peer)) {
            _uiState.update { it.copy(statusMessage = "You can't reply to this sender") }
            return
        }

        val isSelf = _uiState.value.isSelfChat
        val isImageAttachment = attachment == null || attachment.mimeType.startsWith("image/", ignoreCase = true)
        val selectedTimerMode = if (!isSelf && attachment != null && isImageAttachment) {
            _uiState.value.photoTimerMode
        } else {
            PhotoTimerMode.ALWAYS
        }
        _uiState.update {
            it.copy(
                pendingAttachment = null,
                photoTimerMode = if (attachment != null) PhotoTimerMode.ALWAYS else it.photoTimerMode
            )
        }

        if (isSelf) {
            sendViaSmsip(peer, trimmed, attachment, PhotoTimerMode.ALWAYS, isSelfChat = true)
            return
        }

        if (_uiState.value.composerChannel == CallChannel.VOIP) {
            val availability = _uiState.value.activePeerAvailability
            if (availability == PeerAvailability.UNREGISTERED || availability == PeerAvailability.INACTIVE) {
                applyPeerAvailability(availability, notifyIfDisabled = true)
                _uiState.update { it.copy(pendingAttachment = attachment, photoTimerMode = selectedTimerMode) }
                return
            }
            if (!webRtcCoordinator.isSignalingOnline() && !webRtcCoordinator.isP2pDataChannelOpen.value) {
                _uiState.update {
                    it.copy(
                        pendingFallbackBody = trimmed,
                        pendingFallbackAttachment = attachment,
                        pendingFallbackPhotoTimerMode = selectedTimerMode
                    )
                }
                return
            }
            sendViaSmsip(peer, trimmed, attachment, selectedTimerMode)
        } else if (attachment != null && !isImageAttachment) {
            _uiState.update {
                it.copy(
                    pendingMmsFallback = PendingMmsFallback(
                        address = peer,
                        caption = trimmed,
                        attachment = attachment,
                        reason = "Files and voice notes can be sent via SMSIP or shared using another app."
                    )
                )
            }
        } else if (attachment != null) {
            sendViaMms(peer, trimmed, attachment)
        } else {
            sendViaSim(peer, trimmed)
        }
    }

    private fun sendViaSmsip(
        peer: String,
        body: String,
        attachment: PendingMediaAttachment?,
        photoTimerMode: PhotoTimerMode = PhotoTimerMode.ALWAYS,
        isSelfChat: Boolean = false
    ) {
        viewModelScope.launch {
            val isImage = attachment == null || attachment.mimeType.startsWith("image/", ignoreCase = true)
            val resolvedAttachment = if (attachment != null && isImage) {
                val relocated = if (photoTimerMode != PhotoTimerMode.ALWAYS) {
                    MediaCompressionHelper.moveFileToTimedCache(context, attachment.localUri)
                } else {
                    MediaCompressionHelper.moveFileToMediaImages(context, attachment.localUri)
                }
                if (relocated != null) attachment.copy(localUri = relocated) else attachment
            } else {
                attachment
            }
            val base64 = if (isSelfChat) {
                null
            } else {
                resolvedAttachment?.let { MediaCompressionHelper.encodeFileToBase64(it.localUri) }
            }
            val result = webRtcCoordinator.sendVoipMessage(
                peerNumber = peer,
                body = body,
                mediaUri = resolvedAttachment?.localUri,
                mediaBase64 = base64,
                mediaMimeType = resolvedAttachment?.mimeType,
                mediaSizeBytes = resolvedAttachment?.sizeBytes ?: 0,
                photoTimerMode = photoTimerMode
            )
            if (isSelfChat) return@launch
            result.peerAvailability?.let { availability ->
                if (availability == PeerAvailability.UNREGISTERED || availability == PeerAvailability.INACTIVE) {
                    applyPeerAvailability(availability, notifyIfDisabled = true)
                    return@launch
                }
            }
            val sentLabel = when {
                attachment == null -> null
                attachment.mimeType.startsWith("audio/", ignoreCase = true) -> "Voice note sent via SMSIP"
                attachment.mimeType.startsWith("image/", ignoreCase = true) -> "Photo sent via SMSIP"
                else -> "File sent via SMSIP"
            }
            _uiState.update {
                it.copy(
                    statusMessage = when (result.status) {
                        WebRtcMessageStatus.QUEUED -> if (!webRtcCoordinator.isInternetAvailable()) {
                            "No internet — message queued"
                        } else {
                            "Recipient offline — message queued"
                        }
                        WebRtcMessageStatus.FAILED -> "Failed to send message"
                        else -> sentLabel
                    }
                )
            }
        }
    }

    private fun sendViaMms(peer: String, caption: String, attachment: PendingMediaAttachment) {
        val simId = _uiState.value.selectedSimId
        viewModelScope.launch {
            val result = smsRepository.sendMmsImage(
                address = peer,
                caption = caption,
                imageUriString = attachment.localUri,
                mimeType = attachment.mimeType,
                subscriptionId = simId
            )
            result.onSuccess {
                _uiState.update { it.copy(statusMessage = "Sending MMS via carrier...") }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        pendingMmsFallback = PendingMmsFallback(
                            address = peer,
                            caption = caption,
                            attachment = attachment,
                            reason = err.message ?: "Carrier MMS is unavailable on this device or SIM."
                        )
                    )
                }
            }
        }
    }

    fun confirmFallbackUseSim() {
        val body = _uiState.value.pendingFallbackBody ?: ""
        val attachment = _uiState.value.pendingFallbackAttachment
        val peer = _uiState.value.activePeerAddress
        _uiState.update { it.copy(pendingFallbackBody = null, pendingFallbackAttachment = null) }
        if (attachment != null) {
            sendViaMms(peer, body, attachment)
        } else {
            sendViaSim(peer, body)
        }
    }

    fun confirmFallbackQueueVoip() {
        val body = _uiState.value.pendingFallbackBody ?: ""
        val attachment = _uiState.value.pendingFallbackAttachment
        val timerMode = _uiState.value.pendingFallbackPhotoTimerMode
        val peer = _uiState.value.activePeerAddress
        _uiState.update {
            it.copy(
                pendingFallbackBody = null,
                pendingFallbackAttachment = null,
                pendingFallbackPhotoTimerMode = PhotoTimerMode.ALWAYS
            )
        }
        viewModelScope.launch {
            webRtcCoordinator.queueVoipMessage(
                peerNumber = peer,
                body = body,
                mediaUri = attachment?.localUri,
                mediaMimeType = attachment?.mimeType,
                mediaSizeBytes = attachment?.sizeBytes ?: 0,
                photoTimerMode = if (attachment != null) timerMode else PhotoTimerMode.ALWAYS
            )
            _uiState.update { it.copy(statusMessage = "Queued for SMSIP") }
        }
    }

    fun dismissFallback() {
        _uiState.update {
            it.copy(
                pendingFallbackBody = null,
                pendingFallbackAttachment = null,
                pendingFallbackPhotoTimerMode = PhotoTimerMode.ALWAYS
            )
        }
    }

    fun createMmsFallbackIntent(): Intent? {
        val fallback = _uiState.value.pendingMmsFallback ?: return null
        return smsRepository.createSystemMmsShareIntent(
            address = fallback.address,
            caption = fallback.caption,
            imageUriString = fallback.attachment.localUri,
            mimeType = fallback.attachment.mimeType
        )
    }

    fun sendMmsFallbackViaSmsip() {
        val fallback = _uiState.value.pendingMmsFallback ?: return
        val timerMode = _uiState.value.photoTimerMode
        _uiState.update {
            it.copy(
                pendingMmsFallback = null,
                composerChannel = CallChannel.VOIP,
                photoTimerMode = PhotoTimerMode.ALWAYS
            )
        }
        if (webRtcCoordinator.isSignalingOnline() || webRtcCoordinator.isP2pDataChannelOpen.value) {
            sendViaSmsip(fallback.address, fallback.caption, fallback.attachment, timerMode)
        } else {
            viewModelScope.launch {
                webRtcCoordinator.queueVoipMessage(
                    peerNumber = fallback.address,
                    body = fallback.caption,
                    mediaUri = fallback.attachment.localUri,
                    mediaMimeType = fallback.attachment.mimeType,
                    mediaSizeBytes = fallback.attachment.sizeBytes,
                    photoTimerMode = timerMode
                )
                _uiState.update { it.copy(statusMessage = "Photo queued for SMSIP") }
            }
        }
    }

    fun dismissMmsFallback() {
        _uiState.update { it.copy(pendingMmsFallback = null) }
    }

    private fun sendViaSim(peer: String, body: String) {
        val simId = _uiState.value.selectedSimId
        val simLabel = simManager.getSlotLabel(_uiState.value.simSlots, simId)
        val localId = "local_sms_${UUID.randomUUID()}"
        val optimistic = PendingLocalSms(
            peerAddress = peer,
            item = UnifiedMessageItem(
                id = localId,
                body = body,
                timestampMillis = System.currentTimeMillis(),
                isOutgoing = true,
                channel = CallChannel.SIM,
                status = "SENDING",
                simLabel = simLabel
            )
        )
        pendingLocalSmsFlow.update { it + optimistic }
        viewModelScope.launch {
            val result = smsRepository.sendSms(peer, body, simId)
            result.onSuccess {
                pendingLocalSmsFlow.update { list ->
                    list.map { entry ->
                        if (entry.item.id == localId) entry.copy(item = entry.item.copy(status = "SENT")) else entry
                    }
                }
                _uiState.update { it.copy(statusMessage = "SMS sent") }
                loadSmsThread(peer)
                refreshInbox()
                listOf(500L, 1500L, 3000L).forEach { waitMs ->
                    delay(waitMs)
                    if (pendingLocalSmsFlow.value.none { it.item.id == localId }) return@launch
                    if (phoneNumbersMatch(activePeerFlow.value, peer)) {
                        loadSmsThread(peer)
                    }
                    refreshInbox()
                }
            }.onFailure { err ->
                pendingLocalSmsFlow.update { list -> list.filterNot { it.item.id == localId } }
                _uiState.update { it.copy(statusMessage = err.message ?: "Unable to send SMS") }
            }
        }
    }

    fun deleteMessage(item: UnifiedMessageItem, deleteForEveryone: Boolean = false) {
        val peer = _uiState.value.activePeerAddress
        viewModelScope.launch {
            if (item.id.startsWith("local_sms_")) {
                pendingLocalSmsFlow.update { list -> list.filterNot { it.item.id == item.id } }
                _uiState.update { it.copy(statusMessage = "Message deleted") }
                return@launch
            }
            if (item.channel == CallChannel.VOIP) {
                if (deleteForEveryone && item.isOutgoing && !item.deletedForEveryone && peer.isNotBlank()) {
                    val isSelf = _uiState.value.isSelfChat || webRtcCoordinator.isOwnNumber(peer)
                    webRtcCoordinator.deleteMessageForEveryone(item.id, peer)
                    _uiState.update {
                        it.copy(statusMessage = if (isSelf) "Message deleted" else "Message deleted for everyone")
                    }
                    refreshInbox()
                    return@launch
                } else {
                    localDataRepository.deleteWebRtcMessage(item.id)
                }
            } else {
                val rawId = item.id.removePrefix("sms_")
                smsRepository.deleteMessage(rawId)
                if (peer.isNotBlank()) {
                    loadSmsThread(peer)
                }
            }
            refreshInbox()
            _uiState.update { it.copy(statusMessage = "Message deleted") }
        }
    }

    fun deleteMessages(items: List<UnifiedMessageItem>, deleteForEveryone: Boolean = false) {
        if (items.isEmpty()) return
        val peer = _uiState.value.activePeerAddress
        viewModelScope.launch {
            val isSelf = _uiState.value.isSelfChat || webRtcCoordinator.isOwnNumber(peer)
            var deletedSms = false
            var deletedAny = false
            items.forEach { item ->
                if (item.id.startsWith("local_sms_")) {
                    pendingLocalSmsFlow.update { list -> list.filterNot { it.item.id == item.id } }
                    deletedAny = true
                } else if (item.channel == CallChannel.VOIP) {
                    if (deleteForEveryone && item.isOutgoing && !item.deletedForEveryone && peer.isNotBlank()) {
                        webRtcCoordinator.deleteMessageForEveryone(item.id, peer)
                    } else {
                        localDataRepository.deleteWebRtcMessage(item.id)
                    }
                    deletedAny = true
                } else {
                    val rawId = item.id.removePrefix("sms_")
                    smsRepository.deleteMessage(rawId)
                    deletedSms = true
                    deletedAny = true
                }
            }
            if (deletedSms && peer.isNotBlank()) {
                loadSmsThread(peer)
            }
            if (deletedAny) {
                refreshInbox()
                val label = when {
                    items.size == 1 && deleteForEveryone && !isSelf -> "Message deleted for everyone"
                    items.size == 1 -> "Message deleted"
                    deleteForEveryone && !isSelf -> "${items.size} messages deleted for everyone"
                    else -> "${items.size} messages deleted"
                }
                _uiState.update { it.copy(statusMessage = label) }
            }
        }
    }

    fun forwardMessages(payloads: List<ForwardMessagePayload>, target: UnifiedThreadItem) {
        if (payloads.isEmpty()) return
        val targetName = target.displayName.ifBlank { target.peerAddress }
        viewModelScope.launch(Dispatchers.IO) {
            var sentCount = 0
            var skippedMediaCount = 0
            var lastError: String? = null

            if (target.isSpace && !target.spaceId.isNullOrBlank()) {
                val spaceId = target.spaceId
                payloads.forEach { payload ->
                    if (payload.body.isBlank() && payload.mediaUri.isNullOrBlank()) return@forEach
                    val result = spaceRepository.sendMessage(
                        spaceId = spaceId,
                        body = payload.body,
                        mediaUri = payload.mediaUri,
                        mediaMimeType = payload.mediaMimeType,
                        mediaSizeBytes = payload.mediaSizeBytes
                    )
                    result.onSuccess {
                        sentCount += 1
                    }.onFailure { err ->
                        lastError = err.message ?: "Failed to forward message"
                    }
                }
            } else if (target.channel == CallChannel.VOIP) {
                val isSelfTarget = webRtcCoordinator.isOwnNumber(target.peerAddress)
                payloads.forEach { payload ->
                    if (payload.body.isBlank() && payload.mediaUri.isNullOrBlank()) return@forEach
                    val base64 = if (isSelfTarget || payload.mediaUri.isNullOrBlank()) {
                        null
                    } else {
                        MediaCompressionHelper.encodeFileToBase64(payload.mediaUri)
                    }
                    if (!payload.mediaUri.isNullOrBlank() && !isSelfTarget && base64.isNullOrBlank() && payload.body.isBlank()) {
                        lastError = "Attachment unavailable to forward"
                        return@forEach
                    }
                    val result = webRtcCoordinator.sendVoipMessage(
                        peerNumber = target.peerAddress,
                        body = payload.body,
                        mediaUri = payload.mediaUri?.takeIf { isSelfTarget || !base64.isNullOrBlank() },
                        mediaBase64 = base64,
                        mediaMimeType = payload.mediaMimeType?.takeIf { isSelfTarget || !base64.isNullOrBlank() },
                        mediaSizeBytes = if (isSelfTarget || !base64.isNullOrBlank()) payload.mediaSizeBytes else 0,
                        photoTimerMode = PhotoTimerMode.ALWAYS
                    )
                    if (result.status == WebRtcMessageStatus.FAILED) {
                        lastError = "Failed to forward message"
                    } else {
                        sentCount += 1
                    }
                }
            } else {
                val simId = _uiState.value.selectedSimId
                payloads.forEach { payload ->
                    if (!payload.mediaUri.isNullOrBlank() && payload.body.isBlank()) {
                        skippedMediaCount += 1
                        return@forEach
                    }
                    if (!payload.mediaUri.isNullOrBlank()) {
                        skippedMediaCount += 1
                    }
                    if (payload.body.isNotBlank()) {
                        smsRepository.sendSms(target.peerAddress, payload.body, simId)
                            .onSuccess { sentCount += 1 }
                            .onFailure { err -> lastError = err.message ?: "Unable to send SMS" }
                    }
                }
                if (phoneNumbersMatch(activePeerFlow.value, target.peerAddress)) {
                    loadSmsThread(target.peerAddress)
                }
            }

            refreshInbox()
            val message = when {
                sentCount == 0 && skippedMediaCount > 0 ->
                    "Plain SMS supports text only. Choose an SMSIP chat or Space for media."
                sentCount == 0 ->
                    lastError ?: "Couldn't forward message"
                skippedMediaCount > 0 ->
                    "Forwarded $sentCount text message(s) to $targetName · skipped $skippedMediaCount attachment(s)"
                sentCount < payloads.size ->
                    "Forwarded $sentCount of ${payloads.size} to $targetName"
                else ->
                    "Forwarded to $targetName"
            }
            _uiState.update { it.copy(statusMessage = message) }
        }
    }

    fun deleteThread(thread: UnifiedThreadItem) {
        viewModelScope.launch {
            if (thread.channel == CallChannel.VOIP) {
                localDataRepository.deleteWebRtcConversation(thread.peerAddress)
            } else {
                smsRepository.deleteThread(thread.peerAddress)
                localDataRepository.deleteWebRtcConversation(thread.peerAddress)
            }
            if (phoneNumbersMatch(_uiState.value.activePeerAddress, thread.peerAddress)) {
                closeThread()
            }
            refreshInbox()
            _uiState.update { it.copy(statusMessage = "Conversation deleted") }
        }
    }

    fun scheduleMessage(body: String, scheduledAtMillis: Long) {
        val trimmed = body.trim()
        val peer = _uiState.value.activePeerAddress
        val peerName = _uiState.value.activePeerName.ifBlank { peer }
        if (trimmed.isEmpty() || peer.isBlank()) return
        if (_uiState.value.isReadOnlyThread || SmartMessageParser.isReadOnlySender(peer)) {
            _uiState.update { it.copy(statusMessage = "You can't schedule messages to this sender") }
            return
        }
        val channel = _uiState.value.composerChannel
        val simId = if (channel == CallChannel.SIM) _uiState.value.selectedSimId else null
        val id = "sched_${UUID.randomUUID()}"
        val entity = ScheduledMessageEntity(
            id = id,
            peerAddress = peer,
            peerName = peerName,
            body = trimmed,
            channel = channel.name,
            simSubscriptionId = simId,
            scheduledAtMillis = scheduledAtMillis,
            status = ScheduledMessageStatus.SCHEDULED.name
        )
        viewModelScope.launch {
            localDataRepository.saveScheduledMessage(entity)
            scheduledMessageScheduler.schedule(id, scheduledAtMillis)
            _uiState.update {
                it.copy(
                    statusMessage = "Message scheduled via ${if (channel == CallChannel.VOIP) "SMSIP" else "SIM SMS"}"
                )
            }
        }
    }

    fun rescheduleMessage(id: String, newTimeMillis: Long) {
        viewModelScope.launch {
            val existing = localDataRepository.getScheduledMessageById(id) ?: return@launch
            val updated = existing.copy(
                scheduledAtMillis = newTimeMillis,
                status = ScheduledMessageStatus.SCHEDULED.name,
                errorMessage = null
            )
            localDataRepository.saveScheduledMessage(updated)
            scheduledMessageScheduler.schedule(id, newTimeMillis)
            _uiState.update { it.copy(statusMessage = "Message rescheduled") }
        }
    }

    fun cancelScheduledMessage(id: String) {
        viewModelScope.launch {
            scheduledMessageScheduler.cancel(id)
            localDataRepository.updateScheduledMessageStatus(id, ScheduledMessageStatus.CANCELLED)
            _uiState.update { it.copy(statusMessage = "Scheduled message cancelled") }
        }
    }

    fun deleteScheduledMessage(id: String) {
        viewModelScope.launch {
            scheduledMessageScheduler.cancel(id)
            localDataRepository.deleteScheduledMessage(id)
            _uiState.update { it.copy(statusMessage = "Removed from queue") }
        }
    }

    fun sendScheduledMessageNow(id: String) {
        viewModelScope.launch {
            val item = localDataRepository.getScheduledMessageById(id) ?: return@launch
            scheduledMessageScheduler.cancel(id)
            val isVoip = item.channel.equals(CallChannel.VOIP.name, ignoreCase = true)
            if (isVoip) {
                val res = webRtcCoordinator.sendVoipMessage(peerNumber = item.peerAddress, body = item.body)
                if (res.status == WebRtcMessageStatus.FAILED) {
                    localDataRepository.updateScheduledMessageStatus(
                        id,
                        ScheduledMessageStatus.FAILED,
                        "Failed to send via SMSIP"
                    )
                    _uiState.update { it.copy(statusMessage = "Failed to send via SMSIP") }
                } else {
                    localDataRepository.updateScheduledMessageStatus(id, ScheduledMessageStatus.SENT)
                    _uiState.update { it.copy(statusMessage = "Sent via SMSIP") }
                }
            } else {
                val res = smsRepository.sendSms(item.peerAddress, item.body, item.simSubscriptionId)
                res.onSuccess {
                    localDataRepository.updateScheduledMessageStatus(id, ScheduledMessageStatus.SENT)
                    if (phoneNumbersMatch(_uiState.value.activePeerAddress, item.peerAddress)) {
                        loadSmsThread(item.peerAddress)
                    }
                    refreshInbox()
                    _uiState.update { it.copy(statusMessage = "Sent via SIM SMS") }
                }.onFailure { err ->
                    localDataRepository.updateScheduledMessageStatus(
                        id,
                        ScheduledMessageStatus.FAILED,
                        err.message ?: "Unable to send SMS"
                    )
                    _uiState.update { it.copy(statusMessage = err.message ?: "Unable to send SMS") }
                }
            }
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    override fun onCleared() {
        smsObserverJob?.cancel()
        smsContentObserver?.let { observer ->
            runCatching { context.contentResolver.unregisterContentObserver(observer) }
        }
        smsContentObserver = null
        cancelVoiceRecording()
        voicemailAudioManager.stopPlayback()
        webRtcCoordinator.setActiveOpenChatPeer("")
        super.onCleared()
    }

    private data class PendingLocalSms(
        val peerAddress: String,
        val item: UnifiedMessageItem
    )

    private data class Quadruple<A, B, C, D>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D
    )
}
