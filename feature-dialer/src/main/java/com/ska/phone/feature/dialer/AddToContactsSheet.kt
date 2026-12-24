package com.ska.phone.feature.dialer

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.WifiCalling3
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ska.phone.core.telecom.ContactSaveRequest
import com.ska.phone.core.telecom.ContactStorageTarget
import com.ska.phone.core.telecom.DeviceContact
import com.ska.phone.core.telecom.LabeledPhoneNumber
import com.ska.phone.core.telecom.phoneNumbersMatch

data class ContactDraft(
    val firstName: String = "",
    val lastName: String = "",
    val primaryNumber: String = "",
    val primaryLabel: String = "Mobile",
    val isFavorite: Boolean = false,
    val selectedTarget: ContactStorageTarget? = null,
    val existingContact: DeviceContact? = null
)

internal data class CountryCodeOption(
    val flag: String,
    val name: String,
    val dialCode: String
)

internal val CommonCountryCodes = listOf(
    CountryCodeOption("🇮🇳", "India", "+91"),
    CountryCodeOption("🇺🇸", "United States", "+1"),
    CountryCodeOption("🇬🇧", "United Kingdom", "+44"),
    CountryCodeOption("🇦🇪", "UAE", "+971"),
    CountryCodeOption("🇦🇺", "Australia", "+61"),
    CountryCodeOption("🇸🇬", "Singapore", "+65"),
    CountryCodeOption("🇩🇪", "Germany", "+49"),
    CountryCodeOption("🇳🇵", "Nepal", "+977"),
    CountryCodeOption("🇧🇩", "Bangladesh", "+880"),
    CountryCodeOption("🇱🇰", "Sri Lanka", "+94")
)

internal fun detectCountryOption(phoneNumber: String): CountryCodeOption {
    val trimmed = phoneNumber.trim()
    return CommonCountryCodes
        .sortedByDescending { it.dialCode.length }
        .firstOrNull { trimmed.startsWith(it.dialCode) }
        ?: CommonCountryCodes.first()
}

internal fun applyCountryDialCode(phoneNumber: String, newCode: String): String {
    val trimmed = phoneNumber.trim()
    val matched = CommonCountryCodes
        .sortedByDescending { it.dialCode.length }
        .firstOrNull { trimmed.startsWith(it.dialCode) }
    val remainder = if (matched != null) {
        trimmed.removePrefix(matched.dialCode).trimStart()
    } else if (trimmed.startsWith("+")) {
        trimmed.dropWhile { it == '+' || it.isDigit() }.trimStart()
    } else {
        trimmed
    }
    return if (remainder.isBlank()) "$newCode " else "$newCode $remainder"
}

internal fun splitFullName(fullName: String): Pair<String, String> {
    val cleaned = fullName.trim()
    if (cleaned.isEmpty()) return "" to ""
    val parts = cleaned.split(Regex("\\s+"), limit = 2)
    return if (parts.size == 1) parts[0] to "" else parts[0] to parts[1]
}

internal fun joinFullName(firstName: String, lastName: String): String {
    return listOf(firstName.trim(), lastName.trim()).filter { it.isNotEmpty() }.joinToString(" ")
}

internal fun storageSavingLabel(target: ContactStorageTarget): String {
    return when (target) {
        is ContactStorageTarget.GoogleAccount -> "Saving to ${target.accountName.substringBefore('@')}"
        is ContactStorageTarget.DevicePhone -> "Saving to device"
        is ContactStorageTarget.SimCard -> "Saving to ${target.displayName}"
        is ContactStorageTarget.VoipVirtual -> "Saving to Virtual"
    }
}

@Composable
internal fun StorageAccountAvatarBadge(
    target: ContactStorageTarget,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = storageTargetIcon(target),
            contentDescription = target.displayName,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
internal fun CountryCodeLeadingPicker(
    phoneNumber: String,
    onSelectDialCode: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedCountry = remember(phoneNumber) { detectCountryOption(phoneNumber) }

    Box {
        Row(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable { expanded = true }
                .padding(start = 10.dp, end = 4.dp)
                .testTag("contact_country_code_picker"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = selectedCountry.flag,
                fontSize = 18.sp
            )
            Icon(
                imageVector = Icons.Filled.ArrowDropDown,
                contentDescription = "Choose country code",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            CommonCountryCodes.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Text("${option.flag}  ${option.name} (${option.dialCode})")
                    },
                    onClick = {
                        expanded = false
                        onSelectDialCode(option.dialCode)
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToContactsBottomSheet(
    prefillNumber: String,
    storageTargets: List<ContactStorageTarget>,
    hasWriteContacts: Boolean,
    existingContacts: List<DeviceContact> = emptyList(),
    onRequestWritePermission: () -> Unit,
    onSave: (ContactSaveRequest) -> Unit,
    onMoreDetails: (ContactDraft) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var nameExpanded by remember { mutableStateOf(false) }
    var fullName by remember { mutableStateOf("") }
    var firstName by remember { mutableStateOf("") }
    var lastName by remember { mutableStateOf("") }
    var primaryNumber by remember(prefillNumber) { mutableStateOf(prefillNumber) }
    var selectedExistingContact by remember { mutableStateOf<DeviceContact?>(null) }
    var selectedTarget by remember(storageTargets) {
        mutableStateOf(
            storageTargets.firstOrNull { it is ContactStorageTarget.GoogleAccount }
                ?: storageTargets.firstOrNull()
                ?: ContactStorageTarget.DevicePhone
        )
    }
    var showTargetSheet by remember { mutableStateOf(false) }

    val resolvedNames = if (nameExpanded) {
        firstName.trim() to lastName.trim()
    } else {
        splitFullName(fullName)
    }
    val activeQuery = remember(nameExpanded, fullName, firstName, lastName) {
        if (nameExpanded) joinFullName(firstName, lastName).trim() else fullName.trim()
    }
    val suggestedContacts = remember(activeQuery, existingContacts, selectedExistingContact) {
        if (activeQuery.isBlank() || selectedExistingContact != null) {
            emptyList()
        } else {
            val needle = activeQuery.lowercase()
            existingContacts
                .filter { contact ->
                    contact.isSaved && contact.numbers.isNotEmpty() && (
                        contact.displayName.lowercase().contains(needle) ||
                            contact.firstName.lowercase().contains(needle) ||
                            contact.lastName.lowercase().contains(needle)
                        )
                }
                .take(5)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 8.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 18.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Add to contacts",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = {
                        val effectiveTarget = selectedExistingContact?.storageTarget ?: selectedTarget
                        val needsWritePerm = effectiveTarget !is ContactStorageTarget.VoipVirtual
                        if (needsWritePerm && !hasWriteContacts) {
                            onRequestWritePermission()
                            return@Button
                        }
                        val trimmedNumber = primaryNumber.trim()
                        val existing = selectedExistingContact
                        if (existing != null) {
                            val alreadyPresent = existing.numbers.any {
                                phoneNumbersMatch(it.number, trimmedNumber)
                            }
                            val mergedNumbers = if (alreadyPresent) {
                                existing.numbers
                            } else {
                                existing.numbers + LabeledPhoneNumber(trimmedNumber, nextSuggestedPhoneLabel(existing.numbers))
                            }
                            val primary = mergedNumbers.firstOrNull()
                                ?: LabeledPhoneNumber(trimmedNumber, "Mobile")
                            val secondary = mergedNumbers.getOrNull(1)
                            onSave(
                                ContactSaveRequest(
                                    existingContactId = existing.id,
                                    existingRawContactId = existing.rawContactId,
                                    firstName = existing.firstName.ifBlank { resolvedNames.first },
                                    lastName = existing.lastName.ifBlank { resolvedNames.second },
                                    primaryNumber = primary.number,
                                    primaryLabel = primary.label,
                                    secondaryNumber = secondary?.number.orEmpty(),
                                    secondaryLabel = secondary?.label ?: "Work",
                                    phoneNumbers = mergedNumbers,
                                    email = existing.email,
                                    note = existing.note,
                                    target = existing.storageTarget,
                                    isFavorite = existing.isFavorite
                                )
                            )
                        } else {
                            onSave(
                                ContactSaveRequest(
                                    firstName = resolvedNames.first,
                                    lastName = resolvedNames.second,
                                    primaryNumber = trimmedNumber,
                                    primaryLabel = "Mobile",
                                    phoneNumbers = listOf(LabeledPhoneNumber(trimmedNumber, "Mobile")),
                                    target = selectedTarget,
                                    isFavorite = false
                                )
                            )
                        }
                    },
                    enabled = primaryNumber.isNotBlank(),
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(horizontal = 22.dp, vertical = 10.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("quick_add_save_button")
                ) {
                    Text(if (selectedExistingContact != null) "Add" else "Save")
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp),
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    AnimatedVisibility(
                        visible = !nameExpanded,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        OutlinedTextField(
                            value = fullName,
                            onValueChange = { typed ->
                                fullName = typed
                                if (selectedExistingContact != null &&
                                    !typed.trim().equals(selectedExistingContact?.displayName, ignoreCase = true)
                                ) {
                                    selectedExistingContact = null
                                }
                            },
                            placeholder = { Text("Name") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("quick_add_name_input")
                        )
                    }
                    AnimatedVisibility(
                        visible = nameExpanded,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = firstName,
                                onValueChange = { typed ->
                                    firstName = typed
                                    selectedExistingContact = null
                                },
                                label = { Text("First name") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("quick_add_first_name_input")
                            )
                            OutlinedTextField(
                                value = lastName,
                                onValueChange = { typed ->
                                    lastName = typed
                                    selectedExistingContact = null
                                },
                                label = { Text("Last name") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("quick_add_last_name_input")
                            )
                        }
                    }
                }
                IconButton(
                    onClick = {
                        if (!nameExpanded) {
                            val split = splitFullName(fullName)
                            firstName = split.first
                            lastName = split.second
                            nameExpanded = true
                        } else {
                            fullName = joinFullName(firstName, lastName)
                            nameExpanded = false
                        }
                    },
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .testTag("quick_add_expand_name_button")
                ) {
                    Icon(
                        imageVector = if (nameExpanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                        contentDescription = if (nameExpanded) "Collapse name fields" else "Expand name fields",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            AnimatedVisibility(
                visible = selectedExistingContact != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                val linked = selectedExistingContact
                if (linked != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 4.dp, end = 4.dp, top = 10.dp)
                            .testTag("quick_add_linked_contact_banner")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Person,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Adding to ${linked.displayName}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = linked.numbers.firstOrNull()?.number.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = { selectedExistingContact = null },
                                modifier = Modifier.testTag("quick_add_clear_linked_contact")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Create new contact instead",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = suggestedContacts.isNotEmpty(),
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, end = 4.dp, top = 8.dp)
                        .testTag("quick_add_suggestions_card")
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Add to existing contact",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 4.dp)
                        )
                        suggestedContacts.forEachIndexed { index, contact ->
                            if (index > 0) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                    modifier = Modifier.padding(horizontal = 14.dp)
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .clickable {
                                        selectedExistingContact = contact
                                        fullName = contact.displayName
                                        firstName = contact.firstName.ifBlank { splitFullName(contact.displayName).first }
                                        lastName = contact.lastName.ifBlank { splitFullName(contact.displayName).second }
                                        selectedTarget = contact.storageTarget
                                    }
                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                                    .testTag("quick_add_suggestion_${contact.id}"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.secondaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = contact.displayName.trim().take(1).uppercase().ifBlank { "?" },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = contact.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${contact.numbers.firstOrNull()?.number.orEmpty()} · ${contact.storageTarget.displayName}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Icon(
                                    imageVector = Icons.Filled.Add,
                                    contentDescription = "Add number to ${contact.displayName}",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            OutlinedTextField(
                value = primaryNumber,
                onValueChange = { primaryNumber = it },
                label = { Text("Phone") },
                leadingIcon = {
                    CountryCodeLeadingPicker(
                        phoneNumber = primaryNumber,
                        onSelectDialCode = { code ->
                            primaryNumber = applyCountryDialCode(primaryNumber, code)
                        }
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
                    .testTag("quick_add_phone_input")
            )

            Spacer(modifier = Modifier.height(18.dp))

            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                val activeTarget = selectedExistingContact?.storageTarget ?: selectedTarget
                Row(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable(enabled = selectedExistingContact == null) { showTargetSheet = true }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("quick_add_storage_picker"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = storageSavingLabel(activeTarget),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    StorageAccountAvatarBadge(target = activeTarget)
                    if (selectedExistingContact == null) {
                        Icon(
                            imageVector = if (showTargetSheet) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                            contentDescription = "Choose storage location",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Surface(
                onClick = {
                    onMoreDetails(
                        ContactDraft(
                            firstName = selectedExistingContact?.firstName?.ifBlank { resolvedNames.first }
                                ?: resolvedNames.first,
                            lastName = selectedExistingContact?.lastName?.ifBlank { resolvedNames.second }
                                ?: resolvedNames.second,
                            primaryNumber = primaryNumber.trim(),
                            primaryLabel = "Mobile",
                            isFavorite = selectedExistingContact?.isFavorite ?: false,
                            selectedTarget = selectedExistingContact?.storageTarget ?: selectedTarget,
                            existingContact = selectedExistingContact
                        )
                    )
                },
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .testTag("quick_add_more_details_button")
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 13.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "More details",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }

    if (showTargetSheet) {
        StorageTargetPickerSheet(
            storageTargets = storageTargets,
            selectedTarget = selectedTarget,
            onSelect = {
                selectedTarget = it
                showTargetSheet = false
            },
            onDismiss = { showTargetSheet = false }
        )
    }
}

internal fun nextSuggestedPhoneLabel(existing: List<LabeledPhoneNumber>): String {
    val used = existing.map { it.label.lowercase() }.toSet()
    val candidates = listOf("Mobile", "Work", "Home", "Other")
    return candidates.firstOrNull { it.lowercase() !in used } ?: "Mobile"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StorageTargetPickerSheet(
    storageTargets: List<ContactStorageTarget>,
    selectedTarget: ContactStorageTarget,
    onSelect: (ContactStorageTarget) -> Unit,
    onDismiss: () -> Unit
) {
    val targetSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = targetSheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(top = 4.dp, bottom = 12.dp)
            ) {
                Text(
                    text = "Save contact to",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Choose where this number should be stored: Phone, SIM card, Google account, or VoIP Virtual.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(
                    items = storageTargets,
                    key = { index, target -> "${index}_${target.id}" }
                ) { _, target ->
                    val isSelected = selectedTarget.id == target.id
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .clickable { onSelect(target) }
                            .testTag("save_to_option_${target.id}"),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (isSelected) {
                                            MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.12f)
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHighest
                                        }
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = storageTargetIcon(target),
                                    contentDescription = null,
                                    tint = if (isSelected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = target.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                                Text(
                                    text = target.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            if (isSelected) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = "Selected",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun storageTargetIcon(target: ContactStorageTarget) = when (target) {
    is ContactStorageTarget.GoogleAccount -> Icons.Filled.AccountCircle
    is ContactStorageTarget.SimCard -> Icons.Filled.SimCard
    is ContactStorageTarget.VoipVirtual -> Icons.Filled.WifiCalling3
    is ContactStorageTarget.DevicePhone -> Icons.Filled.PhoneAndroid
}
