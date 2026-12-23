package com.ska.phone.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ska.phone.core.telecom.PermissionStatusItem
import com.ska.phone.core.telecom.RoleAndPermissionManager
import com.ska.phone.core.telecom.RoleStatusState
import com.ska.phone.core.telecom.SimManager
import com.ska.phone.core.telecom.SimSlotInfo
import com.ska.phone.core.webrtc.AppPreferencesDataStore
import com.ska.phone.core.webrtc.AppPreferencesState
import com.ska.phone.core.webrtc.BlockedNumberEntity
import com.ska.phone.core.webrtc.LocalDataRepository
import com.ska.phone.core.webrtc.PreferredCallMode
import com.ska.phone.core.webrtc.ThemeMode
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

data class SettingsUiState(
    val preferences: AppPreferencesState = AppPreferencesState(),
    val simSlots: List<SimSlotInfo> = emptyList(),
    val roleStatus: RoleStatusState = RoleStatusState(false, false),
    val permissions: List<PermissionStatusItem> = emptyList(),
    val blockedNumbers: List<BlockedNumberEntity> = emptyList(),
    val signalingStatus: SignalingConnectionStatus = SignalingConnectionStatus.DISCONNECTED,
    val signalingError: String? = null,
    val healthCheckResult: String? = null,
    val isTestingHealth: Boolean = false,
    val statusMessage: String? = null
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferencesDataStore: AppPreferencesDataStore,
    private val localDataRepository: LocalDataRepository,
    private val simManager: SimManager,
    val roleAndPermissionManager: RoleAndPermissionManager,
    private val webRtcCoordinator: WebRtcCoordinator
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        refreshSystemState()
        viewModelScope.launch {
            preferencesDataStore.ensureProvisioned()
            combine(
                preferencesDataStore.preferencesFlow,
                localDataRepository.blockedNumbers,
                webRtcCoordinator.connectionStatus,
                webRtcCoordinator.lastError
            ) { prefs, blocked, status, error ->
                _uiState.update {
                    it.copy(
                        preferences = prefs,
                        blockedNumbers = blocked,
                        signalingStatus = status,
                        signalingError = error
                    )
                }
            }.collect { }
        }
    }

    fun refreshSystemState() {
        viewModelScope.launch {
            val sims = simManager.getActiveSimSlots()
            val roles = roleAndPermissionManager.getRoleStatus()
            val perms = roleAndPermissionManager.getPermissionStatuses()
            _uiState.update {
                it.copy(
                    simSlots = sims,
                    roleStatus = roles,
                    permissions = perms
                )
            }
        }
    }

    fun setDefaultCallMode(mode: PreferredCallMode) {
        viewModelScope.launch { preferencesDataStore.setDefaultCallMode(mode) }
    }

    fun setDefaultCallSim(subscriptionId: Int) {
        viewModelScope.launch { preferencesDataStore.setDefaultCallSimId(subscriptionId) }
    }

    fun setDefaultSmsSim(subscriptionId: Int) {
        viewModelScope.launch { preferencesDataStore.setDefaultSmsSimId(subscriptionId) }
    }

    fun regenerateVirtualNumber() {
        viewModelScope.launch {
            preferencesDataStore.regenerateVirtualNumber()
            webRtcCoordinator.reconnect()
            _uiState.update { it.copy(statusMessage = "New Indian virtual number generated") }
        }
    }

    fun saveAndReconnectSignaling(restUrl: String, wsUrl: String) {
        viewModelScope.launch {
            preferencesDataStore.setSignalingUrls(restUrl, wsUrl)
            webRtcCoordinator.reconnect()
            _uiState.update { it.copy(statusMessage = "Signaling URLs saved & reconnecting") }
        }
    }

    fun testHealth(restUrl: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingHealth = true, healthCheckResult = null) }
            val result = webRtcCoordinator.testHealth(restUrl)
            _uiState.update {
                it.copy(
                    isTestingHealth = false,
                    healthCheckResult = result.getOrElse { err -> "Offline: ${err.message ?: "Unreachable"}" }
                )
            }
        }
    }

    fun reconnectSignaling() {
        webRtcCoordinator.reconnect()
        _uiState.update { it.copy(statusMessage = "Reconnecting to signaling server...") }
    }

    fun blockNumber(number: String, label: String) {
        viewModelScope.launch {
            localDataRepository.blockNumber(number, label)
            _uiState.update { it.copy(statusMessage = "Number blocked") }
        }
    }

    fun unblockNumber(number: String) {
        viewModelScope.launch {
            localDataRepository.unblockNumber(number)
            _uiState.update { it.copy(statusMessage = "Number unblocked") }
        }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setUseDynamicColor(enabled) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { preferencesDataStore.setThemeMode(mode) }
    }

    fun setVoicemailNumber(number: String) {
        viewModelScope.launch {
            preferencesDataStore.setVoicemailNumber(number)
            _uiState.update { it.copy(statusMessage = "Voicemail number saved") }
        }
    }

    fun setVoicemailNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setVoicemailNotificationsEnabled(enabled) }
    }

    fun setVisualVoicemailEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setVisualVoicemailEnabled(enabled) }
    }

    fun setDialpadTonesEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setDialpadTonesEnabled(enabled) }
    }

    fun setCallVibrationEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setCallVibrationEnabled(enabled) }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }
}
