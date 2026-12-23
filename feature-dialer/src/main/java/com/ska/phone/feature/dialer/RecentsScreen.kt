package com.ska.phone.feature.dialer

import android.text.format.DateUtils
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Message
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.WifiCalling3
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ska.phone.core.telecom.CallDirection
import com.ska.phone.core.telecom.CallLogEntry
import com.ska.phone.core.telecom.normalizePhoneNumber
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecentsScreen(
    state: DialerUiState,
    emptyIllustrationRes: Int,
    onSearchChange: (String) -> Unit,
    onSelectFilter: (RecentsFilter) -> Unit,
    onSimCall: (String, Int?) -> Unit,
    onVoipCall: (String) -> Unit,
    onVideoCall: (String) -> Unit,
    onMessage: (String) -> Unit,
    onAddContact: (String) -> Unit,
    onSaveNote: (String, String) -> Unit,
    onToggleBlock: (String, String) -> Unit,
    onDeleteEntry: (CallLogEntry) -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenSettings: () -> Unit,
    onClearCallHistory: () -> Unit,
    onOpenHelpFeedback: () -> Unit,
    onMessageToast: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expandedId by remember { mutableStateOf<String?>(null) }
    var noteTarget by remember { mutableStateOf<CallLogEntry?>(null) }
    var noteText by remember { mutableStateOf("") }
    var deleteConfirmTarget by remember { mutableStateOf<CallLogEntry?>(null) }

    val filtered = remember(state.callLog, state.recentsFilter, state.contactSearchQuery) {
        val byFilter = when (state.recentsFilter) {
            RecentsFilter.ALL -> state.callLog
            RecentsFilter.MISSED -> state.callLog.filter {
                it.direction == CallDirection.MISSED || it.direction == CallDirection.REJECTED
            }
            RecentsFilter.OUTGOING -> state.callLog.filter { it.direction == CallDirection.OUTGOING }
            RecentsFilter.INCOMING -> state.callLog.filter { it.direction == CallDirection.INCOMING }
            RecentsFilter.BLOCKED -> state.callLog.filter { it.direction == CallDirection.BLOCKED }
        }
        val query = state.contactSearchQuery.trim()
        if (query.isEmpty()) {
            byFilter
        } else {
            val digits = normalizePhoneNumber(query)
            byFilter.filter { entry ->
                entry.name.contains(query, ignoreCase = true) ||
                    entry.number.contains(query, ignoreCase = true) ||
                    (digits.isNotEmpty() && normalizePhoneNumber(entry.number).contains(digits))
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 680.dp)
            .padding(horizontal = 16.dp)
    ) {
        GoogleSearchTopBar(
            query = state.contactSearchQuery,
            onQueryChange = onSearchChange,
            placeholder = "Search contacts",
            onOpenSettings = onOpenSettings,
            onClearCallHistory = onClearCallHistory,
            onOpenHelpFeedback = onOpenHelpFeedback,
            onVoiceUnavailable = onMessageToast
        )

        if (!state.hasReadCallLog) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(20.dp)
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Allow call log access",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = "See missed, incoming, and outgoing SIM calls here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Button(
                        onClick = onRequestPermissions,
                        modifier = Modifier.testTag("grant_call_log_button")
                    ) {
                        Text("Allow")
                    }
                }
            }
        }

        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(RecentsFilter.entries, key = { it.name }) { filter ->
                FilterChip(
                    selected = state.recentsFilter == filter,
                    onClick = { onSelectFilter(filter) },
                    label = { Text(filter.label) },
                    modifier = Modifier.testTag("recents_filter_${filter.name.lowercase()}")
                )
            }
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
                    contentDescription = "No recent calls",
                    modifier = Modifier.size(width = 210.dp, height = 158.dp),
                    contentScale = ContentScale.Fit
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = if (state.contactSearchQuery.isNotBlank()) {
                        "No matching calls"
                    } else if (state.recentsFilter == RecentsFilter.ALL) {
                        "No calls yet"
                    } else {
                        "No ${state.recentsFilter.label.lowercase()} calls yet"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Place a SIM call or VoIP Call from Keypad to see history here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filtered, key = { it.id }) { entry ->
                    val norm = normalizePhoneNumber(entry.number)
                    val note = state.callNotes[norm]
                    val isBlocked = state.blockedNumbers.contains(norm)
                    val isExpanded = expandedId == entry.id
                    val scope = rememberCoroutineScope()
                    val dismissState = rememberSwipeToDismissBoxState(
                        confirmValueChange = { value ->
                            if (value == SwipeToDismissBoxValue.EndToStart) {
                                deleteConfirmTarget = entry
                                scope.launch { }
                                false
                            } else {
                                false
                            }
                        }
                    )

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
                                    contentDescription = "Delete call",
                                    tint = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    ) {
                        RecentCallCard(
                            entry = entry,
                            note = note,
                            isBlocked = isBlocked,
                            isExpanded = isExpanded,
                            onToggleExpand = { expandedId = if (isExpanded) null else entry.id },
                            onSimCall = { onSimCall(entry.number, state.selectedSimId) },
                            onVoipCall = { onVoipCall(entry.number) },
                            onVideoCall = { onVideoCall(entry.number) },
                            onMessage = { onMessage(entry.number) },
                            onAddContact = { onAddContact(entry.number) },
                            onEditNote = {
                                noteText = note.orEmpty()
                                noteTarget = entry
                            },
                            onToggleBlock = { onToggleBlock(entry.number, entry.name) },
                            onRequestDelete = { deleteConfirmTarget = entry }
                        )
                    }
                }
            }
        }
    }

    noteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { noteTarget = null },
            title = { Text("Call note for ${target.name}") },
            text = {
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text("Note") },
                    singleLine = false,
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    onSaveNote(target.number, noteText)
                    noteTarget = null
                }) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { noteTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    deleteConfirmTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteConfirmTarget = null },
            title = { Text("Delete call record?") },
            text = { Text("Remove this call with ${target.name} from your call history?") },
            confirmButton = {
                Button(
                    onClick = {
                        val toDelete = target
                        deleteConfirmTarget = null
                        onDeleteEntry(toDelete)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_delete_call_button")
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecentCallCard(
    entry: CallLogEntry,
    note: String?,
    isBlocked: Boolean,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onSimCall: () -> Unit,
    onVoipCall: () -> Unit,
    onVideoCall: () -> Unit,
    onMessage: () -> Unit,
    onAddContact: () -> Unit,
    onEditNote: () -> Unit,
    onToggleBlock: () -> Unit,
    onRequestDelete: () -> Unit
) {
    var contextMenuExpanded by remember { mutableStateOf(false) }

    val directionIcon = when (entry.direction) {
        CallDirection.OUTGOING -> Icons.AutoMirrored.Filled.CallMade
        CallDirection.MISSED, CallDirection.REJECTED -> Icons.AutoMirrored.Filled.CallMissed
        CallDirection.BLOCKED -> Icons.Filled.Block
        CallDirection.INCOMING -> Icons.AutoMirrored.Filled.CallReceived
    }
    val directionColor = when (entry.direction) {
        CallDirection.MISSED, CallDirection.REJECTED, CallDirection.BLOCKED -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val timeLabel = remember(entry.timestampMillis) {
        DateUtils.getRelativeTimeSpanString(
            entry.timestampMillis,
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
                    onClick = onToggleExpand,
                    onLongClick = { contextMenuExpanded = true }
                ),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(22.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AvatarCircle(name = entry.name, size = 44.dp)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = entry.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = if (entry.direction == CallDirection.MISSED) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            ChannelPillBadge(channel = entry.channel, simLabel = entry.simLabel)
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = directionIcon,
                                contentDescription = entry.direction.name,
                                tint = directionColor,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "$timeLabel · ${formatDuration(entry.durationSeconds)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (!note.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = note,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(
                        onClick = onVideoCall,
                        modifier = Modifier.testTag("recent_video_call_${entry.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Videocam,
                            contentDescription = "Video call ${entry.name}",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(
                        onClick = onSimCall,
                        modifier = Modifier.testTag("recent_voice_call_${entry.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Call,
                            contentDescription = "Call ${entry.name}",
                            tint = MaterialTheme.colorScheme.secondary
                        )
                    }
                }

                AnimatedVisibility(visible = isExpanded) {
                    Column(modifier = Modifier.padding(top = 12.dp)) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        Spacer(modifier = Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item {
                                QuickActionPill(Icons.Filled.WifiCalling3, "VoIP Call", onVoipCall)
                            }
                            item {
                                QuickActionPill(Icons.Filled.Videocam, "Video", onVideoCall)
                            }
                            item {
                                QuickActionPill(Icons.Filled.Message, "Message", onMessage)
                            }
                            item {
                                QuickActionPill(Icons.Filled.PersonAdd, "Save", onAddContact)
                            }
                            item {
                                QuickActionPill(Icons.Filled.EditNote, "Note", onEditNote)
                            }
                            item {
                                QuickActionPill(Icons.Filled.Block, if (isBlocked) "Unblock" else "Block", onToggleBlock)
                            }
                            item {
                                QuickActionPill(Icons.Filled.Delete, "Delete", onRequestDelete)
                            }
                        }
                    }
                }
            }
        }

        DropdownMenu(
            expanded = contextMenuExpanded,
            onDismissRequest = { contextMenuExpanded = false }
        ) {
            DropdownMenuItem(
                text = { Text("Call") },
                leadingIcon = { Icon(Icons.Filled.Call, null) },
                onClick = {
                    contextMenuExpanded = false
                    onSimCall()
                }
            )
            DropdownMenuItem(
                text = { Text("Video call") },
                leadingIcon = { Icon(Icons.Filled.Videocam, null) },
                onClick = {
                    contextMenuExpanded = false
                    onVideoCall()
                }
            )
            DropdownMenuItem(
                text = { Text("VoIP Call") },
                leadingIcon = { Icon(Icons.Filled.WifiCalling3, null) },
                onClick = {
                    contextMenuExpanded = false
                    onVoipCall()
                }
            )
            DropdownMenuItem(
                text = { Text("Message") },
                leadingIcon = { Icon(Icons.Filled.Message, null) },
                onClick = {
                    contextMenuExpanded = false
                    onMessage()
                }
            )
            DropdownMenuItem(
                text = { Text(if (isBlocked) "Unblock" else "Block") },
                leadingIcon = { Icon(Icons.Filled.Block, null) },
                onClick = {
                    contextMenuExpanded = false
                    onToggleBlock()
                }
            )
            DropdownMenuItem(
                text = { Text("Delete") },
                leadingIcon = { Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error) },
                onClick = {
                    contextMenuExpanded = false
                    onRequestDelete()
                }
            )
        }
    }
}

@Composable
private fun QuickActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier.clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(50)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurface)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

private fun formatDuration(seconds: Long): String {
    if (seconds <= 0L) return "0s"
    val mins = seconds / 60
    val secs = seconds % 60
    return if (mins > 0) "${mins}m ${secs}s" else "${secs}s"
}
