package com.ska.phone.feature.dialer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ska.phone.core.telecom.CallChannel
import com.ska.phone.core.telecom.CallDirection
import com.ska.phone.core.telecom.CallLogEntry
import com.ska.phone.core.telecom.CallLogRepository
import com.ska.phone.core.telecom.ContactSaveRequest
import com.ska.phone.core.telecom.ContactStorageTarget
import com.ska.phone.core.telecom.ContactsRepository
import com.ska.phone.core.telecom.DeviceContact
import com.ska.phone.core.telecom.LabeledPhoneNumber
import com.ska.phone.core.telecom.RoleAndPermissionManager
import com.ska.phone.core.telecom.SimManager
import com.ska.phone.core.telecom.SimSlotInfo
import com.ska.phone.core.telecom.normalizePhoneNumber
import com.ska.phone.core.webrtc.AppPreferencesDataStore
import com.ska.phone.core.webrtc.LocalDataRepository
import com.ska.phone.core.webrtc.WebRtcCoordinator
import com.ska.phone.core.webrtc.network.SignalingConnectionStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class RecentsFilter(val label: String) {
    ALL("All"),
    MISSED("Missed"),
    OUTGOING("Outgoing"),
    INCOMING("Incoming"),
    BLOCKED("Blocked")
}

data class DialerUiState(
    val dialNumber: String = "",
    val simSlots: List<SimSlotInfo> = emptyList(),
    val selectedSimId: Int? = null,
    val virtualNumber: String = "",
    val signalingStatus: SignalingConnectionStatus = SignalingConnectionStatus.DISCONNECTED,
    val recentsFilter: RecentsFilter = RecentsFilter.ALL,
    val callLog: List<CallLogEntry> = emptyList(),
    val callNotes: Map<String, String> = emptyMap(),
    val blockedNumbers: Set<String> = emptySet(),
    val contacts: List<DeviceContact> = emptyList(),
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
    private val simManager: SimManager,
    private val callLogRepository: CallLogRepository,
    private val contactsRepository: ContactsRepository,
    private val roleAndPermissionManager: RoleAndPermissionManager,
    private val localDataRepository: LocalDataRepository,
    private val preferencesDataStore: AppPreferencesDataStore,
    private val webRtcCoordinator: WebRtcCoordinator
) : ViewModel() {

    private val _uiState = MutableStateFlow(DialerUiState())
    val uiState: StateFlow<DialerUiState> = _uiState.asStateFlow()

    private val deviceCallsFlow = MutableStateFlow<List<CallLogEntry>>(emptyList())
    private val deviceContactsFlow = MutableStateFlow<List<DeviceContact>>(emptyList())

    init {
        viewModelScope.launch {
            preferencesDataStore.ensureProvisioned()
            refreshAll()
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
                    deviceContactsFlow
                ) { devCalls, virtCalls, devContacts ->
                    Triple(devCalls, virtCalls, devContacts)
                }
            ) { left, right ->
                val (prefs, status, notes, blocked, virtuals) = left
                val (devCalls, virtCalls, devContacts) = right

                val blockedSet = blocked.map { it.normalizedNumber }.toSet()
                val noteMap = notes.associate { it.normalizedNumber to it.note }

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
                        numbers = listOf(LabeledPhoneNumber(entity.phoneNumber, "VoIP")),
                        email = entity.email,
                        note = entity.note,
                        storageTarget = ContactStorageTarget.VoipVirtual
                    )
                }

                val mergedContacts = (devContacts + mappedVirtualContacts)
                    .sortedBy { it.displayName.lowercase() }

                val mergedCalls = (devCalls + mappedVirtualCalls)
                    .map { entry ->
                        val norm = normalizePhoneNumber(entry.number)
                        val isBlocked = blockedSet.contains(norm)
                        val matchedContact = mergedContacts.firstOrNull { contact ->
                            contact.numbers.any { num ->
                                val cn = normalizePhoneNumber(num.number)
                                cn == norm || (norm.length >= 7 && cn.endsWith(norm.takeLast(10)))
                            }
                        }
                        entry.copy(
                            name = matchedContact?.displayName ?: entry.name.ifBlank { entry.number },
                            direction = if (isBlocked) CallDirection.BLOCKED else entry.direction
                        )
                    }
                    .sortedByDescending { it.timestampMillis }

                _uiState.update { state ->
                    val resolvedSim = state.selectedSimId
                        ?: prefs.defaultCallSimId.takeIf { id -> state.simSlots.any { it.subscriptionId == id } }
                        ?: state.simSlots.firstOrNull()?.subscriptionId
                    state.copy(
                        virtualNumber = prefs.virtualNumber,
                        signalingStatus = status,
                        selectedSimId = resolvedSim,
                        callLog = mergedCalls,
                        callNotes = noteMap,
                        blockedNumbers = blockedSet,
                        contacts = mergedContacts,
                        dialpadTonesEnabled = prefs.dialpadTonesEnabled,
                        callVibrationEnabled = prefs.callVibrationEnabled
                    )
                }
            }.collect { }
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
            val targets = contactsRepository.getAvailableStorageTargets()
            deviceCallsFlow.value = calls
            deviceContactsFlow.value = contacts
            val roles = roleAndPermissionManager.getRoleStatus()
            val perms = roleAndPermissionManager.getPermissionStatuses()
            _uiState.update { state ->
                state.copy(
                    simSlots = sims,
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

    fun appendDigit(digit: String) {
        _uiState.update { it.copy(dialNumber = it.dialNumber + digit) }
    }

    fun setDialNumber(number: String) {
        _uiState.update { it.copy(dialNumber = number) }
    }

    fun backspace() {
        _uiState.update { state ->
            state.copy(dialNumber = if (state.dialNumber.isNotEmpty()) state.dialNumber.dropLast(1) else "")
        }
    }

    fun clearDialNumber() {
        _uiState.update { it.copy(dialNumber = "") }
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
            if (request.primaryNumber.isBlank()) {
                onDone(false, "Enter a phone number.")
                return@launch
            }
            if (request.target is ContactStorageTarget.VoipVirtual) {
                localDataRepository.saveVirtualContact(
                    id = request.existingContactId,
                    firstName = request.firstName,
                    lastName = request.lastName,
                    phoneNumber = request.primaryNumber,
                    email = request.email,
                    note = request.note
                )
                refreshAll()
                val msg = "Saved to VoIP Virtual"
                _uiState.update { it.copy(statusMessage = msg) }
                onDone(true, msg)
                return@launch
            }
            val result = contactsRepository.saveDeviceContact(request)
            result.onSuccess {
                refreshAll()
                val msg = when (val target = request.target) {
                    is ContactStorageTarget.DevicePhone -> "Saved to Phone"
                    is ContactStorageTarget.GoogleAccount -> "Saved to ${target.accountName}"
                    is ContactStorageTarget.SimCard -> "Saved to ${target.displayName}"
                    is ContactStorageTarget.VoipVirtual -> "Saved to VoIP Virtual"
                }
                _uiState.update { it.copy(statusMessage = msg) }
                onDone(true, msg)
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

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun requiredPermissions(): Array<String> {
        return roleAndPermissionManager.requiredRuntimePermissions().toTypedArray()
    }

    private data class Tuple5<A, B, C, D, E>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D,
        val fifth: E
    )
}
