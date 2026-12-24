package com.ska.phone.feature.messages

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.produceState
import com.ska.phone.core.telecom.CallChannel
import com.ska.phone.core.webrtc.ScheduledMessageStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessagesInboxScreen(
    state: MessagesUiState,
    emptyIllustrationRes: Int,
    onSearchChange: (String) -> Unit,
    onOpenThread: (String, CallChannel?) -> Unit,
    onOpenSpace: (String) -> Unit = {},
    onStartChat: () -> Unit,
    onDeleteThread: (UnifiedThreadItem) -> Unit,
    onLeaveSpace: (String) -> Unit = {},
    onRequestPermissions: () -> Unit,
    onOpenSettings: () -> Unit,
    onSendScheduledNow: (String) -> Unit = {},
    onCancelScheduled: (String) -> Unit = {},
    onRescheduleMessage: (String, Long) -> Unit = { _, _ -> },
    onDeleteScheduled: (String) -> Unit = {},
    onVoiceUnavailable: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var deleteConfirmTarget by remember { mutableStateOf<UnifiedThreadItem?>(null) }
    var showScheduledQueueSheet by remember { mutableStateOf(false) }
    val pendingScheduledCount = remember(state.scheduledMessages) {
        state.scheduledMessages.count { it.status == ScheduledMessageStatus.SCHEDULED.name }
    }

    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull()?.trim().orEmpty()
            if (spoken.isNotEmpty()) {
                onSearchChange(spoken)
            }
        }
    }

    val filtered = remember(state.threads, state.searchQuery) {
        val query = state.searchQuery.trim()
        if (query.isEmpty()) {
            state.threads
        } else {
            state.threads.filter {
                it.displayName.contains(query, ignoreCase = true) ||
                    it.peerAddress.contains(query, ignoreCase = true) ||
                    it.snippet.contains(query, ignoreCase = true)
            }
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
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(50)
                ) {
                    TextField(
                        value = state.searchQuery,
                        onValueChange = onSearchChange,
                        placeholder = { Text("Search messages") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (state.searchQuery.isNotEmpty()) {
                                    IconButton(
                                        onClick = { onSearchChange("") },
                                        modifier = Modifier.testTag("messages_search_clear_button")
                                    ) {
                                        Icon(Icons.Filled.Close, contentDescription = "Clear search")
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                            putExtra(
                                                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                                            )
                                            putExtra(RecognizerIntent.EXTRA_PROMPT, "Search messages")
                                        }
                                        try {
                                            voiceLauncher.launch(intent)
                                        } catch (_: Exception) {
                                            onVoiceUnavailable("Voice search is not available on this device")
                                        }
                                    },
                                    modifier = Modifier.testTag("messages_voice_search_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Mic,
                                        contentDescription = "Voice search",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("messages_search_input")
                    )
                }
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("messages_settings_button")
                ) {
                    Icon(Icons.Filled.Settings, contentDescription = "Open Settings")
                }
            }

            if (!state.hasReadSms) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Allow SMS access",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = "Read, send, and receive SIM text messages right here.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Button(
                            onClick = onRequestPermissions,
                            modifier = Modifier.testTag("grant_sms_button")
                        ) {
                            Text("Allow")
                        }
                    }
                }
            }

            if (pendingScheduledCount > 0) {
                ScheduledMessagesBanner(
                    count = pendingScheduledCount,
                    label = if (pendingScheduledCount == 1) "1 scheduled message" else "$pendingScheduledCount scheduled messages",
                    onClick = { showScheduledQueueSheet = true },
                    modifier = Modifier.padding(vertical = 6.dp)
                )
            }

            if (filtered.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Image(
                        painter = painterResource(id = emptyIllustrationRes),
                        contentDescription = "No messages yet",
                        modifier = Modifier.size(width = 210.dp, height = 158.dp),
                        contentScale = ContentScale.Fit
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "No conversations yet",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Start a SIM SMS or SMSIP chat from here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 92.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(
                        filtered,
                        key = { if (it.isSpace) "SPACE_${it.spaceId ?: it.peerAddress}" else "${it.channel.name}_${it.peerAddress}" },
                        contentType = { if (it.isSpace) "space" else "thread" }
                    ) { thread ->
                        val dismissState = rememberSwipeToDismissBoxState()
                        LaunchedEffect(dismissState.currentValue) {
                            if (dismissState.currentValue == SwipeToDismissBoxValue.EndToStart) {
                                deleteConfirmTarget = thread
                                dismissState.snapTo(SwipeToDismissBoxValue.Settled)
                            }
                        }
                        SwipeToDismissBox(
                            state = dismissState,
                            enableDismissFromStartToEnd = false,
                            backgroundContent = {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(22.dp))
                                        .background(MaterialTheme.colorScheme.errorContainer)
                                        .padding(end = 20.dp),
                                    contentAlignment = Alignment.CenterEnd
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Delete,
                                        contentDescription = if (thread.isSpace) "Leave Space" else "Delete conversation",
                                        tint = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        ) {
                            ThreadRowCard(
                                thread = thread,
                                onClick = {
                                    if (thread.isSpace && !thread.spaceId.isNullOrBlank()) {
                                        onOpenSpace(thread.spaceId)
                                    } else {
                                        onOpenThread(thread.peerAddress, thread.channel)
                                    }
                                },
                                onRequestDelete = { deleteConfirmTarget = thread }
                            )
                        }
                    }
                }
            }
        }

        ExtendedFloatingActionButton(
            onClick = onStartChat,
            icon = { Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null) },
            text = { Text("Start chat") },
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("start_chat_fab")
        )
    }

    deleteConfirmTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteConfirmTarget = null },
            title = { Text(if (target.isSpace) "Leave Space?" else "Delete conversation?") },
            text = {
                Text(
                    if (target.isSpace) {
                        "Leave ${target.displayName} and clear its messages from this phone?"
                    } else {
                        "Delete all messages with ${target.displayName}?"
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val toDelete = target
                        deleteConfirmTarget = null
                        if (toDelete.isSpace && !toDelete.spaceId.isNullOrBlank()) {
                            onLeaveSpace(toDelete.spaceId)
                        } else {
                            onDeleteThread(toDelete)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_delete_thread_button")
                ) {
                    Text(if (target.isSpace) "Leave" else "Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showScheduledQueueSheet) {
        ScheduledMessagesQueueSheet(
            scheduledMessages = state.scheduledMessages,
            filterPeerAddress = null,
            onSendNow = onSendScheduledNow,
            onCancel = onCancelScheduled,
            onReschedule = onRescheduleMessage,
            onDelete = onDeleteScheduled,
            onDismiss = { showScheduledQueueSheet = false }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ThreadRowCard(
    thread: UnifiedThreadItem,
    onClick: () -> Unit,
    onRequestDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val timeText = remember(thread.timestampMillis) {
        DateUtils.getRelativeTimeSpanString(
            thread.timestampMillis,
            System.currentTimeMillis(),
            DateUtils.MINUTE_IN_MILLIS
        ).toString()
    }

    Box {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = { menuExpanded = true }
                ),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(22.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (thread.isSpace) {
                    SpaceAvatar(
                        name = thread.displayName,
                        tintIndex = thread.avatarTintIndex,
                        avatarLocalUri = thread.photoUri,
                        size = 46.dp
                    )
                } else {
                    RecipientAvatar(
                        name = thread.displayName,
                        photoUri = thread.photoUri,
                        size = 46.dp
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = thread.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = if (thread.unreadCount > 0) FontWeight.Bold else FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = timeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(3.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = thread.snippet,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (thread.unreadCount > 0) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            color = when {
                                thread.isSpace -> MaterialTheme.colorScheme.tertiaryContainer
                                thread.channel == CallChannel.VOIP -> MaterialTheme.colorScheme.primaryContainer
                                else -> MaterialTheme.colorScheme.secondaryContainer
                            },
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                text = when {
                                    thread.isSpace -> "Space"
                                    thread.channel == CallChannel.VOIP -> "SMSIP"
                                    else -> thread.simLabel ?: "SMS"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = when {
                                    thread.isSpace -> MaterialTheme.colorScheme.onTertiaryContainer
                                    thread.channel == CallChannel.VOIP -> MaterialTheme.colorScheme.onPrimaryContainer
                                    else -> MaterialTheme.colorScheme.onSecondaryContainer
                                },
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                        if (thread.unreadCount > 0) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = thread.unreadCount.coerceAtMost(99).toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    }
                }
            }
        }

        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false }
        ) {
            DropdownMenuItem(
                text = { Text(if (thread.isSpace) "Leave Space" else "Delete conversation") },
                leadingIcon = { Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error) },
                onClick = {
                    menuExpanded = false
                    onRequestDelete()
                }
            )
        }
    }
}

internal val SpaceAvatarPalette = listOf(
    Color(0xFF006B5E) to Color(0xFF9EF2E4),
    Color(0xFF2B5EA7) to Color(0xFFD3E3FD),
    Color(0xFF3E6373) to Color(0xFFC2E8FA),
    Color(0xFF7B5800) to Color(0xFFFFDF9B),
    Color(0xFF8C4A32) to Color(0xFFFFDBCF),
    Color(0xFF5C4B99) to Color(0xFFE4DFFF)
)

@Composable
internal fun rememberSpaceAvatarBitmap(
    pathOrUri: String?,
    versionKey: Long = 0L,
    maxDim: Int = 512
): ImageBitmap? {
    val state by produceState<ImageBitmap?>(initialValue = null, pathOrUri, versionKey, maxDim) {
        if (pathOrUri.isNullOrBlank()) {
            value = null
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            runCatching {
                val path = if (pathOrUri.startsWith("file://", ignoreCase = true)) {
                    Uri.parse(pathOrUri).path ?: pathOrUri
                } else {
                    pathOrUri
                }
                val file = File(path)
                if (!file.exists() || !file.isFile || file.length() <= 0L) return@runCatching null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                var sample = 1
                while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
                    sample *= 2
                }
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeFile(file.absolutePath, opts)?.asImageBitmap()
            }.getOrNull()
        }
    }
    return state
}

@Composable
internal fun SpaceAvatar(
    name: String,
    tintIndex: Int = 0,
    size: androidx.compose.ui.unit.Dp = 44.dp,
    avatarLocalUri: String? = null,
    versionKey: Long = 0L,
    modifier: Modifier = Modifier
) {
    val paletteIdx = if (tintIndex >= 0) tintIndex % SpaceAvatarPalette.size else 0
    val (fg, bg) = SpaceAvatarPalette[paletteIdx]
    val bitmap = rememberSpaceAvatarBitmap(pathOrUri = avatarLocalUri, versionKey = versionKey)
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(bg),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = name.ifBlank { "Space" },
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Filled.Groups,
                contentDescription = name.ifBlank { "Space" },
                tint = fg,
                modifier = Modifier.size(size * 0.54f)
            )
        }
    }
}
