package com.ska.phone.feature.dialer

import android.content.ClipData
import android.content.ClipboardManager
import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.WifiCalling3
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ska.phone.core.telecom.DeviceContact
import com.ska.phone.core.telecom.SmartMessageParser
import com.ska.phone.core.telecom.normalizePhoneNumber
import com.ska.phone.core.webrtc.IndianVirtualNumberGenerator
import kotlinx.coroutines.awaitCancellation

private data class KeypadKey(val digit: String, val letters: String)

private val KeypadRows = listOf(
    listOf(KeypadKey("1", ""), KeypadKey("2", "ABC"), KeypadKey("3", "DEF")),
    listOf(KeypadKey("4", "GHI"), KeypadKey("5", "JKL"), KeypadKey("6", "MNO")),
    listOf(KeypadKey("7", "PQRS"), KeypadKey("8", "TUV"), KeypadKey("9", "WXYZ")),
    listOf(KeypadKey("*", ""), KeypadKey("0", "+"), KeypadKey("#", ""))
)

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun KeypadScreen(
    state: DialerUiState,
    onSearchChange: (String) -> Unit,
    onDigit: (String) -> Unit,
    onSetDialNumber: (String) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    onSelectSim: (Int) -> Unit,
    onSimCall: (String, Int?) -> Unit,
    onVoipCall: (String) -> Unit,
    onVideoCall: (String) -> Unit,
    onAddContact: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onClearCallHistory: () -> Unit,
    onOpenHelpFeedback: () -> Unit,
    onMessageToast: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = remember(context) { context.getSystemService(ClipboardManager::class.java) }
    val haptics = LocalHapticFeedback.current
    var showClipboardMenu by remember { mutableStateOf(false) }
    var showPauseWaitMenu by remember { mutableStateOf(false) }
    var clipboardDialable by remember { mutableStateOf("") }
    var dialSelection by remember { mutableStateOf(TextRange(state.dialNumber.length)) }
    val noSoftKeyboardInterceptor = remember {
        PlatformTextInputInterceptor { _, _ -> awaitCancellation() }
    }
    LaunchedEffect(state.dialNumber) {
        val len = state.dialNumber.length
        if (dialSelection.start > len || dialSelection.end > len || len == 0) {
            dialSelection = TextRange(len)
        }
    }
    val insertAtCursor: (String) -> Unit = { inserted ->
        val current = state.dialNumber
        val start = dialSelection.min.coerceIn(0, current.length)
        val end = dialSelection.max.coerceIn(0, current.length)
        val updated = current.substring(0, start) + inserted + current.substring(end)
        dialSelection = TextRange(start + inserted.length)
        onSetDialNumber(updated)
    }
    val deleteAtCursor: () -> Unit = {
        val current = state.dialNumber
        val start = dialSelection.min.coerceIn(0, current.length)
        val end = dialSelection.max.coerceIn(0, current.length)
        when {
            start != end -> {
                val updated = current.substring(0, start) + current.substring(end)
                dialSelection = TextRange(start)
                onSetDialNumber(updated)
            }
            start > 0 -> {
                val updated = current.substring(0, start - 1) + current.substring(start)
                dialSelection = TextRange(start - 1)
                onSetDialNumber(updated)
            }
            current.isEmpty() -> onBackspace()
        }
    }
    val readClipboardDialable: () -> String = {
        val raw = clipboard?.primaryClip
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
            ?.coerceToText(context)
            ?.toString()
            .orEmpty()
        SmartMessageParser.extractDialableText(raw)
    }
    val toneGenerator = remember {
        try {
            ToneGenerator(AudioManager.STREAM_DTMF, 65)
        } catch (_: Exception) {
            null
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            try {
                toneGenerator?.release()
            } catch (_: Exception) {
            }
        }
    }

    val activeQuery = remember(state.dialNumber, state.contactSearchQuery) {
        state.contactSearchQuery.trim().ifEmpty { state.dialNumber.trim() }
    }
    val matches = remember(activeQuery, state.contacts) {
        if (activeQuery.isEmpty()) {
            emptyList()
        } else {
            val digits = normalizePhoneNumber(activeQuery)
            state.contacts.filter { contact ->
                contact.displayName.contains(activeQuery, ignoreCase = true) ||
                    (digits.isNotEmpty() && contact.numbers.any { normalizePhoneNumber(it.number).contains(digits) })
            }.take(5)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 560.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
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
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (state.virtualNumber.isNotBlank()) {
                    IndianVirtualNumberGenerator.formatDisplay(state.virtualNumber)
                } else {
                    "Phone"
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            SignalingStatusPill(status = state.signalingStatus)
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            if (matches.isNotEmpty()) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(matches, key = { it.id }) { contact ->
                        DialMatchRow(
                            contact = contact,
                            onSimCall = {
                                val num = contact.numbers.firstOrNull()?.number.orEmpty()
                                if (num.isNotBlank()) onSimCall(num, state.selectedSimId)
                            },
                            onVideoCall = {
                                val num = contact.numbers.firstOrNull()?.number.orEmpty()
                                if (num.isNotBlank()) onVideoCall(num)
                            },
                            onVoipCall = {
                                val num = contact.numbers.firstOrNull()?.number.orEmpty()
                                if (num.isNotBlank()) onVoipCall(num)
                            }
                        )
                    }
                }
            } else {
                androidx.compose.animation.AnimatedVisibility(visible = state.dialNumber.isNotEmpty()) {
                    Row(
                        modifier = Modifier.padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { onAddContact(state.dialNumber) }
                                .testTag("dialpad_create_contact_button"),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(50)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PersonAdd,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Create contact",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { onVideoCall(state.dialNumber) }
                                .testTag("dialpad_video_call_pill"),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(50)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Videocam,
                                    contentDescription = "Video call",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Video",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                }
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .padding(horizontal = 0.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box {
                        IconButton(
                            onClick = { showPauseWaitMenu = true },
                            modifier = Modifier.testTag("dialpad_more_options_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MoreVert,
                                contentDescription = "More dialpad options",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        DropdownMenu(
                            expanded = showPauseWaitMenu,
                            onDismissRequest = { showPauseWaitMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Add 2-sec pause (,)") },
                                enabled = state.dialNumber.isNotEmpty(),
                                modifier = Modifier.testTag("dialpad_add_pause_action"),
                                onClick = {
                                    showPauseWaitMenu = false
                                    if (state.callVibrationEnabled) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    insertAtCursor(",")
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Add wait (;)") },
                                enabled = state.dialNumber.isNotEmpty(),
                                modifier = Modifier.testTag("dialpad_add_wait_action"),
                                onClick = {
                                    showPauseWaitMenu = false
                                    if (state.callVibrationEnabled) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    insertAtCursor(";")
                                }
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(54.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .testTag("dialed_number_display"),
                        contentAlignment = Alignment.Center
                    ) {
                        val fieldStyle = MaterialTheme.typography.headlineMedium.copy(
                            fontSize = if (state.dialNumber.length > 13) 20.sp else 28.sp,
                            fontFeatureSettings = "tnum",
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val clampedSelection = TextRange(
                            dialSelection.start.coerceIn(0, state.dialNumber.length),
                            dialSelection.end.coerceIn(0, state.dialNumber.length)
                        )
                        val fieldValue = TextFieldValue(
                            text = state.dialNumber,
                            selection = clampedSelection
                        )
                        InterceptPlatformTextInput(interceptor = noSoftKeyboardInterceptor) {
                            BasicTextField(
                                value = fieldValue,
                                onValueChange = { updated ->
                                    val filteredText = updated.text.filter { ch ->
                                        ch.isDigit() || ch == '+' || ch == '*' || ch == '#' || ch == ',' || ch == ';'
                                    }
                                    if (filteredText != state.dialNumber) {
                                        dialSelection = TextRange(
                                            updated.selection.start.coerceIn(0, filteredText.length),
                                            updated.selection.end.coerceIn(0, filteredText.length)
                                        )
                                        onSetDialNumber(filteredText)
                                    } else {
                                        dialSelection = updated.selection
                                    }
                                },
                                singleLine = true,
                                textStyle = fieldStyle,
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp)
                                    .testTag("dialed_number_input"),
                                decorationBox = { innerTextField ->
                                    Box(
                                        modifier = Modifier.fillMaxWidth(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        innerTextField()
                                        if (state.dialNumber.isEmpty()) {
                                            Text(
                                                text = "Enter number",
                                                style = fieldStyle,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                                textAlign = TextAlign.Center,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .combinedClickable(
                                                        onClick = {},
                                                        onLongClick = {
                                                            if (state.callVibrationEnabled) {
                                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                            }
                                                            clipboardDialable = readClipboardDialable()
                                                            showClipboardMenu = true
                                                        }
                                                    )
                                            )
                                        }
                                    }
                                }
                            )
                        }
                        DropdownMenu(
                            expanded = showClipboardMenu,
                            onDismissRequest = { showClipboardMenu = false }
                        ) {
                            if (state.dialNumber.isNotEmpty()) {
                                DropdownMenuItem(
                                    text = { Text("Copy") },
                                    leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null) },
                                    modifier = Modifier.testTag("dialpad_copy_action"),
                                    onClick = {
                                        showClipboardMenu = false
                                        clipboard?.setPrimaryClip(ClipData.newPlainText("Phone number", state.dialNumber))
                                        onMessageToast("Number copied")
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Cut") },
                                    leadingIcon = { Icon(Icons.Filled.ContentCut, contentDescription = null) },
                                    modifier = Modifier.testTag("dialpad_cut_action"),
                                    onClick = {
                                        showClipboardMenu = false
                                        clipboard?.setPrimaryClip(ClipData.newPlainText("Phone number", state.dialNumber))
                                        dialSelection = TextRange(0)
                                        onClear()
                                        onMessageToast("Number cut")
                                    }
                                )
                                if (clipboardDialable.isNotEmpty()) {
                                    DropdownMenuItem(
                                        text = { Text("Paste") },
                                        leadingIcon = { Icon(Icons.Filled.ContentPaste, contentDescription = null) },
                                        modifier = Modifier.testTag("dialpad_paste_action"),
                                        onClick = {
                                            showClipboardMenu = false
                                            insertAtCursor(clipboardDialable)
                                            onMessageToast("Number pasted")
                                        }
                                    )
                                }
                            } else {
                                DropdownMenuItem(
                                    text = {
                                        Text(if (clipboardDialable.isNotEmpty()) "Paste" else "Paste (empty)")
                                    },
                                    enabled = clipboardDialable.isNotEmpty(),
                                    leadingIcon = { Icon(Icons.Filled.ContentPaste, contentDescription = null) },
                                    modifier = Modifier.testTag("dialpad_paste_action"),
                                    onClick = {
                                        showClipboardMenu = false
                                        if (clipboardDialable.isNotEmpty()) {
                                            dialSelection = TextRange(clipboardDialable.length)
                                            onSetDialNumber(clipboardDialable)
                                            onMessageToast("Number pasted")
                                        } else {
                                            onMessageToast("Nothing to paste")
                                        }
                                    }
                                )
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .combinedClickable(
                                role = Role.Button,
                                enabled = state.dialNumber.isNotEmpty(),
                                onClick = {
                                    if (state.callVibrationEnabled) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    deleteAtCursor()
                                },
                                onLongClick = {
                                    if (state.dialNumber.isNotEmpty()) {
                                        if (state.callVibrationEnabled) {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        }
                                        dialSelection = TextRange(0)
                                        onClear()
                                    }
                                }
                            )
                            .testTag("dialpad_backspace_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Backspace,
                            contentDescription = "Backspace. Hold to clear",
                            tint = if (state.dialNumber.isEmpty()) {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                KeypadRows.forEach { row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        row.forEach { key ->
                            DialKeyButton(
                                key = key,
                                onTap = {
                                    if (state.callVibrationEnabled) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    if (state.dialpadTonesEnabled) {
                                        playDigitTone(toneGenerator, key.digit)
                                    }
                                    insertAtCursor(key.digit)
                                },
                                onLongTap = if (key.digit == "0") {
                                    {
                                        if (state.callVibrationEnabled) {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        }
                                        insertAtCursor("+")
                                    }
                                } else {
                                    null
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = {
                            if (state.dialNumber.isNotBlank()) {
                                onSimCall(state.dialNumber, state.selectedSimId)
                            }
                        },
                        enabled = state.dialNumber.isNotBlank(),
                        modifier = Modifier
                            .weight(1f)
                            .height(54.dp)
                            .testTag("sim_call_button"),
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary
                        )
                    ) {
                        Icon(Icons.Filled.Call, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = state.simSlots.firstOrNull { it.subscriptionId == state.selectedSimId }?.shortLabel?.let { "Call ($it)" }
                                ?: "Call",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Button(
                        onClick = {
                            if (state.dialNumber.isNotBlank()) {
                                onVoipCall(state.dialNumber)
                            }
                        },
                        enabled = state.dialNumber.isNotBlank(),
                        modifier = Modifier
                            .weight(1f)
                            .height(54.dp)
                            .testTag("voip_call_button"),
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Icon(Icons.Filled.WifiCalling3, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("VoIP Call", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

private fun playDigitTone(generator: ToneGenerator?, digit: String) {
    val tone = when (digit) {
        "0" -> ToneGenerator.TONE_DTMF_0
        "1" -> ToneGenerator.TONE_DTMF_1
        "2" -> ToneGenerator.TONE_DTMF_2
        "3" -> ToneGenerator.TONE_DTMF_3
        "4" -> ToneGenerator.TONE_DTMF_4
        "5" -> ToneGenerator.TONE_DTMF_5
        "6" -> ToneGenerator.TONE_DTMF_6
        "7" -> ToneGenerator.TONE_DTMF_7
        "8" -> ToneGenerator.TONE_DTMF_8
        "9" -> ToneGenerator.TONE_DTMF_9
        "*" -> ToneGenerator.TONE_DTMF_S
        "#" -> ToneGenerator.TONE_DTMF_P
        else -> return
    }
    try {
        generator?.startTone(tone, 80)
    } catch (_: Exception) {
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DialKeyButton(
    key: KeypadKey,
    onTap: () -> Unit,
    onLongTap: (() -> Unit)?
) {
    Surface(
        modifier = Modifier
            .size(width = 96.dp, height = 60.dp)
            .clip(RoundedCornerShape(50))
            .combinedClickable(
                onClick = onTap,
                onLongClick = onLongTap
            )
            .testTag("dial_key_${key.digit}"),
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.65f),
        shape = RoundedCornerShape(50)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = key.digit,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = 24.sp
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
            if (key.letters.isNotEmpty()) {
                Text(
                    text = key.letters,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 9.sp,
                        letterSpacing = 1.2.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun DialMatchRow(
    contact: DeviceContact,
    onSimCall: () -> Unit,
    onVideoCall: () -> Unit,
    onVoipCall: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(20.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AvatarCircle(name = contact.displayName, size = 40.dp, photoUri = contact.photoUri)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = contact.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = contact.numbers.firstOrNull()?.number.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onVideoCall) {
                Icon(
                    imageVector = Icons.Filled.Videocam,
                    contentDescription = "Video call",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            IconButton(onClick = onSimCall) {
                Icon(
                    imageVector = Icons.Filled.Call,
                    contentDescription = "Call",
                    tint = MaterialTheme.colorScheme.secondary
                )
            }
            IconButton(onClick = onVoipCall) {
                Icon(
                    imageVector = Icons.Filled.WifiCalling3,
                    contentDescription = "VoIP Call",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
