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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.WifiCalling3
import androidx.compose.material.icons.outlined.StarOutline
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

data class ContactDraft(
    val firstName: String = "",
    val lastName: String = "",
    val primaryNumber: String = "",
    val primaryLabel: String = "Mobile",
    val isFavorite: Boolean = false,
    val selectedTarget: ContactStorageTarget? = null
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
internal fun StorageAccountMonogramBadge(
    target: ContactStorageTarget,
    modifier: Modifier = Modifier
) {
    val badgeText = when (target) {
        is ContactStorageTarget.GoogleAccount -> {
            target.accountName
                .substringBefore('@')
                .filter { it.isLetterOrDigit() }
                .take(3)
                .uppercase()
                .ifBlank { "G" }
        }
        else -> null
    }

    Box(
        modifier = modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.inverseSurface),
        contentAlignment = Alignment.Center
    ) {
        if (badgeText != null) {
            Text(
                text = badgeText,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.2.sp
                ),
                color = MaterialTheme.colorScheme.inverseOnSurface,
                maxLines = 1
            )
        } else {
            Icon(
                imageVector = storageTargetIcon(target),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.inverseOnSurface,
                modifier = Modifier.size(15.dp)
            )
        }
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
    var isFavorite by remember { mutableStateOf(false) }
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
                IconButton(
                    onClick = { isFavorite = !isFavorite },
                    modifier = Modifier.testTag("quick_add_favorite_button")
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                        contentDescription = if (isFavorite) "Remove from favorites" else "Add to favorites",
                        tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Button(
                    onClick = {
                        val needsWritePerm = selectedTarget !is ContactStorageTarget.VoipVirtual
                        if (needsWritePerm && !hasWriteContacts) {
                            onRequestWritePermission()
                            return@Button
                        }
                        onSave(
                            ContactSaveRequest(
                                firstName = resolvedNames.first,
                                lastName = resolvedNames.second,
                                primaryNumber = primaryNumber.trim(),
                                primaryLabel = "Mobile",
                                target = selectedTarget,
                                isFavorite = isFavorite
                            )
                        )
                    },
                    enabled = primaryNumber.isNotBlank(),
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(horizontal = 22.dp, vertical = 10.dp),
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .testTag("quick_add_save_button")
                ) {
                    Text("Save")
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp),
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
                            onValueChange = { fullName = it },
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
                                onValueChange = { firstName = it },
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
                                onValueChange = { lastName = it },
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

            Spacer(modifier = Modifier.height(14.dp))

            OutlinedTextField(
                value = primaryNumber,
                onValueChange = { primaryNumber = it },
                label = { Text("Phone (Mobile)") },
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
                    .padding(horizontal = 12.dp)
                    .testTag("quick_add_phone_input")
            )

            Spacer(modifier = Modifier.height(18.dp))

            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable { showTargetSheet = true }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("quick_add_storage_picker"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = storageSavingLabel(selectedTarget),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    StorageAccountMonogramBadge(target = selectedTarget)
                    Icon(
                        imageVector = if (showTargetSheet) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                        contentDescription = "Choose storage location",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Surface(
                onClick = {
                    onMoreDetails(
                        ContactDraft(
                            firstName = resolvedNames.first,
                            lastName = resolvedNames.second,
                            primaryNumber = primaryNumber.trim(),
                            primaryLabel = "Mobile",
                            isFavorite = isFavorite,
                            selectedTarget = selectedTarget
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
