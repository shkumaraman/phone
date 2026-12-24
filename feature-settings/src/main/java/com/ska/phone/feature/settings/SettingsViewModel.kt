package com.ska.phone.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ska.phone.core.telecom.PermissionStatusItem
import com.ska.phone.core.telecom.RoleAndPermissionManager
import com.ska.phone.core.telecom.RoleStatusState
import com.ska.phone.core.telecom.SimManager
import com.ska.phone.core.telecom.SimSlotInfo
import android.content.Intent
import com.ska.phone.core.webrtc.AppPreferencesDataStore
import com.ska.phone.core.webrtc.AppPreferencesState
import com.ska.phone.core.webrtc.BlockedNumberEntity
import com.ska.phone.core.webrtc.CallRecordingEntity
import com.ska.phone.core.webrtc.CallRecordingManager
import com.ska.phone.core.webrtc.CallRecordingPlaybackState
import com.ska.phone.core.webrtc.LocalDataRepository
import com.ska.phone.core.webrtc.PreferredCallMode
import com.ska.phone.core.webrtc.PushDiagnosticStatus
import com.ska.phone.core.webrtc.SpaceAddPrivacy
import com.ska.phone.core.webrtc.ThemeMode
import com.ska.phone.core.webrtc.VoicemailAudioManager
import com.ska.phone.core.webrtc.VoicemailEntity
import com.ska.phone.core.webrtc.VoicemailPlaybackState
import com.ska.phone.core.webrtc.WebRtcCoordinator
import com.ska.phone.core.webrtc.network.SignalingConnectionStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class SettingsUiState(
    val preferences: AppPreferencesState = AppPreferencesState(),
    val simSlots: List<SimSlotInfo> = emptyList(),
    val roleStatus: RoleStatusState = RoleStatusState(false, false),
    val permissions: List<PermissionStatusItem> = emptyList(),
    val blockedNumbers: List<BlockedNumberEntity> = emptyList(),
    val signalingStatus: SignalingConnectionStatus = SignalingConnectionStatus.DISCONNECTED,
    val signalingError: String? = null,
    val pushStatus: PushDiagnosticStatus = PushDiagnosticStatus(),
    val healthCheckResult: String? = null,
    val isTestingHealth: Boolean = false,
    val voicemails: List<VoicemailEntity> = emptyList(),
    val callRecordings: List<CallRecordingEntity> = emptyList(),
    val isSyncingVoicemails: Boolean = false,
    val isUploadingGreeting: Boolean = false,
    val statusMessage: String? = null
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferencesDataStore: AppPreferencesDataStore,
    private val localDataRepository: LocalDataRepository,
    private val simManager: SimManager,
    val roleAndPermissionManager: RoleAndPermissionManager,
    private val webRtcCoordinator: WebRtcCoordinator,
    val voicemailAudioManager: VoicemailAudioManager,
    private val callRecordingManager: CallRecordingManager
) : ViewModel() {

    val voicemailPlaybackState: StateFlow<VoicemailPlaybackState> = voicemailAudioManager.playbackState
    val callRecordingPlaybackState: StateFlow<CallRecordingPlaybackState> = callRecordingManager.playbackState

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
        viewModelScope.launch {
            localDataRepository.voicemails.collect { items ->
                _uiState.update { it.copy(voicemails = items) }
            }
        }
        viewModelScope.launch {
            localDataRepository.callRecordings.collect { items ->
                _uiState.update { it.copy(callRecordings = items) }
            }
        }
        viewModelScope.launch {
            webRtcCoordinator.pushStatus.collect { push ->
                _uiState.update { it.copy(pushStatus = push) }
            }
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
            webRtcCoordinator.syncSimIdentities()
            webRtcCoordinator.refreshServerHealthStatus()
            webRtcCoordinator.syncSpacePrivacy()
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

    fun setDefaultDisappearingSeconds(seconds: Long) {
        viewModelScope.launch {
            preferencesDataStore.setDefaultDisappearingSeconds(seconds)
            val label = com.ska.phone.core.webrtc.PhoneStorageHelper.formatDisappearingDuration(seconds)
            _uiState.update { it.copy(statusMessage = "Default disappearing messages: $label") }
        }
    }

    fun setSpaceAddPrivacy(policy: SpaceAddPrivacy) {
        viewModelScope.launch {
            val result = webRtcCoordinator.updateSpacePrivacy(policy)
            _uiState.update {
                it.copy(
                    statusMessage = result.fold(
                        onSuccess = { resolved -> "Who can add me to Spaces: ${resolved.label}" },
                        onFailure = { err -> err.message ?: "Saved locally; couldn't sync with server" }
                    )
                )
            }
        }
    }

    fun regenerateVirtualNumber() {
        webRtcCoordinator.regenerateAndRegister()
        _uiState.update { it.copy(statusMessage = "New virtual number generated. Old number deactivated.") }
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

    fun syncVoicemails() {
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncingVoicemails = true) }
            webRtcCoordinator.syncVoicemailInbox()
            _uiState.update { it.copy(isSyncingVoicemails = false) }
        }
    }

    fun uploadCustomGreeting(file: File, durationSeconds: Int) {
        viewModelScope.launch {
            _uiState.update { it.copy(isUploadingGreeting = true) }
            val result = webRtcCoordinator.uploadCustomGreeting(file, durationSeconds)
            _uiState.update {
                it.copy(
                    isUploadingGreeting = false,
                    statusMessage = result.fold(
                        onSuccess = { "Custom voicemail greeting saved" },
                        onFailure = { err -> err.message ?: "Failed to upload greeting" }
                    )
                )
            }
        }
    }

    fun deleteCustomGreeting() {
        viewModelScope.launch {
            voicemailAudioManager.stopPlayback()
            val result = webRtcCoordinator.deleteCustomGreeting()
            _uiState.update {
                it.copy(
                    statusMessage = result.fold(
                        onSuccess = { "Custom greeting removed" },
                        onFailure = { "Removed locally; couldn't sync with server" }
                    )
                )
            }
        }
    }

    fun toggleVoicemailPlayback(item: VoicemailEntity) {
        voicemailAudioManager.togglePlayback(item.audioUri)
        if (!item.isRead) {
            viewModelScope.launch {
                localDataRepository.markVoicemailRead(item.id)
            }
        }
    }

    fun deleteVoicemail(item: VoicemailEntity) {
        viewModelScope.launch {
            if (voicemailAudioManager.playbackState.value.activeUri == item.audioUri) {
                voicemailAudioManager.stopPlayback()
            }
            runCatching { File(item.audioUri).delete() }
            localDataRepository.deleteVoicemail(item.id)
            _uiState.update { it.copy(statusMessage = "Voicemail deleted") }
        }
    }

    fun stopVoicemailPlayback() {
        voicemailAudioManager.stopPlayback()
    }

    fun setCallRecordingAutoDeleteDays(days: Int) {
        viewModelScope.launch {
            preferencesDataStore.setCallRecordingAutoDeleteDays(days)
            if (days > 0) {
                callRecordingManager.purgeExpiredRecordings()
            }
            val label = if (days <= 0) "Auto-delete turned off" else "Auto-delete set to $days days"
            _uiState.update { it.copy(statusMessage = label) }
        }
    }

    fun setAlwaysRecordAll(enabled: Boolean) {
        viewModelScope.launch {
            preferencesDataStore.setAlwaysRecordAll(enabled)
            _uiState.update {
                it.copy(
                    statusMessage = if (enabled) {
                        "Auto call recording turned on"
                    } else {
                        "Auto call recording turned off"
                    }
                )
            }
        }
    }

    fun setAlwaysRecordUnknown(enabled: Boolean) {
        viewModelScope.launch {
            preferencesDataStore.setAlwaysRecordUnknown(enabled)
        }
    }

    fun addAlwaysRecordNumber(number: String) {
        val trimmed = number.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch {
            preferencesDataStore.addAlwaysRecordNumber(trimmed)
            _uiState.update { it.copy(statusMessage = "Added to Always record") }
        }
    }

    fun removeAlwaysRecordNumber(number: String) {
        viewModelScope.launch {
            preferencesDataStore.removeAlwaysRecordNumber(number)
        }
    }

    fun toggleCallRecordingPlayback(recording: CallRecordingEntity) {
        callRecordingManager.togglePlayback(recording)
    }

    fun seekCallRecording(recordingId: String, positionMillis: Int) {
        callRecordingManager.seekTo(recordingId, positionMillis)
    }

    fun stopCallRecordingPlayback() {
        callRecordingManager.stopPlayback()
    }

    fun deleteCallRecording(recording: CallRecordingEntity) {
        callRecordingManager.deleteRecording(recording)
        _uiState.update { it.copy(statusMessage = "Recording deleted") }
    }

    fun deleteAllCallRecordings() {
        callRecordingManager.deleteAllRecordings()
        _uiState.update { it.copy(statusMessage = "All recordings deleted") }
    }

    fun createCallRecordingShareIntent(recording: CallRecordingEntity): Intent? {
        return callRecordingManager.createShareIntent(recording)
    }

    override fun onCleared() {
        voicemailAudioManager.stopPlayback()
        voicemailAudioManager.cancelRecording()
        callRecordingManager.stopPlayback()
        super.onCleared()
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }
}
