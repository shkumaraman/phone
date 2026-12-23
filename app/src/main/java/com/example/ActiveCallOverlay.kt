package com.example

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.SwapCalls
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.WifiCalling3
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.ska.phone.core.telecom.CallChannel
import com.ska.phone.core.telecom.CallPhase
import com.ska.phone.core.telecom.ContactPhotoCache
import com.ska.phone.core.telecom.UnifiedCallState
import kotlinx.coroutines.delay
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActiveCallOverlay(
    callState: UnifiedCallState,
    localVideoTrack: VideoTrack?,
    remoteVideoTrack: VideoTrack?,
    eglBaseContext: EglBase.Context?,
    hasCameraPermission: Boolean,
    onRequestCameraPermission: () -> Unit,
    onAnswer: () -> Unit,
    onDeclineOrEnd: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onToggleHold: () -> Unit,
    onToggleCamera: () -> Unit,
    onSwitchCamera: () -> Unit,
    onSwap: () -> Unit,
    onDtmfDigit: (Char) -> Unit
) {
    val context = LocalContext.current
    var showDtmfSheet by remember { mutableStateOf(false) }
    var elapsedSeconds by remember(callState.startedAtMillis, callState.phase) { mutableLongStateOf(0L) }
    var remotePhotoBitmap by remember(callState.remotePhotoUri) {
        mutableStateOf(callState.remotePhotoUri?.let { ContactPhotoCache.getCached(it) })
    }
    LaunchedEffect(callState.remotePhotoUri) {
        val uri = callState.remotePhotoUri
        if (!uri.isNullOrBlank() && remotePhotoBitmap == null) {
            remotePhotoBitmap = ContactPhotoCache.load(context, uri)
        }
    }

    LaunchedEffect(callState.phase, callState.startedAtMillis) {
        if (callState.phase == CallPhase.ACTIVE && callState.startedAtMillis > 0L) {
            while (true) {
                elapsedSeconds = ((System.currentTimeMillis() - callState.startedAtMillis) / 1000L).coerceAtLeast(0L)
                delay(1000L)
            }
        }
    }

    val isIncoming = callState.phase == CallPhase.RINGING_INCOMING
    val isVoip = callState.channel == CallChannel.VOIP
    val showRemoteVideo = isVoip && callState.isVideoCall && remoteVideoTrack != null && eglBaseContext != null
    val showLocalPip = isVoip && callState.isCameraEnabled && localVideoTrack != null && eglBaseContext != null

    val pulseTransition = rememberInfiniteTransition(label = "call_pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isIncoming || callState.phase == CallPhase.DIALING || callState.phase == CallPhase.CONNECTING) 1.18f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1000),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    val topColor = if (isVoip) Color(0xFF004F45) else Color(0xFF0F294A)
    val bottomColor = Color(0xFF0E1413)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(topColor, bottomColor)))
            .testTag("active_call_overlay")
    ) {
        val density = LocalDensity.current
        val maxWidthPx = with(density) { maxWidth.toPx() }
        val maxHeightPx = with(density) { maxHeight.toPx() }
        val pipWidthDp = 116.dp
        val pipHeightDp = 160.dp
        val pipWidthPx = with(density) { pipWidthDp.toPx() }
        val pipHeightPx = with(density) { pipHeightDp.toPx() }
        val marginPx = with(density) { 16.dp.toPx() }

        var pipOffsetX by remember(maxWidthPx) { mutableFloatStateOf((maxWidthPx - pipWidthPx - marginPx).coerceAtLeast(marginPx)) }
        var pipOffsetY by remember { mutableFloatStateOf(with(density) { 76.dp.toPx() }) }

        if (showRemoteVideo) {
            WebRtcVideoSurface(
                track = remoteVideoTrack,
                eglBaseContext = eglBaseContext,
                mirror = false,
                isOverlay = false,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0f to Color.Black.copy(alpha = 0.55f),
                                0.35f to Color.Transparent,
                                0.65f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.72f)
                            )
                        )
                    )
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(modifier = Modifier.height(16.dp))
                Surface(
                    color = Color.White.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(50)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = when {
                                isVoip && callState.isVideoCall -> Icons.Filled.Videocam
                                isVoip -> Icons.Filled.WifiCalling3
                                else -> Icons.Filled.SimCard
                            },
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = when {
                                isVoip && callState.isVideoCall -> "Video Call"
                                isVoip -> "VoIP Call"
                                else -> callState.simSlotLabel ?: "SIM Call"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White
                        )
                    }
                }
                if (!showRemoteVideo) {
                    Spacer(modifier = Modifier.height(28.dp))
                    Box(contentAlignment = Alignment.Center) {
                        Box(
                            modifier = Modifier
                                .size(124.dp)
                                .scale(pulseScale)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.12f))
                        )
                        Box(
                            modifier = Modifier
                                .size(96.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.24f)),
                            contentAlignment = Alignment.Center
                        ) {
                            val loadedPhoto = remotePhotoBitmap
                            if (loadedPhoto != null) {
                                Image(
                                    bitmap = loadedPhoto.asImageBitmap(),
                                    contentDescription = callState.remoteName.ifBlank { callState.remoteNumber },
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Text(
                                    text = callState.remoteName.ifBlank { callState.remoteNumber }
                                        .trim().firstOrNull()?.uppercase() ?: "?",
                                    style = MaterialTheme.typography.displaySmall,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = callState.remoteName.ifBlank { callState.remoteNumber }.ifBlank { "Unknown" },
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(4.dp))
                if (callState.remoteNumber.isNotBlank() && callState.remoteNumber != callState.remoteName) {
                    Text(
                        text = callState.remoteNumber,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.8f)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                }
                Text(
                    text = when (callState.phase) {
                        CallPhase.RINGING_INCOMING -> when {
                            isVoip && callState.isVideoCall -> "Incoming Video Call"
                            isVoip -> "Incoming VoIP Call"
                            else -> "Incoming call"
                        }
                        CallPhase.DIALING -> "Dialing..."
                        CallPhase.CONNECTING -> "Connecting..."
                        CallPhase.ACTIVE -> formatTimer(elapsedSeconds)
                        CallPhase.HOLD -> "On hold"
                        CallPhase.ENDED -> "Call ended"
                        CallPhase.IDLE -> ""
                    },
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    color = Color.White.copy(alpha = 0.92f)
                )
                val note = callState.statusMessage
                if (!note.isNullOrBlank() && callState.phase != CallPhase.ACTIVE) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.85f),
                        textAlign = TextAlign.Center
                    )
                }
            }

            if (isIncoming) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 28.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(
                            onClick = onDeclineOrEnd,
                            color = Color(0xFFDC3545),
                            shape = CircleShape,
                            modifier = Modifier
                                .size(72.dp)
                                .testTag("incoming_decline_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.CallEnd, "Decline", tint = Color.White, modifier = Modifier.size(30.dp))
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Decline", color = Color.White, style = MaterialTheme.typography.labelLarge)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(
                            onClick = {
                                if (isVoip && callState.isVideoCall && !hasCameraPermission) {
                                    onRequestCameraPermission()
                                }
                                onAnswer()
                            },
                            color = Color(0xFF00A878),
                            shape = CircleShape,
                            modifier = Modifier
                                .size(72.dp)
                                .testTag("incoming_answer_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isVoip && callState.isVideoCall) Icons.Filled.Videocam else Icons.Filled.Call,
                                    contentDescription = "Answer",
                                    tint = Color.White,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Answer", color = Color.White, style = MaterialTheme.typography.labelLarge)
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        CallToggleControl(
                            icon = Icons.Filled.MicOff,
                            label = "Mute",
                            active = callState.isMuted,
                            testTag = "call_mute_button",
                            onClick = onToggleMute
                        )
                        CallToggleControl(
                            icon = Icons.Filled.Dialpad,
                            label = "Keypad",
                            active = showDtmfSheet,
                            testTag = "call_keypad_button",
                            onClick = { showDtmfSheet = true }
                        )
                        CallToggleControl(
                            icon = Icons.AutoMirrored.Filled.VolumeUp,
                            label = "Speaker",
                            active = callState.isSpeaker,
                            testTag = "call_speaker_button",
                            onClick = onToggleSpeaker
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        CallToggleControl(
                            icon = Icons.Filled.Pause,
                            label = if (callState.isOnHold) "Resume" else "Hold",
                            active = callState.isOnHold,
                            testTag = "call_hold_button",
                            onClick = onToggleHold
                        )
                        if (isVoip) {
                            CallToggleControl(
                                icon = if (callState.isCameraEnabled) Icons.Filled.Videocam else Icons.Filled.VideocamOff,
                                label = "Video",
                                active = callState.isCameraEnabled,
                                testTag = "call_video_toggle_button",
                                onClick = {
                                    if (!callState.isCameraEnabled && !hasCameraPermission) {
                                        onRequestCameraPermission()
                                    } else {
                                        onToggleCamera()
                                    }
                                }
                            )
                            CallToggleControl(
                                icon = Icons.Filled.Cameraswitch,
                                label = "Flip",
                                active = false,
                                enabled = callState.isCameraEnabled,
                                testTag = "call_switch_camera_button",
                                onClick = onSwitchCamera
                            )
                        } else {
                            CallToggleControl(
                                icon = Icons.Filled.SwapCalls,
                                label = "Swap",
                                active = false,
                                enabled = callState.canSwap,
                                testTag = "call_swap_button",
                                onClick = onSwap
                            )
                            Box(modifier = Modifier.width(72.dp))
                        }
                    }
                    Surface(
                        onClick = onDeclineOrEnd,
                        color = Color(0xFFDC3545),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .width(120.dp)
                            .height(64.dp)
                            .testTag("call_end_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.CallEnd, "End Call", tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                    }
                }
            }
        }

        if (showLocalPip) {
            Surface(
                modifier = Modifier
                    .offset { IntOffset(pipOffsetX.roundToInt(), pipOffsetY.roundToInt()) }
                    .size(width = pipWidthDp, height = pipHeightDp)
                    .pointerInput(maxWidthPx, maxHeightPx) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            pipOffsetX = (pipOffsetX + dragAmount.x).coerceIn(
                                marginPx,
                                (maxWidthPx - pipWidthPx - marginPx).coerceAtLeast(marginPx)
                            )
                            pipOffsetY = (pipOffsetY + dragAmount.y).coerceIn(
                                marginPx,
                                (maxHeightPx - pipHeightPx - marginPx).coerceAtLeast(marginPx)
                            )
                        }
                    }
                    .testTag("local_video_pip"),
                shape = RoundedCornerShape(18.dp),
                shadowElevation = 8.dp,
                color = Color.Black
            ) {
                WebRtcVideoSurface(
                    track = localVideoTrack,
                    eglBaseContext = eglBaseContext,
                    mirror = callState.isFrontCamera,
                    isOverlay = true,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }

    if (showDtmfSheet) {
        val rows = listOf(listOf('1', '2', '3'), listOf('4', '5', '6'), listOf('7', '8', '9'), listOf('*', '0', '#'))
        ModalBottomSheet(
            onDismissRequest = { showDtmfSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("DTMF Keypad", style = MaterialTheme.typography.titleMedium)
                rows.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        row.forEach { ch ->
                            Surface(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .clickable { onDtmfDigit(ch) },
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = CircleShape
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(ch.toString(), fontSize = 22.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun WebRtcVideoSurface(
    track: VideoTrack?,
    eglBaseContext: EglBase.Context?,
    mirror: Boolean,
    isOverlay: Boolean,
    modifier: Modifier = Modifier
) {
    var rendererRef by remember { mutableStateOf<SurfaceViewRenderer?>(null) }

    DisposableEffect(track, rendererRef) {
        val renderer = rendererRef
        if (renderer != null && track != null) {
            runCatching { track.addSink(renderer) }
        }
        onDispose {
            if (renderer != null && track != null) {
                runCatching { track.removeSink(renderer) }
            }
        }
    }

    AndroidView(
        factory = { ctx ->
            SurfaceViewRenderer(ctx).apply {
                if (eglBaseContext != null) {
                    runCatching {
                        init(eglBaseContext, null)
                        setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                        setEnableHardwareScaler(true)
                        setMirror(mirror)
                        setZOrderMediaOverlay(isOverlay)
                    }
                }
                rendererRef = this
            }
        },
        update = { view ->
            runCatching { view.setMirror(mirror) }
        },
        onRelease = { view ->
            runCatching {
                track?.removeSink(view)
                view.release()
            }
            rendererRef = null
        },
        modifier = modifier
    )
}

@Composable
private fun CallToggleControl(
    icon: ImageVector,
    label: String,
    active: Boolean,
    enabled: Boolean = true,
    testTag: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(72.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 4.dp)
            .testTag(testTag)
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(
                    when {
                        active -> Color.White
                        enabled -> Color.White.copy(alpha = 0.16f)
                        else -> Color.White.copy(alpha = 0.06f)
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = when {
                    active -> Color(0xFF0E1413)
                    enabled -> Color.White
                    else -> Color.White.copy(alpha = 0.35f)
                },
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) Color.White else Color.White.copy(alpha = 0.4f)
        )
    }
}

private fun formatTimer(totalSeconds: Long): String {
    val mins = totalSeconds / 60
    val secs = totalSeconds % 60
    return "%02d:%02d".format(mins, secs)
}
