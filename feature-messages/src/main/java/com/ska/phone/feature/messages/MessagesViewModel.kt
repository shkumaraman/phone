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
import com.ska.phone.core.telecom.normalizePhoneNumber
import com.ska.phone.core.webrtc.AppPreferencesDataStore
import com.ska.phone.core.webrtc.LocalDataRepository
import com.ska.phone.core.webrtc.WebRtcCoordinator
import com.ska.phone.core.webrtc.WebRtcMessageStatus
import com.ska.phone.core.webrtc.network.SignalingConnectionStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PendingMediaAttachment(
    val localUri: String,
    val mimeType: String,
    val sizeBytes: Int,
    val width: Int,
    val height: Int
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
    val simLabel: String? = null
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
    val mediaMimeType: String? = null
)

data class MessagesUiState(
    val threads: List<UnifiedThreadItem> = emptyList(),
    val contacts: List<DeviceContact> = emptyList(),
    val searchQuery: String = "",
    val activePeerAddress: String = "",
    val activePeerName: String = "",
    val activeMessages: List<UnifiedMessageItem> = emptyList(),
    val simSlots: List<SimSlotInfo> = emptyList(),
    val selectedSimId: Int? = null,
    val composerChannel: CallChannel = CallChannel.SIM,
    val signalingStatus: SignalingConnectionStatus = SignalingConnectionStatus.DISCONNECTED,
    val hasReadSms: Boolean = false,
    val hasSendSms: Boolean = false,
    val pendingAttachment: PendingMediaAttachment? = null,
    val isCompressingMedia: Boolean = false,
    val pendingFallbackBody: String? = null,
    val pendingFallbackAttachment: PendingMediaAttachment? = null,
    val pendingMmsFallback: PendingMmsFallback? = null,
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
    private val webRtcCoordinator: WebRtcCoordinator
) : ViewModel() {

    private val _uiState = MutableStateFlow(MessagesUiState())
    val uiState: StateFlow<MessagesUiState> = _uiState.asStateFlow()

    private val smsThreadsFlow = MutableStateFlow<List<UnifiedThreadItem>>(emptyList())
    private val smsThreadMessagesFlow = MutableStateFlow<List<UnifiedMessageItem>>(emptyList())
    private val deviceContactsFlow = MutableStateFlow<List<DeviceContact>>(emptyList())
    private val contactNameMap = MutableStateFlow<Map<String, String>>(emptyMap())
    private val activePeerFlow = MutableStateFlow("")

    init {
        refreshInbox()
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
                contactNameMap,
                webRtcCoordinator.connectionStatus
            ) { smsThreads, webrtcMessages, virtualContacts, devNames, status ->
                val virtNameMap = virtualContacts.associate { normalizePhoneNumber(it.phoneNumber) to it.displayName }
                val allNames = devNames + virtNameMap

                val webrtcGroups = webrtcMessages.groupBy { normalizePhoneNumber(it.peerNumber) }
                val webrtcThreads = webrtcGroups.map { (_, list) ->
                    val latest = list.maxByOrNull { it.timestampMillis } ?: list.first()
                    val display = resolveName(latest.peerNumber, allNames)
                    val snippetText = when {
                        !latest.mediaUri.isNullOrBlank() && latest.body.isNotBlank() -> "Photo · ${latest.body}"
                        !latest.mediaUri.isNullOrBlank() -> "Photo"
                        else -> latest.body
                    }
                    UnifiedThreadItem(
                        peerAddress = latest.peerNumber,
                        displayName = display,
                        snippet = snippetText,
                        timestampMillis = latest.timestampMillis,
                        unreadCount = list.count { !it.isOutgoing && !it.isRead },
                        channel = CallChannel.VOIP
                    )
                }

                val mergedMap = linkedMapOf<String, UnifiedThreadItem>()
                (smsThreads + webrtcThreads)
                    .sortedByDescending { it.timestampMillis }
                    .forEach { item ->
                        val normKey = normalizePhoneNumber(item.peerAddress).ifBlank { item.peerAddress }
                        val resolved = item.copy(displayName = resolveName(item.peerAddress, allNames))
                        val existing = mergedMap[normKey]
                        if (existing == null || resolved.timestampMillis > existing.timestampMillis) {
                            val totalUnread = (existing?.unreadCount ?: 0) + resolved.unreadCount
                            mergedMap[normKey] = resolved.copy(unreadCount = totalUnread)
                        }
                    }

                val mappedVirtualContacts = virtualContacts.map { entity ->
                    DeviceContact(
                        id = entity.id,
                        rawContactId = null,
                        firstName = entity.firstName,
                        lastName = entity.lastName,
                        displayName = entity.displayName,
                        numbers = listOf(LabeledPhoneNumber(entity.phoneNumber, "SMSIP")),
                        email = entity.email,
                        note = entity.note,
                        storageTarget = ContactStorageTarget.VoipVirtual
                    )
                }

                val mergedContacts = (deviceContactsFlow.value + mappedVirtualContacts)
                    .filter { it.numbers.isNotEmpty() }
                    .sortedBy { it.displayName.lowercase() }

                Quadruple(mergedMap.values.toList(), status, allNames, mergedContacts)
            }.collect { (threads, status, allNames, mergedContacts) ->
                _uiState.update { state ->
                    val updatedPeerName = if (state.activePeerAddress.isNotBlank()) {
                        resolveName(state.activePeerAddress, allNames)
                    } else {
                        state.activePeerName
                    }
                    state.copy(
                        threads = threads,
                        contacts = mergedContacts,
                        signalingStatus = status,
                        activePeerName = updatedPeerName
                    )
                }
            }
        }
        viewModelScope.launch {
            combine(
                activePeerFlow,
                smsThreadMessagesFlow,
                localDataRepository.allWebRtcMessages
            ) { peer, smsMsgs, allVoip ->
                if (peer.isBlank()) {
                    emptyList()
                } else {
                    val norm = normalizePhoneNumber(peer)
                    val matchingVoip = allVoip.filter {
                        val vn = normalizePhoneNumber(it.peerNumber)
                        vn == norm || (norm.length >= 7 && vn.endsWith(norm.takeLast(10)))
                    }.map { entity ->
                        UnifiedMessageItem(
                            id = entity.id,
                            body = entity.body,
                            timestampMillis = entity.timestampMillis,
                            isOutgoing = entity.isOutgoing,
                            channel = CallChannel.VOIP,
                            status = entity.status,
                            mediaUri = entity.mediaUri,
                            mediaMimeType = entity.mediaMimeType
                        )
                    }
                    (smsMsgs + matchingVoip).sortedBy { it.timestampMillis }
                }
            }.collect { merged ->
                _uiState.update { it.copy(activeMessages = merged) }
            }
        }
    }

    fun refreshInbox() {
        viewModelScope.launch {
            val hasRead = smsRepository.hasReadSms()
            val hasSend = smsRepository.hasSendSms()
            val sims = simManager.getActiveSimSlots()
            val devContacts = contactsRepository.getDeviceContacts()
            deviceContactsFlow.value = devContacts
            val nameMap = mutableMapOf<String, String>()
            devContacts.forEach { contact ->
                contact.numbers.forEach { num ->
                    nameMap[normalizePhoneNumber(num.number)] = contact.displayName
                }
            }
            contactNameMap.value = nameMap

            val summaries = smsRepository.getThreadSummaries()
            smsThreadsFlow.value = summaries.map { summary ->
                UnifiedThreadItem(
                    peerAddress = summary.address,
                    displayName = resolveName(summary.address, nameMap),
                    snippet = summary.snippet,
                    timestampMillis = summary.timestampMillis,
                    unreadCount = summary.unreadCount,
                    channel = CallChannel.SIM,
                    simLabel = simManager.getSlotLabel(sims, summary.subscriptionId)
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
            normalizePhoneNumber(it.peerAddress) == normalizePhoneNumber(cleaned)
        }
        val matchedContact = _uiState.value.contacts.firstOrNull { contact ->
            contact.numbers.any { num ->
                val cn = normalizePhoneNumber(num.number)
                val target = normalizePhoneNumber(cleaned)
                cn == target || (target.length >= 7 && cn.endsWith(target.takeLast(10)))
            }
        }
        _uiState.update { state ->
            state.copy(
                activePeerAddress = cleaned,
                activePeerName = existingThread?.displayName ?: matchedContact?.displayName ?: cleaned,
                composerChannel = preferredChannel ?: existingThread?.channel ?: state.composerChannel
            )
        }
        viewModelScope.launch {
            loadSmsThread(cleaned)
            smsRepository.markThreadRead(cleaned)
            localDataRepository.markWebRtcConversationRead(cleaned)
        }
    }

    fun closeThread() {
        activePeerFlow.value = ""
        smsThreadMessagesFlow.value = emptyList()
        _uiState.update {
            it.copy(
                activePeerAddress = "",
                activePeerName = "",
                pendingAttachment = null,
                pendingFallbackBody = null,
                pendingFallbackAttachment = null,
                pendingMmsFallback = null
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
    }

    fun selectSim(subscriptionId: Int) {
        _uiState.update { it.copy(selectedSimId = subscriptionId) }
    }

    fun selectComposerChannel(channel: CallChannel) {
        _uiState.update { it.copy(composerChannel = channel) }
    }

    fun attachImage(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isCompressingMedia = true) }
            val result = MediaCompressionHelper.compressAndSave(
                context = context,
                sourceUri = uri,
                maxDimension = 1280,
                maxBytes = 350_000
            )
            result.onSuccess { compressed ->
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

    fun clearAttachment() {
        _uiState.update { it.copy(pendingAttachment = null) }
    }

    fun sendMessage(body: String) {
        val trimmed = body.trim()
        val peer = _uiState.value.activePeerAddress
        val attachment = _uiState.value.pendingAttachment
        if ((trimmed.isEmpty() && attachment == null) || peer.isBlank()) return

        _uiState.update { it.copy(pendingAttachment = null) }

        if (_uiState.value.composerChannel == CallChannel.VOIP) {
            if (!webRtcCoordinator.isSignalingOnline()) {
                _uiState.update {
                    it.copy(
                        pendingFallbackBody = trimmed,
                        pendingFallbackAttachment = attachment
                    )
                }
                return
            }
            sendViaSmsip(peer, trimmed, attachment)
        } else if (attachment != null) {
            sendViaMms(peer, trimmed, attachment)
        } else {
            sendViaSim(peer, trimmed)
        }
    }

    private fun sendViaSmsip(peer: String, body: String, attachment: PendingMediaAttachment?) {
        viewModelScope.launch {
            val base64 = attachment?.let { MediaCompressionHelper.encodeFileToBase64(it.localUri) }
            val status = webRtcCoordinator.sendVoipMessage(
                peerNumber = peer,
                body = body,
                mediaUri = attachment?.localUri,
                mediaBase64 = base64,
                mediaMimeType = attachment?.mimeType,
                mediaSizeBytes = attachment?.sizeBytes ?: 0
            )
            _uiState.update {
                it.copy(
                    statusMessage = when (status) {
                        WebRtcMessageStatus.QUEUED -> if (!webRtcCoordinator.isInternetAvailable()) {
                            "No internet — message queued"
                        } else {
                            "SMSIP offline — message queued"
                        }
                        WebRtcMessageStatus.FAILED -> "Failed to send message"
                        else -> if (attachment != null) "Photo sent via SMSIP" else null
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
        val peer = _uiState.value.activePeerAddress
        _uiState.update { it.copy(pendingFallbackBody = null, pendingFallbackAttachment = null) }
        viewModelScope.launch {
            webRtcCoordinator.queueVoipMessage(
                peerNumber = peer,
                body = body,
                mediaUri = attachment?.localUri,
                mediaMimeType = attachment?.mimeType,
                mediaSizeBytes = attachment?.sizeBytes ?: 0
            )
            _uiState.update { it.copy(statusMessage = "Queued for SMSIP") }
        }
    }

    fun dismissFallback() {
        _uiState.update { it.copy(pendingFallbackBody = null, pendingFallbackAttachment = null) }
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
        _uiState.update { it.copy(pendingMmsFallback = null, composerChannel = CallChannel.VOIP) }
        if (webRtcCoordinator.isSignalingOnline()) {
            sendViaSmsip(fallback.address, fallback.caption, fallback.attachment)
        } else {
            viewModelScope.launch {
                webRtcCoordinator.queueVoipMessage(
                    peerNumber = fallback.address,
                    body = fallback.caption,
                    mediaUri = fallback.attachment.localUri,
                    mediaMimeType = fallback.attachment.mimeType,
                    mediaSizeBytes = fallback.attachment.sizeBytes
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
        viewModelScope.launch {
            val result = smsRepository.sendSms(peer, body, simId)
            result.onSuccess {
                loadSmsThread(peer)
                refreshInbox()
                _uiState.update { it.copy(statusMessage = "SMS sent") }
            }.onFailure { err ->
                _uiState.update { it.copy(statusMessage = err.message ?: "Unable to send SMS") }
            }
        }
    }

    fun deleteMessage(item: UnifiedMessageItem) {
        val peer = _uiState.value.activePeerAddress
        viewModelScope.launch {
            if (item.channel == CallChannel.VOIP) {
                localDataRepository.deleteWebRtcMessage(item.id)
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

    fun deleteThread(thread: UnifiedThreadItem) {
        viewModelScope.launch {
            if (thread.channel == CallChannel.VOIP) {
                localDataRepository.deleteWebRtcConversation(thread.peerAddress)
            } else {
                smsRepository.deleteThread(thread.peerAddress)
                localDataRepository.deleteWebRtcConversation(thread.peerAddress)
            }
            if (normalizePhoneNumber(_uiState.value.activePeerAddress) == normalizePhoneNumber(thread.peerAddress)) {
                closeThread()
            }
            refreshInbox()
            _uiState.update { it.copy(statusMessage = "Conversation deleted") }
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private fun resolveName(address: String, names: Map<String, String>): String {
        val norm = normalizePhoneNumber(address)
        return names[norm]
            ?: names.entries.firstOrNull { norm.length >= 7 && it.key.endsWith(norm.takeLast(10)) }?.value
            ?: address
    }

    private data class Quadruple<A, B, C, D>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D
    )
}
