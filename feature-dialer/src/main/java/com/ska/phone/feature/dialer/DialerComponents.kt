package com.ska.phone.feature.dialer

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.WifiCalling3
import com.ska.phone.core.telecom.shouldUsePersonAvatar
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ska.phone.core.telecom.CallChannel
import com.ska.phone.core.telecom.ContactPhotoCache
import com.ska.phone.core.telecom.ContactStorageTarget
import com.ska.phone.core.webrtc.IndianVirtualNumberGenerator
import com.ska.phone.core.webrtc.network.SignalingConnectionStatus
import com.ska.phone.core.telecom.safePositiveHashIndex

const val SUPPORT_EMAIL = "kumarsharma2580@gmail.com"
const val APP_VERSION_NAME = "1.0"

@Composable
fun GoogleSearchTopBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String = "Search contacts",
    onOpenSettings: () -> Unit,
    onClearCallHistory: () -> Unit,
    onOpenHelpFeedback: () -> Unit,
    onVoiceUnavailable: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }

    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull()?.trim().orEmpty()
            if (spoken.isNotEmpty()) {
                onQueryChange(spoken)
            }
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Surface(
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(50)
        ) {
            TextField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = {
                    Text(
                        text = placeholder,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = "Search",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (query.isNotEmpty()) {
                            IconButton(
                                onClick = { onQueryChange("") },
                                modifier = Modifier.testTag("search_clear_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Clear search",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                    putExtra(
                                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                                    )
                                    putExtra(RecognizerIntent.EXTRA_PROMPT, "Search contacts or number")
                                }
                                try {
                                    voiceLauncher.launch(intent)
                                } catch (_: Exception) {
                                    onVoiceUnavailable("Voice search is not available on this device")
                                }
                            },
                            modifier = Modifier.testTag("search_voice_button")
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
                    .testTag("google_search_input")
            )
        }

        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.testTag("top_bar_overflow_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.MoreVert,
                    contentDescription = "More options",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false }
            ) {
                DropdownMenuItem(
                    text = { Text("Settings") },
                    leadingIcon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onOpenSettings()
                    },
                    modifier = Modifier.testTag("overflow_settings")
                )
                DropdownMenuItem(
                    text = { Text("Clear call history") },
                    leadingIcon = { Icon(Icons.Filled.DeleteSweep, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onClearCallHistory()
                    },
                    modifier = Modifier.testTag("overflow_clear_history")
                )
                DropdownMenuItem(
                    text = { Text("Help and feedback") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.HelpOutline, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onOpenHelpFeedback()
                    },
                    modifier = Modifier.testTag("overflow_help_feedback")
                )
            }
        }
    }
}

@Composable
fun ClearCallHistoryDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Clear call history?") },
        text = { Text("This removes all recent SIM and VoIP call records from Phone.") },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                modifier = Modifier.testTag("confirm_clear_call_history_button")
            ) {
                Text("Clear")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HelpFeedbackSheet(
    state: DialerUiState,
    onCopyMessage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = remember(context) { context.getSystemService(ClipboardManager::class.java) }

    val signalingLabel = when (state.signalingStatus) {
        SignalingConnectionStatus.CONNECTED -> "Online"
        SignalingConnectionStatus.CONNECTING -> "Connecting"
        SignalingConnectionStatus.ERROR, SignalingConnectionStatus.DISCONNECTED -> "Offline"
    }
    val formattedVirtual = if (state.virtualNumber.isNotBlank()) {
        IndianVirtualNumberGenerator.formatDisplay(state.virtualNumber)
    } else {
        "Not provisioned"
    }
    val formattedDeviceId = state.deviceId.ifBlank { "Not provisioned" }
    val diagnosticsText = remember(
        formattedVirtual,
        formattedDeviceId,
        signalingLabel,
        state.isDefaultDialer,
        state.isDefaultSms,
        state.grantedPermissionCount,
        state.totalPermissionCount,
        state.simSlots.size
    ) {
        buildString {
            appendLine("Phone App v$APP_VERSION_NAME")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Virtual number: $formattedVirtual")
            appendLine("Device ID: $formattedDeviceId")
            appendLine("Signaling status: $signalingLabel")
            appendLine("Active SIM slots: ${state.simSlots.size}")
            appendLine("Default Phone role: ${if (state.isDefaultDialer) "Active" else "Not set"}")
            appendLine("Default SMS role: ${if (state.isDefaultSms) "Active" else "Not set"}")
            append("Permissions granted: ${state.grantedPermissionCount} of ${state.totalPermissionCount}")
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                Column {
                    Text(
                        text = "Help and feedback",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Phone · Version $APP_VERSION_NAME",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Diagnostics",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    DiagnosticRow("Virtual number", formattedVirtual)
                    DiagnosticRow("Device ID", formattedDeviceId)
                    DiagnosticRow("VoIP & SMSIP status", signalingLabel)
                    DiagnosticRow("Active SIMs", state.simSlots.size.toString())
                    DiagnosticRow("Default Phone", if (state.isDefaultDialer) "Active" else "Not set")
                    DiagnosticRow("Default SMS", if (state.isDefaultSms) "Active" else "Not set")
                    DiagnosticRow("Permissions", "${state.grantedPermissionCount}/${state.totalPermissionCount} granted")
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = {
                            clipboard?.setPrimaryClip(ClipData.newPlainText("diagnostics", diagnosticsText))
                            onCopyMessage("Diagnostics copied")
                        },
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("copy_diagnostics_button")
                    ) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Copy diagnostics")
                    }
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Support and feedback",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Email,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = SUPPORT_EMAIL,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        IconButton(
                            onClick = {
                                clipboard?.setPrimaryClip(ClipData.newPlainText("support_email", SUPPORT_EMAIL))
                                onCopyMessage("Support email copied")
                            },
                            modifier = Modifier.testTag("copy_support_email_button")
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = "Copy email")
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Button(
                        onClick = {
                            val subject = "Phone App Feedback (v$APP_VERSION_NAME)"
                            val body = "\n\n---\nDiagnostics\n$diagnosticsText"
                            val mailtoUri = Uri.parse(
                                "mailto:$SUPPORT_EMAIL?subject=${Uri.encode(subject)}&body=${Uri.encode(body)}"
                            )
                            val mailIntent = Intent(Intent.ACTION_SENDTO, mailtoUri).apply {
                                putExtra(Intent.EXTRA_EMAIL, arrayOf(SUPPORT_EMAIL))
                                putExtra(Intent.EXTRA_SUBJECT, subject)
                                putExtra(Intent.EXTRA_TEXT, body)
                            }
                            try {
                                context.startActivity(mailIntent)
                            } catch (_: Exception) {
                                clipboard?.setPrimaryClip(
                                    ClipData.newPlainText(
                                        "feedback_diagnostics",
                                        "$SUPPORT_EMAIL\n\n$diagnosticsText"
                                    )
                                )
                                onCopyMessage("Email app unavailable · diagnostics copied")
                            }
                        },
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("send_feedback_email_button")
                    ) {
                        Icon(Icons.Filled.Email, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Send email feedback")
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

fun groupedCardShape(index: Int, count: Int): RoundedCornerShape {
    return when {
        count <= 1 -> RoundedCornerShape(22.dp)
        index == 0 -> RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 6.dp, bottomEnd = 6.dp)
        index == count - 1 -> RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 22.dp, bottomEnd = 22.dp)
        else -> RoundedCornerShape(6.dp)
    }
}

private val DialerAvatarPalette = listOf(
    Color(0xFF006B5E) to Color(0xFF9EF2E4),
    Color(0xFF2B5EA7) to Color(0xFFD3E3FD),
    Color(0xFF8C4A32) to Color(0xFFFFDBCF),
    Color(0xFF006A6A) to Color(0xFFA0F0F0),
    Color(0xFF8E24AA) to Color(0xFFF3D5FA),
    Color(0xFF7B5800) to Color(0xFFFFDF9B)
)

@Composable
fun AvatarCircle(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    photoUri: String? = null
) {
    val context = LocalContext.current
    var bitmap by remember(photoUri) {
        mutableStateOf(photoUri?.let { ContactPhotoCache.getCached(it) })
    }

    LaunchedEffect(photoUri) {
        if (!photoUri.isNullOrBlank() && bitmap == null) {
            bitmap = ContactPhotoCache.load(context, photoUri)
        }
    }

    val usePersonIcon = remember(name) { shouldUsePersonAvatar(name) }
    val index = safePositiveHashIndex(name, DialerAvatarPalette.size)
    val (fg, bg) = if (usePersonIcon) {
        MaterialTheme.colorScheme.onSurfaceVariant to MaterialTheme.colorScheme.surfaceContainerHighest
    } else {
        DialerAvatarPalette[index]
    }
    val initial = name.trim().firstOrNull()?.uppercase() ?: ""

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(bg),
        contentAlignment = Alignment.Center
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded.asImageBitmap(),
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize()
            )
        } else if (usePersonIcon) {
            Icon(
                imageVector = Icons.Filled.Person,
                contentDescription = name.ifBlank { "Contact" },
                tint = fg,
                modifier = Modifier.size(size * 0.54f)
            )
        } else {
            Text(
                text = initial,
                style = if (size >= 72.dp) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = fg
            )
        }
    }
}

@Composable
fun ChannelPillBadge(
    channel: CallChannel,
    simLabel: String? = null,
    modifier: Modifier = Modifier
) {
    val isVoip = channel == CallChannel.VOIP
    val containerColor = if (isVoip) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = if (isVoip) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }
    val text = if (isVoip) "VoIP" else simLabel ?: "SIM"

    Surface(
        modifier = modifier,
        color = containerColor,
        shape = RoundedCornerShape(50)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = if (isVoip) Icons.Filled.WifiCalling3 else Icons.Filled.SimCard,
                contentDescription = text,
                tint = contentColor,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun StorageTargetBadge(
    target: ContactStorageTarget,
    modifier: Modifier = Modifier
) {
    val icon = when (target) {
        is ContactStorageTarget.GoogleAccount -> Icons.Filled.AccountCircle
        is ContactStorageTarget.SimCard -> Icons.Filled.SimCard
        is ContactStorageTarget.VoipVirtual -> Icons.Filled.WifiCalling3
        is ContactStorageTarget.DevicePhone -> Icons.Filled.PhoneAndroid
    }
    val containerColor = when (target) {
        is ContactStorageTarget.VoipVirtual -> MaterialTheme.colorScheme.primaryContainer
        is ContactStorageTarget.GoogleAccount -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = when (target) {
        is ContactStorageTarget.VoipVirtual -> MaterialTheme.colorScheme.onPrimaryContainer
        is ContactStorageTarget.GoogleAccount -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = modifier,
        color = containerColor,
        shape = RoundedCornerShape(50)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = target.displayName,
                tint = contentColor,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = target.displayName,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun SignalingStatusPill(
    status: SignalingConnectionStatus,
    modifier: Modifier = Modifier
) {
    val (label, dotColor) = when (status) {
        SignalingConnectionStatus.CONNECTED -> "Online" to Color(0xFF00875A)
        SignalingConnectionStatus.CONNECTING -> "Connecting" to Color(0xFFB26B00)
        SignalingConnectionStatus.ERROR -> "Offline" to MaterialTheme.colorScheme.error
        SignalingConnectionStatus.DISCONNECTED -> "Offline" to MaterialTheme.colorScheme.outline
    }
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(50)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SimCallFallbackSheet(
    targetNumber: String,
    simLabel: String,
    onUseSim: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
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
                    contentDescription = "VoIP offline",
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(28.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "VoIP signaling is offline",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Your signaling server is unreachable. Call $targetNumber using $simLabel instead?",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(24.dp))
            Button(
                onClick = onUseSim,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("fallback_use_sim_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary
                ),
                shape = RoundedCornerShape(50)
            ) {
                Icon(Icons.Filled.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Call via $simLabel")
            }
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("fallback_cancel_button"),
                shape = RoundedCornerShape(50)
            ) {
                Text("Cancel")
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
