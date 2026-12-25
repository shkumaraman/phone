package com.ska.phone.feature.messages

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ska.phone.core.telecom.MediaCompressionHelper
import com.ska.phone.core.telecom.normalizePhoneNumber
import com.ska.phone.core.webrtc.AppPreferencesDataStore
import com.ska.phone.core.webrtc.IndianVirtualNumberGenerator
import com.ska.phone.core.webrtc.PhoneStorageHelper
import com.ska.phone.core.webrtc.SpaceBannedMember
import com.ska.phone.core.webrtc.SpaceEffectivePermissions
import com.ska.phone.core.webrtc.SpaceEntity
import com.ska.phone.core.webrtc.SpaceMemberEntity
import com.ska.phone.core.webrtc.SpaceMessageEntity
import com.ska.phone.core.webrtc.SpaceRepository
import com.ska.phone.core.webrtc.SpaceRole
import com.ska.phone.core.webrtc.VoicemailAudioManager
import com.ska.phone.core.webrtc.VoicemailPlaybackState
import com.ska.phone.core.webrtc.WebRtcCoordinator
import com.ska.phone.core.webrtc.decodeSpaceBannedMembers
import com.ska.phone.core.webrtc.evaluateSpacePermissions
import com.ska.phone.core.webrtc.network.PeerAvailability
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject

data class SpaceUiState(
    val activeSpaceId: String = "",
    val activeSpace: SpaceEntity? = null,
    val members: List<SpaceMemberEntity> = emptyList(),
    val bannedMembers: List<SpaceBannedMember> = emptyList(),
    val messages: List<SpaceMessageEntity> = emptyList(),
    val ownNumbers: Set<String> = emptySet(),
    val selfMember: SpaceMemberEntity? = null,
    val permissions: SpaceEffectivePermissions? = null,
    val slowModeRemainingSeconds: Int = 0,
    val pendingAttachment: PendingMediaAttachment? = null,
    val isCompressingMedia: Boolean = false,
    val isBusy: Boolean = false,
    val isSavingSpaceInfo: Boolean = false,
    val isRecordingVoice: Boolean = false,
    val voiceRecordingSeconds: Int = 0,
    val voicePlaybackState: VoicemailPlaybackState = VoicemailPlaybackState(),
    val smsipStatuses: Map<String, PeerAvailability> = emptyMap(),
    val toastMessage: String? = null
)

@HiltViewModel
class SpacesViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val spaceRepository: SpaceRepository,
    private val webRtcCoordinator: WebRtcCoordinator,
    private val preferencesDataStore: AppPreferencesDataStore,
    private val voicemailAudioManager: VoicemailAudioManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(SpaceUiState())
    val uiState: StateFlow<SpaceUiState> = _uiState.asStateFlow()

    private var observeJob: Job? = null
    private var slowModeTickerJob: Job? = null
    private var voiceTimerJob: Job? = null

    init {
        viewModelScope.launch {
            preferencesDataStore.preferencesFlow.collect { prefs ->
                val own = prefs.ownVoipIdentities()
                _uiState.update { state ->
                    val self = state.members.firstOrNull { it.memberNumber in own }
                    val perms = state.activeSpace?.let { evaluateSpacePermissions(it, self) }
                    state.copy(ownNumbers = own, selfMember = self, permissions = perms)
                }
            }
        }
        viewModelScope.launch {
            voicemailAudioManager.playbackState.collect { playback ->
                _uiState.update { it.copy(voicePlaybackState = playback) }
            }
        }
    }

    fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    fun checkSmsipStatus(rawNumber: String) {
        val norm = IndianVirtualNumberGenerator.normalizeToE164(rawNumber)
        if (norm.isBlank()) return
        if (_uiState.value.smsipStatuses[norm] == PeerAvailability.CHECKING) return
        _uiState.update {
            it.copy(smsipStatuses = it.smsipStatuses + (norm to PeerAvailability.CHECKING))
        }
        viewModelScope.launch(Dispatchers.IO) {
            val availability = webRtcCoordinator.checkPeerAvailability(norm)
            _uiState.update {
                it.copy(smsipStatuses = it.smsipStatuses + (norm to availability))
            }
        }
    }

    fun openSpace(spaceId: String) {
        if (spaceId.isBlank()) return
        spaceRepository.activeOpenSpaceId = spaceId
        observeJob?.cancel()
        _uiState.update {
            it.copy(
                activeSpaceId = spaceId,
                pendingAttachment = null,
                slowModeRemainingSeconds = 0
            )
        }
        observeJob = viewModelScope.launch {
            combine(
                spaceRepository.observeSpace(spaceId),
                spaceRepository.observeMembers(spaceId),
                spaceRepository.observeMessages(spaceId),
                preferencesDataStore.preferencesFlow
            ) { space, members, messages, prefs ->
                val own = prefs.ownVoipIdentities()
                val self = members.firstOrNull { it.memberNumber in own }
                val perms = space?.let { evaluateSpacePermissions(it, self) }
                val banned = space?.let { decodeSpaceBannedMembers(it.bannedMembersJson) }.orEmpty()
                SpaceSnapshot(space, members, banned, messages, own, self, perms)
            }.collect { snap ->
                _uiState.update {
                    it.copy(
                        activeSpace = snap.space,
                        members = snap.members,
                        bannedMembers = snap.banned,
                        messages = snap.messages,
                        ownNumbers = snap.own,
                        selfMember = snap.self,
                        permissions = snap.perms
                    )
                }
                restartSlowModeTicker(snap.space, snap.self, snap.perms)
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            spaceRepository.markSpaceRead(spaceId)
            spaceRepository.refreshSpace(spaceId)
        }
    }

    fun closeSpace() {
        cancelVoiceRecording()
        spaceRepository.activeOpenSpaceId = ""
        observeJob?.cancel()
        slowModeTickerJob?.cancel()
        _uiState.update {
            it.copy(
                activeSpaceId = "",
                pendingAttachment = null,
                slowModeRemainingSeconds = 0
            )
        }
    }

    override fun onCleared() {
        cancelVoiceRecording()
        super.onCleared()
    }

    private fun restartSlowModeTicker(
        space: SpaceEntity?,
        self: SpaceMemberEntity?,
        perms: SpaceEffectivePermissions?
    ) {
        slowModeTickerJob?.cancel()
        if (space == null || self == null || perms == null || perms.isSlowModeExempt || space.slowModeSeconds <= 0) {
            _uiState.update { it.copy(slowModeRemainingSeconds = 0) }
            return
        }
        slowModeTickerJob = viewModelScope.launch {
            while (true) {
                val targetMs = self.lastSentAtMillis + space.slowModeSeconds * 1000L
                val remainingMs = targetMs - System.currentTimeMillis()
                if (remainingMs <= 0L) {
                    _uiState.update { it.copy(slowModeRemainingSeconds = 0) }
                    break
                }
                _uiState.update { it.copy(slowModeRemainingSeconds = ((remainingMs + 999L) / 1000L).toInt()) }
                delay(1000L)
            }
        }
    }

    fun createSpace(
        name: String,
        description: String,
        members: List<Pair<String, String>>,
        onCreated: (String) -> Unit
    ) {
        if (name.trim().isEmpty()) {
            _uiState.update { it.copy(toastMessage = "Enter a Space name") }
            return
        }
        if (members.isEmpty()) {
            _uiState.update { it.copy(toastMessage = "Select at least one participant") }
            return
        }
        _uiState.update { it.copy(isBusy = true) }
        viewModelScope.launch(Dispatchers.IO) {
            val result = spaceRepository.createSpace(name, description, members)
            _uiState.update { it.copy(isBusy = false) }
            result.onSuccess { (space, skippedSummary) ->
                if (!skippedSummary.isNullOrBlank()) {
                    _uiState.update { it.copy(toastMessage = skippedSummary) }
                }
                launch(Dispatchers.Main) {
                    openSpace(space.spaceId)
                    onCreated(space.spaceId)
                }
            }.onFailure { err ->
                _uiState.update { it.copy(toastMessage = err.message ?: "Failed to create Space") }
            }
        }
    }

    fun attachMedia(uri: Uri) {
        val perms = _uiState.value.permissions
        if (perms != null && !perms.canSendMedia) {
            _uiState.update { it.copy(toastMessage = "Sending media is disabled in this Space") }
            return
        }
        _uiState.update { it.copy(isCompressingMedia = true) }
        viewModelScope.launch(Dispatchers.IO) {
            val result = MediaCompressionHelper.compressAndSave(
                context = context,
                sourceUri = uri,
                maxDimension = 1280,
                maxBytes = 350_000,
                isEphemeral = false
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
                        toastMessage = err.message ?: "Could not load selected photo"
                    )
                }
            }
        }
    }

    fun attachFile(uri: Uri) {
        val perms = _uiState.value.permissions
        if (perms != null && !perms.canSendMedia) {
            _uiState.update { it.copy(toastMessage = "Sending media is disabled in this Space") }
            return
        }
        _uiState.update { it.copy(isCompressingMedia = true) }
        viewModelScope.launch {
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
                        throw IllegalArgumentException("File too large (max 600 KB)")
                    }
                    val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_").takeLast(64)
                    val isAudio = mimeType.startsWith("audio/", ignoreCase = true)
                    val targetDir = if (isAudio) {
                        PhoneStorageHelper.voicemailDir(context)
                    } else {
                        PhoneStorageHelper.mediaDir(context)
                    }
                    val outFile = File(targetDir, "sp_file_${System.currentTimeMillis()}_$safeName")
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
                                    throw IllegalArgumentException("File too large (max 600 KB)")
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
                    it.copy(
                        isCompressingMedia = false,
                        pendingAttachment = fileAttachment
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isCompressingMedia = false,
                        toastMessage = err.message ?: "Unable to attach file"
                    )
                }
            }
        }
    }

    fun startVoiceRecording() {
        val perms = _uiState.value.permissions
        if (perms != null && (!perms.canSendMessages || !perms.canSendMedia)) {
            _uiState.update { it.copy(toastMessage = perms.disabledReason ?: "Sending voice notes is disabled in this Space") }
            return
        }
        val outFile = voicemailAudioManager.createTempRecordingFile(prefix = "sp_voice")
        voicemailAudioManager.startRecording(outFile).onSuccess {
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
            _uiState.update { it.copy(toastMessage = "Unable to start microphone recording") }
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
            _uiState.update { it.copy(toastMessage = "Recording too short") }
            return
        }
        val sizeBytes = recorded.file.length().toInt()
        if (sizeBytes > 600_000) {
            runCatching { recorded.file.delete() }
            _uiState.update { it.copy(toastMessage = "Voice note too large (max 600 KB)") }
            return
        }
        val spaceId = _uiState.value.activeSpaceId
        if (spaceId.isBlank()) {
            runCatching { recorded.file.delete() }
            return
        }
        val uriString = Uri.fromFile(recorded.file).toString()
        viewModelScope.launch(Dispatchers.IO) {
            val res = spaceRepository.sendMessage(
                spaceId = spaceId,
                body = "",
                mediaUri = uriString,
                mediaMimeType = "audio/mp4",
                mediaSizeBytes = sizeBytes
            )
            res.onFailure { err ->
                _uiState.update { it.copy(toastMessage = err.message ?: "Voice note not sent") }
            }
        }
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

    fun clearAttachment() {
        val previous = _uiState.value.pendingAttachment?.localUri
        _uiState.update { it.copy(pendingAttachment = null) }
        if (previous != null) {
            MediaCompressionHelper.deleteLocalFileIfOwned(context, previous)
        }
    }

    fun sendMessage(text: String) {
        val spaceId = _uiState.value.activeSpaceId
        val attachment = _uiState.value.pendingAttachment
        val cleanText = text.trim()
        if (spaceId.isBlank() || (cleanText.isEmpty() && attachment == null)) return
        _uiState.update { it.copy(pendingAttachment = null) }
        viewModelScope.launch(Dispatchers.IO) {
            val res = spaceRepository.sendMessage(
                spaceId = spaceId,
                body = cleanText,
                mediaUri = attachment?.localUri,
                mediaMimeType = attachment?.mimeType,
                mediaSizeBytes = attachment?.sizeBytes ?: 0
            )
            res.onFailure { err ->
                _uiState.update { it.copy(toastMessage = err.message ?: "Message not sent") }
            }
        }
    }

    fun deleteMessageForMe(messageId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            spaceRepository.deleteMessageForMe(messageId)
        }
    }

    fun deleteMessageForEveryone(message: SpaceMessageEntity) {
        val spaceId = _uiState.value.activeSpaceId
        if (spaceId.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            spaceRepository.deleteMessageForEveryone(spaceId, message)
                .onFailure { err -> _uiState.update { it.copy(toastMessage = err.message ?: "Couldn't delete") } }
        }
    }

    fun deleteMessages(messages: List<SpaceMessageEntity>, deleteForEveryone: Boolean) {
        if (messages.isEmpty()) return
        val spaceId = _uiState.value.activeSpaceId
        viewModelScope.launch(Dispatchers.IO) {
            var errorMsg: String? = null
            messages.forEach { message ->
                if (deleteForEveryone && spaceId.isNotBlank() && !message.deletedForEveryone) {
                    spaceRepository.deleteMessageForEveryone(spaceId, message)
                        .onFailure { err -> errorMsg = err.message ?: "Couldn't delete" }
                } else {
                    spaceRepository.deleteMessageForMe(message.id)
                }
            }
            val msg = when {
                errorMsg != null -> errorMsg
                messages.size == 1 && deleteForEveryone -> "Message deleted for everyone"
                messages.size == 1 -> "Message deleted"
                deleteForEveryone -> "${messages.size} messages deleted for everyone"
                else -> "${messages.size} messages deleted"
            }
            _uiState.update { it.copy(toastMessage = msg) }
        }
    }

    fun pinMessage(message: SpaceMessageEntity) {
        val spaceId = _uiState.value.activeSpaceId
        if (spaceId.isBlank()) return
        val mime = message.mediaMimeType.orEmpty().lowercase()
        val mediaLabel = when {
            mime.startsWith("audio/") -> "Voice note"
            mime.isNotBlank() && !mime.startsWith("image/") -> "File"
            else -> "Photo"
        }
        val preview = when {
            !message.mediaUri.isNullOrBlank() && message.body.isNotBlank() -> "$mediaLabel · ${message.body}"
            !message.mediaUri.isNullOrBlank() -> mediaLabel
            else -> message.body
        }
        viewModelScope.launch(Dispatchers.IO) {
            spaceRepository.pinMessage(spaceId, message.id, preview, message.senderName.ifBlank { message.senderNumber })
                .onSuccess { _uiState.update { it.copy(toastMessage = "Message pinned") } }
                .onFailure { err -> _uiState.update { it.copy(toastMessage = err.message ?: "Couldn't pin message") } }
        }
    }

    fun unpinMessage() {
        val spaceId = _uiState.value.activeSpaceId
        if (spaceId.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            spaceRepository.pinMessage(spaceId, null, null, null)
                .onSuccess { _uiState.update { it.copy(toastMessage = "Message unpinned") } }
                .onFailure { err -> _uiState.update { it.copy(toastMessage = err.message ?: "Couldn't unpin message") } }
        }
    }

    fun updateSpaceInfo(
        name: String,
        description: String,
        avatarTintIndex: Int? = null,
        avatarLocalTempPath: String? = null,
        removeAvatar: Boolean = false,
        onSuccess: () -> Unit = {}
    ) {
        val spaceId = _uiState.value.activeSpaceId
        if (spaceId.isBlank()) return
        _uiState.update { it.copy(isSavingSpaceInfo = true) }
        viewModelScope.launch(Dispatchers.IO) {
            val result = spaceRepository.updateSpaceInfo(
                spaceId = spaceId,
                name = name,
                description = description,
                avatarTintIndex = avatarTintIndex,
                avatarLocalTempPath = avatarLocalTempPath,
                removeAvatar = removeAvatar
            )
            _uiState.update { it.copy(isSavingSpaceInfo = false) }
            result.onSuccess {
                _uiState.update { it.copy(toastMessage = "Space info updated") }
                launch(Dispatchers.Main) { onSuccess() }
            }.onFailure { err ->
                _uiState.update { it.copy(toastMessage = err.message ?: "Couldn't update info") }
            }
        }
    }

    fun updateSpaceRules(
        canSendMessages: Boolean,
        canSendMedia: Boolean,
        canSendLinks: Boolean,
        canAddMembers: Boolean,
        canEditInfo: Boolean,
        canPinMessages: Boolean,
        slowModeSeconds: Int
    ) {
        val spaceId = _uiState.value.activeSpaceId
        if (spaceId.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            spaceRepository.updateSpaceRules(
                spaceId = spaceId,
                canSendMessages = canSendMessages,
                canSendMedia = canSendMedia,
                canSendLinks = canSendLinks,
                canAddMembers = canAddMembers,
                canEditInfo = canEditInfo,
                canPinMessages = canPinMessages,
                slowModeSeconds = slowModeSeconds
            )
                .onSuccess { _uiState.update { it.copy(toastMessage = "Rules updated") } }
                .onFailure { err -> _uiState.update { it.copy(toastMessage = err.message ?: "Couldn't update rules") } }
        }
    }

    fun addMembers(members: List<Pair<String, String>>) {
        val spaceId = _uiState.value.activeSpaceId
        if (spaceId.isBlank() || members.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            spaceRepository.addMembers(spaceId, members)
                .onSuccess { skippedSummary ->
                    val msg = if (!skippedSummary.isNullOrBlank()) {
                        "Members added · $skippedSummary"
                    } else {
                        "Members added"
                    }
                    _uiState.update { it.copy(toastMessage = msg) }
                }
                .onFailure { err -> _uiState.update { it.copy(toastMessage = err.message ?: "Couldn't add members") } }
        }
    }

    fun removeMember(memberNumber: String) {
        val spaceId = _uiState.value.activeSpaceId
        if (spaceId.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            spaceRepository.removeMember(spaceId, memberNumber)
                .onSuccess { _uiState.update { it.copy(toastMessage = "Member removed") } }
                .onFailure { err -> _uiState.update { it.copy(toastMessage = err.message ?: "Couldn't remove member") } }
        }
    }

    fun banMember(memberNumber: String, displayName: String = "") {
        val spaceId = _uiState.value.activeSpaceId
        if (spaceId.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            spaceRepository.banMember(spaceId, memberNumber, displayName)
                .onSuccess { _uiState.update { it.copy(toastMessage = "Member blocked") } }
                .onFailure { err -> _uiState.update { it.copy(toastMessage = err.message ?: "Couldn't block member") } }
        }
    }

    fun unbanMember(memberNumber: String) {
        val spaceId = _uiState.value.activeSpaceId
        if (spaceId.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            spaceRepository.unbanMember(spaceId, memberNumber)
                .onSuccess { _uiState.update { it.copy(toastMessage = "Member unblocked") } }
                .onFailure { err -> _uiState.update { it.copy(toastMessage = err.message ?: "Couldn't unblock member") } }
        }
    }

    fun updateMemberRole(
        memberNumber: String,
        role: SpaceRole,
        adminCanEditInfo: Boolean = false,
        adminCanDeleteMessages: Boolean = false,
        adminCanRestrictMembers: Boolean = false,
        adminCanPinMessages: Boolean = false,
        adminCanAddMembers: Boolean = false,
        adminCanManageRules: Boolean = false,
        isRestricted: Boolean = false,
        restrictedCanSendMessages: Boolean = false,
        restrictedCanSendMedia: Boolean = false,
        restrictedCanSendLinks: Boolean = false
    ) {
        val spaceId = _uiState.value.activeSpaceId
        if (spaceId.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            spaceRepository.updateMemberRoleAndPermissions(
                spaceId = spaceId,
                memberNumber = memberNumber,
                role = role,
                adminCanEditInfo = adminCanEditInfo,
                adminCanDeleteMessages = adminCanDeleteMessages,
                adminCanRestrictMembers = adminCanRestrictMembers,
                adminCanPinMessages = adminCanPinMessages,
                adminCanAddMembers = adminCanAddMembers,
                adminCanManageRules = adminCanManageRules,
                isRestricted = isRestricted,
                restrictedCanSendMessages = restrictedCanSendMessages,
                restrictedCanSendMedia = restrictedCanSendMedia,
                restrictedCanSendLinks = restrictedCanSendLinks
            )
                .onSuccess { _uiState.update { it.copy(toastMessage = "Member updated") } }
                .onFailure { err -> _uiState.update { it.copy(toastMessage = err.message ?: "Couldn't update member") } }
        }
    }

    fun transferOwnership(newOwnerNumber: String) {
        val spaceId = _uiState.value.activeSpaceId
        if (spaceId.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            spaceRepository.transferOwnership(spaceId, newOwnerNumber)
                .onSuccess { _uiState.update { it.copy(toastMessage = "Ownership transferred") } }
                .onFailure { err -> _uiState.update { it.copy(toastMessage = err.message ?: "Couldn't transfer ownership") } }
        }
    }

    fun leaveSpace(spaceId: String, onLeft: () -> Unit = {}) {
        viewModelScope.launch(Dispatchers.IO) {
            spaceRepository.leaveSpace(spaceId)
                .onSuccess {
                    if (_uiState.value.activeSpaceId == spaceId) {
                        closeSpace()
                    }
                    _uiState.update { it.copy(toastMessage = "Left Space") }
                    launch(Dispatchers.Main) { onLeft() }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(toastMessage = err.message ?: "Couldn't leave Space") }
                }
        }
    }

    suspend fun resolveNormalized(raw: String): String {
        val prefs = preferencesDataStore.preferencesFlow.first()
        val norm = normalizePhoneNumber(raw)
        return norm.ifBlank { prefs.virtualNumber }
    }

    private data class SpaceSnapshot(
        val space: SpaceEntity?,
        val members: List<SpaceMemberEntity>,
        val banned: List<SpaceBannedMember>,
        val messages: List<SpaceMessageEntity>,
        val own: Set<String>,
        val self: SpaceMemberEntity?,
        val perms: SpaceEffectivePermissions?
    )
}
