package com.example

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Voicemail
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.ska.phone.core.webrtc.VoicemailAudioManager
import com.ska.phone.core.webrtc.VoicemailPlaybackState
import com.ska.phone.core.webrtc.VoicemailPromptEvent
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

private const val MAX_VOICEMAIL_SECONDS = 60

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LeaveVoicemailSheet(
    prompt: VoicemailPromptEvent,
    audioManager: VoicemailAudioManager,
    playbackState: VoicemailPlaybackState,
    fetchGreeting: suspend (String) -> File?,
    onSendVoicemail: suspend (File, Int) -> Result<String>,
    onMessageToast: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var greetingFile by remember(prompt.peerNumber) { mutableStateOf<File?>(null) }
    var isLoadingGreeting by remember(prompt.peerNumber) { mutableStateOf(true) }

    var isRecording by remember { mutableStateOf(false) }
    var recordSeconds by remember { mutableIntStateOf(0) }
    var recordedFile by remember { mutableStateOf<File?>(null) }
    var recordedDuration by remember { mutableIntStateOf(0) }
    var isSending by remember { mutableStateOf(false) }

    LaunchedEffect(prompt.peerNumber) {
        isLoadingGreeting = true
        greetingFile = fetchGreeting(prompt.peerNumber)
        isLoadingGreeting = false
    }

    LaunchedEffect(isRecording) {
        if (isRecording) {
            recordSeconds = 0
            while (isRecording && recordSeconds < MAX_VOICEMAIL_SECONDS) {
                delay(1000L)
                recordSeconds += 1
            }
            if (isRecording) {
                val res = audioManager.stopRecording()
                isRecording = false
                if (res != null) {
                    recordedFile = res.file
                    recordedDuration = res.durationSeconds
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            audioManager.stopPlayback()
            if (isRecording) {
                audioManager.cancelRecording()
            }
        }
    }

    val startRecordingInternal: () -> Unit = {
        val target = audioManager.createTempRecordingFile("vm_out")
        audioManager.startRecording(target)
            .onSuccess {
                recordedFile = null
                recordedDuration = 0
                isRecording = true
            }
            .onFailure {
                onMessageToast("Unable to start microphone recording")
            }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startRecordingInternal()
        } else {
            onMessageToast("Microphone permission is needed to record a voicemail")
        }
    }

    val requestRecordOrStart: () -> Unit = {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            startRecordingInternal()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val pulse = rememberInfiniteTransition(label = "rec_pulse").animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
        label = "rec_alpha"
    )

    ModalBottomSheet(
        onDismissRequest = {
            if (!isSending) {
                audioManager.stopPlayback()
                audioManager.cancelRecording()
                onDismiss()
            }
        },
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = CircleShape,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Voicemail,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Leave voicemail",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${prompt.peerName.ifBlank { prompt.peerNumber }} · ${prompt.reason}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Callee greeting section
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when {
                        isLoadingGreeting -> {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Text(
                                text = "Checking voicemail greeting...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        greetingFile != null -> {
                            val gPath = greetingFile!!.absolutePath
                            val isGreetingPlaying = playbackState.activeUri == gPath && playbackState.isPlaying
                            IconButton(
                                onClick = { audioManager.togglePlayback(gPath) },
                                modifier = Modifier.testTag("play_callee_greeting_button")
                            ) {
                                Icon(
                                    imageVector = if (isGreetingPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = if (isGreetingPlaying) "Pause greeting" else "Play greeting",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Personal greeting",
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Text(
                                    text = if (isGreetingPlaying) "Playing..." else "Tap to listen before recording",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        else -> {
                            Text(
                                text = "Leave a voice note (up to 60 seconds). It will be delivered when they're back online.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Recorder / Preview area
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when {
                        isRecording -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .alpha(pulse.value)
                                        .background(MaterialTheme.colorScheme.error, CircleShape)
                                )
                                Text(
                                    text = "Recording ${formatMmSs(recordSeconds)} / ${formatMmSs(MAX_VOICEMAIL_SECONDS)}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            LinearProgressIndicator(
                                progress = { (recordSeconds.toFloat() / MAX_VOICEMAIL_SECONDS).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = {
                                    val res = audioManager.stopRecording()
                                    isRecording = false
                                    if (res != null) {
                                        recordedFile = res.file
                                        recordedDuration = res.durationSeconds
                                    } else {
                                        onMessageToast("Recording was too short")
                                    }
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("stop_voicemail_record_button")
                            ) {
                                Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Stop recording")
                            }
                        }
                        recordedFile != null -> {
                            val rPath = recordedFile!!.absolutePath
                            val isPlayingPreview = playbackState.activeUri == rPath && playbackState.isPlaying
                            val progress = if (playbackState.activeUri == rPath && playbackState.durationMillis > 0) {
                                (playbackState.positionMillis.toFloat() / playbackState.durationMillis).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                IconButton(
                                    onClick = { audioManager.togglePlayback(rPath) },
                                    modifier = Modifier.testTag("preview_voicemail_play_button")
                                ) {
                                    Icon(
                                        imageVector = if (isPlayingPreview) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                        contentDescription = if (isPlayingPreview) "Pause preview" else "Play preview",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Voice note ready · ${formatMmSs(recordedDuration)}",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    LinearProgressIndicator(
                                        progress = { progress },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 6.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        audioManager.stopPlayback()
                                        runCatching { recordedFile?.delete() }
                                        recordedFile = null
                                        recordedDuration = 0
                                    },
                                    enabled = !isSending,
                                    modifier = Modifier.testTag("discard_voicemail_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.DeleteOutline,
                                        contentDescription = "Discard and re-record",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                        else -> {
                            Button(
                                onClick = requestRecordOrStart,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier
                                    .heightIn(min = 52.dp)
                                    .testTag("start_voicemail_record_button")
                            ) {
                                Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Tap to record voice note")
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        audioManager.stopPlayback()
                        audioManager.cancelRecording()
                        onDismiss()
                    },
                    enabled = !isSending,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Text("Not now")
                }
                Button(
                    onClick = {
                        val file = recordedFile ?: return@Button
                        isSending = true
                        audioManager.stopPlayback()
                        scope.launch {
                            onSendVoicemail(file, recordedDuration)
                            isSending = false
                        }
                    },
                    enabled = recordedFile != null && !isRecording && !isSending,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("send_voicemail_button")
                ) {
                    if (isSending) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Send")
                    }
                }
            }
        }
    }
}

private fun formatMmSs(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    return String.format(Locale.getDefault(), "%d:%02d", safe / 60, safe % 60)
}
