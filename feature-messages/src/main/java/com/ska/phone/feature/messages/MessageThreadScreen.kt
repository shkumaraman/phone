package com.ska.phone.feature.messages

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import kotlin.math.abs
import kotlin.math.hypot
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Mms
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.TimerOff
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.WifiCalling3
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.ska.phone.core.telecom.CallChannel
import com.ska.phone.core.telecom.MediaCompressionHelper
import com.ska.phone.core.telecom.SmartMessageParser
import com.ska.phone.core.telecom.phoneNumbersMatch
import com.ska.phone.core.webrtc.LinkPreviewData
import com.ska.phone.core.webrtc.PhoneStorageHelper
import com.ska.phone.core.webrtc.PhotoTimerMode
import com.ska.phone.core.webrtc.ScheduledMessageStatus
import com.ska.phone.core.webrtc.network.PeerAvailability
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessageThreadScreen(
    state: MessagesUiState,
    onBack: () -> Unit,
    onSelectChannel: (CallChannel) -> Unit,
    onSelectSim: (Int) -> Unit,
    onAttachImage: (Uri) -> Unit,
    onRemoveAttachment: () -> Unit,
    onSend: (String) -> Unit,
    onDeleteMessage: (UnifiedMessageItem, Boolean) -> Unit,
    onDeleteMessages: (List<UnifiedMessageItem>, Boolean) -> Unit = { list, everyone ->
        list.forEach { onDeleteMessage(it, everyone) }
    },
    onForwardMessages: (List<ForwardMessagePayload>, UnifiedThreadItem) -> Unit = { _, _ -> },
    onCyclePhotoTimerMode: () -> Unit = {},
    onSelectPhotoTimerMode: (PhotoTimerMode) -> Unit = {},
    onConsumeTimedPhoto: (String) -> Unit = {},
    onTextZoomScaleChanged: (Float) -> Unit = {},
    onTextZoomScaleCommit: (Float) -> Unit = {},
    onSimCall: (String, Int?) -> Unit,
    onVoipCall: (String) -> Unit,
    onVideoCall: (String) -> Unit,
    onFallbackUseSim: () -> Unit,
    onFallbackQueue: () -> Unit,
    onFallbackDismiss: () -> Unit,
    onCreateMmsFallbackIntent: () -> Intent?,
    onSendMmsViaSmsip: () -> Unit,
    onDismissMmsFallback: () -> Unit,
    loadPreviewBitmap: suspend (String) -> Bitmap? = { null },
    onScheduleMessage: (String, Long) -> Unit = { _, _ -> },
    onSendScheduledNow: (String) -> Unit = {},
    onCancelScheduled: (String) -> Unit = {},
    onRescheduleMessage: (String, Long) -> Unit = { _, _ -> },
    onDeleteScheduled: (String) -> Unit = {},
    onCopyMessage: (String) -> Unit = {},
    onOpenContact: () -> Unit = {},
    onAttachFile: (Uri) -> Unit = {},
    onStartVoiceRecording: () -> Unit = {},
    onCancelVoiceRecording: () -> Unit = {},
    onStopAndSendVoiceNote: () -> Unit = {},
    onToggleVoicePlayback: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var draft by remember { mutableStateOf("") }
    var isAttachmentDrawerOpen by remember { mutableStateOf(false) }
    var showContactPickerSheet by remember { mutableStateOf(false) }
    var heldMessage by remember { mutableStateOf<UnifiedMessageItem?>(null) }
    var heldAnchor by remember { mutableStateOf<HeldMessageAnchor?>(null) }
    var selectedMessageIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pendingForwardPayloads by remember { mutableStateOf<List<ForwardMessagePayload>?>(null) }
    var deleteConfirmTargets by remember { mutableStateOf<List<UnifiedMessageItem>?>(null) }
    val isSelectionMode = selectedMessageIds.isNotEmpty()
    val isHoldOverlayVisible = heldMessage != null && heldAnchor != null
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
    val context = LocalContext.current
    val clipboard = remember(context) { context.getSystemService(ClipboardManager::class.java) }
    val haptics = LocalHapticFeedback.current
    var showMediaPickerSheet by remember { mutableStateOf(false) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var viewerItem by remember { mutableStateOf<UnifiedMessageItem?>(null) }
    var selectedPhoneNumber by remember { mutableStateOf<String?>(null) }
    var showScheduleSheet by remember { mutableStateOf(false) }
    var showScheduledQueueSheet by remember { mutableStateOf(false) }
    var isPinching by remember { mutableStateOf(false) }
    var localZoomScale by remember { mutableFloatStateOf(state.messageTextZoomScale.coerceIn(1.0f, 2.0f)) }
    LaunchedEffect(state.messageTextZoomScale) {
        if (!isPinching) {
            localZoomScale = state.messageTextZoomScale.coerceIn(1.0f, 2.0f)
        }
    }
    LaunchedEffect(state.activeMessages) {
        val presentIds = state.activeMessages.map { it.id }.toSet()
        if (selectedMessageIds.any { it !in presentIds }) {
            selectedMessageIds = selectedMessageIds.filter { it in presentIds }.toSet()
        }
    }
    val selectedMessages = remember(state.activeMessages, selectedMessageIds) {
        state.activeMessages.filter { it.id in selectedMessageIds }
    }
    val listState = rememberLazyListState()
    val pendingForThread = remember(state.scheduledMessages, state.activePeerAddress) {
        if (state.activePeerAddress.isBlank()) {
            0
        } else {
            state.scheduledMessages.count {
                it.status == ScheduledMessageStatus.SCHEDULED.name &&
                    phoneNumbersMatch(it.peerAddress, state.activePeerAddress)
            }
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onAttachImage(uri)
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val captured = pendingCameraUri
        pendingCameraUri = null
        if (success && captured != null) {
            onAttachImage(captured)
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
            onCopyMessage("Camera permission is needed to take a photo")
        }
    }

    val launchCamera: () -> Unit = {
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
            onCopyMessage("Microphone permission is needed to record voice notes")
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

    val insertOneTimeLocation: () -> Unit = {
        onCopyMessage("Getting current location...")
        fetchOneTimeLocation(
            context = context,
            onLocation = { lat, lng ->
                val url = String.format(Locale.US, "https://maps.google.com/?q=%.6f,%.6f", lat, lng)
                draft = if (draft.isBlank()) url else "${draft.trimEnd()}\n$url"
                isAttachmentDrawerOpen = false
                onCopyMessage("Location added to message")
            },
            onError = { msg -> onCopyMessage(msg) }
        )
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        val granted = perms[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            insertOneTimeLocation()
        } else {
            onCopyMessage("Location permission is needed to share your location")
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

    val hasAttachment = state.pendingAttachment != null
    val canSend = (draft.isNotBlank() || hasAttachment) && !state.isCompressingMedia

    LaunchedEffect(state.activeMessages.size) {
        if (state.activeMessages.isNotEmpty()) {
            listState.animateScrollToItem(state.activeMessages.lastIndex)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 680.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .threadBlurWhenActive(isHoldOverlayVisible)
        ) {
            if (isSelectionMode) {
                val canCopySelected = selectedMessages.any { !it.deletedForEveryone && it.body.isNotBlank() }
                val canForwardSelected = selectedMessages.any {
                    !it.deletedForEveryone && !it.photoExpired && (it.body.isNotBlank() || !it.mediaUri.isNullOrBlank())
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
                            onCopyMessage(if (selectedMessages.size == 1) "Message copied" else "Messages copied")
                        }
                        selectedMessageIds = emptySet()
                    },
                    onForward = {
                        val payloads = selectedMessages
                            .filter { !it.deletedForEveryone && !it.photoExpired && (it.body.isNotBlank() || !it.mediaUri.isNullOrBlank()) }
                            .map { msg ->
                                ForwardMessagePayload(
                                    body = msg.body,
                                    mediaUri = msg.mediaUri,
                                    mediaMimeType = msg.mediaMimeType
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
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("thread_back_button")) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(
                                    enabled = state.activePeerAddress.isNotBlank(),
                                    onClick = onOpenContact
                                )
                                .padding(horizontal = 4.dp, vertical = 6.dp)
                                .testTag("thread_header_contact_info"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RecipientAvatar(
                                name = state.activePeerName.ifBlank { state.activePeerAddress },
                                photoUri = state.activePeerPhotoUri,
                                size = 38.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = state.activePeerName.ifBlank { state.activePeerAddress },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = state.activePeerAddress,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (state.isCallableThread) {
                            if (!state.isReadOnlyThread) {
                                IconButton(
                                    onClick = { onVideoCall(state.activePeerAddress) },
                                    modifier = Modifier.testTag("thread_video_call_button")
                                ) {
                                    Icon(Icons.Filled.Videocam, contentDescription = "Video call", tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                            IconButton(
                                onClick = { onSimCall(state.activePeerAddress, state.selectedSimId) },
                                modifier = Modifier.testTag("thread_sim_call_button")
                            ) {
                                Icon(Icons.Filled.Call, contentDescription = "Call", tint = MaterialTheme.colorScheme.secondary)
                            }
                            if (!state.isReadOnlyThread) {
                                IconButton(
                                    onClick = { onVoipCall(state.activePeerAddress) },
                                    modifier = Modifier.testTag("thread_voip_call_button")
                                ) {
                                    Icon(Icons.Filled.WifiCalling3, contentDescription = "VoIP Call", tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
            }

        if (state.composerChannel == CallChannel.VOIP && state.activeDisappearingSeconds > 0L) {
            Surface(
                onClick = onOpenContact,
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("thread_disappearing_banner")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Timer,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Disappearing messages · ${PhoneStorageHelper.formatDisappearingDuration(state.activeDisappearingSeconds)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        val latestOnZoomCommit by rememberUpdatedState(onTextZoomScaleCommit)
        val latestZoomScale by rememberUpdatedState(localZoomScale)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var pinchStarted = false
                        var startSpan = 0f
                        var startScale = latestZoomScale
                        var activePair: Pair<Long, Long>? = null
                        var smoothedScale = latestZoomScale
                        try {
                            do {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.size >= 2) {
                                    val first = pressed[0]
                                    val second = pressed[1]
                                    val pair = first.id.value to second.id.value
                                    val span = hypot(
                                        first.position.x - second.position.x,
                                        first.position.y - second.position.y
                                    )
                                    if (span >= 40f) {
                                        if (!pinchStarted || activePair != pair) {
                                            pinchStarted = true
                                            isPinching = true
                                            activePair = pair
                                            startSpan = span
                                            startScale = smoothedScale
                                        } else if (startSpan >= 40f) {
                                            val rawTarget = (startScale * (span / startSpan)).coerceIn(1.0f, 2.0f)
                                            smoothedScale += (rawTarget - smoothedScale) * 0.45f
                                            val clamped = smoothedScale.coerceIn(1.0f, 2.0f)
                                            if (abs(clamped - latestZoomScale) >= 0.012f ||
                                                (clamped == 1.0f && latestZoomScale != 1.0f) ||
                                                (clamped == 2.0f && latestZoomScale != 2.0f)
                                            ) {
                                                localZoomScale = clamped
                                            }
                                        }
                                        event.changes.forEach { it.consume() }
                                    }
                                } else if (pinchStarted) {
                                    activePair = null
                                }
                            } while (event.changes.any { it.pressed })
                        } finally {
                            if (pinchStarted) {
                                isPinching = false
                                val finalScale = localZoomScale.coerceIn(1.0f, 2.0f)
                                localZoomScale = finalScale
                                latestOnZoomCommit(finalScale)
                            }
                        }
                    }
                }
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(state.activeMessages, key = { it.id }, contentType = { "message" }) { msg ->
                    val isSelected = msg.id in selectedMessageIds
                    val toggleSelection = {
                        selectedMessageIds = if (isSelected) {
                            selectedMessageIds - msg.id
                        } else {
                            selectedMessageIds + msg.id
                        }
                    }
                    MessageBubble(
                        item = msg,
                        textScale = localZoomScale,
                        linkPreviews = state.linkPreviews,
                        loadPreviewBitmap = loadPreviewBitmap,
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
                        onImageClick = {
                            val mime = msg.mediaMimeType?.lowercase().orEmpty()
                            val isImage = mime.isBlank() || mime.startsWith("image/")
                            if (isImage && !msg.photoExpired && !msg.deletedForEveryone && !msg.mediaUri.isNullOrBlank()) {
                                viewerItem = msg
                            }
                        },
                        onOtpCopy = { otp ->
                            clipboard?.setPrimaryClip(ClipData.newPlainText("OTP", otp))
                            onCopyMessage("OTP copied: $otp")
                        },
                        onPhoneClick = { number -> selectedPhoneNumber = number },
                        onUrlClick = { url ->
                            runCatching {
                                val browseIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                context.startActivity(browseIntent)
                            }.onFailure {
                                onCopyMessage("Unable to open link")
                            }
                        },
                        voicePlaybackState = state.voicePlaybackState,
                        onToggleVoicePlayback = onToggleVoicePlayback,
                        onOpenFile = { uriString, mimeType ->
                            val shareUri = MediaCompressionHelper.toShareableUri(context, uriString)
                            if (shareUri != null) {
                                runCatching {
                                    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(shareUri, mimeType ?: "*/*")
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(viewIntent)
                                }.onFailure {
                                    onCopyMessage("No app found to open this file")
                                }
                            } else {
                                onCopyMessage("File unavailable")
                            }
                        }
                    )
                }
            }
        }

        if (pendingForThread > 0 && !isSelectionMode) {
            ScheduledMessagesBanner(
                count = pendingForThread,
                label = if (pendingForThread == 1) "1 scheduled message in this chat" else "$pendingForThread scheduled messages in this chat",
                onClick = { showScheduledQueueSheet = true },
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }

        if (isSelectionMode) {
            Spacer(modifier = Modifier.navigationBarsPadding())
        } else if (state.isReadOnlyThread) {
            ReadOnlySenderBanner(senderAddress = state.activePeerAddress)
        } else {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 2.dp
        ) {
            Column(
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    val smsipDisabled = !state.isSelfChat && (
                        state.activePeerAvailability == PeerAvailability.UNREGISTERED ||
                            state.activePeerAvailability == PeerAvailability.INACTIVE
                        )
                    val statusHint = if (state.isSelfChat) {
                        null
                    } else {
                        when (state.activePeerAvailability) {
                            PeerAvailability.UNREGISTERED -> "Not on SMSIP · Using SIM"
                            PeerAvailability.INACTIVE -> "Number inactive on SMSIP · Using SIM"
                            PeerAvailability.OFFLINE -> if (state.composerChannel == CallChannel.VOIP) {
                                "Recipient offline · Messages will queue"
                            } else {
                                null
                            }
                            else -> null
                        }
                    }
                    if (statusHint != null && !state.isRecordingVoice) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                                .testTag("smsip_status_hint"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = statusHint,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (!state.isSelfChat && !state.isRecordingVoice && !isAttachmentDrawerOpen) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(bottom = 6.dp)
                        ) {
                            if (state.simSlots.isEmpty()) {
                                item(key = "composer_sim_default") {
                                    FilterChip(
                                        selected = state.composerChannel == CallChannel.SIM,
                                        onClick = { onSelectChannel(CallChannel.SIM) },
                                        label = { Text(if (hasAttachment) "MMS" else "SMS") },
                                        leadingIcon = { Icon(Icons.Filled.SimCard, null, Modifier.size(16.dp)) },
                                        modifier = Modifier.testTag("composer_mode_sim")
                                    )
                                }
                            } else {
                                items(state.simSlots, key = { "sim_${it.subscriptionId}" }) { slot ->
                                    val isSelected = state.composerChannel == CallChannel.SIM &&
                                        state.selectedSimId == slot.subscriptionId
                                    val label = if (hasAttachment) "${slot.shortLabel} MMS" else slot.shortLabel
                                    FilterChip(
                                        selected = isSelected,
                                        onClick = {
                                            onSelectChannel(CallChannel.SIM)
                                            onSelectSim(slot.subscriptionId)
                                        },
                                        label = { Text(label) },
                                        leadingIcon = { Icon(Icons.Filled.SimCard, null, Modifier.size(16.dp)) },
                                        modifier = Modifier.testTag("composer_mode_sim_${slot.slotIndex + 1}")
                                    )
                                }
                            }
                            item(key = "composer_smsip") {
                                val smsipLabel = when (state.activePeerAvailability) {
                                    PeerAvailability.UNREGISTERED -> "Not on SMSIP"
                                    PeerAvailability.INACTIVE -> "Inactive"
                                    else -> "SMSIP"
                                }
                                FilterChip(
                                    selected = !smsipDisabled && state.composerChannel == CallChannel.VOIP,
                                    enabled = !smsipDisabled,
                                    onClick = { onSelectChannel(CallChannel.VOIP) },
                                    label = { Text(smsipLabel) },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.Chat, null, Modifier.size(16.dp)) },
                                    modifier = Modifier.testTag("composer_mode_voip")
                                )
                            }
                        }
                    }

                    AnimatedVisibility(visible = state.isCompressingMedia || state.pendingAttachment != null) {
                        val isImageAtt = state.pendingAttachment == null ||
                            state.pendingAttachment.mimeType.startsWith("image/", ignoreCase = true)
                        AttachmentPreviewStrip(
                            attachment = state.pendingAttachment,
                            isCompressing = state.isCompressingMedia,
                            modeLabel = when {
                                state.isSelfChat -> if (isImageAtt) "Photo" else "Saved"
                                state.composerChannel == CallChannel.VOIP -> "SMSIP"
                                else -> "MMS"
                            },
                            photoTimerBadge = if (!state.isSelfChat && isImageAtt && state.composerChannel == CallChannel.VOIP && state.photoTimerMode != PhotoTimerMode.ALWAYS) {
                                state.photoTimerMode.displayLabel
                            } else {
                                null
                            },
                            onRemove = onRemoveAttachment
                        )
                    }

                    GoogleStyleComposerBar(
                        draft = draft,
                        onDraftChange = { draft = it },
                        placeholder = when {
                            hasAttachment -> "Add caption"
                            state.isSelfChat -> "Message"
                            state.composerChannel == CallChannel.VOIP -> "SMSIP message"
                            else -> "Text message"
                        },
                        isAttachmentDrawerOpen = isAttachmentDrawerOpen,
                        onToggleAttachments = {
                            isAttachmentDrawerOpen = !isAttachmentDrawerOpen
                        },
                        onQuickGalleryClick = {
                            isAttachmentDrawerOpen = false
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        showPhotoTimerBadge = !state.isSelfChat && state.composerChannel == CallChannel.VOIP && !smsipDisabled,
                        photoTimerMode = state.photoTimerMode,
                        onCyclePhotoTimerMode = onCyclePhotoTimerMode,
                        onSelectPhotoTimerMode = onSelectPhotoTimerMode,
                        hasAttachment = hasAttachment,
                        canSend = canSend,
                        isVoipChannel = state.composerChannel == CallChannel.VOIP,
                        isRecordingVoice = state.isRecordingVoice,
                        voiceRecordingSeconds = state.voiceRecordingSeconds,
                        onStartVoiceRecord = requestVoiceRecording,
                        onCancelVoiceRecord = onCancelVoiceRecording,
                        onStopAndSendVoiceRecord = onStopAndSendVoiceNote,
                        onSend = {
                            if (canSend) {
                                onSend(draft)
                                draft = ""
                                isAttachmentDrawerOpen = false
                            }
                        }
                    )
                }

                AnimatedVisibility(visible = isAttachmentDrawerOpen && !state.isRecordingVoice) {
                    DraggableAttachmentDrawer(
                        onDismiss = { isAttachmentDrawerOpen = false },
                        onGalleryClick = {
                            isAttachmentDrawerOpen = false
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onCameraClick = {
                            isAttachmentDrawerOpen = false
                            launchCamera()
                        },
                        onFilesClick = {
                            filePickerLauncher.launch(arrayOf("*/*"))
                        },
                        onContactsClick = {
                            isAttachmentDrawerOpen = false
                            showContactPickerSheet = true
                        },
                        onScheduleClick = {
                            if (draft.isBlank()) {
                                onCopyMessage("Type a message first to schedule")
                            } else {
                                isAttachmentDrawerOpen = false
                                showScheduleSheet = true
                            }
                        },
                        onLocationClick = {
                            requestOneTimeLocation()
                        }
                    )
                }
            }
        }
        }
        }

        val currentHeld = heldMessage
        val currentAnchor = heldAnchor
        if (currentHeld != null && currentAnchor != null) {
            MessageHoldOverlay(
                anchor = currentAnchor,
                canForward = !currentHeld.deletedForEveryone &&
                    !currentHeld.photoExpired &&
                    (currentHeld.body.isNotBlank() || !currentHeld.mediaUri.isNullOrBlank()),
                canCopy = !currentHeld.deletedForEveryone && currentHeld.body.isNotBlank(),
                canSelectMore = !currentHeld.deletedForEveryone,
                onForward = {
                    heldMessage = null
                    heldAnchor = null
                    pendingForwardPayloads = listOf(
                        ForwardMessagePayload(
                            body = currentHeld.body,
                            mediaUri = currentHeld.mediaUri,
                            mediaMimeType = currentHeld.mediaMimeType
                        )
                    )
                },
                onCopy = {
                    val body = currentHeld.body
                    heldMessage = null
                    heldAnchor = null
                    if (body.isNotBlank()) {
                        clipboard?.setPrimaryClip(ClipData.newPlainText("message", body))
                        onCopyMessage("Message copied")
                    }
                },
                onDelete = {
                    heldMessage = null
                    heldAnchor = null
                    deleteConfirmTargets = listOf(currentHeld)
                },
                onSelectMore = {
                    val targetId = currentHeld.id
                    heldMessage = null
                    heldAnchor = null
                    selectedMessageIds = setOf(targetId)
                },
                onDismiss = {
                    heldMessage = null
                    heldAnchor = null
                },
                focusedBubble = {
                    MessageBubble(
                        item = currentHeld,
                        textScale = localZoomScale,
                        linkPreviews = state.linkPreviews,
                        loadPreviewBitmap = loadPreviewBitmap,
                        isOverlayPreview = true,
                        onImageClick = {},
                        onOtpCopy = {},
                        onPhoneClick = {},
                        onUrlClick = {},
                        voicePlaybackState = state.voicePlaybackState,
                        onToggleVoicePlayback = {},
                        onOpenFile = { _, _ -> }
                    )
                }
            )
        }
    }

    if (showContactPickerSheet) {
        ComposerContactPickerSheet(
            contacts = state.contacts,
            onSelectContact = { name, number ->
                val formatted = if (name != number) "$name\n$number" else number
                draft = if (draft.isBlank()) formatted else "${draft.trimEnd()}\n$formatted"
            },
            onDismiss = { showContactPickerSheet = false }
        )
    }

    selectedPhoneNumber?.let { phone ->
        PhoneNumberActionSheet(
            phoneNumber = phone,
            onCopy = {
                clipboard?.setPrimaryClip(ClipData.newPlainText("Phone number", phone))
                onCopyMessage("Number copied")
            },
            onSimCall = { onSimCall(phone, state.selectedSimId) },
            onVoipCall = { onVoipCall(phone) },
            onDismiss = { selectedPhoneNumber = null }
        )
    }

    if (showScheduleSheet && draft.isNotBlank()) {
        val isVoip = state.composerChannel == CallChannel.VOIP
        val activeSimLabel = state.simSlots.firstOrNull { it.subscriptionId == state.selectedSimId }?.shortLabel
        ScheduleMessageSheet(
            messagePreview = draft.trim(),
            channelLabel = if (isVoip) "SMSIP" else (activeSimLabel ?: "SIM SMS"),
            isVoip = isVoip,
            onConfirm = { scheduledAt ->
                onScheduleMessage(draft, scheduledAt)
                draft = ""
            },
            onDismiss = { showScheduleSheet = false }
        )
    }

    if (showScheduledQueueSheet) {
        ScheduledMessagesQueueSheet(
            scheduledMessages = state.scheduledMessages,
            filterPeerAddress = state.activePeerAddress,
            onSendNow = onSendScheduledNow,
            onCancel = onCancelScheduled,
            onReschedule = onRescheduleMessage,
            onDelete = onDeleteScheduled,
            onDismiss = { showScheduledQueueSheet = false }
        )
    }

    if (showMediaPickerSheet) {
        MediaPickerSheet(
            onPickGallery = {
                photoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onTakePhoto = launchCamera,
            onDismiss = { showMediaPickerSheet = false }
        )
    }

    viewerItem?.let { item ->
        val uri = item.mediaUri
        if (!uri.isNullOrBlank() && !item.photoExpired && !item.deletedForEveryone) {
            FullScreenImageViewerDialog(
                uriString = uri,
                mimeType = item.mediaMimeType ?: "image/jpeg",
                photoTimerMode = item.photoTimerMode,
                consumeOnFinish = item.photoTimerMode != PhotoTimerMode.ALWAYS,
                onDismiss = { viewerItem = null },
                onExpirePhoto = { onConsumeTimedPhoto(item.id) },
                onShareError = onCopyMessage
            )
        }
    }

    pendingForwardPayloads?.let { payloads ->
        ForwardDestinationSheet(
            threads = state.threads,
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
            it.channel == CallChannel.VOIP && it.isOutgoing && !it.deletedForEveryone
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
                                "Choose whether to remove this SMSIP message for everyone or only on this device."
                            } else {
                                "Choose whether to remove these SMSIP messages for everyone or only on this device."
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
                                .testTag("confirm_delete_everyone_button")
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
                                .testTag("confirm_delete_message_button")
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
                            "Remove this message from the conversation?"
                        } else {
                            "Remove ${targets.size} selected messages from the conversation?"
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
                        modifier = Modifier.testTag("confirm_delete_message_button")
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

    if (state.pendingFallbackBody != null || state.pendingFallbackAttachment != null) {
        val simLabel = state.simSlots.firstOrNull { it.subscriptionId == state.selectedSimId }?.shortLabel ?: "SIM"
        val isPhotoFallback = state.pendingFallbackAttachment != null
        ModalBottomSheet(
            onDismissRequest = onFallbackDismiss,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.errorContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.CloudOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                Text("SMSIP signaling is offline", style = MaterialTheme.typography.titleLarge)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (isPhotoFallback) {
                        "Send this photo as carrier MMS via $simLabel, or queue it for SMSIP delivery?"
                    } else {
                        "Send this message as a standard SMS via $simLabel, or queue it for SMSIP delivery?"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(20.dp))
                Button(
                    onClick = onFallbackUseSim,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary
                    ),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                ) {
                    Text(if (isPhotoFallback) "Send via $simLabel MMS" else "Send via $simLabel SMS")
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onFallbackQueue,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("Queue for SMSIP")
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onFallbackDismiss,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("Cancel")
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    state.pendingMmsFallback?.let { fallback ->
        ModalBottomSheet(
            onDismissRequest = onDismissMmsFallback,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Mms,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                val isImageFallback = fallback.attachment.mimeType.startsWith("image/", ignoreCase = true)
                Text(
                    text = if (isImageFallback) "Carrier MMS unavailable" else "Cannot send via SIM SMS",
                    style = MaterialTheme.typography.titleLarge
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = fallback.reason,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(20.dp))
                Button(
                    onClick = onSendMmsViaSmsip,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("mms_fallback_smsip_button")
                ) {
                    Text("Send via SMSIP instead")
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        val intent = onCreateMmsFallbackIntent()
                        onDismissMmsFallback()
                        if (intent != null) {
                            runCatching {
                                context.startActivity(Intent.createChooser(intent, if (isImageFallback) "Send photo" else "Share file"))
                            }.onFailure {
                                onCopyMessage("No compatible app found")
                            }
                        }
                    },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("mms_fallback_system_button")
                ) {
                    Text(if (isImageFallback) "Open system MMS / Share" else "Share via another app")
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onDismissMmsFallback,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("Cancel")
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DottedPhotoTimerBadge(
    mode: PhotoTimerMode,
    onTapCycle: () -> Unit,
    onSelectMode: (PhotoTimerMode) -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val isActive = mode != PhotoTimerMode.ALWAYS
    val strokeColor = if (isActive) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val fillColor = if (isActive) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
    } else {
        Color.Transparent
    }
    val textColor = if (isActive) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Box(contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .combinedClickable(
                    onClick = onTapCycle,
                    onLongClick = { menuExpanded = true }
                )
                .semantics { contentDescription = "Photo timer: ${mode.displayLabel}" }
                .testTag("photo_timer_badge"),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier.size(30.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    if (fillColor != Color.Transparent) {
                        drawCircle(color = fillColor)
                    }
                    drawCircle(
                        color = strokeColor,
                        style = Stroke(
                            width = 1.6.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(
                                intervals = floatArrayOf(3.dp.toPx(), 2.5.dp.toPx()),
                                phase = 0f
                            )
                        )
                    )
                }
                Text(
                    text = mode.shortBadge,
                    fontSize = if (mode.shortBadge.length > 2) 9.sp else 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = textColor,
                    maxLines = 1
                )
            }
        }
        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false }
        ) {
            PhotoTimerMode.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text("${option.displayLabel} (${option.shortBadge})") },
                    onClick = {
                        menuExpanded = false
                        onSelectMode(option)
                    }
                )
            }
        }
    }
}

@Composable
private fun MaskedTimedPhotoCard(
    mode: PhotoTimerMode,
    isOutgoing: Boolean,
    contentColor: Color,
    textScale: Float,
    onClick: () -> Unit
) {
    val dashColor = contentColor.copy(alpha = 0.8f)
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp)
            .testTag("masked_timed_photo_card"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier.size(34.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    color = dashColor,
                    style = Stroke(
                        width = 1.7.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(
                            intervals = floatArrayOf(3.dp.toPx(), 2.5.dp.toPx()),
                            phase = 0f
                        )
                    )
                )
            }
            Text(
                text = mode.shortBadge,
                fontSize = if (mode.shortBadge.length > 2) 10.sp else 12.sp,
                fontWeight = FontWeight.Bold,
                color = contentColor,
                maxLines = 1
            )
        }
        Column(modifier = Modifier.weight(1f, fill = false)) {
            Text(
                text = if (mode == PhotoTimerMode.ONCE) "View-once photo" else "Timed photo · ${mode.shortBadge}",
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 14.sp * textScale
                ),
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (isOutgoing) "Protected · Tap to preview" else "Tap to view",
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 12.sp * textScale
                ),
                color = contentColor.copy(alpha = 0.82f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    item: UnifiedMessageItem,
    textScale: Float,
    linkPreviews: Map<String, LinkPreviewData>,
    loadPreviewBitmap: suspend (String) -> Bitmap?,
    onImageClick: () -> Unit,
    onOtpCopy: (String) -> Unit,
    onPhoneClick: (String) -> Unit,
    onUrlClick: (String) -> Unit,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    isOverlayPreview: Boolean = false,
    onToggleSelect: () -> Unit = {},
    onLongPress: (HeldMessageAnchor) -> Unit = {},
    voicePlaybackState: com.ska.phone.core.webrtc.VoicemailPlaybackState = com.ska.phone.core.webrtc.VoicemailPlaybackState(),
    onToggleVoicePlayback: (String) -> Unit = {},
    onOpenFile: (String, String?) -> Unit = { _, _ -> }
) {
    var bubbleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val triggerHold: () -> Unit = {
        val coords = bubbleCoords
        if (coords != null && coords.isAttached) {
            onLongPress(
                HeldMessageAnchor(
                    id = item.id,
                    isOutgoing = item.isOutgoing,
                    boundsInRoot = coords.boundsInRoot()
                )
            )
        }
    }
    val detectedOtp = remember(item.id, item.body, item.isOutgoing, item.deletedForEveryone) {
        if (!item.isOutgoing && !item.deletedForEveryone) SmartMessageParser.extractOtp(item.body) else null
    }
    val urlSpans = remember(item.id, item.body, item.deletedForEveryone) {
        if (!item.deletedForEveryone) SmartMessageParser.extractUrls(item.body) else emptyList()
    }
    val previewData = remember(urlSpans, linkPreviews) {
        urlSpans.firstNotNullOfOrNull { span -> linkPreviews[span.value] }
    }
    val alignment = if (item.isOutgoing) Alignment.End else Alignment.Start
    val containerColor = when {
        item.deletedForEveryone -> MaterialTheme.colorScheme.surfaceContainerHigh
        item.isOutgoing && item.channel == CallChannel.VOIP -> MaterialTheme.colorScheme.primary
        item.isOutgoing -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = when {
        item.deletedForEveryone -> MaterialTheme.colorScheme.onSurfaceVariant
        item.isOutgoing && item.channel == CallChannel.VOIP -> MaterialTheme.colorScheme.onPrimary
        item.isOutgoing -> MaterialTheme.colorScheme.onSecondary
        else -> MaterialTheme.colorScheme.onSurface
    }
    val shape = RoundedCornerShape(
        topStart = 20.dp,
        topEnd = 20.dp,
        bottomStart = if (item.isOutgoing) 20.dp else 6.dp,
        bottomEnd = if (item.isOutgoing) 6.dp else 20.dp
    )
    val timeText = remember(item.timestampMillis) {
        SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(item.timestampMillis))
    }
    val metaTextScale = 1f + (textScale - 1f) * 0.4f
    val hasTimedPhoto = !item.deletedForEveryone &&
        !item.photoExpired &&
        !item.mediaUri.isNullOrBlank() &&
        item.photoTimerMode != PhotoTimerMode.ALWAYS

    val rowBackground = if (!isOverlayPreview && isSelected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
    } else {
        Color.Transparent
    }
    val rowModifier = if (isOverlayPreview) {
        Modifier
    } else {
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(rowBackground)
            .then(
                if (isSelectionMode) {
                    Modifier.clickable(onClick = onToggleSelect)
                } else {
                    Modifier
                }
            )
    }

    Column(
        modifier = rowModifier,
        horizontalAlignment = alignment
    ) {
        Row(
            modifier = if (isOverlayPreview) Modifier else Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (item.isOutgoing) Arrangement.End else Arrangement.Start
        ) {
            if (!isOverlayPreview && isSelectionMode && !item.isOutgoing) {
                MessageSelectionBadge(
                    selected = isSelected,
                    modifier = Modifier.padding(start = 2.dp, end = 8.dp)
                )
            }
            Surface(
                color = containerColor,
                shape = shape,
                shadowElevation = if (isOverlayPreview) 8.dp else 0.dp,
                modifier = Modifier
                    .widthIn(max = 300.dp)
                    .then(
                        if (isOverlayPreview) {
                            Modifier
                        } else {
                            Modifier
                                .onGloballyPositioned { bubbleCoords = it }
                                .clip(shape)
                                .combinedClickable(
                                    onClick = {
                                        if (isSelectionMode) {
                                            onToggleSelect()
                                        } else if (!item.deletedForEveryone && !item.photoExpired && !item.mediaUri.isNullOrBlank()) {
                                            onImageClick()
                                        }
                                    },
                                    onLongClick = {
                                        if (isSelectionMode) onToggleSelect() else triggerHold()
                                    }
                                )
                        }
                    )
            ) {
                Column(modifier = Modifier.padding(horizontal = if (item.mediaUri != null && !hasTimedPhoto && !item.deletedForEveryone && !item.photoExpired) 8.dp else 14.dp, vertical = 8.dp)) {
                    when {
                        item.deletedForEveryone -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Block,
                                    contentDescription = null,
                                    tint = contentColor,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "This message was deleted",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontStyle = FontStyle.Italic,
                                        fontSize = 14.sp * metaTextScale
                                    ),
                                    color = contentColor
                                )
                            }
                        }
                        item.photoExpired -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.TimerOff,
                                    contentDescription = null,
                                    tint = contentColor.copy(alpha = 0.8f),
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Photo expired",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontStyle = FontStyle.Italic,
                                        fontSize = 14.sp * metaTextScale
                                    ),
                                    color = contentColor.copy(alpha = 0.85f)
                                )
                            }
                            if (item.body.isNotBlank()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                SmartMessageText(
                                    text = item.body,
                                    detectedOtp = detectedOtp,
                                    urlSpans = urlSpans,
                                    contentColor = contentColor,
                                    isOutgoing = item.isOutgoing,
                                    textScale = textScale,
                                    onOtpClick = { if (isSelectionMode) onToggleSelect() else onOtpCopy(it) },
                                    onPhoneClick = { if (isSelectionMode) onToggleSelect() else onPhoneClick(it) },
                                    onUrlClick = { if (isSelectionMode) onToggleSelect() else onUrlClick(it) },
                                    onLongPress = {
                                        if (!isOverlayPreview) {
                                            if (isSelectionMode) onToggleSelect() else triggerHold()
                                        }
                                    }
                                )
                            }
                        }
                        else -> {
                            val mediaUri = item.mediaUri
                            val mimeLower = item.mediaMimeType?.lowercase().orEmpty()
                            val isAudio = !mediaUri.isNullOrBlank() && mimeLower.startsWith("audio/")
                            val isFile = !mediaUri.isNullOrBlank() && mimeLower.isNotBlank() &&
                                !mimeLower.startsWith("image/") && !mimeLower.startsWith("audio/")
                            if (!mediaUri.isNullOrBlank()) {
                                when {
                                    isAudio -> {
                                        VoiceMessageBubble(
                                            uriString = mediaUri,
                                            playbackState = voicePlaybackState,
                                            contentColor = contentColor,
                                            onTogglePlay = onToggleVoicePlayback
                                        )
                                    }
                                    isFile -> {
                                        FileAttachmentBubble(
                                            uriString = mediaUri,
                                            mimeType = item.mediaMimeType,
                                            contentColor = contentColor,
                                            onOpenFile = { onOpenFile(mediaUri, item.mediaMimeType) }
                                        )
                                    }
                                    item.photoTimerMode != PhotoTimerMode.ALWAYS -> {
                                        MaskedTimedPhotoCard(
                                            mode = item.photoTimerMode,
                                            isOutgoing = item.isOutgoing,
                                            contentColor = contentColor,
                                            textScale = metaTextScale,
                                            onClick = onImageClick
                                        )
                                    }
                                    else -> {
                                        InlineBubbleImage(
                                            uriString = mediaUri,
                                            onClick = onImageClick
                                        )
                                    }
                                }
                                if (item.body.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                }
                            }
                            if (item.body.isNotBlank()) {
                                SmartMessageText(
                                    text = item.body,
                                    detectedOtp = detectedOtp,
                                    urlSpans = urlSpans,
                                    contentColor = contentColor,
                                    isOutgoing = item.isOutgoing,
                                    textScale = textScale,
                                    onOtpClick = { if (isSelectionMode) onToggleSelect() else onOtpCopy(it) },
                                    onPhoneClick = { if (isSelectionMode) onToggleSelect() else onPhoneClick(it) },
                                    onUrlClick = { if (isSelectionMode) onToggleSelect() else onUrlClick(it) },
                                    onLongPress = {
                                        if (!isOverlayPreview) {
                                            if (isSelectionMode) onToggleSelect() else triggerHold()
                                        }
                                    },
                                    modifier = Modifier.padding(
                                        horizontal = if (item.mediaUri != null && !isAudio && !isFile && item.photoTimerMode == PhotoTimerMode.ALWAYS) 6.dp else 0.dp
                                    )
                                )
                            }
                        }
                    }
                }
            }
            if (!isOverlayPreview && isSelectionMode && item.isOutgoing) {
                MessageSelectionBadge(
                    selected = isSelected,
                    modifier = Modifier.padding(start = 8.dp, end = 2.dp)
                )
            }
        }
        if (!isOverlayPreview && previewData != null && !item.deletedForEveryone) {
            OpenGraphLinkPreviewCard(
                preview = previewData,
                loadBitmap = loadPreviewBitmap,
                onOpenUrl = onUrlClick,
                textScale = textScale
            )
        }
        if (!isOverlayPreview && !detectedOtp.isNullOrBlank() && !item.deletedForEveryone) {
            OtpQuickCopyChip(
                otp = detectedOtp,
                onCopy = { onOtpCopy(detectedOtp) }
            )
        }
        if (!isOverlayPreview) {
        Spacer(modifier = Modifier.height(3.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 6.dp)
        ) {
            Text(
                text = buildString {
                    append(
                        when {
                            item.channel == CallChannel.VOIP -> "SMSIP"
                            !item.mediaUri.isNullOrBlank() -> "MMS"
                            else -> item.simLabel ?: "SMS"
                        }
                    )
                    append(" · ")
                    append(timeText)
                },
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp * (1f + (textScale - 1f) * 0.35f)
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (item.isOutgoing && !item.deletedForEveryone) {
                val statusKey = item.status.uppercase()
                val icon = when (statusKey) {
                    "QUEUED", "SENDING" -> Icons.Filled.Schedule
                    "DELIVERED", "READ" -> Icons.Filled.DoneAll
                    "FAILED" -> Icons.Filled.ErrorOutline
                    else -> Icons.Filled.Done
                }
                val tint = when (statusKey) {
                    "FAILED" -> MaterialTheme.colorScheme.error
                    "READ" -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                val desc = when (statusKey) {
                    "QUEUED" -> "Queued"
                    "SENDING" -> "Sending"
                    "SENT" -> "Sent"
                    "DELIVERED" -> "Delivered"
                    "READ" -> "Read"
                    "FAILED" -> "Failed"
                    else -> item.status
                }
                Icon(
                    imageVector = icon,
                    contentDescription = desc,
                    tint = tint,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
        }
    }
}
