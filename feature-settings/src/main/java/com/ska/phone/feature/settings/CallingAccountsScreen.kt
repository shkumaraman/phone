package com.ska.phone.feature.settings

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.WifiCalling3
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ska.phone.core.webrtc.IndianVirtualNumberGenerator
import com.ska.phone.core.webrtc.PreferredCallMode

@Composable
fun CallingAccountsScreen(
    state: SettingsUiState,
    onRefreshSystem: () -> Unit,
    onSelectDefaultCallMode: (PreferredCallMode) -> Unit,
    onSelectDefaultCallSim: (Int) -> Unit,
    onSelectDefaultSmsSim: (Int) -> Unit,
    dialerRoleIntentFactory: () -> Intent?,
    smsRoleIntentFactory: () -> Intent?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val roleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        onRefreshSystem()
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
            IconButton(onClick = onBack, modifier = Modifier.testTag("calling_accounts_back_button")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text("Calling accounts", style = MaterialTheme.typography.headlineSmall)
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SettingsSectionCard(title = "Default apps") {
                    RoleSettingRow(
                        title = "Default Phone app",
                        granted = state.roleStatus.isDefaultDialer,
                        onRequest = { dialerRoleIntentFactory()?.let { roleLauncher.launch(it) } }
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 8.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    )
                    RoleSettingRow(
                        title = "Default SMS app",
                        granted = state.roleStatus.isDefaultSms,
                        onRequest = { smsRoleIntentFactory()?.let { roleLauncher.launch(it) } }
                    )
                }
            }

            item {
                SettingsSectionCard(title = "Call & SMS preferences") {
                    Text("Preferred call mode", style = MaterialTheme.typography.labelLarge)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = state.preferences.defaultCallMode == PreferredCallMode.SIM,
                            onClick = { onSelectDefaultCallMode(PreferredCallMode.SIM) },
                            label = { Text("SIM") },
                            leadingIcon = { Icon(Icons.Filled.SimCard, null, Modifier.size(16.dp)) }
                        )
                        FilterChip(
                            selected = state.preferences.defaultCallMode == PreferredCallMode.VOIP,
                            onClick = { onSelectDefaultCallMode(PreferredCallMode.VOIP) },
                            label = { Text("VoIP Call") },
                            leadingIcon = { Icon(Icons.Filled.WifiCalling3, null, Modifier.size(16.dp)) }
                        )
                    }
                    if (state.simSlots.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("Default calling SIM", style = MaterialTheme.typography.labelLarge)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(state.simSlots, key = { it.subscriptionId }) { slot ->
                                FilterChip(
                                    selected = state.preferences.defaultCallSimId == slot.subscriptionId,
                                    onClick = { onSelectDefaultCallSim(slot.subscriptionId) },
                                    label = { Text("${slot.shortLabel} (${slot.carrierName})") }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text("Default SMS SIM", style = MaterialTheme.typography.labelLarge)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(state.simSlots, key = { "sms_${it.subscriptionId}" }) { slot ->
                                FilterChip(
                                    selected = state.preferences.defaultSmsSimId == slot.subscriptionId,
                                    onClick = { onSelectDefaultSmsSim(slot.subscriptionId) },
                                    label = { Text("${slot.shortLabel} (${slot.carrierName})") }
                                )
                            }
                        }
                    } else {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "No active SIM slots detected. Grant Phone State permission to list SIMs.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (state.simSlots.isNotEmpty()) {
                item {
                    SettingsSectionCard(title = "VoIP SIM auto-registration") {
                        Text(
                            text = "Detected SIM numbers are automatically registered alongside your Virtual number for online VoIP, Video calls, and SMSIP.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        state.simSlots.forEachIndexed { index, slot ->
                            if (index > 0) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                )
                            }
                            val normSim = IndianVirtualNumberGenerator.normalizeToE164(slot.number)
                            val hasNumber = normSim.count { it.isDigit() } >= 7
                            val isRegistered = hasNumber && normSim in state.preferences.registeredSimNumbers
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${slot.shortLabel} · ${slot.carrierName}",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        text = if (hasNumber) {
                                            IndianVirtualNumberGenerator.formatDisplay(normSim)
                                        } else {
                                            "SIM number unavailable from carrier"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = when {
                                        isRegistered -> "Registered"
                                        hasNumber -> "Syncing"
                                        else -> "Cellular only"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (isRegistered) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun RoleSettingRow(
    title: String,
    granted: Boolean,
    onRequest: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        if (granted) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Filled.CheckCircle, contentDescription = "Active", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Text("Active", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        } else {
            OutlinedButton(onClick = onRequest, shape = RoundedCornerShape(50)) {
                Text("Set default")
            }
        }
    }
}
