package com.ska.phone.feature.settings

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Voicemail
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ska.phone.core.webrtc.IndianVirtualNumberGenerator
import com.ska.phone.core.webrtc.PhoneStorageHelper
import com.ska.phone.core.webrtc.SpaceAddPrivacy
import com.ska.phone.core.webrtc.ThemeMode
import com.ska.phone.core.webrtc.network.SignalingConnectionStatus

const val SHOW_SIGNALING_CONFIG = true

@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onBack: () -> Unit,
    onRegenerateVirtualNumber: () -> Unit,
    onSetDynamicColor: (Boolean) -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onOpenCallingAccounts: () -> Unit,
    onOpenSoundVibration: () -> Unit,
    onOpenVoicemail: () -> Unit,
    onOpenCallRecording: () -> Unit,
    onOpenPermissionsManager: () -> Unit,
    onOpenBlockedNumbers: () -> Unit,
    onOpenHelpFeedback: () -> Unit,
    onOpenAdvancedSignaling: () -> Unit,
    onSetDefaultDisappearingSeconds: (Long) -> Unit = {},
    onSetSpaceAddPrivacy: (SpaceAddPrivacy) -> Unit = {},
    onCopyMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val clipboard = remember(context) { context.getSystemService(ClipboardManager::class.java) }

    var showRegenConfirm by remember { mutableStateOf(false) }
    var showDisappearingDialog by remember { mutableStateOf(false) }
    var showSpacePrivacyDialog by remember { mutableStateOf(false) }

    val displayVirtualNumber = remember(state.preferences.virtualNumber) {
        IndianVirtualNumberGenerator.formatDisplay(state.preferences.virtualNumber)
    }

    val grantedCount = state.permissions.count { it.isGranted }
    val signalingLabel = when (state.signalingStatus) {
        SignalingConnectionStatus.CONNECTED -> "Online"
        SignalingConnectionStatus.CONNECTING -> "Connecting"
        SignalingConnectionStatus.ERROR, SignalingConnectionStatus.DISCONNECTED -> "Offline"
    }

    val callingAccountsSummary = buildString {
        append(if (state.roleStatus.isDefaultDialer) "Default Phone" else "Phone role not set")
        append(" · ")
        append(if (state.simSlots.isEmpty()) "No SIM" else "${state.simSlots.size} SIM")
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
            IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back_button")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text("Settings", style = MaterialTheme.typography.headlineSmall)
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                SettingsSectionCard(title = "VoIP Reachable Lines") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = displayVirtualNumber.ifBlank { "Generating..." },
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Virtual VoIP & SMSIP line",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = {
                                if (displayVirtualNumber.isNotBlank()) {
                                    clipboard?.setPrimaryClip(ClipData.newPlainText("virtual_number", displayVirtualNumber))
                                    onCopyMessage("Virtual number copied")
                                }
                            },
                            modifier = Modifier.testTag("copy_virtual_number_button")
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = "Copy virtual number")
                        }
                    }

                    if (state.simSlots.isNotEmpty()) {
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 10.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.simSlots.forEach { slot ->
                                val normSim = IndianVirtualNumberGenerator.normalizeToE164(slot.number)
                                val hasNumber = normSim.count { it.isDigit() } >= 7
                                val formattedSim = if (hasNumber) {
                                    IndianVirtualNumberGenerator.formatDisplay(normSim)
                                } else {
                                    ""
                                }
                                val isRegistered = hasNumber && normSim in state.preferences.registeredSimNumbers
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("voip_sim_line_${slot.slotIndex + 1}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.SimCard,
                                                contentDescription = null,
                                                tint = if (hasNumber) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = if (hasNumber) formattedSim else "${slot.shortLabel} · ${slot.carrierName}",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            if (isRegistered) {
                                                Icon(
                                                    imageVector = Icons.Filled.CheckCircle,
                                                    contentDescription = "Registered for VoIP",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = when {
                                                isRegistered -> "${slot.shortLabel} (${slot.carrierName}) · Auto-registered for VoIP & SMSIP"
                                                hasNumber -> "${slot.shortLabel} (${slot.carrierName}) · Detected (syncing with server)"
                                                else -> "Carrier did not share SIM number"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (hasNumber) {
                                        IconButton(
                                            onClick = {
                                                clipboard?.setPrimaryClip(ClipData.newPlainText("sim_number", formattedSim))
                                                onCopyMessage("${slot.shortLabel} number copied")
                                            },
                                            modifier = Modifier.testTag("copy_sim_number_${slot.slotIndex + 1}_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.ContentCopy,
                                                contentDescription = "Copy ${slot.shortLabel} number",
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (state.preferences.deviceId.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    clipboard?.setPrimaryClip(ClipData.newPlainText("device_id", state.preferences.deviceId))
                                    onCopyMessage("Device ID copied")
                                }
                                .padding(horizontal = 4.dp)
                                .testTag("copy_device_id_row"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Device ID: ${state.preferences.deviceId}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Copy",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { showRegenConfirm = true },
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.testTag("regenerate_virtual_number_button")
                    ) {
                        Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Regenerate number")
                    }
                }
            }

            item {
                SettingsGroupHeader("General")
            }

            item {
                SettingsNavRowCard(
                    icon = Icons.Filled.SimCard,
                    title = "Calling accounts",
                    subtitle = callingAccountsSummary,
                    testTag = "open_calling_accounts_row",
                    onClick = onOpenCallingAccounts
                )
            }

            item {
                SettingsSectionCard(title = "Appearance") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Dynamic color", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Adapt palette to your wallpaper (Android 12+)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.preferences.useDynamicColor,
                            onCheckedChange = onSetDynamicColor,
                            modifier = Modifier.testTag("dynamic_color_switch")
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text("Theme mode", style = MaterialTheme.typography.labelLarge)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = state.preferences.themeMode == mode,
                                onClick = { onSetThemeMode(mode) },
                                label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) },
                                modifier = Modifier.testTag("theme_mode_${mode.name.lowercase()}")
                            )
                        }
                    }
                }
            }

            item {
                SettingsNavRowCard(
                    icon = Icons.AutoMirrored.Filled.VolumeUp,
                    title = "Sound and vibration",
                    subtitle = buildString {
                        append(if (state.preferences.dialpadTonesEnabled) "Dialpad tones on" else "Dialpad tones off")
                        append(" · ")
                        append(if (state.preferences.callVibrationEnabled) "Vibration on" else "Vibration off")
                    },
                    testTag = "open_sound_vibration_row",
                    onClick = onOpenSoundVibration
                )
            }

            item {
                SettingsNavRowCard(
                    icon = Icons.Filled.Voicemail,
                    title = "Voicemail",
                    subtitle = if (state.preferences.visualVoicemailEnabled) "Visual voicemail enabled" else "Notifications and carrier settings",
                    testTag = "open_voicemail_row",
                    onClick = onOpenVoicemail
                )
            }

            item {
                SettingsNavRowCard(
                    icon = Icons.Filled.Security,
                    title = "Permissions Manager",
                    subtitle = "$grantedCount of ${state.permissions.size} permissions granted",
                    testTag = "open_permissions_manager_row",
                    onClick = onOpenPermissionsManager
                )
            }

            item {
                SettingsGroupHeader("Call Assist")
            }

            item {
                val autoDeleteDays = state.preferences.callRecordingAutoDeleteDays
                val recSummary = buildString {
                    append("${state.callRecordings.size} saved")
                    append(" · ")
                    append(if (autoDeleteDays <= 0) "Auto-delete off" else "Auto-delete ${autoDeleteDays}d")
                }
                SettingsNavRowCard(
                    icon = Icons.Filled.FiberManualRecord,
                    title = "Call recording",
                    subtitle = recSummary,
                    testTag = "open_call_recording_row",
                    onClick = onOpenCallRecording
                )
            }

            item {
                SettingsGroupHeader("Privacy")
            }

            item {
                SettingsNavRowCard(
                    icon = Icons.Filled.GroupAdd,
                    title = "Who can add me to Spaces",
                    subtitle = state.preferences.spaceAddPrivacy.label,
                    testTag = "open_space_privacy_row",
                    onClick = { showSpacePrivacyDialog = true }
                )
            }

            item {
                SettingsNavRowCard(
                    icon = Icons.Filled.Timer,
                    title = "Default disappearing messages",
                    subtitle = "${PhoneStorageHelper.formatDisappearingDuration(state.preferences.defaultDisappearingSeconds)} · SMSIP timer",
                    testTag = "open_default_disappearing_row",
                    onClick = { showDisappearingDialog = true }
                )
            }

            item {
                SettingsNavRowCard(
                    icon = Icons.Filled.Block,
                    title = "Blocked numbers",
                    subtitle = "${state.blockedNumbers.size} blocked",
                    testTag = "open_blocked_numbers_row",
                    onClick = onOpenBlockedNumbers
                )
            }

            item {
                SettingsNavRowCard(
                    icon = Icons.AutoMirrored.Filled.HelpOutline,
                    title = "Help and feedback",
                    subtitle = "Version, diagnostics, and support",
                    testTag = "open_help_feedback_row",
                    onClick = onOpenHelpFeedback
                )
            }

            if (SHOW_SIGNALING_CONFIG) {
                item {
                    SettingsGroupHeader("Advanced")
                }

                item {
                    SettingsNavRowCard(
                        icon = Icons.Filled.Tune,
                        title = "Signaling server",
                        subtitle = "VoIP & SMSIP server · $signalingLabel",
                        testTag = "open_advanced_signaling_row",
                        onClick = onOpenAdvancedSignaling
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }

    if (showRegenConfirm) {
        AlertDialog(
            onDismissRequest = { showRegenConfirm = false },
            title = { Text("Regenerate virtual number?") },
            text = { Text("A new Indian virtual number (+91) will be bound to your Device ID. Your old number will immediately become inactive and be removed after 90 days.") },
            confirmButton = {
                Button(onClick = {
                    showRegenConfirm = false
                    onRegenerateVirtualNumber()
                }) {
                    Text("Regenerate")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRegenConfirm = false }) { Text("Cancel") }
            }
        )
    }

    if (showDisappearingDialog) {
        val options = listOf(
            0L to "Off",
            3600L to "1 hour",
            86400L to "24 hours",
            604800L to "7 days",
            7776000L to "90 days"
        )
        AlertDialog(
            onDismissRequest = { showDisappearingDialog = false },
            title = { Text("Default disappearing messages") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Applies to new SMSIP messages unless customized in contact info.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    options.forEach { (seconds, label) ->
                        val selected = state.preferences.defaultDisappearingSeconds == seconds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onSetDefaultDisappearingSeconds(seconds)
                                    showDisappearingDialog = false
                                }
                                .padding(horizontal = 4.dp)
                                .testTag("default_disappearing_opt_$seconds"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = {
                                    onSetDefaultDisappearingSeconds(seconds)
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

    if (showSpacePrivacyDialog) {
        AlertDialog(
            onDismissRequest = { showSpacePrivacyDialog = false },
            title = { Text("Who can add me to Spaces") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Control who is allowed to add your SMSIP number to new or existing Spaces.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    SpaceAddPrivacy.entries.forEach { option ->
                        val selected = state.preferences.spaceAddPrivacy == option
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onSetSpaceAddPrivacy(option)
                                    showSpacePrivacyDialog = false
                                }
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                                .testTag("space_privacy_option_${option.name.lowercase()}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = {
                                    onSetSpaceAddPrivacy(option)
                                    showSpacePrivacyDialog = false
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(option.label, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    option.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSpacePrivacyDialog = false }) { Text("Close") }
            }
        )
    }
}

@Composable
internal fun SettingsGroupHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 8.dp, top = 8.dp, bottom = 2.dp)
    )
}

@Composable
internal fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
internal fun SettingsNavRowCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(24.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "Open $title",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
