package com.ska.phone.feature.settings

import android.content.Intent
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ska.phone.core.webrtc.CallRecordingEntity
import com.ska.phone.core.webrtc.CallRecordingPlaybackState

private val AutoDeleteOptions = listOf(
    0 to "Never",
    7 to "7 days",
    14 to "14 days",
    30 to "30 days"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CallRecordingSettingsScreen(
    state: SettingsUiState,
    playbackState: CallRecordingPlaybackState,
    onSetAutoDeleteDays: (Int) -> Unit,
    onSetAlwaysRecordAll: (Boolean) -> Unit = {},
    onSetAlwaysRecordUnknown: (Boolean) -> Unit,
    onAddAlwaysRecordNumber: (String) -> Unit,
    onRemoveAlwaysRecordNumber: (String) -> Unit,
    onTogglePlayback: (CallRecordingEntity) -> Unit,
    onSeek: (String, Int) -> Unit,
    onStopPlayback: () -> Unit,
    onDeleteRecording: (CallRecordingEntity) -> Unit,
    onDeleteAllRecordings: () -> Unit,
    createShareIntent: (CallRecordingEntity) -> Intent?,
    onMessageToast: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler {
        onStopPlayback()
        onBack()
    }
    DisposableEffect(Unit) {
        onDispose { onStopPlayback() }
    }

    val context = LocalContext.current
    var showAddNumberDialog by remember { mutableStateOf(false) }
    var newRuleNumber by remember { mutableStateOf("") }
    var showDeleteAllConfirm by remember { mutableStateOf(false) }
    var deleteSingleTarget by remember { mutableStateOf<CallRecordingEntity?>(null) }

    val totalBytes = remember(state.callRecordings) {
        state.callRecordings.sumOf { it.fileSizeBytes }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 680.dp)
            .padding(horizontal = 16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    onStopPlayback()
                    onBack()
                },
                modifier = Modifier.testTag("call_recording_back_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text("Call recording", style = MaterialTheme.typography.headlineSmall)
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SettingsSectionCard(title = "Auto-delete recordings") {
                    Text(
                        text = if (state.preferences.callRecordingAutoDeleteDays <= 0) {
                            "Recordings are kept until you delete them manually."
                        } else {
                            "Recordings older than ${state.preferences.callRecordingAutoDeleteDays} days are deleted automatically."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AutoDeleteOptions.forEach { (days, label) ->
                            FilterChip(
                                selected = state.preferences.callRecordingAutoDeleteDays == days,
                                onClick = { onSetAutoDeleteDays(days) },
                                label = { Text(label) },
                                modifier = Modifier.testTag("auto_delete_chip_$days")
                            )
                        }
                    }
                }
            }

            item {
                SettingsSectionCard(title = "Always record") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Auto-record all calls",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Automatically record all incoming and outgoing SIM and VoIP calls",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = state.preferences.alwaysRecordAll,
                            onCheckedChange = onSetAlwaysRecordAll,
                            modifier = Modifier.testTag("always_record_all_switch")
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Numbers not in your contacts",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = if (state.preferences.alwaysRecordAll) {
                                    "Covered automatically while Auto-record all calls is on"
                                } else {
                                    "Automatically start recording unknown callers when answered"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = state.preferences.alwaysRecordUnknown,
                            onCheckedChange = onSetAlwaysRecordUnknown,
                            enabled = !state.preferences.alwaysRecordAll,
                            modifier = Modifier.testTag("always_record_unknown_switch")
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Selected numbers",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "${state.preferences.alwaysRecordNumbers.size} saved rule${if (state.preferences.alwaysRecordNumbers.size == 1) "" else "s"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                newRuleNumber = ""
                                showAddNumberDialog = true
                            },
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.testTag("add_always_record_number_button")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Add")
                        }
                    }

                    if (state.preferences.alwaysRecordNumbers.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            state.preferences.alwaysRecordNumbers.sorted().forEach { num ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = num,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(
                                            onClick = { onRemoveAlwaysRecordNumber(num) },
                                            modifier = Modifier.testTag("remove_always_record_$num")
                                        ) {
                                            Icon(
                                                Icons.Filled.Delete,
                                                contentDescription = "Remove $num from always record",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                SettingsSectionCard(title = "Saved recordings") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${state.callRecordings.size} recording${if (state.callRecordings.size == 1) "" else "s"}",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Storage used: ${formatFileSize(totalBytes)} (local only)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (state.callRecordings.isNotEmpty()) {
                            TextButton(
                                onClick = { showDeleteAllConfirm = true },
                                colors = ButtonDefaults.textButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error
                                ),
                                modifier = Modifier.testTag("delete_all_recordings_button")
                            ) {
                                Icon(Icons.Filled.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Delete all")
                            }
                        }
                    }
                    if (state.callRecordings.isEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "No call recordings yet. Start one during a call from the More menu.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            items(state.callRecordings, key = { it.id }) { recording ->
                val isActive = playbackState.activeId == recording.id
                val isPlaying = isActive && playbackState.isPlaying
                val durationMs = if (isActive && playbackState.durationMillis > 0) {
                    playbackState.durationMillis
                } else {
                    recording.durationSeconds * 1000
                }
                val positionMs = if (isActive) playbackState.positionMillis.coerceIn(0, durationMs.coerceAtLeast(1)) else 0
                val timeLabel = remember(recording.timestampMillis) {
                    DateUtils.getRelativeTimeSpanString(
                        recording.timestampMillis,
                        System.currentTimeMillis(),
                        DateUtils.MINUTE_IN_MILLIS
                    ).toString()
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("recording_item_${recording.id}")
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            IconButton(
                                onClick = { onTogglePlayback(recording) },
                                modifier = Modifier.testTag("recording_play_${recording.id}")
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause recording" else "Play recording",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = recording.peerName.ifBlank { recording.peerNumber }.ifBlank { "Unknown" },
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = buildString {
                                        append(if (recording.isTwoWay) "VoIP 2-way" else "SIM Mic")
                                        append(" · ")
                                        append(timeLabel)
                                        append(" · ")
                                        append(formatFileSize(recording.fileSizeBytes))
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = {
                                    val shareIntent = createShareIntent(recording)
                                    if (shareIntent != null) {
                                        runCatching {
                                            context.startActivity(Intent.createChooser(shareIntent, "Share call recording"))
                                        }.onFailure {
                                            onMessageToast("No app available to share audio")
                                        }
                                    } else {
                                        onMessageToast("Recording file not found")
                                    }
                                },
                                modifier = Modifier.testTag("recording_share_${recording.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Share,
                                    contentDescription = "Share recording",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = { deleteSingleTarget = recording },
                                modifier = Modifier.testTag("recording_delete_${recording.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Delete,
                                    contentDescription = "Delete recording",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp)
                        ) {
                            Text(
                                text = formatRecordingTime(positionMs),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Slider(
                                value = if (durationMs > 0) positionMs.toFloat() else 0f,
                                onValueChange = { newPos ->
                                    if (isActive) {
                                        onSeek(recording.id, newPos.toInt())
                                    }
                                },
                                valueRange = 0f..durationMs.coerceAtLeast(1).toFloat(),
                                enabled = isActive,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 8.dp)
                            )
                            Text(
                                text = formatRecordingTime(durationMs),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            item {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FiberManualRecord,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "About recording quality & privacy",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = "Recordings stay on your device only. VoIP calls capture clear two-way audio. On SIM calls, Android blocks direct line capture, so audio comes from your mic (speakerphone helps pick up the other side). Follow local call-recording consent laws.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }

    if (showAddNumberDialog) {
        AlertDialog(
            onDismissRequest = { showAddNumberDialog = false },
            title = { Text("Always record number") },
            text = {
                OutlinedTextField(
                    value = newRuleNumber,
                    onValueChange = { newRuleNumber = it },
                    label = { Text("Phone number") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("always_record_number_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAddAlwaysRecordNumber(newRuleNumber)
                        showAddNumberDialog = false
                    },
                    enabled = newRuleNumber.trim().length >= 3,
                    modifier = Modifier.testTag("confirm_add_always_record_button")
                ) {
                    Text("Add")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddNumberDialog = false }) { Text("Cancel") }
            }
        )
    }

    deleteSingleTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteSingleTarget = null },
            title = { Text("Delete recording?") },
            text = { Text("Permanently remove this recording with ${target.peerName.ifBlank { target.peerNumber }} from your device?") },
            confirmButton = {
                Button(
                    onClick = {
                        deleteSingleTarget = null
                        onDeleteRecording(target)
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
                TextButton(onClick = { deleteSingleTarget = null }) { Text("Cancel") }
            }
        )
    }

    if (showDeleteAllConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteAllConfirm = false },
            title = { Text("Delete all recordings?") },
            text = { Text("This permanently deletes all ${state.callRecordings.size} call recordings from your device.") },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteAllConfirm = false
                        onDeleteAllRecordings()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_delete_all_recordings_button")
                ) {
                    Text("Delete all")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAllConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

private fun formatRecordingTime(millis: Int): String {
    val totalSec = (millis / 1000).coerceAtLeast(0)
    val mins = totalSec / 60
    val secs = totalSec % 60
    return "%d:%02d".format(mins, secs)
}

private fun formatFileSize(bytes: Long): String {
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "%.1f KB".format(bytes / 1024.0)
        else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    }
}
