package com.ska.phone.feature.dialer

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ska.phone.core.telecom.ContactPhotoCache
import com.ska.phone.core.telecom.ContactSaveRequest
import com.ska.phone.core.telecom.ContactStorageTarget
import com.ska.phone.core.telecom.DeviceContact
import com.ska.phone.core.telecom.LabeledPhoneNumber
import com.ska.phone.core.telecom.phoneNumbersMatch

private data class EditablePhoneRow(
    val id: Long,
    val number: String,
    val label: String
)

@Composable
fun CreateEditContactScreen(
    initialContact: DeviceContact? = null,
    initialDraft: ContactDraft? = null,
    prefillNumber: String = "",
    storageTargets: List<ContactStorageTarget>,
    hasWriteContacts: Boolean,
    onRequestWritePermission: () -> Unit,
    onSave: (ContactSaveRequest) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onCancel)
    val context = LocalContext.current
    val effectiveContact = initialContact ?: initialDraft?.existingContact
    val isEditing = effectiveContact != null

    var firstName by remember(effectiveContact, initialDraft) {
        mutableStateOf(
            effectiveContact?.firstName?.ifBlank { initialDraft?.firstName.orEmpty() }
                ?: initialDraft?.firstName.orEmpty()
        )
    }
    var lastName by remember(effectiveContact, initialDraft) {
        mutableStateOf(
            effectiveContact?.lastName?.ifBlank { initialDraft?.lastName.orEmpty() }
                ?: initialDraft?.lastName.orEmpty()
        )
    }
    var nameExpanded by remember(effectiveContact, initialDraft) {
        val hasLast = (effectiveContact?.lastName ?: initialDraft?.lastName.orEmpty()).isNotBlank()
        mutableStateOf(effectiveContact != null || hasLast)
    }

    var nextRowId by remember(effectiveContact, initialDraft, prefillNumber) { mutableLongStateOf(1L) }
    val phoneRows = remember(effectiveContact, initialDraft, prefillNumber) {
        val seed = buildList {
            if (effectiveContact != null) {
                addAll(
                    effectiveContact.numbers.map {
                        LabeledPhoneNumber(
                            number = it.number,
                            label = it.label.ifBlank { "Mobile" }
                        )
                    }
                )
                val extraFromDraft = initialDraft?.primaryNumber?.trim().orEmpty()
                if (extraFromDraft.isNotBlank() && none { phoneNumbersMatch(it.number, extraFromDraft) }) {
                    add(
                        LabeledPhoneNumber(
                            number = extraFromDraft,
                            label = nextSuggestedPhoneLabel(this)
                        )
                    )
                }
            } else {
                val initialNum = initialDraft?.primaryNumber?.ifBlank { prefillNumber } ?: prefillNumber
                val initialLbl = initialDraft?.primaryLabel?.ifBlank { "Mobile" } ?: "Mobile"
                add(LabeledPhoneNumber(number = initialNum, label = initialLbl))
            }
            if (isEmpty()) {
                add(LabeledPhoneNumber(number = prefillNumber, label = "Mobile"))
            }
        }
        mutableStateListOf<EditablePhoneRow>().apply {
            seed.forEachIndexed { index, item ->
                add(EditablePhoneRow(id = index.toLong(), number = item.number, label = item.label))
            }
            nextRowId = seed.size.toLong() + 1L
        }
    }

    var email by remember(effectiveContact) { mutableStateOf(effectiveContact?.email.orEmpty()) }
    var note by remember(effectiveContact) { mutableStateOf(effectiveContact?.note.orEmpty()) }
    val preservedFavorite = effectiveContact?.isFavorite ?: initialDraft?.isFavorite ?: false

    var selectedTarget by remember(effectiveContact, initialDraft, storageTargets) {
        mutableStateOf(
            effectiveContact?.storageTarget
                ?: initialDraft?.selectedTarget
                ?: storageTargets.firstOrNull { it is ContactStorageTarget.GoogleAccount }
                ?: storageTargets.firstOrNull()
                ?: ContactStorageTarget.DevicePhone
        )
    }
    var showTargetSheet by remember { mutableStateOf(false) }
    var pickedPhotoBytes by remember { mutableStateOf<ByteArray?>(null) }
    var existingPhotoBitmap by remember(effectiveContact?.photoUri) {
        mutableStateOf(effectiveContact?.photoUri?.let { ContactPhotoCache.getCached(it) })
    }
    LaunchedEffect(effectiveContact?.photoUri) {
        val uri = effectiveContact?.photoUri
        if (!uri.isNullOrBlank() && existingPhotoBitmap == null) {
            existingPhotoBitmap = ContactPhotoCache.load(context, uri)
        }
    }
    val pickedPhotoBitmap = remember(pickedPhotoBytes) {
        pickedPhotoBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
        }
    }
    val previewBitmap = pickedPhotoBitmap ?: existingPhotoBitmap

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            val bytes = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull()
            if (bytes != null) {
                pickedPhotoBytes = bytes
            }
        }
    }

    val labels = remember { listOf("Mobile", "Home", "Work", "Other") }
    val hasAnyValidNumber = phoneRows.any { it.number.isNotBlank() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 620.dp)
            .background(MaterialTheme.colorScheme.surface)
            .imePadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onCancel,
                modifier = Modifier.testTag("create_contact_cancel")
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Cancel",
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = if (isEditing) "Edit contact" else "Create contact",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Button(
                onClick = {
                    val needsWritePerm = selectedTarget !is ContactStorageTarget.VoipVirtual
                    if (needsWritePerm && !hasWriteContacts) {
                        onRequestWritePermission()
                        return@Button
                    }
                    val validNumbers = phoneRows
                        .map { LabeledPhoneNumber(it.number.trim(), it.label.ifBlank { "Mobile" }) }
                        .filter { it.number.isNotBlank() }
                    if (validNumbers.isEmpty()) return@Button
                    val primary = validNumbers.first()
                    val secondary = validNumbers.getOrNull(1)
                    onSave(
                        ContactSaveRequest(
                            existingContactId = effectiveContact?.id,
                            existingRawContactId = effectiveContact?.rawContactId,
                            firstName = firstName.trim(),
                            lastName = lastName.trim(),
                            primaryNumber = primary.number,
                            primaryLabel = primary.label,
                            secondaryNumber = secondary?.number.orEmpty(),
                            secondaryLabel = secondary?.label ?: "Work",
                            phoneNumbers = validNumbers,
                            email = email.trim(),
                            note = note.trim(),
                            photoBytes = pickedPhotoBytes,
                            target = selectedTarget,
                            isFavorite = preservedFavorite
                        )
                    )
                },
                enabled = hasAnyValidNumber,
                shape = RoundedCornerShape(50),
                contentPadding = PaddingValues(horizontal = 22.dp, vertical = 10.dp),
                modifier = Modifier
                    .padding(end = 8.dp)
                    .heightIn(min = 48.dp)
                    .testTag("save_contact_button")
            ) {
                Text("Save")
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
        ) {
            Spacer(modifier = Modifier.height(10.dp))

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(104.dp)
                        .clickable {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                        .testTag("pick_contact_photo_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(96.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        if (previewBitmap != null) {
                            Image(
                                bitmap = previewBitmap.asImageBitmap(),
                                contentDescription = "Contact photo preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.AddAPhoto,
                                contentDescription = "Add contact photo",
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }
                    if (previewBitmap != null) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AddAPhoto,
                                contentDescription = "Change contact photo",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = when {
                        pickedPhotoBitmap != null -> "Photo updated"
                        existingPhotoBitmap != null -> "Change photo"
                        else -> "Add picture"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable(enabled = !isEditing) { showTargetSheet = true }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("save_to_picker_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = if (isEditing) {
                            selectedTarget.displayName
                        } else {
                            storageSavingLabel(selectedTarget)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    StorageAccountAvatarBadge(target = selectedTarget)
                    if (!isEditing) {
                        Icon(
                            imageVector = if (showTargetSheet) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                            contentDescription = "Choose storage location",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    AnimatedVisibility(
                        visible = !nameExpanded,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        OutlinedTextField(
                            value = joinFullName(firstName, lastName),
                            onValueChange = { typed ->
                                val split = splitFullName(typed)
                                firstName = split.first
                                lastName = split.second
                            },
                            label = { Text("Name") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("contact_first_name_input")
                        )
                    }
                    AnimatedVisibility(
                        visible = nameExpanded,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedTextField(
                                value = firstName,
                                onValueChange = { firstName = it },
                                label = { Text("First name") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("contact_first_name_input")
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
                                    .testTag("contact_last_name_input")
                            )
                        }
                    }
                }
                IconButton(
                    onClick = { nameExpanded = !nameExpanded },
                    modifier = Modifier.padding(top = 6.dp)
                ) {
                    Icon(
                        imageVector = if (nameExpanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                        contentDescription = if (nameExpanded) "Collapse name fields" else "Expand name fields",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                phoneRows.forEachIndexed { index, row ->
                    DynamicPhoneNumberRow(
                        row = row,
                        index = index,
                        labels = labels,
                        canRemove = phoneRows.size > 1,
                        onNumberChange = { updated ->
                            val pos = phoneRows.indexOfFirst { it.id == row.id }
                            if (pos >= 0) {
                                phoneRows[pos] = phoneRows[pos].copy(number = updated)
                            }
                        },
                        onLabelChange = { updatedLabel ->
                            val pos = phoneRows.indexOfFirst { it.id == row.id }
                            if (pos >= 0) {
                                phoneRows[pos] = phoneRows[pos].copy(label = updatedLabel)
                            }
                        },
                        onRemove = {
                            val pos = phoneRows.indexOfFirst { it.id == row.id }
                            if (pos >= 0 && phoneRows.size > 1) {
                                phoneRows.removeAt(pos)
                            }
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            TextButton(
                onClick = {
                    val existingLabels = phoneRows.map { LabeledPhoneNumber(it.number, it.label) }
                    val newLabel = nextSuggestedPhoneLabel(existingLabels)
                    phoneRows.add(
                        EditablePhoneRow(
                            id = nextRowId++,
                            number = "",
                            label = newLabel
                        )
                    )
                },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                modifier = Modifier
                    .align(Alignment.Start)
                    .heightIn(min = 48.dp)
                    .testTag("add_phone_row_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Add phone")
            }

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Email (optional)") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Email,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                singleLine = true,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("contact_email_input")
            )

            Spacer(modifier = Modifier.height(14.dp))

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Notes (optional)") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Notes,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                minLines = 2,
                maxLines = 4,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(28.dp))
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

@Composable
private fun DynamicPhoneNumberRow(
    row: EditablePhoneRow,
    index: Int,
    labels: List<String>,
    canRemove: Boolean,
    onNumberChange: (String) -> Unit,
    onLabelChange: (String) -> Unit,
    onRemove: () -> Unit
) {
    var labelMenuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = row.number,
            onValueChange = onNumberChange,
            label = { Text("Phone") },
            leadingIcon = {
                CountryCodeLeadingPicker(
                    phoneNumber = row.number,
                    onSelectDialCode = { code ->
                        onNumberChange(applyCountryDialCode(row.number, code))
                    }
                )
            },
            trailingIcon = if (canRemove) {
                {
                    IconButton(
                        onClick = onRemove,
                        modifier = Modifier.testTag("remove_phone_row_$index")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Remove phone number",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            singleLine = true,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier
                .weight(1f)
                .testTag(if (index == 0) "contact_phone_input" else "contact_phone_input_$index")
        )

        Box(modifier = Modifier.padding(top = 6.dp)) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { labelMenuExpanded = true }
                    .testTag("phone_label_dropdown_$index")
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = row.label.ifBlank { "Mobile" },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                    Icon(
                        imageVector = Icons.Filled.ArrowDropDown,
                        contentDescription = "Choose phone label",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            DropdownMenu(
                expanded = labelMenuExpanded,
                onDismissRequest = { labelMenuExpanded = false }
            ) {
                val options = if (row.label.isNotBlank() && labels.none { it.equals(row.label, ignoreCase = true) }) {
                    listOf(row.label) + labels
                } else {
                    labels
                }
                options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option) },
                        onClick = {
                            labelMenuExpanded = false
                            onLabelChange(option)
                        }
                    )
                }
            }
        }
    }
}
