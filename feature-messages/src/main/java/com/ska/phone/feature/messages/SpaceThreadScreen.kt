package com.ska.phone.feature.messages

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ska.phone.core.telecom.ContactPhoneIndex
import com.ska.phone.core.telecom.DeviceContact
import com.ska.phone.core.telecom.MediaCompressionHelper
import com.ska.phone.core.telecom.phoneNumbersMatch
import com.ska.phone.core.webrtc.IndianVirtualNumberGenerator
import com.ska.phone.core.webrtc.PhotoTimerMode
import com.ska.phone.core.webrtc.SpaceMessageEntity
import com.ska.phone.core.webrtc.VoicemailPlaybackState
import com.ska.phone.core.webrtc.containsUrl
import com.ska.phone.core.webrtc.formatSlowModeLabel
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SpaceThreadScreen(
    state: SpaceUiState,
    onBack: () -> Unit,
    onOpenInfo: () -> Unit,
    onSendMessage: (String) -> Unit,
    onAttachMedia: (Uri) -> Unit,
    onClearAttachment: () -> Unit,
    onPinMessage: (SpaceMessageEntity) -> Unit,
    onUnpinMessage: () -> Unit,
    onDeleteForMe: (String) -> Unit,
    onDeleteForEveryone: (SpaceMessageEntity) -> Unit,
    onDeleteMessages: (List<SpaceMessageEntity>, Boolean) -> Unit = { list, everyone ->
        list.forEach { if (everyone) onDeleteForEveryone(it) else onDeleteForMe(it.id) }
    },
    availableThreads: List<UnifiedThreadItem> = emptyList(),
    onForwardMessages: (List<ForwardMessagePayload>, UnifiedThreadItem) -> Unit = { _, _ -> },
    onToast: (String) -> Unit,
    modifier: Modifier = Modifier,
    contacts: List<DeviceContact> = emptyList(),
    onOpenSenderContact: (String) -> Unit = {},
    onAttachFile: (Uri) -> Unit = {},
    onStartVoiceRecording: () -> Unit = {},
    onCancelVoiceRecording: () -> Unit = {},
    onStopAndSendVoiceNote: () -> Unit = {},
    onToggleVoicePlayback: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val clipboard = remember(context) { context.getSystemService(ClipboardManager::class.java) }
    val haptics = LocalHapticFeedback.current
    val space = state.activeSpace
    val perms = state.permissions
    val contactIndex = remember(contacts) { ContactPhoneIndex(contacts) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf("") }
    var isAttachmentDrawerOpen by remember { mutableStateOf(false) }
    var showContactPickerSheet by remember { mutableStateOf(false) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var heldMessage by remember { mutableStateOf<SpaceMessageEntity?>(null) }
    var heldAnchor by remember { mutableStateOf<HeldMessageAnchor?>(null) }
    var selectedMessageIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pendingForwardPayloads by remember { mutableStateOf<List<ForwardMessagePayload>?>(null) }
    var deleteConfirmTargets by remember { mutableStateOf<List<SpaceMessageEntity>?>(null) }
    val isSelectionMode = selectedMessageIds.isNotEmpty()
    val isHoldOverlayVisible = heldMessage != null && heldAnchor != null

    LaunchedEffect(state.messages) {
        val presentIds = state.messages.filterNot { it.isSystemEvent }.map { it.id }.toSet()
        if (selectedMessageIds.any { it !in presentIds }) {
            selectedMessageIds = selectedMessageIds.filter { it in presentIds }.toSet()
        }
    }
    val selectedMessages = remember(state.messages, selectedMessageIds) {
        state.messages.filter { it.id in selectedMessageIds }
    }

    BackHandler {
        when {
            isHoldOverlayVisible -> {
                heldMessage = null
                heldAnchor = null
            }
            pendingForwardPayloads != null -> pendingForwardPayloads = null
            isSelectionMode -> selectedMessageIds = emptySet()
            state.isRecordingVoice -> onCancelVoiceRecording()
            isAttachmentDrawerOpen -> isAttachmentDrawerOpen = false
            else -> onBack()
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            isAttachmentDrawerOpen = false
            onAttachMedia(uri)
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val captured = pendingCameraUri
        pendingCameraUri = null
        if (success && captured != null) {
            onAttachMedia(captured)
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val captureUri = MediaCompressionHelper.createCameraCaptureUri(context)
            pendingCameraUri = captureUri
            takePictureLauncher.launch(captureUri)
        } else {
            onToast("Camera permission is needed to take a photo")
        }
    }

    val launchCamera: () -> Unit = {
        isAttachmentDrawerOpen = false
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            val captureUri = MediaCompressionHelper.createCameraCaptureUri(context)
            pendingCameraUri = captureUri
            takePictureLauncher.launch(captureUri)
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            isAttachmentDrawerOpen = false
            onAttachFile(uri)
        }
    }

    val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            isAttachmentDrawerOpen = false
            onStartVoiceRecording()
        } else {
            onToast("Microphone permission is needed to record voice notes")
        }
    }

    val requestVoiceRecording: () -> Unit = {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            isAttachmentDrawerOpen = false
            onStartVoiceRecording()
        } else {
            recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val canLinksNow = perms?.canSendLinks ?: true
    val insertOneTimeLocation: () -> Unit = {
        if (!canLinksNow) {
            onToast("Sending links is disabled in this Space")
        } else {
            onToast("Getting current location...")
            fetchOneTimeLocation(
                context = context,
                onLocation = { lat, lng ->
                    val url = String.format(Locale.US, "https://maps.google.com/?q=%.6f,%.6f", lat, lng)
                    draft = if (draft.isBlank()) url else "${draft.trimEnd()}\n$url"
                    isAttachmentDrawerOpen = false
                    onToast("Location added to message")
                },
                onError = { msg -> onToast(msg) }
            )
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grantedMap ->
        val granted = grantedMap[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grantedMap[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            insertOneTimeLocation()
        } else {
            onToast("Location permission is needed to share your location")
        }
    }

    val requestOneTimeLocation: () -> Unit = {
        val hasFine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (hasFine || hasCoarse) {
            insertOneTimeLocation()
        } else {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.ACCESS_FINE_LOCATION
                )
            )
        }
    }

    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.lastIndex)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 720.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .threadBlurWhenActive(isHoldOverlayVisible)
        ) {
            if (isSelectionMode) {
                val canCopySelected = selectedMessages.any { !it.deletedForEveryone && it.body.isNotBlank() }
                val canForwardSelected = selectedMessages.any {
                    !it.deletedForEveryone && (it.body.isNotBlank() || !it.mediaUri.isNullOrBlank())
                }
                MessageSelectionTopBar(
                    selectedCount = selectedMessages.size,
                    canCopy = canCopySelected,
                    canForward = canForwardSelected,
                    onClose = { selectedMessageIds = emptySet() },
                    onCopy = {
                        val combined = buildCopiedMessagesText(
                            selectedMessages
                                .filter { !it.deletedForEveryone && it.body.isNotBlank() }
                                .map { it.body }
                        )
                        if (combined.isNotBlank()) {
                            clipboard?.setPrimaryClip(ClipData.newPlainText("messages", combined))
                            onToast(if (selectedMessages.size == 1) "Message copied" else "Messages copied")
                        }
                        selectedMessageIds = emptySet()
                    },
                    onForward = {
                        val payloads = selectedMessages
                            .filter { !it.deletedForEveryone && (it.body.isNotBlank() || !it.mediaUri.isNullOrBlank()) }
                            .map { msg ->
                                ForwardMessagePayload(
                                    body = msg.body,
                                    mediaUri = msg.mediaUri,
                                    mediaMimeType = msg.mediaMimeType,
                                    mediaSizeBytes = msg.mediaSizeBytes
                                )
                            }
                        if (payloads.isNotEmpty()) {
                            pendingForwardPayloads = payloads
                        }
                    },
                    onDelete = {
                        if (selectedMessages.isNotEmpty()) {
                            deleteConfirmTargets = selectedMessages
                        }
                    }
                )
            } else {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 1.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("space_thread_back_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable(onClick = onOpenInfo)
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                                .testTag("space_thread_header_info"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SpaceAvatar(
                                name = space?.name.orEmpty(),
                                tintIndex = space?.avatarTintIndex ?: 0,
                                avatarLocalUri = space?.avatarLocalUri,
                                versionKey = space?.avatarUpdatedAtMillis ?: 0L,
                                size = 40.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = space?.name ?: "Space",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val subtitle = buildString {
                                    append("${state.members.size} participants")
                                    if ((space?.slowModeSeconds ?: 0) > 0) {
                                        append(" · Slow ${formatSlowModeLabel(space?.slowModeSeconds ?: 0)}")
                                    } else if (space?.canSendMessages == false) {
                                        append(" · Broadcast")
                                    }
                                }
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        IconButton(
                            onClick = onOpenInfo,
                            modifier = Modifier.testTag("space_thread_info_button")
                        ) {
                            Icon(Icons.Filled.Info, contentDescription = "Space info")
                        }
                    }
                }
            }

        AnimatedVisibility(visible = !space?.pinnedMessageId.isNullOrBlank()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable {
                        val pinId = space?.pinnedMessageId
                        val idx = state.messages.indexOfFirst { it.id == pinId }
                        if (idx >= 0) {
                            scope.launch { listState.animateScrollToItem(idx) }
                        }
                    }
                    .testTag("space_pinned_banner"),
                color = MaterialTheme.colorScheme.tertiaryContainer,
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.PushPin,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Pinned · ${space?.pinnedMessageSender?.ifBlank { "Message" } ?: "Message"}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = space?.pinnedMessagePreview.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (perms?.canPinMessages == true) {
                        IconButton(onClick = onUnpinMessage) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Unpin message",
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (state.messages.isEmpty()) {
                item(key = "space_empty_hint") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp, horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        SpaceAvatar(
                            name = space?.name.orEmpty(),
                            tintIndex = space?.avatarTintIndex ?: 0,
                            avatarLocalUri = space?.avatarLocalUri,
                            versionKey = space?.avatarUpdatedAtMillis ?: 0L,
                            size = 64.dp
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = space?.name ?: "Space",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = space?.description?.takeIf { it.isNotBlank() }
                                ?: "Say hello to kick off this Space.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
            itemsIndexed(state.messages, key = { _, it -> it.id }) { index, msg ->
                val prev = state.messages.getOrNull(index - 1)
                val isFirstInGroup = prev == null ||
                    prev.isSystemEvent ||
                    prev.isOutgoing != msg.isOutgoing ||
                    (!msg.isOutgoing && !phoneNumbersMatch(prev.senderNumber, msg.senderNumber))
                val topGap = if (index == 0) 0.dp else if (isFirstInGroup) 8.dp else 2.dp
                if (msg.isSystemEvent) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = topGap, bottom = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                text = msg.body,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                            )
                        }
                    }
                } else {
                    val matchedContact = if (!msg.isOutgoing && msg.senderNumber.isNotBlank()) {
                        contactIndex.find(msg.senderNumber)
                    } else {
                        null
                    }
                    val resolvedName = matchedContact?.displayName?.takeIf { it.isNotBlank() }
                        ?: msg.senderName.takeIf { it.isNotBlank() }
                        ?: IndianVirtualNumberGenerator.formatDisplay(msg.senderNumber).ifBlank { msg.senderNumber }
                    val formattedPhone = IndianVirtualNumberGenerator.formatDisplay(msg.senderNumber)
                        .ifBlank { msg.senderNumber }
                    val showSubtleNumber = matchedContact != null &&
                        formattedPhone.isNotBlank() &&
                        !phoneNumbersMatch(resolvedName, formattedPhone)
                    val isSelected = msg.id in selectedMessageIds
                    val toggleSelection = {
                        selectedMessageIds = if (isSelected) {
                            selectedMessageIds - msg.id
                        } else {
                            selectedMessageIds + msg.id
                        }
                    }
                    SpaceMessageBubble(
                        message = msg,
                        showSenderHeader = !msg.isOutgoing && isFirstInGroup && !msg.deletedForEveryone,
                        showSenderAvatar = !msg.isOutgoing && isFirstInGroup,
                        senderDisplayName = resolvedName,
                        senderSubtitleNumber = if (showSubtleNumber) formattedPhone else null,
                        senderPhotoUri = matchedContact?.photoUri,
                        isPinned = space?.pinnedMessageId == msg.id,
                        voicePlaybackState = state.voicePlaybackState,
                        isSelectionMode = isSelectionMode,
                        isSelected = isSelected,
                        onToggleSelect = toggleSelection,
                        onLongPress = { anchor ->
                            if (isSelectionMode) {
                                toggleSelection()
                            } else {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                heldMessage = msg
                                heldAnchor = anchor
                            }
                        },
                        modifier = Modifier.padding(top = topGap),
                        onSenderClick = {
                            if (isSelectionMode) {
                                toggleSelection()
                            } else if (msg.senderNumber.isNotBlank()) {
                                onOpenSenderContact(msg.senderNumber)
                            }
                        },
                        onToggleVoicePlayback = onToggleVoicePlayback,
                        onOpenFile = { uriString, mimeType ->
                            runCatching {
                                val rawPath = if (uriString.startsWith("file://", ignoreCase = true)) {
                                    Uri.parse(uriString).path.orEmpty()
                                } else {
                                    uriString
                                }
                                val file = File(rawPath)
                                val contentUri = FileProvider.getUriForFile(
                                    context,
                                    MediaCompressionHelper.fileProviderAuthority(context),
                                    file
                                )
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(contentUri, mimeType?.takeIf { it.isNotBlank() } ?: "*/*")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(intent)
                            }.onFailure {
                                onToast("No app available to open this file")
                            }
                        }
                    )
                }
            }
        }

        val canSend = perms?.canSendMessages ?: true
        val canMedia = perms?.canSendMedia ?: true
        val canLinks = perms?.canSendLinks ?: true
        val slowRemaining = state.slowModeRemainingSeconds

        if (isSelectionMode) {
            Spacer(modifier = Modifier.height(8.dp))
        } else if (!canSend) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(22.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = perms?.disabledReason ?: "Only admins can send messages",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("space_composer_locked_text")
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                AnimatedVisibility(visible = state.pendingAttachment != null) {
                    val att = state.pendingAttachment
                    if (att != null) {
                        val isImage = att.mimeType.startsWith("image/", ignoreCase = true)
                        Row(
                            modifier = Modifier
                                .padding(bottom = 6.dp, start = 4.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .padding(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isImage) {
                                val previewBitmap = rememberLocalImageBitmap(att.localUri, maxDim = 256)
                                if (previewBitmap != null) {
                                    Image(
                                        bitmap = previewBitmap,
                                        contentDescription = "Selected photo",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(56.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(56.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    }
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.secondaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Description,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = att.displayName?.takeIf { it.isNotBlank() }
                                    ?: if (isImage) "Photo ready" else "File ready",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = onClearAttachment) {
                                Icon(Icons.Filled.Close, contentDescription = "Remove attachment")
                            }
                        }
                    }
                }

                AnimatedVisibility(visible = state.isCompressingMedia) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        Text(
                            text = "Preparing attachment...",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                AnimatedVisibility(visible = slowRemaining > 0) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Timer,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Slow mode · Wait ${slowRemaining}s",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("space_slow_mode_countdown")
                        )
                    }
                }

                val canSubmit = slowRemaining <= 0 && !state.isCompressingMedia &&
                    (draft.isNotBlank() || state.pendingAttachment != null)

                GoogleStyleComposerBar(
                    draft = draft,
                    onDraftChange = { draft = it },
                    placeholder = "Message Space",
                    isAttachmentDrawerOpen = isAttachmentDrawerOpen,
                    onToggleAttachments = { isAttachmentDrawerOpen = !isAttachmentDrawerOpen },
                    onQuickGalleryClick = {
                        isAttachmentDrawerOpen = false
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    showPhotoTimerBadge = false,
                    photoTimerMode = PhotoTimerMode.ALWAYS,
                    onCyclePhotoTimerMode = {},
                    onSelectPhotoTimerMode = {},
                    hasAttachment = state.pendingAttachment != null,
                    canSend = canSubmit,
                    isVoipChannel = true,
                    isRecordingVoice = state.isRecordingVoice,
                    voiceRecordingSeconds = state.voiceRecordingSeconds,
                    onStartVoiceRecord = requestVoiceRecording,
                    onCancelVoiceRecord = onCancelVoiceRecording,
                    onStopAndSendVoiceRecord = onStopAndSendVoiceNote,
                    onSend = {
                        val textToSend = draft.trim()
                        if (!canLinks && containsUrl(textToSend)) {
                            onToast("Sending links is disabled in this Space")
                            return@GoogleStyleComposerBar
                        }
                        draft = ""
                        isAttachmentDrawerOpen = false
                        onSendMessage(textToSend)
                    },
                    showQuickGallery = canMedia,
                    showMicWhenEmpty = canMedia && slowRemaining <= 0
                )
            }

            AnimatedVisibility(visible = isAttachmentDrawerOpen && !state.isRecordingVoice) {
                DraggableAttachmentDrawer(
                    onDismiss = { isAttachmentDrawerOpen = false },
                    onGalleryClick = {
                        isAttachmentDrawerOpen = false
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onCameraClick = launchCamera,
                    onFilesClick = {
                        isAttachmentDrawerOpen = false
                        filePickerLauncher.launch(arrayOf("*/*"))
                    },
                    onContactsClick = {
                        isAttachmentDrawerOpen = false
                        showContactPickerSheet = true
                    },
                    onScheduleClick = null,
                    onLocationClick = requestOneTimeLocation,
                    allowMedia = canMedia
                )
            }
        }
    }

    if (showContactPickerSheet) {
        ComposerContactPickerSheet(
            contacts = contacts,
            onSelectContact = { name, number ->
                val snippet = if (name == number) number else "$name: $number"
                draft = if (draft.isBlank()) snippet else "${draft.trimEnd()}\n$snippet"
            },
            onDismiss = { showContactPickerSheet = false }
        )
        }

        val currentHeld = heldMessage
        val currentAnchor = heldAnchor
        if (currentHeld != null && currentAnchor != null) {
            val matchedHeldContact = if (!currentHeld.isOutgoing && currentHeld.senderNumber.isNotBlank()) {
                contactIndex.find(currentHeld.senderNumber)
            } else {
                null
            }
            val heldResolvedName = matchedHeldContact?.displayName?.takeIf { it.isNotBlank() }
                ?: currentHeld.senderName.takeIf { it.isNotBlank() }
                ?: IndianVirtualNumberGenerator.formatDisplay(currentHeld.senderNumber).ifBlank { currentHeld.senderNumber }
            val canForward = !currentHeld.deletedForEveryone &&
                (currentHeld.body.isNotBlank() || !currentHeld.mediaUri.isNullOrBlank())
            val canCopy = !currentHeld.deletedForEveryone && currentHeld.body.isNotBlank()
            val canSelectMore = !currentHeld.deletedForEveryone

            MessageHoldOverlay(
                anchor = currentAnchor,
                canForward = canForward,
                canCopy = canCopy,
                canSelectMore = canSelectMore,
                onForward = {
                    val target = currentHeld
                    heldMessage = null
                    heldAnchor = null
                    pendingForwardPayloads = listOf(
                        ForwardMessagePayload(
                            body = target.body,
                            mediaUri = target.mediaUri,
                            mediaMimeType = target.mediaMimeType,
                            mediaSizeBytes = target.mediaSizeBytes
                        )
                    )
                },
                onCopy = {
                    val text = currentHeld.body
                    heldMessage = null
                    heldAnchor = null
                    if (text.isNotBlank()) {
                        clipboard?.setPrimaryClip(ClipData.newPlainText("Message", text))
                        onToast("Copied")
                    }
                },
                onDelete = {
                    val target = currentHeld
                    heldMessage = null
                    heldAnchor = null
                    deleteConfirmTargets = listOf(target)
                },
                onSelectMore = {
                    val id = currentHeld.id
                    heldMessage = null
                    heldAnchor = null
                    selectedMessageIds = setOf(id)
                },
                onDismiss = {
                    heldMessage = null
                    heldAnchor = null
                },
                focusedBubble = {
                    SpaceMessageBubble(
                        message = currentHeld,
                        showSenderHeader = false,
                        showSenderAvatar = false,
                        senderDisplayName = heldResolvedName,
                        senderSubtitleNumber = null,
                        senderPhotoUri = null,
                        isPinned = space?.pinnedMessageId == currentHeld.id,
                        voicePlaybackState = state.voicePlaybackState,
                        isOverlayPreview = true,
                        onSenderClick = {},
                        onToggleVoicePlayback = {},
                        onOpenFile = { _, _ -> }
                    )
                }
            )
        }
    }

    pendingForwardPayloads?.let { payloads ->
        ForwardDestinationSheet(
            threads = availableThreads,
            messageCount = payloads.size,
            onSelectDestination = { target ->
                pendingForwardPayloads = null
                selectedMessageIds = emptySet()
                onForwardMessages(payloads, target)
            },
            onDismiss = { pendingForwardPayloads = null }
        )
    }

    deleteConfirmTargets?.let { targets ->
        val canDeleteForEveryone = targets.isNotEmpty() && targets.all {
            !it.deletedForEveryone && (it.isOutgoing || perms?.canDeleteAnyMessage == true)
        }
        val titleText = if (targets.size == 1) "Delete message?" else "Delete ${targets.size} messages?"
        if (canDeleteForEveryone) {
            AlertDialog(
                onDismissRequest = { deleteConfirmTargets = null },
                title = { Text(titleText) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            if (targets.size == 1) {
                                "Choose whether to remove this message for everyone in this Space or only on this device."
                            } else {
                                "Choose whether to remove these messages for everyone in this Space or only on this device."
                            }
                        )
                        Button(
                            onClick = {
                                val toDelete = targets
                                deleteConfirmTargets = null
                                selectedMessageIds = emptySet()
                                onDeleteMessages(toDelete, true)
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("space_confirm_delete_everyone_button")
                        ) {
                            Text("Delete for everyone")
                        }
                        OutlinedButton(
                            onClick = {
                                val toDelete = targets
                                deleteConfirmTargets = null
                                selectedMessageIds = emptySet()
                                onDeleteMessages(toDelete, false)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("space_confirm_delete_me_button")
                        ) {
                            Text("Delete for me")
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { deleteConfirmTargets = null }) {
                        Text("Cancel")
                    }
                }
            )
        } else {
            AlertDialog(
                onDismissRequest = { deleteConfirmTargets = null },
                title = { Text(titleText) },
                text = {
                    Text(
                        if (targets.size == 1) {
                            "Remove this message from this device?"
                        } else {
                            "Remove ${targets.size} selected messages from this device?"
                        }
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val toDelete = targets
                            deleteConfirmTargets = null
                            selectedMessageIds = emptySet()
                            onDeleteMessages(toDelete, false)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        modifier = Modifier.testTag("space_confirm_delete_me_button")
                    ) {
                        Text("Delete")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { deleteConfirmTargets = null }) {
                        Text("Cancel")
                    }
                }
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SpaceMessageBubble(
    message: SpaceMessageEntity,
    showSenderHeader: Boolean,
    showSenderAvatar: Boolean,
    senderDisplayName: String,
    senderSubtitleNumber: String?,
    senderPhotoUri: String?,
    isPinned: Boolean,
    voicePlaybackState: VoicemailPlaybackState,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    isOverlayPreview: Boolean = false,
    onToggleSelect: () -> Unit = {},
    onLongPress: (HeldMessageAnchor) -> Unit = {},
    modifier: Modifier = Modifier,
    onSenderClick: () -> Unit,
    onToggleVoicePlayback: (String) -> Unit,
    onOpenFile: (String, String?) -> Unit
) {
    var bubbleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val context = LocalContext.current
    val timeLabel = remember(message.timestampMillis) {
        DateUtils.formatDateTime(
            context,
            message.timestampMillis,
            DateUtils.FORMAT_SHOW_TIME
        )
    }
    val align = if (message.isOutgoing) Alignment.CenterEnd else Alignment.CenterStart
    val bgColor = if (message.isOutgoing) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val fgColor = if (message.isOutgoing) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val senderTint = remember(message.senderNumber) {
        val idx = kotlin.math.abs(message.senderNumber.hashCode()) % SpaceAvatarPalette.size
        SpaceAvatarPalette[idx].first
    }
    val bubbleShape = remember(message.isOutgoing, showSenderAvatar) {
        if (message.isOutgoing) {
            RoundedCornerShape(topStart = 18.dp, topEnd = 6.dp, bottomStart = 18.dp, bottomEnd = 18.dp)
        } else if (showSenderAvatar) {
            RoundedCornerShape(topStart = 6.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 18.dp)
        } else {
            RoundedCornerShape(18.dp)
        }
    }
    val rowBg = if (!isOverlayPreview && isSelected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
    } else {
        Color.Transparent
    }

    Box(
        modifier = if (isOverlayPreview) {
            modifier
        } else {
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(rowBg)
                .then(
                    if (isSelectionMode) {
                        Modifier.clickable(onClick = onToggleSelect)
                    } else {
                        Modifier
                    }
                )
        },
        contentAlignment = if (isOverlayPreview) Alignment.TopStart else align
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (message.isOutgoing) Arrangement.End else Arrangement.Start
        ) {
            if (!isOverlayPreview && isSelectionMode && !message.isOutgoing) {
                MessageSelectionBadge(
                    selected = isSelected,
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp)
                )
            }
            if (!isOverlayPreview && !message.isOutgoing) {
                if (showSenderAvatar) {
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onSenderClick)
                            .testTag("space_sender_avatar"),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        Box(modifier = Modifier.padding(top = 2.dp)) {
                            RecipientAvatar(
                                name = senderDisplayName,
                                photoUri = senderPhotoUri,
                                size = 32.dp
                            )
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.width(48.dp))
                }
            }

            Surface(
                modifier = Modifier
                    .widthIn(max = if (message.isOutgoing) 290.dp else 264.dp)
                    .then(
                        if (isOverlayPreview) {
                            Modifier
                        } else {
                            Modifier
                                .onGloballyPositioned { bubbleCoords = it }
                                .clip(bubbleShape)
                                .combinedClickable(
                                    onClick = {
                                        if (isSelectionMode) onToggleSelect()
                                    },
                                    onLongClick = {
                                        if (isSelectionMode) {
                                            onToggleSelect()
                                        } else {
                                            val coords = bubbleCoords
                                            if (coords != null && coords.isAttached) {
                                                onLongPress(
                                                    HeldMessageAnchor(
                                                        id = message.id,
                                                        isOutgoing = message.isOutgoing,
                                                        boundsInRoot = coords.boundsInRoot()
                                                    )
                                                )
                                            }
                                        }
                                    }
                                )
                        }
                    ),
                color = bgColor,
                shadowElevation = if (isOverlayPreview) 8.dp else 0.dp,
                shape = bubbleShape
            ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)) {
                        if (showSenderHeader) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(onClick = onSenderClick)
                                    .padding(vertical = 2.dp)
                                    .testTag("space_sender_header"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = senderDisplayName,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = senderTint,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (!senderSubtitleNumber.isNullOrBlank()) {
                                    Text(
                                        text = senderSubtitleNumber,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                        }
                        if (message.deletedForEveryone) {
                            Text(
                                text = "This message was deleted",
                                style = MaterialTheme.typography.bodyMedium,
                                fontStyle = FontStyle.Italic,
                                color = fgColor.copy(alpha = 0.65f)
                            )
                        } else {
                            val mediaUri = message.mediaUri
                            if (!mediaUri.isNullOrBlank()) {
                                val mime = message.mediaMimeType.orEmpty().lowercase()
                                when {
                                    mime.startsWith("audio/") -> {
                                        VoiceMessageBubble(
                                            uriString = mediaUri,
                                            playbackState = voicePlaybackState,
                                            contentColor = fgColor,
                                            onTogglePlay = onToggleVoicePlayback
                                        )
                                    }
                                    mime.isNotBlank() && !mime.startsWith("image/") -> {
                                        FileAttachmentBubble(
                                            uriString = mediaUri,
                                            mimeType = message.mediaMimeType,
                                            contentColor = fgColor,
                                            onOpenFile = { onOpenFile(mediaUri, message.mediaMimeType) }
                                        )
                                    }
                                    else -> {
                                        val mediaBitmap = rememberLocalImageBitmap(mediaUri, maxDim = 900)
                                        if (mediaBitmap != null) {
                                            Image(
                                                bitmap = mediaBitmap,
                                                contentDescription = "Photo",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(max = 220.dp)
                                                    .clip(RoundedCornerShape(14.dp))
                                            )
                                        } else {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(140.dp)
                                                    .clip(RoundedCornerShape(14.dp))
                                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                                            }
                                        }
                                    }
                                }
                                if (message.body.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                }
                            }
                            if (message.body.isNotBlank()) {
                                Text(
                                    text = message.body,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = fgColor
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Row(
                            modifier = Modifier.align(Alignment.End),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (isPinned) {
                                Icon(
                                    imageVector = Icons.Filled.PushPin,
                                    contentDescription = "Pinned",
                                    tint = fgColor.copy(alpha = 0.65f),
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                            Text(
                                text = timeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = fgColor.copy(alpha = 0.65f)
                            )
                        }
                    }
                }
            if (!isOverlayPreview && isSelectionMode && message.isOutgoing) {
                MessageSelectionBadge(
                    selected = isSelected,
                    modifier = Modifier.padding(start = 8.dp, end = 4.dp)
                )
            }
        }
    }
}
