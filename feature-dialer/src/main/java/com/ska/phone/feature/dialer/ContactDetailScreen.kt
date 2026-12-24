package com.ska.phone.feature.dialer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.net.Uri
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.WifiCalling3
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ska.phone.core.telecom.CallChannel
import com.ska.phone.core.telecom.CallDirection
import com.ska.phone.core.telecom.CallLogEntry
import com.ska.phone.core.telecom.ConnectedAppAction
import com.ska.phone.core.telecom.ConnectedAppActionType
import com.ska.phone.core.telecom.ConnectedAppInfo
import com.ska.phone.core.telecom.ContactStorageTarget
import com.ska.phone.core.telecom.DeviceContact
import com.ska.phone.core.telecom.VCardHelper
import com.ska.phone.core.telecom.phoneNumbersMatch
import com.ska.phone.core.webrtc.CallRecordingEntity
import com.ska.phone.core.webrtc.CallRecordingPlaybackState
import com.ska.phone.core.webrtc.PhoneStorageHelper
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private sealed interface UnifiedActivityRow {
    val key: String
    val timestampMillis: Long

    data class CallRow(
        val entry: CallLogEntry,
        val recording: CallRecordingEntity?
    ) : UnifiedActivityRow {
        override val key: String = "call_${entry.id}"
        override val timestampMillis: Long = entry.timestampMillis
    }

    data class MessageRow(
        val message: ContactActivityMessage
    ) : UnifiedActivityRow {
        override val key: String = "msg_${message.id}"
        override val timestampMillis: Long = message.timestampMillis
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ContactDetailScreen(
    contact: DeviceContact,
    isBlocked: Boolean,
    selectedSimId: Int?,
    storageTargets: List<ContactStorageTarget>,
    callHistory: List<CallLogEntry> = emptyList(),
    recordings: List<CallRecordingEntity> = emptyList(),
    detailContext: ContactDetailContext = ContactDetailContext(),
    recordingPlaybackState: CallRecordingPlaybackState = CallRecordingPlaybackState(),
    onBack: () -> Unit,
    onToggleFavorite: () -> Unit = {},
    onEdit: () -> Unit,
    onSaveUnsavedContact: () -> Unit = onEdit,
    onDelete: () -> Unit,
    onCopyMove: (ContactStorageTarget, Boolean) -> Unit,
    onToggleBlock: () -> Unit,
    onSimCall: (String, Int?) -> Unit,
    onVoipCall: (String) -> Unit,
    onVideoCall: (String) -> Unit,
    onMessage: (String) -> Unit,
    onRequestSmsPermission: () -> Unit = {},
    onToggleRecordingPlayback: (CallRecordingEntity) -> Unit = {},
    onSeekRecording: (String, Int) -> Unit = { _, _ -> },
    onDeleteRecording: (CallRecordingEntity) -> Unit = {},
    createRecordingShareIntent: (CallRecordingEntity) -> Intent? = { null },
    onSetDisappearingDuration: (Long?) -> Unit = {},
    onMessageToast: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val clipboard = remember(context) { context.getSystemService(ClipboardManager::class.java) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showShareMenu by remember { mutableStateOf(false) }
    var showCopyMoveDialog by remember { mutableStateOf(false) }
    var showDisappearingDialog by remember { mutableStateOf(false) }
    var showAllActivity by remember { mutableStateOf(false) }
    var smsHintDismissed by remember { mutableStateOf(false) }
    var expandedAppId by remember { mutableStateOf<String?>(null) }
    var deleteRecordingTarget by remember { mutableStateOf<CallRecordingEntity?>(null) }

    val primaryNumber = contact.numbers.firstOrNull()?.number.orEmpty()
    val hasEmail = contact.email.isNotBlank()

    // Merge matching call history + recordings + recent messages into one chronological feed
    val matchingCalls = remember(callHistory, contact.numbers) {
        callHistory.filter { entry ->
            contact.numbers.any { num -> phoneNumbersMatch(num.number, entry.number) }
        }
    }

    val unifiedActivity = remember(matchingCalls, recordings, detailContext.recentMessages) {
        val callRows = matchingCalls.map { entry ->
            val windowMs = maxOf(entry.durationSeconds * 1000L, 120_000L) + 180_000L
            val matchedRec = recordings
                .filter { rec ->
                    phoneNumbersMatch(rec.peerNumber, entry.number) &&
                        abs(rec.timestampMillis - entry.timestampMillis) <= windowMs
                }
                .minByOrNull { abs(it.timestampMillis - entry.timestampMillis) }
            UnifiedActivityRow.CallRow(entry = entry, recording = matchedRec)
        }
        val msgRows = detailContext.recentMessages.map { UnifiedActivityRow.MessageRow(it) }
        (callRows + msgRows).sortedByDescending { it.timestampMillis }
    }

    val visibleActivity = if (showAllActivity) unifiedActivity else unifiedActivity.take(5)

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 640.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top App Bar matching Google Contacts screenshots: Back | Star | Edit/Save | Contact settings
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("contact_detail_back")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier.testTag("contact_detail_favorite")
                ) {
                    Icon(
                        imageVector = if (contact.isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                        contentDescription = if (contact.isFavorite) "Remove from favorites" else "Add to favorites",
                        tint = if (contact.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (contact.isSaved) {
                    IconButton(onClick = onEdit, modifier = Modifier.testTag("contact_detail_edit")) {
                        Icon(Icons.Filled.Edit, contentDescription = "Edit contact")
                    }
                } else {
                    IconButton(
                        onClick = onSaveUnsavedContact,
                        modifier = Modifier.testTag("contact_detail_save_unsaved")
                    ) {
                        Icon(
                            Icons.Filled.PersonAdd,
                            contentDescription = "Save contact",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Box {
                    IconButton(
                        onClick = { showShareMenu = true },
                        modifier = Modifier.testTag("contact_detail_settings_menu")
                    ) {
                        Icon(Icons.Outlined.Settings, contentDescription = "Contact settings")
                    }
                    DropdownMenu(
                        expanded = showShareMenu,
                        onDismissRequest = { showShareMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Share as vCard (.vcf)") },
                            leadingIcon = { Icon(Icons.Filled.Share, null) },
                            onClick = {
                                showShareMenu = false
                                val intent = VCardHelper.createShareVCardIntent(context, contact)
                                if (intent != null) {
                                    runCatching {
                                        context.startActivity(Intent.createChooser(intent, "Share contact card"))
                                    }.onFailure {
                                        onMessageToast("No app available to share")
                                    }
                                } else {
                                    onMessageToast("Unable to create vCard file")
                                }
                            },
                            modifier = Modifier.testTag("share_contact_vcard")
                        )
                        DropdownMenuItem(
                            text = { Text("Share as text") },
                            leadingIcon = { Icon(Icons.Filled.ContentCopy, null) },
                            onClick = {
                                showShareMenu = false
                                val text = VCardHelper.formatContactAsText(contact)
                                val intent = VCardHelper.createShareTextIntent(contact.displayName, text)
                                runCatching {
                                    context.startActivity(Intent.createChooser(intent, "Share contact"))
                                }.onFailure {
                                    onMessageToast("No app available to share")
                                }
                            },
                            modifier = Modifier.testTag("share_contact_text")
                        )
                        if (contact.isSaved) {
                            DropdownMenuItem(
                                text = { Text("Copy or move account") },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.DriveFileMove, null) },
                                onClick = {
                                    showShareMenu = false
                                    showCopyMoveDialog = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Delete contact", color = MaterialTheme.colorScheme.error) },
                                leadingIcon = {
                                    Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error)
                                },
                                onClick = {
                                    showShareMenu = false
                                    showDeleteConfirm = true
                                },
                                modifier = Modifier.testTag("contact_detail_delete")
                            )
                        }
                    }
                }
            }
        }

        // Large centered DP + Name matching screenshots
        Spacer(modifier = Modifier.height(10.dp))
        AvatarCircle(name = contact.displayName, size = 128.dp, photoUri = contact.photoUri)
        Spacer(modifier = Modifier.height(18.dp))
        Text(
            text = contact.displayName,
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (contact.isSaved) {
                StorageTargetBadge(target = contact.storageTarget)
            } else {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = RoundedCornerShape(50)
                ) {
                    Text(
                        text = "Not saved in contacts",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
            }
            if (contact.isFavorite) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(50)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Star,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "Favorite",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }

        if (!contact.isSaved && primaryNumber.isNotBlank()) {
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = onSaveUnsavedContact,
                shape = RoundedCornerShape(50),
                modifier = Modifier.testTag("contact_save_banner_button")
            ) {
                Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Save to contacts")
            }
        }

        Spacer(modifier = Modifier.height(22.dp))

        // 4 Circular quick actions matching screenshot: Call | Message | Video | Email
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            DetailCircleAction(
                icon = Icons.Filled.Call,
                label = "Call",
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                testTag = "contact_action_call",
                onClick = { if (primaryNumber.isNotBlank()) onSimCall(primaryNumber, selectedSimId) }
            )
            DetailCircleAction(
                icon = Icons.AutoMirrored.Filled.Message,
                label = "Message",
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                testTag = "contact_action_message",
                onClick = { if (primaryNumber.isNotBlank()) onMessage(primaryNumber) }
            )
            DetailCircleAction(
                icon = Icons.Filled.Videocam,
                label = "Video",
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                testTag = "contact_action_video_call",
                onClick = { if (primaryNumber.isNotBlank()) onVideoCall(primaryNumber) }
            )
            DetailCircleAction(
                icon = Icons.Filled.Email,
                label = "Email",
                enabled = hasEmail,
                containerColor = if (hasEmail) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                },
                contentColor = if (hasEmail) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                },
                testTag = "contact_action_email",
                onClick = {
                    val mailIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${contact.email}"))
                    runCatching { context.startActivity(mailIntent) }.onFailure {
                        onMessageToast("No email app available")
                    }
                }
            )
        }

        Spacer(modifier = Modifier.height(22.dp))

        // Phone numbers + Email + Notes card (matching screenshot card geometry)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(24.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                contact.numbers.forEachIndexed { index, item ->
                    if (index > 0) {
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 10.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onSimCall(item.number, selectedSimId) },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Call,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.number,
                                style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = {
                                clipboard?.setPrimaryClip(ClipData.newPlainText("phone_number", item.number))
                                onMessageToast("Number copied")
                            },
                            modifier = Modifier.testTag("contact_copy_number_$index")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ContentCopy,
                                contentDescription = "Copy number",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(onClick = { onVoipCall(item.number) }) {
                            Icon(
                                imageVector = Icons.Filled.WifiCalling3,
                                contentDescription = "VoIP Call",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = { onMessage(item.number) }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Message,
                                contentDescription = "Message",
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }

                if (contact.email.isNotBlank()) {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 10.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                val mailIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${contact.email}"))
                                runCatching { context.startActivity(mailIntent) }.onFailure {
                                    onMessageToast("No email app available")
                                }
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Email,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = contact.email,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Email",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (contact.note.isNotBlank()) {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 10.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    )
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Notes,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Text(
                            text = contact.note,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // RECENT ACTIVITY section (Calls + Inline Recordings + Recent Messages) matching Screenshot 2
        GroupedSectionHeader(title = "Recent activity")
        if (detailContext.isLoading) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (visibleActivity.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(
                        topStart = 4.dp,
                        topEnd = 4.dp,
                        bottomStart = if (!detailContext.hasReadSms && !smsHintDismissed) 4.dp else 20.dp,
                        bottomEnd = if (!detailContext.hasReadSms && !smsHintDismissed) 4.dp else 20.dp
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No calls or messages yet",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp)
                    )
                }
            } else {
                visibleActivity.forEachIndexed { idx, row ->
                    val isLastItem = idx == visibleActivity.lastIndex &&
                        unifiedActivity.size <= 5 &&
                        (detailContext.hasReadSms || smsHintDismissed)
                    val bottomRadius = if (isLastItem) 20.dp else 4.dp
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(
                            topStart = 4.dp,
                            topEnd = 4.dp,
                            bottomStart = bottomRadius,
                            bottomEnd = bottomRadius
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        when (row) {
                            is UnifiedActivityRow.CallRow -> {
                                ContactCallActivityItem(
                                    entry = row.entry,
                                    recording = row.recording,
                                    playbackState = recordingPlaybackState,
                                    onCallBack = {
                                        if (row.entry.channel == CallChannel.VOIP) onVoipCall(row.entry.number)
                                        else onSimCall(row.entry.number, selectedSimId)
                                    },
                                    onToggleRecording = { row.recording?.let(onToggleRecordingPlayback) },
                                    onSeekRecording = { pos -> row.recording?.let { onSeekRecording(it.id, pos) } },
                                    onShareRecording = {
                                        row.recording?.let { rec ->
                                            val intent = createRecordingShareIntent(rec)
                                            if (intent != null) {
                                                runCatching {
                                                    context.startActivity(Intent.createChooser(intent, "Share recording"))
                                                }.onFailure {
                                                    onMessageToast("No app available to share audio")
                                                }
                                            } else {
                                                onMessageToast("Recording file not found")
                                            }
                                        }
                                    },
                                    onDeleteRecording = { deleteRecordingTarget = row.recording }
                                )
                            }
                            is UnifiedActivityRow.MessageRow -> {
                                ContactMessageActivityItem(
                                    message = row.message,
                                    onClick = { onMessage(row.message.address.ifBlank { primaryNumber }) }
                                )
                            }
                        }
                    }
                }
            }

            if (unifiedActivity.size > 5) {
                Surface(
                    onClick = { showAllActivity = !showAllActivity },
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(
                        topStart = 4.dp,
                        topEnd = 4.dp,
                        bottomStart = if (!detailContext.hasReadSms && !smsHintDismissed) 4.dp else 20.dp,
                        bottomEnd = if (!detailContext.hasReadSms && !smsHintDismissed) 4.dp else 20.dp
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("contact_activity_toggle_all")
                ) {
                    Text(
                        text = if (showAllActivity) "Show less" else "See all activity (${unifiedActivity.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp)
                    )
                }
            }

            if (!detailContext.hasReadSms && !smsHintDismissed) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = 20.dp, bottomEnd = 20.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("contact_sms_permission_card")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onRequestSmsPermission)
                            .padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "To view SMS messages from this contact,",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "allow this app to access that info",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = { smsHintDismissed = true }) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Dismiss message hint",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // CONNECTED APPS section (Expandable rows: Meet, WhatsApp, Telegram, Arattai, Signal, etc.)
        GroupedSectionHeader(title = "Connected apps")
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (detailContext.connectedApps.isEmpty() && !detailContext.isLoading) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = 20.dp, bottomEnd = 20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (contact.isSaved) {
                            "No connected apps for this contact"
                        } else {
                            "Save this contact to see connected apps"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp)
                    )
                }
            } else {
                detailContext.connectedApps.forEachIndexed { idx, app ->
                    val isLast = idx == detailContext.connectedApps.lastIndex
                    val isExpanded = expandedAppId == app.id
                    ConnectedAppExpandableRow(
                        app = app,
                        isExpanded = isExpanded,
                        isLast = isLast,
                        onToggleExpand = { expandedAppId = if (isExpanded) null else app.id },
                        onLaunchAction = { action ->
                            runCatching {
                                context.startActivity(action.intent)
                            }.onFailure {
                                onMessageToast("Couldn't open ${app.appName}")
                            }
                        }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // CONTACT SETTINGS section matching Screenshot 2 footer
        Text(
            text = "Contact settings",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 6.dp)
        )

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (contact.isSaved) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { showCopyMoveDialog = true }
                        .testTag("contact_detail_copy_move"),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.DriveFileMove,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Copy or move to account",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Currently saved in ${contact.storageTarget.displayName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .clickable(onClick = onSaveUnsavedContact)
                        .testTag("contact_detail_save_settings"),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PersonAdd,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "Save to contacts",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            if (primaryNumber.isNotBlank()) {
                val disappearingLabel = if (detailContext.disappearingOverrideSeconds == null) {
                    "Default (${PhoneStorageHelper.formatDisappearingDuration(detailContext.defaultDisappearingSeconds)})"
                } else {
                    PhoneStorageHelper.formatDisappearingDuration(detailContext.disappearingOverrideSeconds)
                }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { showDisappearingDialog = true }
                        .testTag("contact_detail_disappearing_button"),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Timer,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Disappearing messages",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "$disappearingLabel · Local SMSIP timer",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .clickable(onClick = onToggleBlock)
                    .testTag("contact_detail_block_button"),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(20.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Block,
                        contentDescription = null,
                        tint = if (isBlocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = if (isBlocked) "Unblock number" else "Block number",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (isBlocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                }
            }

            if (contact.isSaved) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { showDeleteConfirm = true },
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "Delete contact",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(28.dp))
    }

    if (showDisappearingDialog) {
        val options = listOf<Pair<Long?, String>>(
            null to "Use default (${PhoneStorageHelper.formatDisappearingDuration(detailContext.defaultDisappearingSeconds)})",
            0L to "Off",
            3600L to "1 hour",
            86400L to "24 hours",
            604800L to "7 days",
            7776000L to "90 days"
        )
        AlertDialog(
            onDismissRequest = { showDisappearingDialog = false },
            title = { Text("Disappearing messages") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Applies locally to new SMSIP messages in this chat.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    options.forEach { (duration, label) ->
                        val selected = detailContext.disappearingOverrideSeconds == duration
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onSetDisappearingDuration(duration)
                                    showDisappearingDialog = false
                                }
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = {
                                    onSetDisappearingDuration(duration)
                                    showDisappearingDialog = false
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDisappearingDialog = false }) { Text("Close") }
            }
        )
    }

    if (showCopyMoveDialog) {
        SingleContactCopyMoveDialog(
            contactName = contact.displayName,
            currentTarget = contact.storageTarget,
            storageTargets = storageTargets,
            onConfirm = { destination, move ->
                showCopyMoveDialog = false
                onCopyMove(destination, move)
            },
            onDismiss = { showCopyMoveDialog = false }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete contact?") },
            text = { Text("Remove ${contact.displayName} from ${contact.storageTarget.displayName}?") },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }

    deleteRecordingTarget?.let { rec ->
        AlertDialog(
            onDismissRequest = { deleteRecordingTarget = null },
            title = { Text("Delete call recording?") },
            text = { Text("Permanently remove this recording with ${rec.peerName.ifBlank { rec.peerNumber }}?") },
            confirmButton = {
                Button(
                    onClick = {
                        deleteRecordingTarget = null
                        onDeleteRecording(rec)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteRecordingTarget = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun GroupedSectionHeader(title: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 4.dp, bottomEnd = 4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 2.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
        )
    }
}

@Composable
private fun ContactCallActivityItem(
    entry: CallLogEntry,
    recording: CallRecordingEntity?,
    playbackState: CallRecordingPlaybackState,
    onCallBack: () -> Unit,
    onToggleRecording: () -> Unit,
    onSeekRecording: (Int) -> Unit,
    onShareRecording: () -> Unit,
    onDeleteRecording: () -> Unit
) {
    val directionIcon = when (entry.direction) {
        CallDirection.OUTGOING -> Icons.AutoMirrored.Filled.CallMade
        CallDirection.MISSED, CallDirection.REJECTED -> Icons.AutoMirrored.Filled.CallMissed
        CallDirection.BLOCKED -> Icons.Filled.Block
        CallDirection.INCOMING -> Icons.AutoMirrored.Filled.CallReceived
    }
    val isMissedOrBlocked = entry.direction == CallDirection.MISSED ||
        entry.direction == CallDirection.REJECTED ||
        entry.direction == CallDirection.BLOCKED

    val titleText = when {
        entry.direction == CallDirection.MISSED -> "Missed call"
        entry.direction == CallDirection.REJECTED -> "Declined call"
        entry.direction == CallDirection.BLOCKED -> "Blocked call"
        entry.durationSeconds > 0L -> "Call time ${formatCompactCallDuration(entry.durationSeconds)}"
        entry.direction == CallDirection.OUTGOING -> "Outgoing call"
        else -> "Incoming call"
    }
    val channelLabel = when {
        entry.channel == CallChannel.VOIP -> "VoIP"
        !entry.simLabel.isNullOrBlank() -> entry.simLabel!!
        else -> "Mobile"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onCallBack)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Call,
                contentDescription = null,
                tint = if (isMissedOrBlocked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                    color = if (isMissedOrBlocked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = directionIcon,
                        contentDescription = entry.direction.name,
                        tint = if (isMissedOrBlocked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = channelLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text(
                text = formatShortActivityDate(entry.timestampMillis),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (recording != null) {
            Spacer(modifier = Modifier.height(8.dp))
            val isActive = playbackState.activeId == recording.id
            val isPlaying = isActive && playbackState.isPlaying
            val durationMs = if (isActive && playbackState.durationMillis > 0) {
                playbackState.durationMillis
            } else {
                recording.durationSeconds * 1000
            }
            val posMs = if (isActive) playbackState.positionMillis.coerceIn(0, durationMs.coerceAtLeast(1)) else 0

            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 36.dp)
            ) {
                Column(modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onToggleRecording) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (isPlaying) "Pause recording" else "Play recording",
                                tint = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                        Text(
                            text = if (recording.isTwoWay) "Recording · 2-way" else "Recording",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onShareRecording) {
                            Icon(
                                Icons.Filled.Share,
                                contentDescription = "Share recording",
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(onClick = onDeleteRecording) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = "Delete recording",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Slider(
                        value = if (durationMs > 0) posMs.toFloat() else 0f,
                        onValueChange = { if (isActive) onSeekRecording(it.toInt()) },
                        valueRange = 0f..durationMs.coerceAtLeast(1).toFloat(),
                        enabled = isActive,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ContactMessageActivityItem(
    message: ContactActivityMessage,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (message.isVoip) Icons.Filled.WifiCalling3 else Icons.AutoMirrored.Filled.Message,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = message.body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = buildString {
                    append(if (message.isOutgoing) "You" else "Received")
                    append(" · ")
                    append(if (message.isVoip) "SMSIP" else "SMS")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = formatShortActivityDate(message.timestampMillis),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConnectedAppExpandableRow(
    app: ConnectedAppInfo,
    isExpanded: Boolean,
    isLast: Boolean,
    onToggleExpand: () -> Unit,
    onLaunchAction: (ConnectedAppAction) -> Unit
) {
    val chevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        label = "connected_app_chevron"
    )
    val iconBitmap = remember(app.packageName) {
        app.icon?.toSafeBitmap(96)
    }
    val bottomRadius = if (isLast) 20.dp else 4.dp

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(
            topStart = 4.dp,
            topEnd = 4.dp,
            bottomStart = bottomRadius,
            bottomEnd = bottomRadius
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("connected_app_row_${app.id}")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 58.dp)
                    .clickable(onClick = onToggleExpand)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (iconBitmap != null) {
                    Image(
                        bitmap = iconBitmap.asImageBitmap(),
                        contentDescription = app.appName,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = app.appName,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(14.dp))
                Text(
                    text = app.appName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = CircleShape,
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.KeyboardArrowDown,
                            contentDescription = if (isExpanded) "Collapse ${app.appName}" else "Expand ${app.appName}",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.rotate(chevronRotation)
                        )
                    }
                }
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 62.dp, end = 16.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        app.actions.forEach { action ->
                            val icon = when (action.type) {
                                ConnectedAppActionType.MESSAGE -> Icons.AutoMirrored.Filled.Message
                                ConnectedAppActionType.VOICE -> Icons.Filled.Call
                                ConnectedAppActionType.VIDEO -> Icons.Filled.Videocam
                                ConnectedAppActionType.OPEN -> Icons.AutoMirrored.Filled.OpenInNew
                            }
                            Surface(
                                onClick = { onLaunchAction(action) },
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("connected_app_action_${app.id}_${action.type.name.lowercase()}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = action.label,
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Text(
                                        text = action.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }
                    }
                    if (!app.note.isNullOrBlank()) {
                        Text(
                            text = app.note!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailCircleAction(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    contentColor: Color,
    testTag: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag(testTag)
    ) {
        Surface(
            modifier = Modifier.size(56.dp),
            color = containerColor,
            shape = CircleShape
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = label, tint = contentColor, modifier = Modifier.size(24.dp))
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        )
    }
}

private fun Drawable.toSafeBitmap(sizePx: Int): Bitmap? {
    return runCatching {
        val w = if (intrinsicWidth > 0) intrinsicWidth.coerceAtMost(sizePx) else sizePx
        val h = if (intrinsicHeight > 0) intrinsicHeight.coerceAtMost(sizePx) else sizePx
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        setBounds(0, 0, canvas.width, canvas.height)
        draw(canvas)
        bmp
    }.getOrNull()
}

private fun formatCompactCallDuration(seconds: Long): String {
    val mins = seconds / 60
    val secs = seconds % 60
    return if (mins > 0) "${mins}m ${secs}s" else "${secs}s"
}

private fun formatShortActivityDate(timestampMillis: Long): String {
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { timeInMillis = timestampMillis }
    val diffDays = ((now.timeInMillis - target.timeInMillis) / DateUtils.DAY_IN_MILLIS).toInt()
    return when {
        DateUtils.isToday(timestampMillis) ->
            SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(timestampMillis))
        diffDays in 1..6 ->
            SimpleDateFormat("EEE", Locale.getDefault()).format(Date(timestampMillis))
        else ->
            SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(timestampMillis))
    }
}
