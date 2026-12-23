package com.ska.phone.feature.dialer

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WifiCalling3
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ska.phone.core.telecom.ContactStorageTarget
import com.ska.phone.core.telecom.DeviceContact
import com.ska.phone.core.telecom.VCardHelper
import com.ska.phone.core.webrtc.IndianVirtualNumberGenerator

@Composable
fun ContactsScreen(
    state: DialerUiState,
    emptyIllustrationRes: Int,
    onSearchChange: (String) -> Unit,
    onSelectAccountFilter: (ContactStorageTarget?) -> Unit,
    onImportVCard: (Uri) -> Unit,
    onDismissImport: () -> Unit,
    onConfirmImport: (ContactStorageTarget) -> Unit,
    onExportVCard: (Uri) -> Unit,
    onBulkCopyMove: (ContactStorageTarget?, ContactStorageTarget, Boolean) -> Unit,
    onCleanDuplicateGroup: (DuplicateContactGroup, String) -> Unit,
    onCleanAllDuplicates: () -> Unit,
    onContactClick: (DeviceContact) -> Unit,
    onAddContact: () -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenSettings: () -> Unit,
    onClearCallHistory: () -> Unit,
    onOpenHelpFeedback: () -> Unit,
    onMessageToast: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var filterMenuExpanded by remember { mutableStateOf(false) }
    var showOrganizeSheet by remember { mutableStateOf(false) }
    var showCopyMoveDialog by remember { mutableStateOf(false) }
    var showDuplicatesSheet by remember { mutableStateOf(false) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportVCard(uri)
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/vcard")
    ) { uri ->
        if (uri != null) {
            onExportVCard(uri)
        }
    }

    val filtered = remember(state.contacts, state.contactSearchQuery, state.contactAccountFilter) {
        val query = state.contactSearchQuery.trim()
        val filter = state.contactAccountFilter
        state.contacts.filter { contact ->
            val matchesAccount = filter == null || contact.storageTarget.displayName == filter.displayName
            val matchesQuery = query.isEmpty() ||
                contact.displayName.contains(query, ignoreCase = true) ||
                contact.numbers.any { it.number.contains(query, ignoreCase = true) } ||
                contact.email.contains(query, ignoreCase = true)
            matchesAccount && matchesQuery
        }
    }

    val groupedContacts = remember(filtered) {
        val favorites = filtered.filter { it.isFavorite }
        val buckets = linkedMapOf<String, MutableList<DeviceContact>>()
        filtered.forEach { contact ->
            val firstChar = contact.displayName.trim().firstOrNull()
            val key = if (firstChar != null && firstChar.isLetter()) {
                firstChar.uppercaseChar().toString()
            } else {
                "#"
            }
            buckets.getOrPut(key) { mutableListOf() }.add(contact)
        }
        val alphaGroups = buckets.entries.sortedWith(
            compareBy<Map.Entry<String, MutableList<DeviceContact>>> { it.key == "#" }
                .thenBy { it.key }
        ).map { it.key to it.value.toList() }
        if (favorites.isNotEmpty()) {
            listOf("Favorites" to favorites) + alphaGroups
        } else {
            alphaGroups
        }
    }

    val isSearching = state.contactSearchQuery.isNotBlank()
    val formattedVirtual = remember(state.virtualNumber) {
        if (state.virtualNumber.isNotBlank()) {
            IndianVirtualNumberGenerator.formatDisplay(state.virtualNumber)
        } else {
            ""
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 680.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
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

            if (state.isOrganizingBusy) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box {
                    Surface(
                        onClick = { filterMenuExpanded = true },
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.testTag("contacts_account_filter_button")
                    ) {
                        Row(
                            modifier = Modifier
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = state.contactAccountFilter?.let { storageIcon(it) } ?: Icons.Filled.Group,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = state.contactAccountFilter?.displayName ?: "All contacts",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 200.dp)
                            )
                            Icon(
                                imageVector = Icons.Filled.ArrowDropDown,
                                contentDescription = "Filter contacts",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    DropdownMenu(
                        expanded = filterMenuExpanded,
                        onDismissRequest = { filterMenuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("All contacts") },
                            leadingIcon = { Icon(Icons.Filled.Group, contentDescription = null) },
                            onClick = {
                                filterMenuExpanded = false
                                onSelectAccountFilter(null)
                            },
                            modifier = Modifier.testTag("filter_all_contacts")
                        )
                        state.storageTargets.forEach { target ->
                            DropdownMenuItem(
                                text = { Text(target.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                leadingIcon = { Icon(storageIcon(target), contentDescription = null) },
                                onClick = {
                                    filterMenuExpanded = false
                                    onSelectAccountFilter(target)
                                }
                            )
                        }
                    }
                }

                IconButton(
                    onClick = { showOrganizeSheet = true },
                    modifier = Modifier.testTag("contacts_organize_button")
                ) {
                    BadgedBox(
                        badge = {
                            if (state.duplicateGroups.isNotEmpty()) {
                                Badge {
                                    Text(state.duplicateGroups.size.coerceAtMost(99).toString())
                                }
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Tune,
                            contentDescription = "Organise contacts",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (!state.hasReadContacts) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Allow contacts access",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = "View, organize, and import Phone, SIM, and Gmail contacts.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Button(
                            onClick = onRequestPermissions,
                            modifier = Modifier.testTag("grant_contacts_button")
                        ) {
                            Text("Allow")
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 92.dp)
            ) {
                if (!isSearching && formattedVirtual.isNotBlank()) {
                    item(key = "your_info_card") {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                                .testTag("your_info_card"),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(24.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "ME",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Your info",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = formattedVirtual,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        val shareIntent = VCardHelper.createShareTextIntent(
                                            title = "My virtual number",
                                            body = "Reach me on Phone (VoIP / SMSIP): $formattedVirtual"
                                        )
                                        runCatching {
                                            context.startActivity(Intent.createChooser(shareIntent, "Share your info"))
                                        }.onFailure {
                                            onMessageToast("No app available to share")
                                        }
                                    },
                                    modifier = Modifier.testTag("share_your_info_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Share,
                                        contentDescription = "Share your info",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                if (filtered.isEmpty()) {
                    item(key = "empty_contacts_state") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 56.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Image(
                                painter = painterResource(id = emptyIllustrationRes),
                                contentDescription = "No contacts found",
                                modifier = Modifier.size(width = 210.dp, height = 158.dp),
                                contentScale = ContentScale.Fit
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = when {
                                    state.contactSearchQuery.isNotBlank() -> "No matching contacts"
                                    state.contactAccountFilter != null -> "No contacts in ${state.contactAccountFilter.displayName}"
                                    else -> "No contacts yet"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Tap + to add a contact or use Organise to import a .vcf file.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    groupedContacts.forEach { (letter, group) ->
                        item(key = "header_$letter") {
                            Text(
                                text = letter,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 6.dp)
                            )
                        }
                        itemsIndexed(
                            items = group,
                            key = { _, contact -> "${letter}_${contact.id}" }
                        ) { index, contact ->
                            val shape = groupedCardShape(index, group.size)
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = if (index < group.lastIndex) 2.dp else 0.dp)
                                    .clip(shape)
                                    .clickable { onContactClick(contact) }
                                    .testTag("contact_row_${contact.id}"),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = shape
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AvatarCircle(
                                        name = contact.displayName,
                                        size = 44.dp,
                                        photoUri = contact.photoUri
                                    )
                                    Spacer(modifier = Modifier.width(14.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = contact.displayName,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (isSearching) {
                                            val subtitle = contact.numbers.firstOrNull()?.number.orEmpty()
                                            if (subtitle.isNotBlank()) {
                                                Text(
                                                    text = subtitle,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                    if (contact.isFavorite) {
                                        Icon(
                                            imageVector = Icons.Filled.Star,
                                            contentDescription = "Favorite contact",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .size(18.dp)
                                                .padding(end = 4.dp)
                                        )
                                    }
                                    if (contact.storageTarget !is ContactStorageTarget.DevicePhone) {
                                        Icon(
                                            imageVector = storageIcon(contact.storageTarget),
                                            contentDescription = contact.storageTarget.displayName,
                                            tint = if (contact.storageTarget is ContactStorageTarget.VoipVirtual) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                            },
                                            modifier = Modifier
                                                .padding(start = 8.dp)
                                                .size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = onAddContact,
            shape = RoundedCornerShape(18.dp),
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("add_contact_fab")
        ) {
            Icon(Icons.Filled.Add, contentDescription = "New contact")
        }
    }

    if (showOrganizeSheet) {
        OrganizeContactsSheet(
            duplicateCount = state.duplicateGroups.size,
            onImportVCard = {
                runCatching {
                    importLauncher.launch(arrayOf("text/x-vcard", "text/vcard", "text/plain", "*/*"))
                }.onFailure {
                    onMessageToast("File picker unavailable on this device")
                }
            },
            onExportVCard = {
                runCatching {
                    exportLauncher.launch("contacts_backup.vcf")
                }.onFailure {
                    onMessageToast("File saver unavailable on this device")
                }
            },
            onOpenCopyMove = { showCopyMoveDialog = true },
            onOpenDuplicates = { showDuplicatesSheet = true },
            onDismiss = { showOrganizeSheet = false }
        )
    }

    if (state.pendingImportContacts.isNotEmpty()) {
        ImportTargetDialog(
            contactCount = state.pendingImportContacts.size,
            storageTargets = state.storageTargets,
            onConfirm = onConfirmImport,
            onDismiss = onDismissImport
        )
    }

    if (showCopyMoveDialog) {
        BulkCopyMoveDialog(
            storageTargets = state.storageTargets,
            onConfirm = { source, dest, move ->
                showCopyMoveDialog = false
                onBulkCopyMove(source, dest, move)
            },
            onDismiss = { showCopyMoveDialog = false }
        )
    }

    if (showDuplicatesSheet) {
        DuplicateContactsSheet(
            groups = state.duplicateGroups,
            onCleanGroup = onCleanDuplicateGroup,
            onCleanAll = onCleanAllDuplicates,
            onDismiss = { showDuplicatesSheet = false }
        )
    }
}

private fun storageIcon(target: ContactStorageTarget): ImageVector {
    return when (target) {
        is ContactStorageTarget.DevicePhone -> Icons.Filled.PhoneAndroid
        is ContactStorageTarget.SimCard -> Icons.Filled.SimCard
        is ContactStorageTarget.GoogleAccount -> Icons.Filled.AccountCircle
        is ContactStorageTarget.VoipVirtual -> Icons.Filled.WifiCalling3
    }
}
