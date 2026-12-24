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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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

    var firstName by remember(initialContact, initialDraft) {
        mutableStateOf(initialContact?.firstName ?: initialDraft?.firstName.orEmpty())
    }
    var lastName by remember(initialContact, initialDraft) {
        mutableStateOf(initialContact?.lastName ?: initialDraft?.lastName.orEmpty())
    }
    var nameExpanded by remember(initialContact, initialDraft) {
        val hasLast = (initialContact?.lastName ?: initialDraft?.lastName.orEmpty()).isNotBlank()
        mutableStateOf(initialContact != null || hasLast)
    }
    var primaryNumber by remember(initialContact, initialDraft, prefillNumber) {
        mutableStateOf(
            initialContact?.numbers?.firstOrNull()?.number
                ?: initialDraft?.primaryNumber?.ifBlank { prefillNumber }
                ?: prefillNumber
        )
    }
    var primaryLabel by remember(initialContact, initialDraft) {
        mutableStateOf(
            initialContact?.numbers?.firstOrNull()?.label
                ?: initialDraft?.primaryLabel
                ?: "Mobile"
        )
    }
    var secondaryNumber by remember(initialContact) {
        mutableStateOf(initialContact?.numbers?.getOrNull(1)?.number.orEmpty())
    }
    var email by remember(initialContact) { mutableStateOf(initialContact?.email.orEmpty()) }
    var note by remember(initialContact) { mutableStateOf(initialContact?.note.orEmpty()) }
    var isFavorite by remember(initialContact, initialDraft) {
        mutableStateOf(initialContact?.isFavorite ?: initialDraft?.isFavorite ?: false)
    }
    var selectedTarget by remember(initialContact, initialDraft, storageTargets) {
        mutableStateOf(
            initialContact?.storageTarget
                ?: initialDraft?.selectedTarget
                ?: storageTargets.firstOrNull { it is ContactStorageTarget.GoogleAccount }
                ?: storageTargets.firstOrNull()
                ?: ContactStorageTarget.DevicePhone
        )
    }
    var showTargetSheet by remember { mutableStateOf(false) }
    var pickedPhotoBytes by remember { mutableStateOf<ByteArray?>(null) }
    var existingPhotoBitmap by remember(initialContact?.photoUri) {
        mutableStateOf(initialContact?.photoUri?.let { ContactPhotoCache.getCached(it) })
    }
    LaunchedEffect(initialContact?.photoUri) {
        val uri = initialContact?.photoUri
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

    val labels = listOf("Mobile", "Home", "Work", "Other")
    val isEditing = initialContact != null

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
            IconButton(
                onClick = { isFavorite = !isFavorite },
                modifier = Modifier.testTag("create_contact_favorite_button")
            ) {
                Icon(
                    imageVector = if (isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                    contentDescription = if (isFavorite) "Remove from favorites" else "Add to favorites",
                    tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Button(
                onClick = {
                    val needsWritePerm = selectedTarget !is ContactStorageTarget.VoipVirtual
                    if (needsWritePerm && !hasWriteContacts) {
                        onRequestWritePermission()
                        return@Button
                    }
                    onSave(
                        ContactSaveRequest(
                            existingContactId = initialContact?.id,
                            existingRawContactId = initialContact?.rawContactId,
                            firstName = firstName.trim(),
                            lastName = lastName.trim(),
                            primaryNumber = primaryNumber.trim(),
                            primaryLabel = primaryLabel,
                            secondaryNumber = secondaryNumber.trim(),
                            email = email.trim(),
                            note = note.trim(),
                            photoBytes = pickedPhotoBytes,
                            target = selectedTarget,
                            isFavorite = isFavorite
                        )
                    )
                },
                enabled = primaryNumber.isNotBlank(),
                shape = RoundedCornerShape(50),
                contentPadding = PaddingValues(horizontal = 22.dp, vertical = 10.dp),
                modifier = Modifier
                    .padding(end = 8.dp)
                    .heightIn(min = 44.dp)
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
                    StorageAccountMonogramBadge(target = selectedTarget)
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

            OutlinedTextField(
                value = primaryNumber,
                onValueChange = { primaryNumber = it },
                label = { Text("Phone ($primaryLabel)") },
                leadingIcon = {
                    CountryCodeLeadingPicker(
                        phoneNumber = primaryNumber,
                        onSelectDialCode = { code ->
                            primaryNumber = applyCountryDialCode(primaryNumber, code)
                        }
                    )
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                singleLine = true,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("contact_phone_input")
            )
            Spacer(modifier = Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(labels) { label ->
                    FilterChip(
                        selected = primaryLabel == label,
                        onClick = { primaryLabel = label },
                        label = { Text(label) },
                        shape = RoundedCornerShape(50)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (selectedTarget !is ContactStorageTarget.VoipVirtual && selectedTarget !is ContactStorageTarget.SimCard) {
                OutlinedTextField(
                    value = secondaryNumber,
                    onValueChange = { secondaryNumber = it },
                    label = { Text("Second number (optional)") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Phone,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(14.dp))
            }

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
