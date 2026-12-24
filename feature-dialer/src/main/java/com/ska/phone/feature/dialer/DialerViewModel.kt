package com.ska.phone.feature.dialer

import android.content.Context
import android.net.Uri
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ska.phone.core.telecom.CallChannel
import com.ska.phone.core.telecom.CallDirection
import com.ska.phone.core.telecom.CallLogEntry
import com.ska.phone.core.telecom.CallLogRepository
import com.ska.phone.core.telecom.ContactPhotoCache
import com.ska.phone.core.telecom.ContactSaveRequest
import com.ska.phone.core.telecom.ContactStorageTarget
import com.ska.phone.core.telecom.ConnectedAppInfo
import com.ska.phone.core.telecom.ConnectedAppsHelper
import com.ska.phone.core.telecom.ContactsRepository
import com.ska.phone.core.telecom.DeviceContact
import com.ska.phone.core.telecom.DialerSecretCodeHandler
import com.ska.phone.core.telecom.SpecialDialCodeResult
import com.ska.phone.core.telecom.LabeledPhoneNumber
import com.ska.phone.core.telecom.ParsedVCardContact
import com.ska.phone.core.telecom.RoleAndPermissionManager
import com.ska.phone.core.telecom.SimManager
import com.ska.phone.core.telecom.SimSlotInfo
import com.ska.phone.core.telecom.SmsRepository
import com.ska.phone.core.telecom.ContactPhoneIndex
import com.ska.phone.core.telecom.VCardHelper
import com.ska.phone.core.telecom.findByPhoneNumber
import com.ska.phone.core.telecom.normalizePhoneNumber
import com.ska.phone.core.telecom.phoneNumbersMatch
import com.ska.phone.core.webrtc.AppPreferencesDataStore
import com.ska.phone.core.webrtc.CallRecordingEntity
import com.ska.phone.core.webrtc.CallRecordingManager
import com.ska.phone.core.webrtc.CallRecordingPlaybackState
import com.ska.phone.core.webrtc.LocalDataRepository
import com.ska.phone.core.webrtc.WebRtcCoordinator
import com.ska.phone.core.webrtc.allNumberPairs
import com.ska.phone.core.webrtc.network.SignalingConnectionStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets
import javax.inject.Inject

enum class RecentsFilter(val label: String) {
    ALL("All"),
    MISSED("Missed"),
    OUTGOING("Outgoing"),
    INCOMING("Incoming"),
    BLOCKED("Blocked")
}

data class DuplicateContactGroup(
    val normalizedNumber: String,
    val displayNumber: String,
    val contacts: List<DeviceContact>
)

data class CallerFeedbackTag(
    val normalizedNumber: String,
    val type: String,
    val category: String = "",
    val label: String = ""
) {
    fun displayBadge(): String? {
        return when (type.uppercase()) {
            "SPAM" -> if (label.isNotBlank()) "Spam • $label" else "Marked spam"
            "BUSINESS" -> when {
                label.isNotBlank() && category.isNotBlank() -> "$label • $category"
                label.isNotBlank() -> "Business • $label"
                category.isNotBlank() -> "Business • $category"
                else -> "Business"
            }
            else -> null
        }
    }
}

data class ContactActivityMessage(
    val id: String,
    val address: String,
    val body: String,
    val timestampMillis: Long,
    val isOutgoing: Boolean,
    val isVoip: Boolean
)

data class ContactDetailContext(
    val contactKey: String = "",
    val hasReadSms: Boolean = false,
    val recentMessages: List<ContactActivityMessage> = emptyList(),
    val connectedApps: List<ConnectedAppInfo> = emptyList(),
    val disappearingOverrideSeconds: Long? = null,
    val defaultDisappearingSeconds: Long = 0L,
    val isLoading: Boolean = false
) {
    val effectiveDisappearingSeconds: Long
        get() = disappearingOverrideSeconds ?: defaultDisappearingSeconds
}

data class DialerUiState(
    val dialNumber: String = "",
    val dialSelection: TextRange = TextRange.Zero,
    val simSlots: List<SimSlotInfo> = emptyList(),
    val selectedSimId: Int? = null,
    val virtualNumber: String = "",
    val ownRegisteredSimNumbers: Set<String> = emptySet(),
    val ownProfilePhotoUri: String? = null,
    val deviceId: String = "",
    val signalingStatus: SignalingConnectionStatus = SignalingConnectionStatus.DISCONNECTED,
    val recentsFilter: RecentsFilter = RecentsFilter.ALL,
    val callLog: List<CallLogEntry> = emptyList(),
    val callNotes: Map<String, String> = emptyMap(),
    val callRecordings: List<CallRecordingEntity> = emptyList(),
    val callerTags: Map<String, CallerFeedbackTag> = emptyMap(),
    val blockedNumbers: Set<String> = emptySet(),
    val favoriteNumbers: Set<String> = emptySet(),
    val contacts: List<DeviceContact> = emptyList(),
    val contactAccountFilter: ContactStorageTarget? = null,
    val duplicateGroups: List<DuplicateContactGroup> = emptyList(),
    val pendingImportContacts: List<ParsedVCardContact> = emptyList(),
    val isOrganizingBusy: Boolean = false,
    val storageTargets: List<ContactStorageTarget> = listOf(ContactStorageTarget.DevicePhone, ContactStorageTarget.VoipVirtual),
    val contactSearchQuery: String = "",
    val hasReadContacts: Boolean = false,
    val hasWriteContacts: Boolean = false,
    val hasReadCallLog: Boolean = false,
    val hasReadPhoneState: Boolean = false,
    val dialpadTonesEnabled: Boolean = true,
    val callVibrationEnabled: Boolean = true,
    val isDefaultDialer: Boolean = false,
    val isDefaultSms: Boolean = false,
    val grantedPermissionCount: Int = 0,
    val totalPermissionCount: Int = 0,
    val isLoading: Boolean = false,
    val statusMessage: String? = null
)

@HiltViewModel
class DialerViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val simManager: SimManager,
    private val callLogRepository: CallLogRepository,
    private val contactsRepository: ContactsRepository,
    private val roleAndPermissionManager: RoleAndPermissionManager,
    private val localDataRepository: LocalDataRepository,
    private val preferencesDataStore: AppPreferencesDataStore,
    private val webRtcCoordinator: WebRtcCoordinator,
    private val callRecordingManager: CallRecordingManager,
    private val smsRepository: SmsRepository
) : ViewModel() {

    val recordingPlaybackState: StateFlow<CallRecordingPlaybackState> = callRecordingManager.playbackState

    private val _uiState = MutableStateFlow(DialerUiState())
    val uiState: StateFlow<DialerUiState> = _uiState.asStateFlow()

    private val _contactDetailContext = MutableStateFlow(ContactDetailContext())
    val contactDetailContext: StateFlow<ContactDetailContext> = _contactDetailContext.asStateFlow()

    private val deviceCallsFlow = MutableStateFlow<List<CallLogEntry>>(emptyList())
    private val deviceContactsFlow = MutableStateFlow<List<DeviceContact>>(emptyList())

    init {
        viewModelScope.launch {
            preferencesDataStore.ensureProvisioned()
            refreshAll()
        }
        viewModelScope.launch {
            localDataRepository.callRecordings.collect { recordings ->
                _uiState.update { it.copy(callRecordings = recordings) }
            }
        }
        viewModelScope.launch {
            combine(
                preferencesDataStore.preferencesFlow,
                webRtcCoordinator.connectionStatus,
                localDataRepository.callNotes,
                localDataRepository.blockedNumbers,
                localDataRepository.virtualContacts
            ) { prefs, status, notes, blocked, virtuals ->
                Tuple5(prefs, status, notes, blocked, virtuals)
            }.combine(
                combine(
                    deviceCallsFlow,
                    localDataRepository.virtualCallRecords,
                    deviceContactsFlow,
                    localDataRepository.callerFeedback
                ) { devCalls, virtCalls, devContacts, feedback ->
                    Tuple4(devCalls, virtCalls, devContacts, feedback)
                }
            ) { left, right ->
                val (prefs, status, notes, blocked, virtuals) = left
                val (devCalls, virtCalls, devContacts, feedbackList) = right

                val blockedSet = blocked.map { it.normalizedNumber }.toSet()
                val noteMap = notes.associate { it.normalizedNumber to it.note }
                val callerTagMap = feedbackList.associate { entity ->
                    entity.normalizedNumber to CallerFeedbackTag(
                        normalizedNumber = entity.normalizedNumber,
                        type = entity.feedbackType,
                        category = entity.category,
                        label = entity.label
                    )
                }

                val mappedVirtualCalls = virtCalls.map { rec ->
                    val dir = when (rec.direction.uppercase()) {
                        "OUTGOING" -> CallDirection.OUTGOING
                        "MISSED" -> CallDirection.MISSED
                        "REJECTED" -> CallDirection.REJECTED
                        "BLOCKED" -> CallDirection.BLOCKED
                        else -> CallDirection.INCOMING
                    }
                    CallLogEntry(
                        id = rec.id,
                        number = rec.peerNumber,
                        name = rec.peerName,
                        direction = dir,
                        channel = CallChannel.VOIP,
                        timestampMillis = rec.timestampMillis,
                        durationSeconds = rec.durationSeconds
                    )
                }

                val mappedVirtualContacts = virtuals.map { entity ->
                    DeviceContact(
                        id = entity.id,
                        rawContactId = null,
                        firstName = entity.firstName,
                        lastName = entity.lastName,
                        displayName = entity.displayName,
                        numbers = entity.allNumberPairs(defaultLabel = entity.primaryLabel.ifBlank { "VoIP" })
                            .map { (num, lbl) -> LabeledPhoneNumber(num, lbl) },
                        email = entity.email,
                        note = entity.note,
                        storageTarget = ContactStorageTarget.VoipVirtual
                    )
                }

                val favNumbers = prefs.favoriteNumbers
                val mergedContacts = (devContacts + mappedVirtualContacts)
                    .map { contact ->
                        val favLocal = contact.numbers.any { num ->
                            favNumbers.any { fav -> phoneNumbersMatch(fav, num.number) }
                        }
                        val isDeviceSaved = contact.isSaved && contact.storageTarget !is ContactStorageTarget.VoipVirtual
                        contact.copy(isFavorite = if (isDeviceSaved) contact.isFavorite else favLocal)
                    }
                    .sortedBy { it.displayName.lowercase() }

                val contactIndex = ContactPhoneIndex(mergedContacts)
                val mergedCalls = (devCalls + mappedVirtualCalls)
                    .map { entry ->
                        val norm = normalizePhoneNumber(entry.number)
                        val isBlocked = blockedSet.contains(norm)
                        val matchedContact = contactIndex.find(entry.number)
                        entry.copy(
                            name = matchedContact?.displayName ?: entry.name.ifBlank { entry.number },
                            direction = if (isBlocked) CallDirection.BLOCKED else entry.direction,
                            photoUri = matchedContact?.photoUri
                        )
                    }
                    .sortedByDescending { it.timestampMillis }

                val computedDuplicates = computeDuplicateGroups(mergedContacts)

                Tuple6(
                    prefs,
                    status,
                    noteMap,
                    callerTagMap,
                    blockedSet,
                    Triple(mergedCalls, mergedContacts, computedDuplicates)
                )
            }.flowOn(Dispatchers.Default).collect { result ->
                val (prefs, status, noteMap, callerTagMap, blockedSet, listsTriple) = result
                val (mergedCalls, mergedContacts, computedDuplicates) = listsTriple
                val favNumbers = prefs.favoriteNumbers
                _uiState.update { state ->
                    val resolvedSim = state.selectedSimId
                        ?: prefs.defaultCallSimId.takeIf { id -> state.simSlots.any { it.subscriptionId == id } }
                        ?: state.simSlots.firstOrNull()?.subscriptionId
                    val resolvedOwnDp = _uiState.value.ownProfilePhotoUri?.takeIf { it.isNotBlank() }
                        ?: resolveMatchingOwnContactPhoto(
                            contacts = mergedContacts,
                            virtualNumber = prefs.virtualNumber,
                            simSlots = state.simSlots,
                            registeredSimNumbers = prefs.registeredSimNumbers
                        )
                    state.copy(
                        virtualNumber = prefs.virtualNumber,
                        ownRegisteredSimNumbers = prefs.registeredSimNumbers,
                        ownProfilePhotoUri = resolvedOwnDp,
                        deviceId = prefs.deviceId,
                        signalingStatus = status,
                        selectedSimId = resolvedSim,
                        callLog = mergedCalls,
                        callNotes = noteMap,
                        callerTags = callerTagMap,
                        blockedNumbers = blockedSet,
                        favoriteNumbers = favNumbers,
                        contacts = mergedContacts,
                        duplicateGroups = computedDuplicates,
                        dialpadTonesEnabled = prefs.dialpadTonesEnabled,
                        callVibrationEnabled = prefs.callVibrationEnabled
                    )
                }
            }
        }
    }

    fun refreshAll() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    hasReadContacts = contactsRepository.hasReadContacts(),
                    hasWriteContacts = contactsRepository.hasWriteContacts(),
                    hasReadCallLog = callLogRepository.hasReadCallLog(),
                    hasReadPhoneState = simManager.hasReadPhoneState()
                )
            }
            val sims = simManager.getActiveSimSlots()
            val calls = callLogRepository.getRecentCalls().map { entry ->
                entry.copy(simLabel = simManager.getSlotLabel(sims, entry.simSubscriptionId))
            }
            val contacts = contactsRepository.getDeviceContacts()
            val profilePhotoUri = contactsRepository.getOwnProfilePhotoUri()
            val targets = contactsRepository.getAvailableStorageTargets()
            deviceCallsFlow.value = calls
            deviceContactsFlow.value = contacts
            val roles = roleAndPermissionManager.getRoleStatus()
            val perms = roleAndPermissionManager.getPermissionStatuses()
            _uiState.update { state ->
                val resolvedOwnDp = profilePhotoUri?.takeIf { it.isNotBlank() }
                    ?: resolveMatchingOwnContactPhoto(
                        contacts = contacts,
                        virtualNumber = state.virtualNumber,
                        simSlots = sims,
                        registeredSimNumbers = state.ownRegisteredSimNumbers
                    )
                state.copy(
                    simSlots = sims,
                    ownProfilePhotoUri = resolvedOwnDp,
                    selectedSimId = state.selectedSimId?.takeIf { id -> sims.any { it.subscriptionId == id } }
                        ?: sims.firstOrNull()?.subscriptionId,
                    storageTargets = targets,
                    isDefaultDialer = roles.isDefaultDialer,
                    isDefaultSms = roles.isDefaultSms,
                    grantedPermissionCount = perms.count { it.isGranted },
                    totalPermissionCount = perms.size,
                    isLoading = false
                )
            }
        }
    }

    private fun resolveMatchingOwnContactPhoto(
        contacts: List<DeviceContact>,
        virtualNumber: String,
        simSlots: List<SimSlotInfo>,
        registeredSimNumbers: Set<String>
    ): String? {
        val candidates = buildList {
            if (virtualNumber.isNotBlank()) add(virtualNumber)
            simSlots.forEach { slot ->
                if (slot.number.isNotBlank()) add(slot.number)
            }
            registeredSimNumbers.forEach { num ->
                if (num.isNotBlank()) add(num)
            }
        }
        candidates.forEach { num ->
            val matchPhoto = contacts.findByPhoneNumber(num)?.photoUri
            if (!matchPhoto.isNullOrBlank()) return matchPhoto
        }
        return null
    }

    fun appendDigit(digit: String) {
        insertInDialNumber(digit)
    }

    fun insertInDialNumber(inserted: String) {
        if (inserted.isEmpty()) return
        var latestNumber = ""
        _uiState.update { state ->
            val current = state.dialNumber
            val start = state.dialSelection.min.coerceIn(0, current.length)
            val end = state.dialSelection.max.coerceIn(0, current.length)
            val updated = current.substring(0, start) + inserted + current.substring(end)
            val nextCursor = (start + inserted.length).coerceIn(0, updated.length)
            latestNumber = updated
            state.copy(
                dialNumber = updated,
                dialSelection = TextRange(nextCursor)
            )
        }
        tryDispatchSpecialDialCode(latestNumber)
    }

    fun setDialNumber(number: String) {
        _uiState.update {
            it.copy(
                dialNumber = number,
                dialSelection = TextRange(number.length)
            )
        }
        tryDispatchSpecialDialCode(number)
    }

    fun updateDialField(text: String, selection: TextRange) {
        val filtered = text.filter { ch ->
            ch.isDigit() || ch == '+' || ch == '*' || ch == '#' || ch == ',' || ch == ';'
        }
        _uiState.update { state ->
            val clamped = TextRange(
                selection.start.coerceIn(0, filtered.length),
                selection.end.coerceIn(0, filtered.length)
            )
            state.copy(
                dialNumber = filtered,
                dialSelection = clamped
            )
        }
        tryDispatchSpecialDialCode(filtered)
    }

    private fun tryDispatchSpecialDialCode(rawInput: String) {
        if (!DialerSecretCodeHandler.shouldAutoTriggerOnTyping(rawInput)) return
        when (val result = DialerSecretCodeHandler.dispatchAutoCode(context, rawInput)) {
            is SpecialDialCodeResult.Handled -> {
                _uiState.update {
                    it.copy(
                        dialNumber = "",
                        dialSelection = TextRange.Zero,
                        statusMessage = result.message
                    )
                }
            }
            is SpecialDialCodeResult.RequiresDefaultDialer -> {
                _uiState.update { it.copy(statusMessage = result.message) }
            }
            is SpecialDialCodeResult.Failed -> {
                _uiState.update { it.copy(statusMessage = result.message) }
            }
            SpecialDialCodeResult.NotSpecialCode -> Unit
        }
    }

    fun updateDialSelection(selection: TextRange) {
        _uiState.update { state ->
            val len = state.dialNumber.length
            val clamped = TextRange(
                selection.start.coerceIn(0, len),
                selection.end.coerceIn(0, len)
            )
            if (clamped == state.dialSelection) state else state.copy(dialSelection = clamped)
        }
    }

    fun backspace() {
        deleteAtDialCursor()
    }

    fun deleteAtDialCursor() {
        _uiState.update { state ->
            val current = state.dialNumber
            if (current.isEmpty()) {
                return@update if (state.dialSelection == TextRange.Zero) state else state.copy(dialSelection = TextRange.Zero)
            }
            val start = state.dialSelection.min.coerceIn(0, current.length)
            val end = state.dialSelection.max.coerceIn(0, current.length)
            when {
                start != end -> {
                    val updated = current.substring(0, start) + current.substring(end)
                    state.copy(
                        dialNumber = updated,
                        dialSelection = TextRange(start.coerceIn(0, updated.length))
                    )
                }
                start > 0 -> {
                    val updated = current.substring(0, start - 1) + current.substring(start)
                    state.copy(
                        dialNumber = updated,
                        dialSelection = TextRange((start - 1).coerceIn(0, updated.length))
                    )
                }
                else -> state
            }
        }
    }

    fun clearDialNumber() {
        _uiState.update {
            it.copy(
                dialNumber = "",
                dialSelection = TextRange.Zero
            )
        }
    }

    fun selectSim(subscriptionId: Int) {
        _uiState.update { it.copy(selectedSimId = subscriptionId) }
    }

    fun selectRecentsFilter(filter: RecentsFilter) {
        _uiState.update { it.copy(recentsFilter = filter) }
    }

    fun updateContactSearch(query: String) {
        _uiState.update { it.copy(contactSearchQuery = query) }
    }

    fun saveCallNote(number: String, note: String) {
        viewModelScope.launch {
            localDataRepository.saveCallNote(number, note)
            _uiState.update { it.copy(statusMessage = "Call note saved") }
        }
    }

    fun toggleRecordingPlayback(recording: CallRecordingEntity) {
        callRecordingManager.togglePlayback(recording)
    }

    fun seekRecording(recordingId: String, positionMillis: Int) {
        callRecordingManager.seekTo(recordingId, positionMillis)
    }

    fun deleteRecording(recording: CallRecordingEntity) {
        callRecordingManager.deleteRecording(recording)
        _uiState.update { it.copy(statusMessage = "Recording deleted") }
    }

    fun createRecordingShareIntent(recording: CallRecordingEntity): android.content.Intent? {
        return callRecordingManager.createShareIntent(recording)
    }

    fun loadContactDetailContext(contact: DeviceContact) {
        val primaryNumber = contact.numbers.firstOrNull()?.number.orEmpty()
        val key = "${contact.id}:$primaryNumber"
        _contactDetailContext.value = ContactDetailContext(
            contactKey = key,
            hasReadSms = smsRepository.hasReadSms(),
            isLoading = true
        )
        viewModelScope.launch {
            val apps = ConnectedAppsHelper.resolveConnectedApps(context, contact, primaryNumber)
            val canReadSms = smsRepository.hasReadSms()
            val smsItems = if (canReadSms) {
                contact.numbers.flatMap { num ->
                    runCatching { smsRepository.getMessagesForAddress(num.number) }.getOrDefault(emptyList())
                }.distinctBy { it.id }.map { sms ->
                    ContactActivityMessage(
                        id = "sms_${sms.id}",
                        address = sms.address,
                        body = sms.body.ifBlank { if (!sms.mediaUri.isNullOrBlank()) "Media message" else "" },
                        timestampMillis = sms.timestampMillis,
                        isOutgoing = sms.isOutgoing,
                        isVoip = false
                    )
                }
            } else {
                emptyList()
            }
            val voipItems = runCatching {
                localDataRepository.allWebRtcMessages.first()
            }.getOrDefault(emptyList()).filter { msg ->
                contact.numbers.any { num -> phoneNumbersMatch(num.number, msg.peerNumber) }
            }.map { msg ->
                ContactActivityMessage(
                    id = "voip_${msg.id}",
                    address = msg.peerNumber,
                    body = msg.body.ifBlank { if (!msg.mediaUri.isNullOrBlank()) "Media message" else "" },
                    timestampMillis = msg.timestampMillis,
                    isOutgoing = msg.isOutgoing,
                    isVoip = true
                )
            }
            val mergedMsgs = (smsItems + voipItems)
                .filter { it.body.isNotBlank() }
                .sortedByDescending { it.timestampMillis }
                .take(20)
            val defaultDisappearing = runCatching {
                preferencesDataStore.preferencesFlow.first().defaultDisappearingSeconds
            }.getOrDefault(0L)
            val overrideDisappearing = if (primaryNumber.isNotBlank()) {
                runCatching { localDataRepository.getChatDisappearingOverride(primaryNumber) }.getOrNull()
            } else {
                null
            }

            if (_contactDetailContext.value.contactKey == key) {
                _contactDetailContext.value = ContactDetailContext(
                    contactKey = key,
                    hasReadSms = canReadSms,
                    recentMessages = mergedMsgs,
                    connectedApps = apps,
                    disappearingOverrideSeconds = overrideDisappearing,
                    defaultDisappearingSeconds = defaultDisappearing,
                    isLoading = false
                )
            }
        }
    }

    fun setContactDisappearingDuration(number: String, durationSeconds: Long?) {
        val cleanNumber = number.trim()
        if (cleanNumber.isBlank()) return
        viewModelScope.launch {
            localDataRepository.setChatDisappearingDuration(cleanNumber, durationSeconds)
            val defaultSeconds = preferencesDataStore.preferencesFlow.first().defaultDisappearingSeconds
            _contactDetailContext.update { ctx ->
                ctx.copy(
                    disappearingOverrideSeconds = durationSeconds,
                    defaultDisappearingSeconds = defaultSeconds
                )
            }
            val label = if (durationSeconds == null) {
                "Default (${com.ska.phone.core.webrtc.PhoneStorageHelper.formatDisappearingDuration(defaultSeconds)})"
            } else {
                com.ska.phone.core.webrtc.PhoneStorageHelper.formatDisappearingDuration(durationSeconds)
            }
            _uiState.update { it.copy(statusMessage = "Disappearing messages: $label") }
        }
    }

    fun toggleFavorite(contact: DeviceContact) {
        setFavorite(contact, !contact.isFavorite)
    }

    fun setFavorite(contact: DeviceContact, favorite: Boolean) {
        val norms = contact.numbers
            .map { normalizePhoneNumber(it.number) }
            .filter { it.isNotBlank() }
            .distinct()
        viewModelScope.launch {
            val isDeviceSaved = contact.isSaved && contact.storageTarget !is ContactStorageTarget.VoipVirtual
            if (isDeviceSaved && contactsRepository.hasWriteContacts()) {
                val targetIds = if (favorite) {
                    setOf(contact.id)
                } else {
                    deviceContactsFlow.value
                        .filter { existing ->
                            existing.id == contact.id ||
                                existing.numbers.any { num ->
                                    norms.any { target -> phoneNumbersMatch(num.number, target) }
                                }
                        }
                        .map { it.id }
                        .toSet()
                }
                deviceContactsFlow.update { list ->
                    list.map { existing ->
                        if (existing.id in targetIds) existing.copy(isFavorite = favorite) else existing
                    }
                }
                // Clear any stale local copy for saved contacts so system STARRED is the single source of truth
                if (norms.isNotEmpty()) {
                    preferencesDataStore.setFavoriteNumbers(norms, false)
                }
                var synced = true
                targetIds.forEach { cid ->
                    if (!contactsRepository.setContactStarred(cid, favorite)) {
                        synced = false
                    }
                }
                if (!synced && !favorite) {
                    deviceContactsFlow.value = contactsRepository.getDeviceContacts()
                }
            } else if (norms.isNotEmpty()) {
                preferencesDataStore.setFavoriteNumbers(norms, favorite)
            } else {
                return@launch
            }
            _uiState.update {
                it.copy(
                    statusMessage = if (favorite) {
                        "${contact.displayName.ifBlank { "Contact" }} added to favourites"
                    } else {
                        "Removed from favourites"
                    }
                )
            }
        }
    }

    fun saveCallerFeedback(
        number: String,
        displayName: String,
        type: String,
        category: String,
        label: String,
        alsoBlock: Boolean
    ) {
        viewModelScope.launch {
            localDataRepository.saveCallerFeedback(
                number = number,
                feedbackType = type,
                category = category,
                label = label
            )
            if (alsoBlock && type.equals("SPAM", ignoreCase = true)) {
                localDataRepository.blockNumber(number, label.ifBlank { displayName })
            }
            val msg = when (type.uppercase()) {
                "SPAM" -> if (alsoBlock) "Marked spam and blocked" else "Marked as spam"
                "BUSINESS" -> "Business info saved"
                else -> "Feedback saved"
            }
            _uiState.update { it.copy(statusMessage = msg) }
        }
    }

    fun clearCallerFeedback(number: String) {
        viewModelScope.launch {
            localDataRepository.deleteCallerFeedback(number)
            _uiState.update { it.copy(statusMessage = "Caller tag removed") }
        }
    }

    fun toggleBlock(number: String, label: String = "") {
        viewModelScope.launch {
            val norm = normalizePhoneNumber(number)
            val isBlocked = _uiState.value.blockedNumbers.contains(norm)
            if (isBlocked) {
                localDataRepository.unblockNumber(number)
                _uiState.update { it.copy(statusMessage = "Number unblocked") }
            } else {
                localDataRepository.blockNumber(number, label)
                _uiState.update { it.copy(statusMessage = "Number blocked") }
            }
        }
    }

    fun deleteCallEntry(entry: CallLogEntry) {
        viewModelScope.launch {
            if (entry.channel == CallChannel.VOIP) {
                localDataRepository.deleteVirtualCallRecord(entry.id)
            } else {
                callLogRepository.deleteCallLogEntry(entry.id)
                deviceCallsFlow.value = callLogRepository.getRecentCalls()
            }
            _uiState.update { it.copy(statusMessage = "Call entry removed") }
        }
    }

    fun clearAllCallHistory() {
        viewModelScope.launch {
            localDataRepository.clearAllVirtualCallRecords()
            callLogRepository.clearAllCallLogs()
            deviceCallsFlow.value = callLogRepository.getRecentCalls()
            _uiState.update { it.copy(statusMessage = "Call history cleared") }
        }
    }

    fun saveContact(request: ContactSaveRequest, onDone: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val numbers = request.resolvedPhoneNumbers
            if (numbers.isEmpty()) {
                onDone(false, "Enter a phone number.")
                return@launch
            }
            val primary = numbers.first()
            val extras = numbers.drop(1)
            if (request.target is ContactStorageTarget.VoipVirtual) {
                localDataRepository.saveVirtualContact(
                    id = request.existingContactId,
                    firstName = request.firstName,
                    lastName = request.lastName,
                    phoneNumber = primary.number,
                    primaryLabel = primary.label.ifBlank { "VoIP" },
                    extraNumbers = extras.map { it.number to it.label },
                    email = request.email,
                    note = request.note
                )
                val norms = numbers.map { normalizePhoneNumber(it.number) }.filter { it.isNotBlank() }
                if (norms.isNotEmpty() && request.existingContactId == null) {
                    preferencesDataStore.setFavoriteNumbers(norms, request.isFavorite)
                }
                refreshAll()
                val msg = if (request.existingContactId != null) {
                    "Updated VoIP Virtual contact"
                } else {
                    "Saved to VoIP Virtual"
                }
                _uiState.update { it.copy(statusMessage = msg) }
                onDone(true, msg)
                return@launch
            }
            val result = contactsRepository.saveDeviceContact(request)
            result.onSuccess { savedToken ->
                if (request.photoBytes != null) {
                    ContactPhotoCache.invalidate()
                }
                refreshAll()
                val simExtraFailed = savedToken.contains("|sim_extra_failed:")
                val baseMsg = when (val target = request.target) {
                    is ContactStorageTarget.DevicePhone -> if (request.existingRawContactId != null) "Updated contact" else "Saved to Phone"
                    is ContactStorageTarget.GoogleAccount -> if (request.existingRawContactId != null) "Updated contact" else "Saved to ${target.accountName}"
                    is ContactStorageTarget.SimCard -> if (simExtraFailed) {
                        "Saved primary number to ${target.displayName} (SIM rejected extra numbers)"
                    } else {
                        "Saved to ${target.displayName}"
                    }
                    is ContactStorageTarget.VoipVirtual -> "Saved to VoIP Virtual"
                }
                _uiState.update { it.copy(statusMessage = baseMsg) }
                onDone(true, baseMsg)
            }.onFailure { err ->
                val msg = err.message ?: "Unable to save contact."
                _uiState.update { it.copy(statusMessage = msg) }
                onDone(false, msg)
            }
        }
    }

    fun deleteContact(contact: DeviceContact, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = if (contact.storageTarget is ContactStorageTarget.VoipVirtual) {
                localDataRepository.deleteVirtualContact(contact.id)
                true
            } else {
                contactsRepository.deleteDeviceContact(contact.id)
            }
            refreshAll()
            _uiState.update { it.copy(statusMessage = if (ok) "Contact deleted" else "Could not delete contact") }
            onDone(ok)
        }
    }

    fun selectContactAccountFilter(target: ContactStorageTarget?) {
        _uiState.update { it.copy(contactAccountFilter = target) }
    }

    fun prepareVCardImport(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isOrganizingBusy = true) }
            val parsed = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        VCardHelper.parseVCardStream(stream)
                    }.orEmpty()
                }.getOrDefault(emptyList())
            }
            _uiState.update {
                it.copy(
                    isOrganizingBusy = false,
                    pendingImportContacts = parsed,
                    statusMessage = if (parsed.isEmpty()) "No valid contacts found in selected .vcf file" else null
                )
            }
        }
    }

    fun dismissPendingImport() {
        _uiState.update { it.copy(pendingImportContacts = emptyList()) }
    }

    fun confirmImportContacts(target: ContactStorageTarget) {
        val toImport = _uiState.value.pendingImportContacts
        if (toImport.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isOrganizingBusy = true, pendingImportContacts = emptyList()) }
            var savedCount = 0
            toImport.forEach { parsed ->
                val primary = parsed.numbers.firstOrNull() ?: return@forEach
                val secondary = parsed.numbers.getOrNull(1)
                if (target is ContactStorageTarget.VoipVirtual) {
                    localDataRepository.saveVirtualContact(
                        id = null,
                        firstName = parsed.firstName,
                        lastName = parsed.lastName,
                        phoneNumber = primary.number,
                        primaryLabel = primary.label.ifBlank { "VoIP" },
                        extraNumbers = parsed.numbers.drop(1).map { it.number to it.label },
                        email = parsed.email,
                        note = parsed.note
                    )
                    savedCount++
                } else {
                    val res = contactsRepository.saveDeviceContact(
                        ContactSaveRequest(
                            firstName = parsed.firstName,
                            lastName = parsed.lastName,
                            primaryNumber = primary.number,
                            primaryLabel = primary.label,
                            secondaryNumber = secondary?.number.orEmpty(),
                            secondaryLabel = secondary?.label ?: "Home",
                            phoneNumbers = parsed.numbers,
                            email = parsed.email,
                            note = parsed.note,
                            target = target
                        )
                    )
                    if (res.isSuccess) savedCount++
                }
            }
            refreshAll()
            _uiState.update {
                it.copy(
                    isOrganizingBusy = false,
                    statusMessage = "Imported $savedCount contact${if (savedCount == 1) "" else "s"} to ${target.displayName}"
                )
            }
        }
    }

    fun exportContactsToVCard(uri: Uri) {
        val filter = _uiState.value.contactAccountFilter
        val list = if (filter == null) {
            _uiState.value.contacts
        } else {
            _uiState.value.contacts.filter { it.storageTarget.displayName == filter.displayName }
        }
        if (list.isEmpty()) {
            _uiState.update { it.copy(statusMessage = "No contacts to export") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isOrganizingBusy = true) }
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val payload = VCardHelper.buildVCardList(list)
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(payload.toByteArray(StandardCharsets.UTF_8))
                        out.flush()
                    }
                    true
                }.getOrDefault(false)
            }
            _uiState.update {
                it.copy(
                    isOrganizingBusy = false,
                    statusMessage = if (ok) {
                        "Exported ${list.size} contact${if (list.size == 1) "" else "s"} as .vcf"
                    } else {
                        "Unable to export contacts"
                    }
                )
            }
        }
    }

    fun copyOrMoveSingleContact(
        contact: DeviceContact,
        destination: ContactStorageTarget,
        move: Boolean,
        onDone: (Boolean) -> Unit
    ) {
        if (contact.storageTarget.displayName == destination.displayName) {
            _uiState.update { it.copy(statusMessage = "Contact is already in ${destination.displayName}") }
            onDone(false)
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isOrganizingBusy = true) }
            val ok = copyContactToTarget(contact, destination)
            if (ok && move) {
                if (contact.storageTarget is ContactStorageTarget.VoipVirtual) {
                    localDataRepository.deleteVirtualContact(contact.id)
                } else {
                    contactsRepository.deleteDeviceContact(contact.id)
                }
            }
            refreshAll()
            val verb = if (move) "Moved" else "Copied"
            _uiState.update {
                it.copy(
                    isOrganizingBusy = false,
                    statusMessage = if (ok) "$verb to ${destination.displayName}" else "Unable to ${verb.lowercase()} contact"
                )
            }
            onDone(ok)
        }
    }

    fun copyOrMoveBulkContacts(
        source: ContactStorageTarget?,
        destination: ContactStorageTarget,
        move: Boolean
    ) {
        val candidates = _uiState.value.contacts.filter { contact ->
            val matchesSource = source == null || contact.storageTarget.displayName == source.displayName
            matchesSource && contact.storageTarget.displayName != destination.displayName
        }
        if (candidates.isEmpty()) {
            _uiState.update { it.copy(statusMessage = "No contacts available to transfer") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isOrganizingBusy = true) }
            var successCount = 0
            candidates.forEach { contact ->
                val ok = copyContactToTarget(contact, destination)
                if (ok) {
                    successCount++
                    if (move) {
                        if (contact.storageTarget is ContactStorageTarget.VoipVirtual) {
                            localDataRepository.deleteVirtualContact(contact.id)
                        } else {
                            contactsRepository.deleteDeviceContact(contact.id)
                        }
                    }
                }
            }
            refreshAll()
            val verb = if (move) "Moved" else "Copied"
            _uiState.update {
                it.copy(
                    isOrganizingBusy = false,
                    statusMessage = "$verb $successCount contact${if (successCount == 1) "" else "s"} to ${destination.displayName}"
                )
            }
        }
    }

    fun cleanDuplicateGroup(group: DuplicateContactGroup, keepContactId: String) {
        val extras = group.contacts.filter { it.id != keepContactId }
        if (extras.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isOrganizingBusy = true) }
            var removed = 0
            extras.forEach { extra ->
                val ok = if (extra.storageTarget is ContactStorageTarget.VoipVirtual) {
                    localDataRepository.deleteVirtualContact(extra.id)
                    true
                } else {
                    contactsRepository.deleteDeviceContact(extra.id)
                }
                if (ok) removed++
            }
            refreshAll()
            _uiState.update {
                it.copy(
                    isOrganizingBusy = false,
                    statusMessage = "Removed $removed duplicate contact${if (removed == 1) "" else "s"}"
                )
            }
        }
    }

    fun cleanAllDuplicates() {
        val groups = _uiState.value.duplicateGroups
        if (groups.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isOrganizingBusy = true) }
            var removed = 0
            groups.forEach { group ->
                val keeper = group.contacts.firstOrNull() ?: return@forEach
                group.contacts.filter { it.id != keeper.id }.forEach { extra ->
                    val ok = if (extra.storageTarget is ContactStorageTarget.VoipVirtual) {
                        localDataRepository.deleteVirtualContact(extra.id)
                        true
                    } else {
                        contactsRepository.deleteDeviceContact(extra.id)
                    }
                    if (ok) removed++
                }
            }
            refreshAll()
            _uiState.update {
                it.copy(
                    isOrganizingBusy = false,
                    statusMessage = "Cleaned $removed duplicate contact${if (removed == 1) "" else "s"}"
                )
            }
        }
    }

    private suspend fun copyContactToTarget(contact: DeviceContact, destination: ContactStorageTarget): Boolean {
        val primary = contact.numbers.firstOrNull() ?: return false
        val secondary = contact.numbers.getOrNull(1)
        return if (destination is ContactStorageTarget.VoipVirtual) {
            localDataRepository.saveVirtualContact(
                id = null,
                firstName = contact.firstName.ifBlank { contact.displayName },
                lastName = contact.lastName,
                phoneNumber = primary.number,
                primaryLabel = primary.label.ifBlank { "VoIP" },
                extraNumbers = contact.numbers.drop(1).map { it.number to it.label },
                email = contact.email,
                note = contact.note
            )
            true
        } else {
            contactsRepository.saveDeviceContact(
                ContactSaveRequest(
                    firstName = contact.firstName.ifBlank { contact.displayName },
                    lastName = contact.lastName,
                    primaryNumber = primary.number,
                    primaryLabel = primary.label,
                    secondaryNumber = secondary?.number.orEmpty(),
                    secondaryLabel = secondary?.label ?: "Home",
                    phoneNumbers = contact.numbers,
                    email = contact.email,
                    note = contact.note,
                    target = destination
                )
            ).isSuccess
        }
    }

    private fun computeDuplicateGroups(contacts: List<DeviceContact>): List<DuplicateContactGroup> {
        val buckets = linkedMapOf<String, MutableList<DeviceContact>>()
        val sampleDisplay = mutableMapOf<String, String>()
        contacts.forEach { contact ->
            val seenKeys = mutableSetOf<String>()
            contact.numbers.forEach { num ->
                val norm = normalizePhoneNumber(num.number)
                val key = if (norm.length >= 10) norm.takeLast(10) else norm
                if (key.length >= 5 && seenKeys.add(key)) {
                    buckets.getOrPut(key) { mutableListOf() }.add(contact)
                    sampleDisplay.putIfAbsent(key, num.number)
                }
            }
        }
        return buckets.entries
            .filter { it.value.size > 1 }
            .map { (key, list) ->
                DuplicateContactGroup(
                    normalizedNumber = key,
                    displayNumber = sampleDisplay[key] ?: key,
                    contacts = list.distinctBy { it.id }
                )
            }
            .filter { it.contacts.size > 1 }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun requiredPermissions(): Array<String> {
        return roleAndPermissionManager.requiredRuntimePermissions().toTypedArray()
    }

    private data class Tuple4<A, B, C, D>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D
    )

    private data class Tuple5<A, B, C, D, E>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D,
        val fifth: E
    )

    private data class Tuple6<A, B, C, D, E, F>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D,
        val fifth: E,
        val sixth: F
    )
}
