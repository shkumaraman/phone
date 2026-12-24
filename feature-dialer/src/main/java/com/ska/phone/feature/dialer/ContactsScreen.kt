package com.ska.phone.feature.dialer

import android.content.ClipData
import android.content.ClipboardManager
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
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Person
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ska.phone.core.telecom.ContactPhotoCache
import com.ska.phone.core.telecom.ContactStorageTarget
import com.ska.phone.core.telecom.DeviceContact
import com.ska.phone.core.telecom.VCardHelper
import com.ska.phone.core.telecom.phoneNumbersMatch
import com.ska.phone.core.webrtc.IndianVirtualNumberGenerator

private data class OwnNumberLine(
    val id: String,
    val label: String,
    val subtitle: String,
    val rawNumber: String,
    val formattedNumber: String,
    val isVirtual: Boolean
)

@OptIn(ExperimentalMaterial3Api::class)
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
    onMessageSelf: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var filterMenuExpanded by remember { mutableStateOf(false) }
    var showOrganizeSheet by remember { mutableStateOf(false) }
    var showCopyMoveDialog by remember { mutableStateOf(false) }
    var showDuplicatesSheet by remember { mutableStateOf(false) }
    var showYourInfoSheet by remember { mutableStateOf(false) }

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
        val favorites = mutableListOf<DeviceContact>()
        val seenFavIds = mutableSetOf<String>()
        filtered
            .filter { it.isFavorite }
            .sortedByDescending { !it.photoUri.isNullOrBlank() }
            .forEach { contact ->
                val isDupId = !seenFavIds.add(contact.id)
                val isDupNumber = contact.numbers.any { num ->
                    favorites.any { existing ->
                        existing.numbers.any { com.ska.phone.core.telecom.phoneNumbersMatch(it.number, num.number) }
                    }
                }
                if (!isDupId && !isDupNumber) favorites.add(contact)
            }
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
    val ownLines = remember(state.virtualNumber, state.simSlots, state.ownRegisteredSimNumbers) {
        val lines = mutableListOf<OwnNumberLine>()
        if (state.virtualNumber.isNotBlank()) {
            lines.add(
                OwnNumberLine(
                    id = "virtual",
                    label = "Virtual number",
                    subtitle = "VoIP & SMSIP",
                    rawNumber = state.virtualNumber,
                    formattedNumber = IndianVirtualNumberGenerator.formatDisplay(state.virtualNumber),
                    isVirtual = true
                )
            )
        }
        state.simSlots.forEach { slot ->
            val cleaned = slot.number.trim()
            if (cleaned.isNotBlank()) {
                val alreadyListed = lines.any { it.rawNumber.isNotBlank() && phoneNumbersMatch(it.rawNumber, cleaned) }
                if (!alreadyListed) {
                    lines.add(
                        OwnNumberLine(
                            id = "sim_${slot.subscriptionId}",
                            label = slot.shortLabel,
                            subtitle = slot.carrierName.ifBlank { "Mobile network" },
                            rawNumber = cleaned,
                            formattedNumber = IndianVirtualNumberGenerator.formatDisplay(cleaned),
                            isVirtual = false
                        )
                    )
                }
            } else {
                lines.add(
                    OwnNumberLine(
                        id = "sim_empty_${slot.subscriptionId}",
                        label = slot.shortLabel,
                        subtitle = slot.carrierName.ifBlank { "Mobile network" },
                        rawNumber = "",
                        formattedNumber = "Number unavailable on SIM",
                        isVirtual = false
                    )
                )
            }
        }
        state.ownRegisteredSimNumbers.sorted().forEach { simNum ->
            val cleaned = simNum.trim()
            if (cleaned.isNotBlank() && lines.none { it.rawNumber.isNotBlank() && phoneNumbersMatch(it.rawNumber, cleaned) }) {
                lines.add(
                    OwnNumberLine(
                        id = "reg_sim_$cleaned",
                        label = "SIM number",
                        subtitle = "Registered on SMSIP",
                        rawNumber = cleaned,
                        formattedNumber = IndianVirtualNumberGenerator.formatDisplay(cleaned),
                        isVirtual = false
                    )
                )
            }
        }
        lines.toList()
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
                if (!isSearching && ownLines.isNotEmpty()) {
                    item(key = "your_info_card") {
                        Surface(
                            onClick = { showYourInfoSheet = true },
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
                                OwnProfileAvatar(
                                    photoUri = state.ownProfilePhotoUri,
                                    size = 44.dp
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = "Your Info",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = "Open Your Info",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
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
                        item(key = "header_$letter", contentType = "header") {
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
                            key = { _, contact -> "${letter}_${contact.id}" },
                            contentType = { _, _ -> "contact" }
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

    if (showYourInfoSheet) {
        YourInfoBottomSheet(
            photoUri = state.ownProfilePhotoUri,
            ownLines = ownLines,
            onCopyNumber = { number ->
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                clipboard?.setPrimaryClip(ClipData.newPlainText("My number", number))
                onMessageToast("Number copied")
            },
            onShareText = { title, body ->
                val shareIntent = VCardHelper.createShareTextIntent(title = title, body = body)
                runCatching {
                    context.startActivity(Intent.createChooser(shareIntent, "Share Your Info"))
                }.onFailure {
                    onMessageToast("No app available to share")
                }
            },
            onMessageNumber = { rawNumber ->
                showYourInfoSheet = false
                onMessageSelf(rawNumber)
            },
            onDismiss = { showYourInfoSheet = false }
        )
    }
}

@Composable
private fun OwnProfileAvatar(
    photoUri: String?,
    size: Dp,
    modifier: Modifier = Modifier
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
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded.asImageBitmap(),
                contentDescription = "Your Info photo",
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize()
            )
        } else {
            Icon(
                imageVector = Icons.Filled.Person,
                contentDescription = "Your Info",
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(size * 0.56f)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun YourInfoBottomSheet(
    photoUri: String?,
    ownLines: List<OwnNumberLine>,
    onCopyNumber: (String) -> Unit,
    onShareText: (String, String) -> Unit,
    onMessageNumber: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val shareableLines = remember(ownLines) { ownLines.filter { it.rawNumber.isNotBlank() } }
    ModalBottomSheet(
        onDismissRequest = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            OwnProfileAvatar(photoUri = photoUri, size = 80.dp)
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Your Info",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (shareableLines.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (shareableLines.size == 1) "1 number" else "${shareableLines.size} numbers",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(18.dp))

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ownLines.forEach { line ->
                    val hasNumber = line.rawNumber.isNotBlank()
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("your_info_line_${line.id}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (line.isVirtual) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.secondaryContainer
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (line.isVirtual) Icons.Filled.WifiCalling3 else Icons.Filled.SimCard,
                                    contentDescription = line.label,
                                    tint = if (line.isVirtual) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = line.formattedNumber,
                                    style = if (hasNumber) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                                    color = if (hasNumber) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${line.label} · ${line.subtitle}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (hasNumber) {
                                IconButton(
                                    onClick = { onMessageNumber(line.rawNumber) },
                                    modifier = Modifier.testTag("your_info_message_${line.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Chat,
                                        contentDescription = "Message ${line.label}",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { onCopyNumber(line.formattedNumber) },
                                    modifier = Modifier.testTag("your_info_copy_${line.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ContentCopy,
                                        contentDescription = "Copy ${line.label}",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        onShareText(
                                            line.label,
                                            "${line.label}: ${line.formattedNumber}"
                                        )
                                    },
                                    modifier = Modifier.testTag("your_info_share_${line.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Share,
                                        contentDescription = "Share ${line.label}",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (shareableLines.isNotEmpty()) {
                Spacer(modifier = Modifier.height(18.dp))
                Button(
                    onClick = {
                        val text = shareableLines.joinToString("\n") {
                            "${it.label}: ${it.formattedNumber}"
                        }
                        onShareText("My Phone numbers", text)
                    },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("your_info_share_all_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Share,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Share all numbers")
                }
            }
        }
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
