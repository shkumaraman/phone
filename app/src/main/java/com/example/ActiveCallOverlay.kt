package com.example

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.outlined.Message
import androidx.compose.material.icons.filled.AddIcCall
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Report
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.SwapCalls
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.WifiCalling3
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.ska.phone.core.telecom.CallChannel
import com.ska.phone.core.telecom.CallPhase
import com.ska.phone.core.telecom.ContactPhotoCache
import com.ska.phone.core.telecom.UnifiedCallState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val EndCallRed = Color(0xFFDC362E)
private val AnswerGreen = Color(0xFF1E8E3E)

private val QuickReplyMessages = listOf(
    "Can't talk right now. What's up?",
    "I'll call you back shortly.",
    "Please send me a message.",
    "I'm on my way."
)

private class ScallopedCircleShape(
    private val lobes: Int = 10,
    private val amplitudeRatio: Float = 0.045f
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val path = Path()
        val cx = size.width / 2f
        val cy = size.height / 2f
        val baseRadius = minOf(cx, cy) * (1f - amplitudeRatio)
        val amplitude = minOf(cx, cy) * amplitudeRatio
        val steps = 120
        for (i in 0..steps) {
            val angle = (i.toDouble() / steps) * 2.0 * PI
            val r = baseRadius + amplitude * cos(lobes * angle).toFloat()
            val x = cx + r * cos(angle).toFloat()
            val y = cy + r * sin(angle).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return Outline.Generic(path)
    }
}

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
    onDeclineWithMessage: (String) -> Unit,
    onAddCall: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onToggleHold: () -> Unit,
    onToggleRecording: () -> Unit = {},
    onToggleCamera: () -> Unit,
    onSwitchCamera: () -> Unit,
    onSwap: () -> Unit,
    onDtmfDigit: (Char) -> Unit,
    isInPipMode: Boolean = false,
    onEnterPip: () -> Boolean = { false },
    onMinimize: () -> Unit = {}
) {
    val context = LocalContext.current
    var showDtmfSheet by remember { mutableStateOf(false) }
    var enteredDtmf by remember(callState.remoteNumber, callState.startedAtMillis) { mutableStateOf("") }
    var showMoreMenu by remember(callState.phase) { mutableStateOf(false) }
    var showQuickReplySheet by remember(callState.phase) { mutableStateOf(false) }
    var elapsedSeconds by remember(callState.startedAtMillis) {
        mutableLongStateOf(
            if (callState.startedAtMillis > 0L) {
                ((System.currentTimeMillis() - callState.startedAtMillis) / 1000L).coerceAtLeast(0L)
            } else {
                0L
            }
        )
    }
    var recordingElapsedSeconds by remember(callState.recordingStartedAtMillis, callState.isRecording) {
        mutableLongStateOf(
            if (callState.isRecording && callState.recordingStartedAtMillis > 0L) {
                ((System.currentTimeMillis() - callState.recordingStartedAtMillis) / 1000L).coerceAtLeast(0L)
            } else {
                0L
            }
        )
    }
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
        if (callState.startedAtMillis > 0L && (callState.phase == CallPhase.ACTIVE || callState.phase == CallPhase.HOLD)) {
            elapsedSeconds = ((System.currentTimeMillis() - callState.startedAtMillis) / 1000L).coerceAtLeast(0L)
            if (callState.phase == CallPhase.ACTIVE) {
                while (true) {
                    delay(1000L)
                    elapsedSeconds = ((System.currentTimeMillis() - callState.startedAtMillis) / 1000L).coerceAtLeast(0L)
                }
            }
        } else if (callState.startedAtMillis == 0L) {
            elapsedSeconds = 0L
        }
    }

    LaunchedEffect(callState.isRecording, callState.recordingStartedAtMillis) {
        if (callState.isRecording && callState.recordingStartedAtMillis > 0L) {
            while (true) {
                recordingElapsedSeconds = ((System.currentTimeMillis() - callState.recordingStartedAtMillis) / 1000L).coerceAtLeast(0L)
                delay(1000L)
            }
        } else {
            recordingElapsedSeconds = 0L
        }
    }

    val isIncoming = callState.phase == CallPhase.RINGING_INCOMING
    val isVoip = callState.channel == CallChannel.VOIP
    val showRemoteVideo = isVoip && callState.isVideoCall && remoteVideoTrack != null && eglBaseContext != null
    val showLocalPip = isVoip && callState.isCameraEnabled && localVideoTrack != null && eglBaseContext != null
    val displayName = callState.remoteName.ifBlank { callState.remoteNumber }.ifBlank {
        when {
            callState.phase == CallPhase.RINGING_INCOMING -> "Incoming call"
            isVoip -> "VoIP Call"
            callState.phase == CallPhase.ENDED -> "Call ended"
            else -> "Calling..."
        }
    }
    val showSubNumber = callState.remoteNumber.isNotBlank() && callState.remoteNumber != displayName

    BackHandler(enabled = !isInPipMode) {
        when {
            showDtmfSheet -> showDtmfSheet = false
            showQuickReplySheet -> showQuickReplySheet = false
            showMoreMenu -> showMoreMenu = false
            isVoip && !isIncoming && (callState.isVideoCall || callState.isCameraEnabled || showRemoteVideo) -> {
                if (!onEnterPip()) {
                    onMinimize()
                }
            }
            else -> onMinimize()
        }
    }

    if (isInPipMode) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .testTag("active_call_pip_view"),
            contentAlignment = Alignment.Center
        ) {
            when {
                showRemoteVideo -> {
                    WebRtcVideoSurface(
                        track = remoteVideoTrack,
                        eglBaseContext = eglBaseContext,
                        mirror = false,
                        isOverlay = false,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                showLocalPip -> {
                    WebRtcVideoSurface(
                        track = localVideoTrack,
                        eglBaseContext = eglBaseContext,
                        mirror = callState.isFrontCamera,
                        isOverlay = false,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                else -> {
                    ScallopedCallerAvatar(
                        name = displayName,
                        photoBitmap = remotePhotoBitmap,
                        size = 88.dp,
                        isSpamWarning = callState.isSpamWarning
                    )
                }
            }
        }
        return
    }

    val pulseTransition = rememberInfiniteTransition(label = "call_pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isIncoming) 1.045f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    val topTextColor = if (showRemoteVideo) Color.White else MaterialTheme.colorScheme.onSurface
    val subTextColor = if (showRemoteVideo) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
    val rootInteractionSource = remember { MutableInteractionSource() }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(if (showRemoteVideo) Color.Black else MaterialTheme.colorScheme.surface)
            .clickable(
                interactionSource = rootInteractionSource,
                indication = null,
                onClick = {}
            )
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
        var pipOffsetY by remember { mutableFloatStateOf(with(density) { 88.dp.toPx() }) }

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
                                0.3f to Color.Transparent,
                                0.65f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.68f)
                            )
                        )
                    )
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            if (isIncoming) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(modifier = Modifier.height(12.dp))
                    ChannelBadge(
                        isVoip = isVoip,
                        isVideo = callState.isVideoCall,
                        simLabel = callState.simSlotLabel,
                        overVideo = showRemoteVideo
                    )
                    if (callState.isSpamWarning) {
                        Spacer(modifier = Modifier.height(10.dp))
                        SpamWarningBanner(detail = callState.spamDetail)
                    }
                    Spacer(modifier = Modifier.height(18.dp))
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Medium,
                        color = topTextColor,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    val subtitleText = buildString {
                        if (!callState.remoteLabel.isNullOrBlank()) {
                            append(callState.remoteLabel)
                            if (showSubNumber) append(" • ")
                        } else if (showSubNumber) {
                            append(if (isVoip) "VoIP • " else "Mobile • ")
                        }
                        if (showSubNumber) append(callState.remoteNumber)
                        if (isEmpty()) {
                            append(
                                when {
                                    isVoip && callState.isVideoCall -> "Incoming Video Call"
                                    isVoip -> "Incoming VoIP Call"
                                    else -> "Incoming call"
                                }
                            )
                        }
                    }
                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.bodyLarge,
                        color = subTextColor,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!callState.statusMessage.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = callState.statusMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = subTextColor,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                if (!showRemoteVideo) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        ScallopedCallerAvatar(
                            name = displayName,
                            photoBitmap = remotePhotoBitmap,
                            size = 200.dp,
                            isSpamWarning = callState.isSpamWarning,
                            modifier = Modifier.scale(pulseScale)
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(24.dp)
                ) {
                    Surface(
                        onClick = { showQuickReplySheet = true },
                        shape = RoundedCornerShape(50),
                        color = if (showRemoteVideo) {
                            Color.White.copy(alpha = 0.2f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("incoming_message_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Message,
                                contentDescription = "Reply with message",
                                tint = if (showRemoteVideo) Color.White else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Message",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (showRemoteVideo) Color.White else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    IncomingCallSliderBar(
                        isVideo = isVoip && callState.isVideoCall,
                        overVideo = showRemoteVideo,
                        onDecline = onDeclineOrEnd,
                        onAnswer = {
                            if (isVoip && callState.isVideoCall && !hasCameraPermission) {
                                onRequestCameraPermission()
                            }
                            onAnswer()
                        }
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                        .padding(top = 36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = when (callState.phase) {
                            CallPhase.DIALING -> "Calling..."
                            CallPhase.CONNECTING -> "Connecting..."
                            CallPhase.ACTIVE -> formatTimer(elapsedSeconds)
                            CallPhase.HOLD -> "On hold"
                            CallPhase.ENDED -> "Call ended"
                            else -> ""
                        },
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFeatureSettings = "tnum",
                            fontWeight = FontWeight.Normal
                        ),
                        color = subTextColor
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.displaySmall.copy(fontSize = 36.sp),
                        fontWeight = FontWeight.Normal,
                        color = topTextColor,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (showSubNumber || !callState.remoteLabel.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        val infoLine = buildString {
                            if (!callState.remoteLabel.isNullOrBlank()) {
                                append(callState.remoteLabel)
                                if (showSubNumber) append(" • ")
                            }
                            if (showSubNumber) append(callState.remoteNumber)
                        }
                        Text(
                            text = infoLine,
                            style = MaterialTheme.typography.bodyMedium,
                            color = subTextColor,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (callState.isRecording) {
                        Spacer(modifier = Modifier.height(8.dp))
                        RecordingIndicatorPill(
                            elapsedSeconds = recordingElapsedSeconds,
                            isTwoWay = callState.isRecordingTwoWay,
                            overVideo = showRemoteVideo
                        )
                    }
                    if (isVoip || !callState.statusMessage.isNullOrBlank() || callState.isSpamWarning) {
                        Spacer(modifier = Modifier.height(10.dp))
                        if (isVoip) {
                            ChannelBadge(
                                isVoip = true,
                                isVideo = callState.isVideoCall,
                                simLabel = callState.simSlotLabel,
                                overVideo = showRemoteVideo
                            )
                        }
                        if (callState.isSpamWarning) {
                            Spacer(modifier = Modifier.height(10.dp))
                            SpamWarningBanner(detail = callState.spamDetail)
                        }
                        val note = callState.statusMessage
                        if (!note.isNullOrBlank() && callState.phase != CallPhase.ACTIVE) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = note,
                                style = MaterialTheme.typography.bodySmall,
                                color = subTextColor,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                if (!showRemoteVideo && !showMoreMenu && remotePhotoBitmap != null) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        ScallopedCallerAvatar(
                            name = displayName,
                            photoBitmap = remotePhotoBitmap,
                            size = 168.dp,
                            isSpamWarning = callState.isSpamWarning
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }

                Surface(
                    color = if (showRemoteVideo) {
                        Color.Black.copy(alpha = 0.62f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(horizontal = 20.dp, vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        AnimatedVisibility(
                            visible = showMoreMenu,
                            enter = expandVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeIn(),
                            exit = shrinkVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeOut()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "More",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (showRemoteVideo) Color.White else MaterialTheme.colorScheme.onSurface
                                    )
                                    IconButton(
                                        onClick = { showMoreMenu = false },
                                        modifier = Modifier.testTag("call_more_close_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = "Close more menu",
                                            tint = if (showRemoteVideo) Color.White else MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }

                                MoreActionRow(
                                    icon = Icons.Filled.AddIcCall,
                                    label = "Add call",
                                    overVideo = showRemoteVideo,
                                    testTag = "call_add_call_button",
                                    onClick = {
                                        showMoreMenu = false
                                        onAddCall()
                                    }
                                )

                                MoreActionRow(
                                    icon = if (callState.isOnHold) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                                    label = if (callState.isOnHold) "Resume" else "Hold",
                                    active = callState.isOnHold,
                                    overVideo = showRemoteVideo,
                                    testTag = "call_hold_button",
                                    onClick = {
                                        onToggleHold()
                                        showMoreMenu = false
                                    }
                                )

                                MoreActionRow(
                                    icon = if (callState.isRecording) Icons.Filled.StopCircle else Icons.Filled.FiberManualRecord,
                                    label = if (callState.isRecording) "Stop recording" else "Record",
                                    active = callState.isRecording,
                                    destructiveAccent = callState.isRecording,
                                    enabled = callState.phase == CallPhase.ACTIVE || callState.phase == CallPhase.HOLD,
                                    overVideo = showRemoteVideo,
                                    testTag = "call_record_button",
                                    onClick = {
                                        onToggleRecording()
                                        showMoreMenu = false
                                    }
                                )

                                if (isVoip) {
                                    MoreActionRow(
                                        icon = if (callState.isCameraEnabled) Icons.Filled.Videocam else Icons.Filled.VideocamOff,
                                        label = if (callState.isCameraEnabled) "Turn off video" else "Video call",
                                        active = callState.isCameraEnabled,
                                        overVideo = showRemoteVideo,
                                        testTag = "call_video_toggle_button",
                                        onClick = {
                                            if (!callState.isCameraEnabled && !hasCameraPermission) {
                                                onRequestCameraPermission()
                                            } else {
                                                onToggleCamera()
                                            }
                                            showMoreMenu = false
                                        }
                                    )
                                    MoreActionRow(
                                        icon = Icons.Filled.Cameraswitch,
                                        label = "Flip camera",
                                        enabled = callState.isCameraEnabled,
                                        overVideo = showRemoteVideo,
                                        testTag = "call_switch_camera_button",
                                        onClick = {
                                            onSwitchCamera()
                                            showMoreMenu = false
                                        }
                                    )
                                } else {
                                    MoreActionRow(
                                        icon = Icons.Filled.SwapCalls,
                                        label = "Swap calls",
                                        enabled = callState.canSwap,
                                        overVideo = showRemoteVideo,
                                        testTag = "call_swap_button",
                                        onClick = {
                                            onSwap()
                                            showMoreMenu = false
                                        }
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.Top
                        ) {
                            ExpressiveCallButton(
                                icon = Icons.Filled.Dialpad,
                                label = "Keypad",
                                active = showDtmfSheet,
                                overVideo = showRemoteVideo,
                                testTag = "call_keypad_button",
                                onClick = {
                                    showMoreMenu = false
                                    showDtmfSheet = true
                                }
                            )
                            ExpressiveCallButton(
                                icon = if (callState.isMuted) Icons.Filled.MicOff else Icons.Filled.Mic,
                                label = "Mute",
                                active = callState.isMuted,
                                overVideo = showRemoteVideo,
                                testTag = "call_mute_button",
                                onClick = onToggleMute
                            )
                            ExpressiveCallButton(
                                icon = Icons.AutoMirrored.Filled.VolumeUp,
                                label = "Speaker",
                                active = callState.isSpeaker,
                                overVideo = showRemoteVideo,
                                testTag = "call_speaker_button",
                                onClick = onToggleSpeaker
                            )
                            ExpressiveCallButton(
                                icon = Icons.Filled.MoreVert,
                                label = "More",
                                active = showMoreMenu,
                                overVideo = showRemoteVideo,
                                testTag = "call_more_button",
                                onClick = { showMoreMenu = !showMoreMenu }
                            )
                        }

                        Spacer(modifier = Modifier.height(22.dp))

                        Surface(
                            onClick = onDeclineOrEnd,
                            color = EndCallRed,
                            shape = RoundedCornerShape(32.dp),
                            modifier = Modifier
                                .width(116.dp)
                                .height(64.dp)
                                .testTag("call_end_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.CallEnd,
                                    contentDescription = "End Call",
                                    tint = Color.White,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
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

    if (showQuickReplySheet) {
        ModalBottomSheet(
            onDismissRequest = { showQuickReplySheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .windowInsetsPadding(WindowInsets.navigationBars)
            ) {
                Text(
                    text = "Decline with message",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                )
                QuickReplyMessages.forEachIndexed { idx, reply ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                showQuickReplySheet = false
                                onDeclineWithMessage(reply)
                            }
                            .padding(horizontal = 12.dp, vertical = 14.dp)
                            .testTag("quick_reply_option_$idx"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Message,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = reply,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (idx < QuickReplyMessages.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    if (showDtmfSheet) {
        val dtmfSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val haptics = LocalHapticFeedback.current
        val digitScrollState = rememberScrollState()
        val keyRows = listOf(
            listOf('1' to "", '2' to "ABC", '3' to "DEF"),
            listOf('4' to "GHI", '5' to "JKL", '6' to "MNO"),
            listOf('7' to "PQRS", '8' to "TUV", '9' to "WXYZ"),
            listOf('*' to "", '0' to "+", '#' to "")
        )
        LaunchedEffect(enteredDtmf) {
            digitScrollState.animateScrollTo(digitScrollState.maxValue)
        }
        ModalBottomSheet(
            onDismissRequest = { showDtmfSheet = false },
            sheetState = dtmfSheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 460.dp)
                    .align(Alignment.CenterHorizontally)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 12.dp)
                    .windowInsetsPadding(WindowInsets.navigationBars),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .padding(bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Spacer(modifier = Modifier.size(48.dp))
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(digitScrollState)
                            .padding(horizontal = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (enteredDtmf.isEmpty()) "Keypad" else enteredDtmf,
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontSize = if (enteredDtmf.isEmpty()) 22.sp else 28.sp,
                                fontWeight = if (enteredDtmf.isEmpty()) FontWeight.Medium else FontWeight.SemiBold,
                                letterSpacing = if (enteredDtmf.isEmpty()) 0.sp else 2.sp
                            ),
                            color = if (enteredDtmf.isEmpty()) {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.testTag("in_call_dtmf_display")
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .combinedClickable(
                                role = Role.Button,
                                enabled = enteredDtmf.isNotEmpty(),
                                onClick = {
                                    if (enteredDtmf.isNotEmpty()) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        enteredDtmf = enteredDtmf.dropLast(1)
                                    }
                                },
                                onLongClick = {
                                    if (enteredDtmf.isNotEmpty()) {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        enteredDtmf = ""
                                    }
                                }
                            )
                            .testTag("in_call_dtmf_clear"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Backspace,
                            contentDescription = "Clear entered digit. Hold to clear all",
                            tint = if (enteredDtmf.isEmpty()) {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    keyRows.forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            row.forEach { (ch, letters) ->
                                Surface(
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        enteredDtmf += ch
                                        onDtmfDigit(ch)
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(56.dp)
                                        .testTag("in_call_dtmf_key_$ch"),
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f),
                                    shape = RoundedCornerShape(50)
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxSize(),
                                        verticalArrangement = Arrangement.Center,
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(
                                            text = ch.toString(),
                                            style = MaterialTheme.typography.headlineSmall.copy(
                                                fontWeight = FontWeight.Medium,
                                                fontSize = 23.sp
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        if (letters.isNotEmpty()) {
                                            Text(
                                                text = letters,
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = 9.sp,
                                                    letterSpacing = 1.2.sp
                                                ),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = { showDtmfSheet = false },
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("in_call_dtmf_hide")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.KeyboardArrowDown,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Hide",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    Surface(
                        onClick = {
                            showDtmfSheet = false
                            onDeclineOrEnd()
                        },
                        shape = RoundedCornerShape(50),
                        color = EndCallRed,
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("in_call_dtmf_end_call")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CallEnd,
                                contentDescription = "End call",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "End",
                                style = MaterialTheme.typography.titleSmall,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IncomingCallSliderBar(
    isVideo: Boolean,
    overVideo: Boolean,
    onDecline: () -> Unit,
    onAnswer: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val offsetX = remember { Animatable(0f) }
    val density = LocalDensity.current
    var isDragging by remember { mutableStateOf(false) }

    // Google Dialer-style widening fading pulse waves + gentle idle shake on the center handle
    val pulseTransition = rememberInfiniteTransition(label = "incoming_slider_pulse")
    val waveOneProgress by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "slider_wave_one"
    )
    val waveTwoProgress by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
            initialStartOffset = androidx.compose.animation.core.StartOffset(950)
        ),
        label = "slider_wave_two"
    )
    val idleShakeDp by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = 2200
                0f at 0 using LinearEasing
                5f at 120 using FastOutSlowInEasing
                -5f at 240 using FastOutSlowInEasing
                4f at 350 using FastOutSlowInEasing
                -3f at 460 using FastOutSlowInEasing
                1.5f at 560 using FastOutSlowInEasing
                0f at 660 using FastOutSlowInEasing
                0f at 2200 using LinearEasing
            },
            repeatMode = RepeatMode.Restart
        ),
        label = "slider_idle_shake"
    )
    val idleScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = 2200
                1f at 0 using LinearEasing
                1.06f at 220 using FastOutSlowInEasing
                1.02f at 460 using FastOutSlowInEasing
                1f at 700 using FastOutSlowInEasing
                1f at 2200 using LinearEasing
            },
            repeatMode = RepeatMode.Restart
        ),
        label = "slider_idle_scale"
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(84.dp)
            .clip(RoundedCornerShape(42.dp))
            .background(
                if (overVideo) Color.White.copy(alpha = 0.22f)
                else MaterialTheme.colorScheme.surfaceContainerHighest
            ),
        contentAlignment = Alignment.Center
    ) {
        val trackWidthDp = maxWidth
        val maxDragPx = with(density) { ((trackWidthDp - 84.dp) / 2f).toPx().coerceAtLeast(48f) }
        val thresholdPx = maxDragPx * 0.65f
        val dragFraction = (offsetX.value / maxDragPx).coerceIn(-1f, 1f)

        // Subtle directional tint on the pill track when swiping toward Decline or Answer
        val trackTintColor = when {
            dragFraction < 0f -> EndCallRed.copy(alpha = (-dragFraction * 0.26f).coerceIn(0f, 0.26f))
            dragFraction > 0f -> AnswerGreen.copy(alpha = (dragFraction * 0.26f).coerceIn(0f, 0.26f))
            else -> Color.Transparent
        }
        if (trackTintColor.alpha > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(trackTintColor)
            )
        }

        // Two staggered expanding & fading soft pill waves behind the center handle
        if (!isDragging) {
            val baseWaveColor = if (overVideo) Color.White else AnswerGreen
            val minWaveWidth = 64.dp
            val maxWaveWidth = (trackWidthDp - 16.dp).coerceAtLeast(minWaveWidth)
            listOf(waveOneProgress, waveTwoProgress).forEach { progress ->
                val waveWidth = minWaveWidth + (maxWaveWidth - minWaveWidth) * progress
                val waveAlpha = ((1f - progress) * (1f - progress)) * if (overVideo) 0.30f else 0.24f
                if (waveAlpha > 0.005f) {
                    Box(
                        modifier = Modifier
                            .width(waveWidth)
                            .height(64.dp)
                            .clip(RoundedCornerShape(32.dp))
                            .background(baseWaveColor.copy(alpha = waveAlpha))
                    )
                }
            }
        }

        val thumbBg by animateColorAsState(
            targetValue = when {
                dragFraction < -0.25f -> EndCallRed
                dragFraction > 0.25f -> AnswerGreen
                else -> if (overVideo) Color.White else MaterialTheme.colorScheme.surfaceContainerLowest
            },
            label = "thumb_bg"
        )
        val thumbIconTint by animateColorAsState(
            targetValue = when {
                dragFraction < -0.25f || dragFraction > 0.25f -> Color.White
                else -> AnswerGreen
            },
            label = "thumb_icon_tint"
        )

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .clickable(onClick = onDecline)
                    .padding(horizontal = 12.dp)
                    .testTag("incoming_decline_button"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Decline",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (overVideo) Color.White else MaterialTheme.colorScheme.onSurface
                )
            }
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .clickable(onClick = onAnswer)
                    .padding(horizontal = 12.dp)
                    .testTag("incoming_answer_button"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Answer",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (overVideo) Color.White else MaterialTheme.colorScheme.onSurface
                )
            }
        }

        val shakeOffsetPx = if (isDragging) 0f else with(density) { idleShakeDp.dp.toPx() }
        val activeScale = if (isDragging) 1.04f else idleScale

        Surface(
            shape = CircleShape,
            color = thumbBg,
            shadowElevation = 4.dp,
            modifier = Modifier
                .offset { IntOffset((offsetX.value + shakeOffsetPx).roundToInt(), 0) }
                .scale(activeScale)
                .size(64.dp)
                .pointerInput(maxDragPx) {
                    detectHorizontalDragGestures(
                        onDragStart = { isDragging = true },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val next = (offsetX.value + dragAmount).coerceIn(-maxDragPx, maxDragPx)
                            scope.launch { offsetX.snapTo(next) }
                        },
                        onDragEnd = {
                            isDragging = false
                            scope.launch {
                                when {
                                    offsetX.value <= -thresholdPx -> onDecline()
                                    offsetX.value >= thresholdPx -> onAnswer()
                                }
                                offsetX.animateTo(0f, spring(stiffness = Spring.StiffnessMedium))
                            }
                        },
                        onDragCancel = {
                            isDragging = false
                            scope.launch {
                                offsetX.animateTo(0f, spring(stiffness = Spring.StiffnessMedium))
                            }
                        }
                    )
                }
                .clickable(onClick = onAnswer)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = when {
                        dragFraction < -0.25f -> Icons.Filled.CallEnd
                        isVideo -> Icons.Filled.Videocam
                        else -> Icons.Filled.Call
                    },
                    contentDescription = "Slide to answer or decline",
                    tint = thumbIconTint,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}

@Composable
private fun SpamWarningBanner(
    detail: String?,
    modifier: Modifier = Modifier
) {
    val labelText = if (!detail.isNullOrBlank()) {
        "Suspected Spam · $detail"
    } else {
        "Suspected Spam"
    }
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(50),
        modifier = modifier.testTag("spam_warning_banner")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Report,
                contentDescription = "Spam warning",
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = labelText,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ScallopedCallerAvatar(
    name: String,
    photoBitmap: android.graphics.Bitmap?,
    size: Dp,
    isSpamWarning: Boolean = false,
    modifier: Modifier = Modifier
) {
    val shape = remember { ScallopedCircleShape(lobes = 10, amplitudeRatio = 0.045f) }
    val usePersonIcon = remember(name) { com.ska.phone.core.telecom.shouldUsePersonAvatar(name) }
    val bgColor = when {
        isSpamWarning -> MaterialTheme.colorScheme.errorContainer
        photoBitmap == null && usePersonIcon -> MaterialTheme.colorScheme.surfaceContainerHighest
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    val fgColor = when {
        isSpamWarning -> MaterialTheme.colorScheme.onErrorContainer
        photoBitmap == null && usePersonIcon -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.onPrimaryContainer
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(bgColor),
        contentAlignment = Alignment.Center
    ) {
        if (photoBitmap != null && !isSpamWarning) {
            Image(
                bitmap = photoBitmap.asImageBitmap(),
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else if (isSpamWarning) {
            Icon(
                imageVector = Icons.Filled.Report,
                contentDescription = "Suspected spam caller",
                tint = fgColor,
                modifier = Modifier.size(size * 0.44f)
            )
        } else {
            if (!usePersonIcon) {
                val letterInitial = remember(name) {
                    name.trim().firstOrNull()?.uppercase().orEmpty()
                }
                Text(
                    text = letterInitial,
                    fontSize = (size.value * 0.34f).sp,
                    fontWeight = FontWeight.Medium,
                    color = fgColor
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.Person,
                    contentDescription = name,
                    tint = fgColor,
                    modifier = Modifier.size(size * 0.48f)
                )
            }
        }
    }
}

@Composable
private fun ChannelBadge(
    isVoip: Boolean,
    isVideo: Boolean,
    simLabel: String?,
    overVideo: Boolean
) {
    Surface(
        color = if (overVideo) Color.White.copy(alpha = 0.18f) else MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(50)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = when {
                    isVoip && isVideo -> Icons.Filled.Videocam
                    isVoip -> Icons.Filled.WifiCalling3
                    else -> Icons.Filled.SimCard
                },
                contentDescription = null,
                tint = if (overVideo) Color.White else MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = simLabel ?: when {
                    isVoip && isVideo -> "Video Call"
                    isVoip -> "VoIP Call"
                    else -> "SIM Call"
                },
                style = MaterialTheme.typography.labelMedium,
                color = if (overVideo) Color.White else MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

@Composable
private fun ExpressiveCallButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    overVideo: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val containerColor = when {
        overVideo && active -> Color.White
        overVideo -> Color.White.copy(alpha = 0.22f)
        active -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.surfaceContainerLowest
    }
    val iconColor = when {
        overVideo && active -> Color.Black
        overVideo -> Color.White
        active -> MaterialTheme.colorScheme.surface
        else -> MaterialTheme.colorScheme.onSurface
    }
    val labelColor = if (overVideo) Color.White else MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(76.dp)
            .testTag(testTag)
    ) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = containerColor,
            modifier = Modifier.size(64.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = iconColor,
                    modifier = Modifier.size(26.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RecordingIndicatorPill(
    elapsedSeconds: Long,
    isTwoWay: Boolean,
    overVideo: Boolean,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "rec_pulse")
    val dotAlpha by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 700),
            repeatMode = RepeatMode.Reverse
        ),
        label = "rec_dot_alpha"
    )
    val bgColor = if (overVideo) EndCallRed.copy(alpha = 0.88f) else MaterialTheme.colorScheme.errorContainer
    val fgColor = if (overVideo) Color.White else MaterialTheme.colorScheme.onErrorContainer
    val dotColor = if (overVideo) Color.White else EndCallRed

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(50),
        modifier = modifier.testTag("recording_indicator_pill")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(dotColor.copy(alpha = dotAlpha))
            )
            Text(
                text = buildString {
                    append("REC ")
                    append(formatTimer(elapsedSeconds))
                    if (isTwoWay) append(" · 2-way")
                },
                style = MaterialTheme.typography.labelLarge.copy(
                    fontFeatureSettings = "tnum",
                    fontWeight = FontWeight.SemiBold
                ),
                color = fgColor,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun MoreActionRow(
    icon: ImageVector,
    label: String,
    active: Boolean = false,
    destructiveAccent: Boolean = false,
    enabled: Boolean = true,
    overVideo: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val rowBg = when {
        overVideo && active && destructiveAccent -> EndCallRed
        overVideo && active -> Color.White.copy(alpha = 0.92f)
        overVideo -> Color.White.copy(alpha = 0.16f)
        active && destructiveAccent -> MaterialTheme.colorScheme.errorContainer
        active -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerLowest
    }
    val contentColor = when {
        overVideo && active && destructiveAccent -> Color.White
        overVideo && active -> Color.Black
        overVideo -> Color.White.copy(alpha = if (enabled) 1f else 0.45f)
        active && destructiveAccent -> MaterialTheme.colorScheme.onErrorContainer
        active -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.4f)
    }
    val badgeBg = when {
        overVideo && active && destructiveAccent -> Color.White.copy(alpha = 0.2f)
        overVideo && active -> Color.Black.copy(alpha = 0.1f)
        overVideo -> Color.White.copy(alpha = 0.16f)
        active && destructiveAccent -> MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.12f)
        active -> MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.12f)
        else -> MaterialTheme.colorScheme.surfaceContainer
    }

    Surface(
        onClick = onClick,
        enabled = enabled,
        color = rowBg,
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(badgeBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = contentColor,
                    modifier = Modifier.size(20.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Normal,
                color = contentColor
            )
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
    var attachedTrack by remember { mutableStateOf<VideoTrack?>(null) }

    DisposableEffect(track, rendererRef) {
        val renderer = rendererRef
        val currentTrack = track
        if (renderer != null && currentTrack != null) {
            runCatching { currentTrack.addSink(renderer) }
            attachedTrack = currentTrack
        }
        onDispose {
            val prev = attachedTrack
            attachedTrack = null
            if (renderer != null && prev != null) {
                runCatching { prev.removeSink(renderer) }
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
            val prev = attachedTrack
            attachedTrack = null
            if (prev != null) {
                runCatching { prev.removeSink(view) }
            }
            runCatching { view.release() }
            rendererRef = null
        },
        modifier = modifier
    )
}

private fun formatTimer(totalSeconds: Long): String {
    val mins = totalSeconds / 60
    val secs = totalSeconds % 60
    return "%02d:%02d".format(mins, secs)
}
