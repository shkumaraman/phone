package com.ska.phone.feature.messages

import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import com.ska.phone.core.telecom.shouldUsePersonAvatar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ska.phone.core.telecom.ContactPhotoCache
import com.ska.phone.core.telecom.DeviceContact
import com.ska.phone.core.telecom.normalizePhoneNumber
import kotlinx.coroutines.delay
import com.ska.phone.core.telecom.safePositiveHashIndex

@Composable
fun NewChatScreen(
    contacts: List<DeviceContact>,
    onBack: () -> Unit,
    onSelectRecipient: (String) -> Unit,
    onCreateSpace: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val view = LocalView.current
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val imm = remember(context) { context.getSystemService(InputMethodManager::class.java) }

    var queryValue by remember { mutableStateOf(TextFieldValue("")) }
    var useDialpadKeyboard by remember { mutableStateOf(false) }
    var hasToggledKeyboard by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        delay(120L)
        runCatching { focusRequester.requestFocus() }
        keyboardController?.show()
    }

    LaunchedEffect(useDialpadKeyboard) {
        if (!hasToggledKeyboard) return@LaunchedEffect
        delay(40L)
        runCatching { focusRequester.requestFocus() }
        imm?.restartInput(view)
        keyboardController?.show()
    }

    val trimmed = queryValue.text.trim()
    val filtered = remember(contacts, trimmed) {
        if (trimmed.isEmpty()) {
            contacts
        } else {
            val normQuery = normalizePhoneNumber(trimmed)
            contacts.filter { contact ->
                contact.displayName.contains(trimmed, ignoreCase = true) ||
                    contact.numbers.any { num ->
                        num.number.contains(trimmed, ignoreCase = true) ||
                            (normQuery.isNotEmpty() && normalizePhoneNumber(num.number).contains(normQuery))
                    }
            }
        }
    }

    val showSendToRow = remember(trimmed, contacts) {
        if (trimmed.isEmpty()) return@remember false
        val hasPhoneChar = trimmed.any { it.isDigit() || it == '+' || it == '*' || it == '#' }
        if (!hasPhoneChar) return@remember false
        val normQuery = normalizePhoneNumber(trimmed)
        val exactMatch = contacts.any { contact ->
            contact.numbers.any { num ->
                val normNum = normalizePhoneNumber(num.number)
                num.number.trim() == trimmed || (normQuery.length >= 5 && normNum == normQuery)
            }
        }
        !exactMatch
    }

    val groupedContacts = remember(filtered) {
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
        buckets.entries.sortedWith(
            compareBy<Map.Entry<String, MutableList<DeviceContact>>> { it.key == "#" }
                .thenBy { it.key }
        ).map { it.key to it.value.toList() }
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
                modifier = Modifier.testTag("new_chat_back_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = "New chat",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onCreateSpace,
                modifier = Modifier.testTag("new_chat_create_space_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.GroupAdd,
                    contentDescription = "New Space",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(50)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "To:",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                key(useDialpadKeyboard) {
                    TextField(
                        value = queryValue,
                        onValueChange = { queryValue = it },
                        placeholder = {
                            Text(
                                text = "Name or phone number",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (useDialpadKeyboard) KeyboardType.Phone else KeyboardType.Text,
                            imeAction = ImeAction.Send
                        ),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                if (trimmed.isNotEmpty()) {
                                    val target = if (showSendToRow) {
                                        trimmed
                                    } else {
                                        filtered.firstOrNull()?.numbers?.firstOrNull()?.number ?: trimmed
                                    }
                                    onSelectRecipient(target)
                                }
                            }
                        ),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent
                        ),
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (queryValue.text.isNotEmpty()) {
                                    IconButton(
                                        onClick = { queryValue = TextFieldValue("") },
                                        modifier = Modifier.testTag("new_chat_clear_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = "Clear",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        hasToggledKeyboard = true
                                        useDialpadKeyboard = !useDialpadKeyboard
                                    },
                                    modifier = Modifier.testTag("new_chat_keyboard_toggle")
                                ) {
                                    Icon(
                                        imageVector = if (useDialpadKeyboard) Icons.Filled.Keyboard else Icons.Filled.Dialpad,
                                        contentDescription = if (useDialpadKeyboard) "Text keyboard" else "Number keypad",
                                        tint = if (useDialpadKeyboard) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(focusRequester)
                            .testTag("new_chat_recipient_input")
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)
        ) {
            if (showSendToRow) {
                item(key = "send_to_typed_number") {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .clickable { onSelectRecipient(trimmed) }
                            .testTag("send_to_new_number_card"),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(22.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PersonAdd,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Send to $trimmed",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Start a new SMS or SMSIP chat",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                )
                            }
                        }
                    }
                }
            }

            if (filtered.isEmpty() && !showSendToRow) {
                item(key = "empty_new_chat") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 56.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Chat,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = if (trimmed.isEmpty()) "No saved contacts" else "No matching contacts",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Enter a phone number above to start chatting.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                groupedContacts.forEach { (letter, group) ->
                    item(key = "new_chat_header_$letter", contentType = "header") {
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
                        key = { _, contact -> "nc_${contact.id}" },
                        contentType = { _, _ -> "contact" }
                    ) { index, contact ->
                        val primaryNumber = contact.numbers.firstOrNull()?.number.orEmpty()
                        val shape = newChatGroupedShape(index, group.size)
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = if (index < group.lastIndex) 2.dp else 0.dp)
                                .clip(shape)
                                .clickable {
                                    if (primaryNumber.isNotBlank()) {
                                        onSelectRecipient(primaryNumber)
                                    }
                                }
                                .testTag("new_chat_contact_${contact.id}"),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = shape
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RecipientAvatar(
                                    name = contact.displayName,
                                    photoUri = contact.photoUri
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = contact.displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = primaryNumber,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun newChatGroupedShape(index: Int, count: Int): RoundedCornerShape {
    return when {
        count <= 1 -> RoundedCornerShape(22.dp)
        index == 0 -> RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 6.dp, bottomEnd = 6.dp)
        index == count - 1 -> RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 22.dp, bottomEnd = 22.dp)
        else -> RoundedCornerShape(6.dp)
    }
}

private val NewChatAvatarPalette = listOf(
    Color(0xFF006B5E) to Color(0xFF9EF2E4),
    Color(0xFF2B5EA7) to Color(0xFFD3E3FD),
    Color(0xFF8C4A32) to Color(0xFFFFDBCF),
    Color(0xFF006A6A) to Color(0xFFA0F0F0),
    Color(0xFF8E24AA) to Color(0xFFF3D5FA),
    Color(0xFF7B5800) to Color(0xFFFFDF9B)
)

@Composable
internal fun RecipientAvatar(
    name: String,
    photoUri: String?,
    size: Dp = 44.dp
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

    val usePersonIcon = remember(name) { shouldUsePersonAvatar(name) }
    val (fg, bg) = if (usePersonIcon) {
        MaterialTheme.colorScheme.onSurfaceVariant to MaterialTheme.colorScheme.surfaceContainerHighest
    } else {
        NewChatAvatarPalette[safePositiveHashIndex(name, NewChatAvatarPalette.size)]
    }
    val initial = name.trim().firstOrNull()?.uppercase() ?: ""

    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(bg),
        contentAlignment = Alignment.Center
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded.asImageBitmap(),
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize()
            )
        } else if (usePersonIcon) {
            Icon(
                imageVector = Icons.Filled.Person,
                contentDescription = name.ifBlank { "Contact" },
                tint = fg,
                modifier = Modifier.size(size * 0.54f)
            )
        } else {
            Text(
                text = initial,
                style = if (size <= 40.dp) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = fg
            )
        }
    }
}
