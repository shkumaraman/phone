package com.ska.phone.feature.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.telecom.TelecomManager
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Voicemail
import androidx.compose.material.icons.filled.WifiCalling3
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.core.content.ContextCompat
import com.ska.phone.core.webrtc.VoicemailAudioManager
import com.ska.phone.core.webrtc.VoicemailEntity
import com.ska.phone.core.webrtc.VoicemailPlaybackState
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale

private const val MAX_GREETING_SECONDS = 30

@Composable
fun VoicemailSettingsScreen(
    state: SettingsUiState,
    playbackState: VoicemailPlaybackState = VoicemailPlaybackState(),
    audioManager: VoicemailAudioManager? = null,
    onSaveVoicemailNumber: (String) -> Unit,
    onSetVoicemailNotifications: (Boolean) -> Unit,
    onSetVisualVoicemail: (Boolean) -> Unit,
    onUploadCustomGreeting: (File, Int) -> Unit = { _, _ -> },
    onDeleteCustomGreeting: () -> Unit = {},
    onSyncVoicemails: () -> Unit = {},
    onToggleVoicemailPlayback: (VoicemailEntity) -> Unit = {},
    onDeleteVoicemail: (VoicemailEntity) -> Unit = {},
    onStopPlayback: () -> Unit = {},
    onVoipCall: (String) -> Unit = {},
    onMessageToast: (String) -> Unit = {},
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    var numberDraft by remember(state.preferences.voicemailNumber) {
        mutableStateOf(state.preferences.voicemailNumber)
    }

    var isRecordingGreeting by remember { mutableStateOf(false) }
    var greetingRecSeconds by remember { mutableIntStateOf(0) }
    var draftGreetingFile by remember { mutableStateOf<File?>(null) }
    var draftGreetingDuration by remember { mutableIntStateOf(0) }

    val savedGreetingPath = state.preferences.customVoicemailGreetingPath
    val savedGreetingExists = remember(savedGreetingPath) {
        savedGreetingPath.isNotBlank() && File(savedGreetingPath).exists()
    }

    LaunchedEffect(isRecordingGreeting) {
        if (isRecordingGreeting) {
            greetingRecSeconds = 0
            while (isRecordingGreeting && greetingRecSeconds < MAX_GREETING_SECONDS) {
                delay(1000L)
                greetingRecSeconds += 1
            }
            if (isRecordingGreeting && audioManager != null) {
                val res = audioManager.stopRecording()
                isRecordingGreeting = false
                if (res != null) {
                    draftGreetingFile = res.file
                    draftGreetingDuration = res.durationSeconds
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            onStopPlayback()
            if (isRecordingGreeting) {
                audioManager?.cancelRecording()
            }
        }
    }

    val startGreetingRecord: () -> Unit = {
        val manager = audioManager
        if (manager != null) {
            val target = manager.createTempRecordingFile("greeting_draft")
            manager.startRecording(target)
                .onSuccess {
                    draftGreetingFile = null
                    draftGreetingDuration = 0
                    isRecordingGreeting = true
                }
                .onFailure {
                    onMessageToast("Unable to start microphone")
                }
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startGreetingRecord()
        } else {
            onMessageToast("Microphone permission is needed to record a greeting")
        }
    }

    val requestGreetingRecord: () -> Unit = {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            startGreetingRecord()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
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
            IconButton(onClick = onBack, modifier = Modifier.testTag("voicemail_back_button")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text("Voicemail", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            IconButton(
                onClick = onSyncVoicemails,
                enabled = !state.isSyncingVoicemails,
                modifier = Modifier.testTag("sync_voicemails_button")
            ) {
                if (state.isSyncingVoicemails) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Filled.Refresh, contentDescription = "Sync voicemails")
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Custom VoIP Voicemail Greeting card
            item {
                SettingsSectionCard(title = "VoIP custom greeting") {
                    Text(
                        text = "Played to callers when you're offline, busy, or don't answer within 45 seconds (max 30s).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    when {
                        isRecordingGreeting -> {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "Recording greeting… ${formatVoicemailSec(greetingRecSeconds)} / ${formatVoicemailSec(MAX_GREETING_SECONDS)}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                                LinearProgressIndicator(
                                    progress = { (greetingRecSeconds.toFloat() / MAX_GREETING_SECONDS).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Button(
                                    onClick = {
                                        val res = audioManager?.stopRecording()
                                        isRecordingGreeting = false
                                        if (res != null) {
                                            draftGreetingFile = res.file
                                            draftGreetingDuration = res.durationSeconds
                                        } else {
                                            onMessageToast("Recording was too short")
                                        }
                                    },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("stop_greeting_record_button")
                                ) {
                                    Icon(Icons.Filled.Stop, null, Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Stop")
                                }
                            }
                        }
                        draftGreetingFile != null -> {
                            val dPath = draftGreetingFile!!.absolutePath
                            val isPlaying = playbackState.activeUri == dPath && playbackState.isPlaying
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    IconButton(
                                        onClick = { audioManager?.togglePlayback(dPath) },
                                        modifier = Modifier.testTag("play_draft_greeting_button")
                                    ) {
                                        Icon(
                                            imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                            contentDescription = if (isPlaying) "Pause preview" else "Play preview",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Text(
                                        text = "New greeting · ${formatVoicemailSec(draftGreetingDuration)}",
                                        style = MaterialTheme.typography.titleSmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(
                                        onClick = {
                                            val file = draftGreetingFile ?: return@Button
                                            val dur = draftGreetingDuration
                                            val finalFile = audioManager?.createGreetingFile()
                                            val toUpload = if (finalFile != null) {
                                                runCatching { file.copyTo(finalFile, overwrite = true) }
                                                    .getOrDefault(file)
                                            } else {
                                                file
                                            }
                                            draftGreetingFile = null
                                            onUploadCustomGreeting(toUpload, dur)
                                        },
                                        enabled = !state.isUploadingGreeting,
                                        shape = RoundedCornerShape(50),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("save_greeting_button")
                                    ) {
                                        if (state.isUploadingGreeting) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                                color = MaterialTheme.colorScheme.onPrimary
                                            )
                                        } else {
                                            Text("Save & upload")
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            onStopPlayback()
                                            runCatching { draftGreetingFile?.delete() }
                                            draftGreetingFile = null
                                        },
                                        shape = RoundedCornerShape(50),
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text("Discard")
                                    }
                                }
                            }
                        }
                        else -> {
                            if (savedGreetingExists) {
                                val isPlayingSaved = playbackState.activeUri == savedGreetingPath && playbackState.isPlaying
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        IconButton(
                                            onClick = { audioManager?.togglePlayback(savedGreetingPath) },
                                            modifier = Modifier.testTag("play_saved_greeting_button")
                                        ) {
                                            Icon(
                                                imageVector = if (isPlayingSaved) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                                contentDescription = if (isPlayingSaved) "Pause greeting" else "Play greeting",
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Custom greeting active", style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                text = "Duration ${formatVoicemailSec(state.preferences.customVoicemailGreetingDurationSec)}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(
                                            onClick = onDeleteCustomGreeting,
                                            modifier = Modifier.testTag("delete_saved_greeting_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Delete,
                                                contentDescription = "Remove custom greeting",
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                            }
                            Button(
                                onClick = requestGreetingRecord,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("record_greeting_button")
                            ) {
                                Icon(Icons.Filled.Mic, null, Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (savedGreetingExists) "Re-record greeting" else "Record greeting")
                            }
                        }
                    }
                }
            }

            // VoIP Voicemail Inbox header
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Voicemail,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "VoIP voicemail inbox",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    val unread = state.voicemails.count { !it.isRead && !it.isOutgoing }
                    if (unread > 0) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                text = "$unread new",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            if (state.voicemails.isEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Voicemail,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                text = "No voice notes yet",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Incoming and sent VoIP voicemails will appear here.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(state.voicemails, key = { it.id }) { vm ->
                    VoicemailInboxRow(
                        item = vm,
                        playbackState = playbackState,
                        onTogglePlay = { onToggleVoicemailPlayback(vm) },
                        onVoipCall = { onVoipCall(vm.peerNumber) },
                        onDelete = { onDeleteVoicemail(vm) }
                    )
                }
            }

            item {
                SettingsSectionCard(title = "Voicemail preferences") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Notifications", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Notify when a new voicemail message arrives",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.preferences.voicemailNotificationsEnabled,
                            onCheckedChange = onSetVoicemailNotifications,
                            modifier = Modifier.testTag("voicemail_notifications_switch")
                        )
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 10.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Visual voicemail", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Show carrier voicemail transcripts when supported",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.preferences.visualVoicemailEnabled,
                            onCheckedChange = onSetVisualVoicemail,
                            modifier = Modifier.testTag("visual_voicemail_switch")
                        )
                    }
                }
            }

            item {
                SettingsSectionCard(title = "Voicemail number") {
                    OutlinedTextField(
                        value = numberDraft,
                        onValueChange = { numberDraft = it },
                        label = { Text("Carrier voicemail number") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("voicemail_number_input")
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { onSaveVoicemailNumber(numberDraft) },
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.testTag("save_voicemail_number_button")
                        ) {
                            Text("Save")
                        }
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS))
                                }
                            },
                            shape = RoundedCornerShape(50)
                        ) {
                            Text("Carrier settings")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VoicemailInboxRow(
    item: VoicemailEntity,
    playbackState: VoicemailPlaybackState,
    onTogglePlay: () -> Unit,
    onVoipCall: () -> Unit,
    onDelete: () -> Unit
) {
    val isActive = playbackState.activeUri == item.audioUri
    val isPlaying = isActive && playbackState.isPlaying
    val progress = if (isActive && playbackState.durationMillis > 0) {
        (playbackState.positionMillis.toFloat() / playbackState.durationMillis).coerceIn(0f, 1f)
    } else {
        0f
    }
    val timeLabel = remember(item.timestampMillis) {
        DateUtils.getRelativeTimeSpanString(
            item.timestampMillis,
            System.currentTimeMillis(),
            DateUtils.MINUTE_IN_MILLIS,
            DateUtils.FORMAT_ABBREV_RELATIVE
        ).toString()
    }

    Surface(
        color = if (!item.isRead && !item.isOutgoing) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = onTogglePlay,
                    modifier = Modifier.testTag("voicemail_play_${item.id}")
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Pause voicemail" else "Play voicemail",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (!item.isRead && !item.isOutgoing) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(MaterialTheme.colorScheme.primary, CircleShape)
                            )
                        }
                        Icon(
                            imageVector = if (item.isOutgoing) Icons.AutoMirrored.Filled.CallMade else Icons.AutoMirrored.Filled.CallReceived,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = item.peerName.ifBlank { item.peerNumber },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (!item.isRead && !item.isOutgoing) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "${if (item.isOutgoing) "Sent" else "Received"} · ${formatVoicemailSec(item.durationSeconds)} · $timeLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onVoipCall) {
                    Icon(
                        imageVector = Icons.Filled.WifiCalling3,
                        contentDescription = "Call back via VoIP",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "Delete voicemail",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
            if (isActive || progress > 0f) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp)
                )
            }
        }
    }
}

private fun formatVoicemailSec(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    return String.format(Locale.getDefault(), "%d:%02d", safe / 60, safe % 60)
}
