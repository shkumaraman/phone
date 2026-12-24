package com.ska.phone.feature.messages

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ska.phone.core.telecom.DeviceContact
import com.ska.phone.core.telecom.normalizePhoneNumber
import com.ska.phone.core.telecom.phoneNumbersMatch
import com.ska.phone.core.webrtc.IndianVirtualNumberGenerator
import com.ska.phone.core.webrtc.network.PeerAvailability

@Composable
fun CreateSpaceScreen(
    contacts: List<DeviceContact>,
    smsipStatuses: Map<String, PeerAvailability>,
    isBusy: Boolean,
    onCheckSmsipStatus: (String) -> Unit,
    onCreateSpace: (name: String, description: String, members: List<Pair<String, String>>) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    ownNumbers: Set<String> = emptySet()
) {
    BackHandler(onBack = onBack)

    var spaceName by remember { mutableStateOf("") }
    var spaceDescription by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    val selected = remember { mutableStateMapOf<String, String>() }

    val cleanOwnNumbers = remember(ownNumbers) {
        ownNumbers.map { IndianVirtualNumberGenerator.normalizeToE164(it) }
            .filter { it.isNotBlank() }
            .toSet()
    }

    fun isOwnNumber(raw: String): Boolean {
        val norm = IndianVirtualNumberGenerator.normalizeToE164(raw)
        if (norm.isBlank()) return false
        return cleanOwnNumbers.any { it == norm || phoneNumbersMatch(it, raw) }
    }

    fun firstSelectableNumber(contact: DeviceContact): String {
        return contact.numbers
            .map { it.number }
            .firstOrNull { it.isNotBlank() && !isOwnNumber(it) }
            .orEmpty()
    }

    val trimmedQuery = searchQuery.trim()
    val queryIsOwnNumber = remember(trimmedQuery, cleanOwnNumbers) {
        trimmedQuery.count { it.isDigit() } >= 7 && isOwnNumber(trimmedQuery)
    }

    val filteredContacts = remember(contacts, trimmedQuery, cleanOwnNumbers) {
        val nonSelf = contacts.filter { c -> firstSelectableNumber(c).isNotBlank() }
        if (trimmedQuery.isEmpty()) nonSelf
        else {
            val normQ = normalizePhoneNumber(trimmedQuery)
            nonSelf.filter { c ->
                c.displayName.contains(trimmedQuery, ignoreCase = true) ||
                    c.numbers.any { n ->
                        !isOwnNumber(n.number) && (
                            n.number.contains(trimmedQuery, ignoreCase = true) ||
                                (normQ.isNotEmpty() && normalizePhoneNumber(n.number).contains(normQ))
                            )
                    }
            }
        }
    }

    val canAddManualNumber = remember(trimmedQuery, contacts, queryIsOwnNumber, cleanOwnNumbers) {
        trimmedQuery.count { it.isDigit() } >= 7 &&
            !queryIsOwnNumber &&
            contacts.none { c -> c.numbers.any { phoneNumbersMatch(it.number, trimmedQuery) } }
    }

    val unregisteredCount = remember(selected.keys.toList(), smsipStatuses) {
        selected.keys.count { num ->
            val st = smsipStatuses[IndianVirtualNumberGenerator.normalizeToE164(num)]
            st == PeerAvailability.UNREGISTERED || st == PeerAvailability.INACTIVE
        }
    }

    fun toggleMember(rawNumber: String, displayName: String) {
        if (isOwnNumber(rawNumber)) return
        val norm = IndianVirtualNumberGenerator.normalizeToE164(rawNumber)
        if (norm.isBlank()) return
        if (selected.containsKey(norm)) {
            selected.remove(norm)
        } else {
            selected[norm] = displayName.ifBlank { rawNumber }
            onCheckSmsipStatus(norm)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 680.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("create_space_back_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Spacer(modifier = Modifier.width(4.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "New Space",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = if (selected.isEmpty()) "Select participants" else "${selected.size} selected",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Button(
                onClick = {
                    onCreateSpace(
                        spaceName.trim(),
                        spaceDescription.trim(),
                        selected.entries.map { it.key to it.value }
                    )
                },
                enabled = !isBusy && spaceName.isNotBlank() && selected.isNotEmpty(),
                modifier = Modifier
                    .padding(end = 8.dp)
                    .testTag("create_space_submit_button")
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Text("Create")
                }
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(22.dp)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.tertiaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Groups,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    OutlinedTextField(
                        value = spaceName,
                        onValueChange = { spaceName = it },
                        label = { Text("Space name") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("create_space_name_input")
                    )
                }
                OutlinedTextField(
                    value = spaceDescription,
                    onValueChange = { spaceDescription = it },
                    label = { Text("Description (optional)") },
                    maxLines = 2,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_space_description_input")
                )
            }
        }

        AnimatedVisibility(visible = selected.isNotEmpty()) {
            Column {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(selected.entries.toList(), key = { it.key }) { (num, name) ->
                        val st = smsipStatuses[num]
                        val isUnregistered = st == PeerAvailability.UNREGISTERED || st == PeerAvailability.INACTIVE
                        InputChip(
                            selected = true,
                            onClick = { toggleMember(num, name) },
                            label = {
                                Text(
                                    text = name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = if (isUnregistered) {
                                {
                                    Icon(
                                        imageVector = Icons.Filled.WarningAmber,
                                        contentDescription = "Not on SMSIP",
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            } else null,
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Remove $name",
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            colors = if (isUnregistered) {
                                InputChipDefaults.inputChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.errorContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onErrorContainer
                                )
                            } else {
                                InputChipDefaults.inputChipColors()
                            }
                        )
                    }
                }
            }
        }

        AnimatedVisibility(visible = unregisteredCount > 0) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.WarningAmber,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (unregisteredCount == 1) {
                            "1 selected contact is not on SMSIP yet. They won't receive live messages until they register."
                        } else {
                            "$unregisteredCount selected contacts are not on SMSIP yet. They won't receive live messages until they register."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(50)
        ) {
            TextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = {
                    Text(
                        text = "Search or enter number",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear")
                        }
                    }
                },
                singleLine = true,
                maxLines = 1,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .testTag("create_space_search_input")
            )
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (queryIsOwnNumber) {
                item(key = "own_number_notice") {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("create_space_own_number_notice"),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "You're already in this Space",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Text(
                                    text = "Your number is added automatically as Owner.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                                )
                            }
                        }
                    }
                }
            }

            if (canAddManualNumber) {
                item(key = "manual_number_add") {
                    val norm = IndianVirtualNumberGenerator.normalizeToE164(trimmedQuery)
                    val isSelected = selected.containsKey(norm)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .clickable { toggleMember(trimmedQuery, trimmedQuery) }
                            .testTag("create_space_add_manual_number"),
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isSelected) Icons.Filled.Check else Icons.Filled.PersonAdd,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Add $trimmedQuery",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "Include this number in the Space",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            items(filteredContacts, key = { "cs_${it.id}" }) { contact ->
                val rawNum = firstSelectableNumber(contact)
                if (rawNum.isBlank()) return@items
                val norm = IndianVirtualNumberGenerator.normalizeToE164(rawNum)
                val isSelected = selected.containsKey(norm)
                val st = smsipStatuses[norm]
                val isUnregistered = st == PeerAvailability.UNREGISTERED || st == PeerAvailability.INACTIVE
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .clickable { toggleMember(rawNum, contact.displayName) }
                        .testTag("create_space_contact_${contact.id}"),
                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f) else MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RecipientAvatar(name = contact.displayName, photoUri = contact.photoUri, size = 42.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = contact.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = rawNum,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (isSelected && isUnregistered) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "· Not on SMSIP",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                        if (isSelected) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = "Selected",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
