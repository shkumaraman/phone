package com.ska.phone.feature.messages

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.ska.phone.core.telecom.CallChannel
import com.ska.phone.core.telecom.DeviceContact
import com.ska.phone.core.webrtc.PhotoTimerMode
import com.ska.phone.core.webrtc.VoicemailPlaybackState
import java.io.File
import java.util.Locale

private data class DrawerActionItem(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val onClick: () -> Unit
)

@Composable
internal fun GoogleStyleComposerBar(
    draft: String,
    onDraftChange: (String) -> Unit,
    placeholder: String,
    isAttachmentDrawerOpen: Boolean,
    onToggleAttachments: () -> Unit,
    onQuickGalleryClick: () -> Unit,
    showPhotoTimerBadge: Boolean,
    photoTimerMode: PhotoTimerMode,
    onCyclePhotoTimerMode: () -> Unit,
    onSelectPhotoTimerMode: (PhotoTimerMode) -> Unit,
    hasAttachment: Boolean,
    canSend: Boolean,
    isVoipChannel: Boolean,
    isRecordingVoice: Boolean,
    voiceRecordingSeconds: Int,
    onStartVoiceRecord: () -> Unit,
    onCancelVoiceRecord: () -> Unit,
    onStopAndSendVoiceRecord: () -> Unit,
    onSend: () -> Unit,
    showQuickGallery: Boolean = true,
    showMicWhenEmpty: Boolean = true
) {
    if (isRecordingVoice) {
        VoiceRecordingComposerRow(
            elapsedSeconds = voiceRecordingSeconds,
            onCancel = onCancelVoiceRecord,
            onSend = onStopAndSendVoiceRecord
        )
        return
    }

    val showSend = draft.isNotBlank() || hasAttachment
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 52.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(28.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onToggleAttachments)
                        .testTag("attach_image_button"),
                    contentAlignment = Alignment.Center
                ) {
                    val isOpen = isAttachmentDrawerOpen
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(
                                if (isOpen) MaterialTheme.colorScheme.onSurfaceVariant
                                else MaterialTheme.colorScheme.surfaceContainerHighest
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isOpen) Icons.Filled.Close else Icons.Filled.Add,
                            contentDescription = if (isOpen) "Close attachments" else "Open attachments",
                            tint = if (isOpen) MaterialTheme.colorScheme.surfaceContainerHigh
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                TextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    placeholder = {
                        Text(
                            text = placeholder,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent
                    ),
                    maxLines = 4,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("message_composer_input")
                )

                if (showQuickGallery) {
                    IconButton(
                        onClick = onQuickGalleryClick,
                        modifier = Modifier.testTag("composer_gallery_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PhotoLibrary,
                            contentDescription = "Open gallery",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                if (showPhotoTimerBadge) {
                    DottedPhotoTimerBadge(
                        mode = photoTimerMode,
                        onTapCycle = onCyclePhotoTimerMode,
                        onSelectMode = onSelectPhotoTimerMode
                    )
                }
            }
        }

        val showMic = !showSend && showMicWhenEmpty
        val actionContainerColor = when {
            showSend && isVoipChannel -> MaterialTheme.colorScheme.primary
            showSend -> MaterialTheme.colorScheme.secondary
            showMic -> MaterialTheme.colorScheme.tertiaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHighest
        }
        val actionIconColor = when {
            showSend && isVoipChannel -> MaterialTheme.colorScheme.onPrimary
            showSend -> MaterialTheme.colorScheme.onSecondary
            showMic -> MaterialTheme.colorScheme.onTertiaryContainer
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }

        Surface(
            onClick = {
                if (showSend) {
                    if (canSend) onSend()
                } else if (showMic) {
                    onStartVoiceRecord()
                }
            },
            enabled = if (showSend) canSend else showMic,
            color = actionContainerColor,
            shape = CircleShape,
            modifier = Modifier
                .size(52.dp)
                .testTag(if (showMic) "record_voice_button" else "send_message_button")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (showMic) Icons.Filled.Mic else Icons.AutoMirrored.Filled.Send,
                    contentDescription = if (showMic) "Record voice message" else "Send message",
                    tint = actionIconColor,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun VoiceRecordingComposerRow(
    elapsedSeconds: Int,
    onCancel: () -> Unit,
    onSend: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "voice_pulse")
    val dotAlpha by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(animation = tween(600)),
        label = "dot_alpha"
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        IconButton(
            onClick = onCancel,
            modifier = Modifier.testTag("cancel_voice_button")
        ) {
            Icon(
                imageVector = Icons.Filled.Delete,
                contentDescription = "Cancel recording",
                tint = MaterialTheme.colorScheme.error
            )
        }
        Surface(
            modifier = Modifier
                .weight(1f)
                .height(50.dp),
            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
            shape = RoundedCornerShape(28.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .alpha(dotAlpha)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.error)
                    )
                    Text(
                        text = "Recording...",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
                Text(
                    text = formatComposerDuration(elapsedSeconds),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }
        Surface(
            onClick = onSend,
            color = MaterialTheme.colorScheme.primary,
            shape = CircleShape,
            modifier = Modifier
                .size(50.dp)
                .testTag("send_voice_button")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Send voice message",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
internal fun DraggableAttachmentDrawer(
    onDismiss: () -> Unit,
    onGalleryClick: () -> Unit,
    onCameraClick: () -> Unit,
    onFilesClick: () -> Unit,
    onContactsClick: () -> Unit,
    onScheduleClick: (() -> Unit)? = null,
    onLocationClick: () -> Unit,
    allowMedia: Boolean = true
) {
    val collapsedHeight = 236.dp
    val expandedHeight = 368.dp
    val density = LocalDensity.current
    var targetExpanded by remember { mutableStateOf(false) }
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }

    val baseHeight = if (targetExpanded) expandedHeight else collapsedHeight
    val dragDp = with(density) { dragOffsetPx.toDp() }
    val rawHeight = (baseHeight - dragDp).coerceIn(120.dp, 420.dp)
    val animatedHeight by animateDpAsState(
        targetValue = rawHeight,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "drawer_height"
    )

    val actions = remember(onGalleryClick, onCameraClick, onFilesClick, onContactsClick, onScheduleClick, onLocationClick, allowMedia) {
        buildList {
            if (allowMedia) {
                add(DrawerActionItem("gallery", "Gallery", Icons.Outlined.PhotoLibrary, onGalleryClick))
                add(DrawerActionItem("camera", "Camera", Icons.Outlined.CameraAlt, onCameraClick))
                add(DrawerActionItem("files", "Files", Icons.Filled.AttachFile, onFilesClick))
            }
            add(DrawerActionItem("contacts", "Contacts", Icons.Outlined.PersonOutline, onContactsClick))
            if (onScheduleClick != null) {
                add(DrawerActionItem("schedule", "Schedule send", Icons.Filled.Schedule, onScheduleClick))
            }
            add(DrawerActionItem("location", "One-time location", Icons.Outlined.LocationOn, onLocationClick))
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(animatedHeight)
            .testTag("composer_attachment_drawer")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                val deltaDp = with(density) { dragOffsetPx.toDp() }
                                when {
                                    deltaDp < (-48).dp -> targetExpanded = true
                                    deltaDp > 88.dp -> {
                                        if (targetExpanded) {
                                            targetExpanded = false
                                        } else {
                                            onDismiss()
                                        }
                                    }
                                    deltaDp > 36.dp && targetExpanded -> targetExpanded = false
                                }
                                dragOffsetPx = 0f
                            },
                            onDragCancel = { dragOffsetPx = 0f },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                dragOffsetPx += dragAmount
                            }
                        )
                    }
                    .clickable {
                        targetExpanded = !targetExpanded
                    }
                    .testTag("composer_drawer_handle"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (targetExpanded) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.KeyboardArrowUp,
                    contentDescription = if (targetExpanded) "Collapse panel" else "Expand panel",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(30.dp)
                )
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(actions, key = { it.id }) { action ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .clickable(onClick = action.onClick)
                            .padding(vertical = 4.dp)
                            .testTag("drawer_action_${action.id}"),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            shape = CircleShape,
                            tonalElevation = 1.dp,
                            modifier = Modifier.size(60.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = action.icon,
                                    contentDescription = action.label,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = action.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ComposerContactPickerSheet(
    contacts: List<DeviceContact>,
    onSelectContact: (name: String, number: String) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(contacts, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) contacts
        else contacts.filter { c ->
            c.displayName.lowercase().contains(q) || c.numbers.any { it.number.lowercase().contains(q) }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .heightIn(max = 460.dp)
        ) {
            Text(
                text = "Share contact",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search contacts") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(10.dp))
            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No contacts found",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(filtered, key = { it.id }) { contact ->
                        val primaryNumber = contact.numbers.firstOrNull()?.number.orEmpty()
                        if (primaryNumber.isNotBlank()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        onSelectContact(contact.displayName.ifBlank { primaryNumber }, primaryNumber)
                                        onDismiss()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RecipientAvatar(
                                    name = contact.displayName.ifBlank { primaryNumber },
                                    photoUri = contact.photoUri,
                                    size = 40.dp
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = contact.displayName.ifBlank { primaryNumber },
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = primaryNumber,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun VoiceMessageBubble(
    uriString: String,
    playbackState: VoicemailPlaybackState,
    contentColor: Color,
    onTogglePlay: (String) -> Unit
) {
    val filePath = remember(uriString) {
        if (uriString.startsWith("file://", ignoreCase = true)) {
            Uri.parse(uriString).path.orEmpty()
        } else {
            uriString
        }
    }
    val isActive = playbackState.activeUri == filePath
    val isPlaying = isActive && playbackState.isPlaying
    val progress = if (isActive && playbackState.durationMillis > 0) {
        (playbackState.positionMillis.toFloat() / playbackState.durationMillis.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val displayTime = if (isActive && playbackState.durationMillis > 0) {
        formatComposerDuration(playbackState.positionMillis / 1000)
    } else {
        "Voice note"
    }

    Row(
        modifier = Modifier
            .width(220.dp)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            onClick = { onTogglePlay(uriString) },
            shape = CircleShape,
            color = contentColor.copy(alpha = 0.16f),
            modifier = Modifier.size(48.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (isPlaying) "Pause voice message" else "Play voice message",
                    tint = contentColor,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            LinearProgressIndicator(
                progress = { progress },
                color = contentColor,
                trackColor = contentColor.copy(alpha = 0.25f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Mic,
                    contentDescription = null,
                    tint = contentColor.copy(alpha = 0.8f),
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = displayTime,
                    style = MaterialTheme.typography.labelSmall,
                    color = contentColor.copy(alpha = 0.9f)
                )
            }
        }
    }
}

@Composable
internal fun FileAttachmentBubble(
    uriString: String,
    mimeType: String?,
    contentColor: Color,
    onOpenFile: () -> Unit
) {
    val fileName = remember(uriString) {
        val rawName = runCatching { File(Uri.parse(uriString).path.orEmpty()).name }.getOrDefault("")
        val cleaned = rawName
            .removePrefix("file_")
            .removePrefix("rx_")
            .substringAfter('_', rawName)
        cleaned.ifBlank { "Document" }
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(contentColor.copy(alpha = 0.12f))
            .clickable(onClick = onOpenFile)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.Filled.Description,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(26.dp)
        )
        Column(modifier = Modifier.width(170.dp)) {
            Text(
                text = fileName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = mimeType?.substringAfterLast('/')?.uppercase(Locale.US)?.ifBlank { "FILE" } ?: "FILE",
                style = MaterialTheme.typography.labelSmall,
                color = contentColor.copy(alpha = 0.78f),
                maxLines = 1
            )
        }
    }
}

private fun formatComposerDuration(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    return String.format(Locale.US, "%d:%02d", safe / 60, safe % 60)
}

@SuppressLint("MissingPermission")
internal fun fetchOneTimeLocation(
    context: Context,
    onLocation: (latitude: Double, longitude: Double) -> Unit,
    onError: (String) -> Unit
) {
    val lm = context.getSystemService(LocationManager::class.java)
    if (lm == null) {
        onError("Location service unavailable")
        return
    }
    val provider = when {
        runCatching { lm.isProviderEnabled(LocationManager.FUSED_PROVIDER) }.getOrDefault(false) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            LocationManager.FUSED_PROVIDER
        runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false) ->
            LocationManager.GPS_PROVIDER
        runCatching { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false) ->
            LocationManager.NETWORK_PROVIDER
        else -> null
    }
    val lastKnown: Location? = listOf(
        LocationManager.GPS_PROVIDER,
        LocationManager.NETWORK_PROVIDER,
        LocationManager.PASSIVE_PROVIDER
    ).mapNotNull { prov ->
        runCatching { lm.getLastKnownLocation(prov) }.getOrNull()
    }.maxByOrNull { it.time }

    if (provider == null) {
        if (lastKnown != null) {
            onLocation(lastKnown.latitude, lastKnown.longitude)
        } else {
            onError("Turn on location/GPS to share your location")
        }
        return
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        runCatching {
            lm.getCurrentLocation(
                provider,
                CancellationSignal(),
                ContextCompat.getMainExecutor(context)
            ) { loc ->
                val resolved = loc ?: lastKnown
                if (resolved != null) {
                    onLocation(resolved.latitude, resolved.longitude)
                } else {
                    onError("Unable to get current location")
                }
            }
        }.onFailure {
            if (lastKnown != null) {
                onLocation(lastKnown.latitude, lastKnown.longitude)
            } else {
                onError("Unable to get current location")
            }
        }
    } else {
        if (lastKnown != null) {
            onLocation(lastKnown.latitude, lastKnown.longitude)
        } else {
            onError("No recent location available")
        }
    }
}
