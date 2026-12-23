package com.ska.phone.feature.dialer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Merge
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.WifiCalling3
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ska.phone.core.telecom.ContactStorageTarget

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrganizeContactsSheet(
    duplicateCount: Int,
    onImportVCard: () -> Unit,
    onExportVCard: () -> Unit,
    onOpenCopyMove: () -> Unit,
    onOpenDuplicates: () -> Unit,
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
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Organise contacts",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Import, back up, transfer between accounts, or clean duplicate entries.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(6.dp))

            OrganizeActionRow(
                icon = Icons.Filled.FileUpload,
                title = "Import from .vcf file",
                subtitle = "Load vCard contacts into Phone, SIM, Gmail, or VoIP Virtual",
                testTag = "organize_import_vcf",
                onClick = {
                    onDismiss()
                    onImportVCard()
                }
            )
            OrganizeActionRow(
                icon = Icons.Filled.FileDownload,
                title = "Export to .vcf file",
                subtitle = "Save contacts as a standard vCard backup file",
                testTag = "organize_export_vcf",
                onClick = {
                    onDismiss()
                    onExportVCard()
                }
            )
            OrganizeActionRow(
                icon = Icons.AutoMirrored.Filled.DriveFileMove,
                title = "Copy or move between accounts",
                subtitle = "Transfer contacts across Phone, SIM, Gmail, and VoIP Virtual",
                testTag = "organize_copy_move",
                onClick = {
                    onDismiss()
                    onOpenCopyMove()
                }
            )
            OrganizeActionRow(
                icon = Icons.Filled.Merge,
                title = "Find & clean duplicates",
                subtitle = if (duplicateCount > 0) {
                    "$duplicateCount duplicate group${if (duplicateCount == 1) "" else "s"} found"
                } else {
                    "No duplicates detected"
                },
                testTag = "organize_duplicates",
                onClick = {
                    onDismiss()
                    onOpenDuplicates()
                }
            )
        }
    }
}

@Composable
private fun OrganizeActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag(testTag),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(18.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun ImportTargetDialog(
    contactCount: Int,
    storageTargets: List<ContactStorageTarget>,
    onConfirm: (ContactStorageTarget) -> Unit,
    onDismiss: () -> Unit
) {
    var selected by remember(storageTargets) {
        mutableStateOf(storageTargets.firstOrNull() ?: ContactStorageTarget.DevicePhone)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import $contactCount contact${if (contactCount == 1) "" else "s"}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Choose where to save imported contacts:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    items(storageTargets, key = { "imp_${it.id}" }) { target ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable { selected = target }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selected.id == target.id,
                                onClick = { selected = target }
                            )
                            Icon(
                                imageVector = targetIcon(target),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = target.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(selected) },
                modifier = Modifier.testTag("confirm_import_contacts_button")
            ) {
                Text("Import")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun BulkCopyMoveDialog(
    storageTargets: List<ContactStorageTarget>,
    onConfirm: (source: ContactStorageTarget?, destination: ContactStorageTarget, move: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var moveMode by remember { mutableStateOf(false) }
    var sourceTarget by remember { mutableStateOf<ContactStorageTarget?>(null) }
    var destTarget by remember(storageTargets) {
        mutableStateOf(storageTargets.firstOrNull() ?: ContactStorageTarget.DevicePhone)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Copy or move contacts") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !moveMode,
                        onClick = { moveMode = false },
                        label = { Text("Copy") },
                        leadingIcon = { Icon(Icons.Filled.ContentCopy, null, Modifier.size(16.dp)) }
                    )
                    FilterChip(
                        selected = moveMode,
                        onClick = { moveMode = true },
                        label = { Text("Move") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.DriveFileMove, null, Modifier.size(16.dp)) }
                    )
                }
                Text("From account", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Column(modifier = Modifier.heightIn(max = 140.dp)) {
                    LazyColumn {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { sourceTarget = null }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(selected = sourceTarget == null, onClick = { sourceTarget = null })
                                Text("All contacts", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        items(storageTargets, key = { "src_${it.id}" }) { target ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable { sourceTarget = target }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = sourceTarget?.id == target.id,
                                    onClick = { sourceTarget = target }
                                )
                                Text(target.displayName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                HorizontalDivider()
                Text("To account", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Column(modifier = Modifier.heightIn(max = 140.dp)) {
                    LazyColumn {
                        items(storageTargets, key = { "dst_${it.id}" }) { target ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable { destTarget = target }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = destTarget.id == target.id,
                                    onClick = { destTarget = target }
                                )
                                Text(target.displayName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(sourceTarget, destTarget, moveMode) },
                modifier = Modifier.testTag("confirm_bulk_transfer_button")
            ) {
                Text(if (moveMode) "Move" else "Copy")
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
fun DuplicateContactsSheet(
    groups: List<DuplicateContactGroup>,
    onCleanGroup: (DuplicateContactGroup, keepContactId: String) -> Unit,
    onCleanAll: () -> Unit,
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
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Duplicate contacts",
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = if (groups.isEmpty()) "All contacts look clean" else "${groups.size} matching number group${if (groups.size == 1) "" else "s"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (groups.isNotEmpty()) {
                    Button(
                        onClick = {
                            onCleanAll()
                            onDismiss()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        modifier = Modifier.testTag("clean_all_duplicates_button")
                    ) {
                        Text("Clean all")
                    }
                }
            }

            if (groups.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Text(
                        text = "No duplicate phone numbers were found across your Phone, SIM, Gmail, or VoIP Virtual contacts.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(groups, key = { it.normalizedNumber }) { group ->
                        val keeper = group.contacts.first()
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(18.dp)
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(
                                    text = group.displayNumber,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                group.contacts.forEach { contact ->
                                    Text(
                                        text = "${contact.displayName} · ${contact.storageTarget.displayName}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(onClick = { onCleanGroup(group, keeper.id) }) {
                                        Text("Keep ${keeper.displayName.take(14)} & remove ${group.contacts.size - 1}")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SingleContactCopyMoveDialog(
    contactName: String,
    currentTarget: ContactStorageTarget,
    storageTargets: List<ContactStorageTarget>,
    onConfirm: (destination: ContactStorageTarget, move: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val available = remember(storageTargets, currentTarget) {
        storageTargets.filter { it.displayName != currentTarget.displayName }
    }
    var moveMode by remember { mutableStateOf(false) }
    var selected by remember(available) { mutableStateOf(available.firstOrNull()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Copy or move $contactName") },
        text = {
            if (available.isEmpty()) {
                Text("No other storage accounts available on this device.")
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !moveMode,
                            onClick = { moveMode = false },
                            label = { Text("Copy") }
                        )
                        FilterChip(
                            selected = moveMode,
                            onClick = { moveMode = true },
                            label = { Text("Move") }
                        )
                    }
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        items(available, key = { "single_${it.id}" }) { target ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable { selected = target }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selected?.id == target.id,
                                    onClick = { selected = target }
                                )
                                Icon(
                                    imageVector = targetIcon(target),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = target.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            val chosen = selected
            if (chosen != null) {
                Button(onClick = { onConfirm(chosen, moveMode) }) {
                    Text(if (moveMode) "Move" else "Copy")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

private fun targetIcon(target: ContactStorageTarget): ImageVector {
    return when (target) {
        is ContactStorageTarget.DevicePhone -> Icons.Filled.PhoneAndroid
        is ContactStorageTarget.SimCard -> Icons.Filled.SimCard
        is ContactStorageTarget.GoogleAccount -> Icons.Filled.AccountCircle
        is ContactStorageTarget.VoipVirtual -> Icons.Filled.WifiCalling3
    }
}
