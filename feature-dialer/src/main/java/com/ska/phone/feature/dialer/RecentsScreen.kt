package com.ska.phone.feature.dialer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Report
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.StarOutline
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.WifiCalling3
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ska.phone.core.telecom.CallDirection
import com.ska.phone.core.telecom.CallLogEntry
import com.ska.phone.core.telecom.ContactStorageTarget
import com.ska.phone.core.telecom.DeviceContact
import com.ska.phone.core.telecom.LabeledPhoneNumber
import com.ska.phone.core.telecom.normalizePhoneNumber
import com.ska.phone.core.telecom.phoneNumbersMatch
import com.ska.phone.core.webrtc.CallRecordingEntity
import com.ska.phone.core.webrtc.CallRecordingPlaybackState
import com.ska.phone.core.telecom.safePositiveHashIndex
import kotlin.math.abs

private val BusinessCategories = listOf(
    "Delivery",
    "Bank / Finance",
    "Shopping",
    "Food",
    "Telecom",
    "Support",
    "Other"
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RecentsScreen(
    state: DialerUiState,
    emptyIllustrationRes: Int,
    onSearchChange: (String) -> Unit,
    onSelectFilter: (RecentsFilter) -> Unit,
    onSimCall: (String, Int?) -> Unit,
    onVoipCall: (String) -> Unit,
    onVideoCall: (String) -> Unit,
    onMessage: (String) -> Unit,
    onEditNumberBeforeCall: (String) -> Unit = {},
    onAddContact: (String) -> Unit,
    onOpenContact: (CallLogEntry) -> Unit = {},
    onOpenFavoriteContact: (DeviceContact) -> Unit = {},
    onToggleFavorite: (DeviceContact) -> Unit = {},
    onSetFavorite: (DeviceContact, Boolean) -> Unit = { contact, _ -> onToggleFavorite(contact) },
    onSaveNote: (String, String) -> Unit,
    onSaveCallerFeedback: (number: String, displayName: String, type: String, category: String, label: String, alsoBlock: Boolean) -> Unit,
    onClearCallerFeedback: (String) -> Unit,
    onToggleBlock: (String, String) -> Unit,
    onDeleteEntry: (CallLogEntry) -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenSettings: () -> Unit,
    onClearCallHistory: () -> Unit,
    onOpenHelpFeedback: () -> Unit,
    onMessageToast: (String) -> Unit,
    recordingPlaybackState: CallRecordingPlaybackState = CallRecordingPlaybackState(),
    onToggleRecordingPlayback: (CallRecordingEntity) -> Unit = {},
    onSeekRecording: (String, Int) -> Unit = { _, _ -> },
    onDeleteRecording: (CallRecordingEntity) -> Unit = {},
    createRecordingShareIntent: (CallRecordingEntity) -> Intent? = { null },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var expandedId by remember { mutableStateOf<String?>(null) }
    var noteTarget by remember { mutableStateOf<CallLogEntry?>(null) }
    var noteText by remember { mutableStateOf("") }
    var feedbackTarget by remember { mutableStateOf<CallLogEntry?>(null) }
    var feedbackInitialType by remember { mutableStateOf("BUSINESS") }
    var deleteConfirmTarget by remember { mutableStateOf<CallLogEntry?>(null) }
    var deleteRecordingTarget by remember { mutableStateOf<CallRecordingEntity?>(null) }
    var isFavouritesExpanded by remember { mutableStateOf(true) }
    var selectedFavourite by remember { mutableStateOf<DeviceContact?>(null) }
    var showAddFavouriteSheet by remember { mutableStateOf(false) }

    val favourites = remember(state.contacts, state.favoriteNumbers, state.callLog) {
        val result = mutableListOf<DeviceContact>()
        val seenIds = mutableSetOf<String>()

        fun alreadyContainsNumber(candidateNumber: String): Boolean {
            return candidateNumber.isNotBlank() && result.any { existing ->
                existing.numbers.any { phoneNumbersMatch(it.number, candidateNumber) }
            }
        }

        // Prefer saved contacts with photos first so duplicates collapse cleanly to 1 entry
        val savedFavs = state.contacts
            .filter { it.isFavorite }
            .sortedByDescending { !it.photoUri.isNullOrBlank() }

        savedFavs.forEach { contact ->
            val isDuplicateId = !seenIds.add(contact.id)
            val hasMatchingNumber = contact.numbers.any { alreadyContainsNumber(it.number) }
            if (!isDuplicateId && !hasMatchingNumber) {
                result.add(contact)
            }
        }

        state.favoriteNumbers.forEach { rawNum ->
            val cleaned = rawNum.trim()
            if (cleaned.isBlank() || alreadyContainsNumber(cleaned)) return@forEach
            // Skip numbers belonging to saved device contacts so system STARRED controls them cleanly
            val matchesSavedDevice = state.contacts.any { c ->
                c.isSaved &&
                    c.storageTarget !is ContactStorageTarget.VoipVirtual &&
                    c.numbers.any { phoneNumbersMatch(it.number, cleaned) }
            }
            if (matchesSavedDevice) return@forEach
            val matchedLog = state.callLog.firstOrNull { phoneNumbersMatch(it.number, cleaned) }
            val resolvedName = matchedLog?.name?.takeIf { it.isNotBlank() } ?: cleaned
            val syntheticId = "fav_unsaved:${normalizePhoneNumber(cleaned)}"
            if (seenIds.add(syntheticId)) {
                result.add(
                    DeviceContact(
                        id = syntheticId,
                        rawContactId = null,
                        firstName = "",
                        lastName = "",
                        displayName = resolvedName,
                        numbers = listOf(LabeledPhoneNumber(number = cleaned, label = "Mobile")),
                        photoUri = matchedLog?.photoUri,
                        isFavorite = true,
                        isSaved = false
                    )
                )
            }
        }
        result
    }

    val filtered = remember(state.callLog, state.recentsFilter, state.contactSearchQuery) {
        val byFilter = when (state.recentsFilter) {
            RecentsFilter.ALL -> state.callLog
            RecentsFilter.MISSED -> state.callLog.filter {
                it.direction == CallDirection.MISSED || it.direction == CallDirection.REJECTED
            }
            RecentsFilter.OUTGOING -> state.callLog.filter { it.direction == CallDirection.OUTGOING }
            RecentsFilter.INCOMING -> state.callLog.filter { it.direction == CallDirection.INCOMING }
            RecentsFilter.BLOCKED -> state.callLog.filter { it.direction == CallDirection.BLOCKED }
        }
        val query = state.contactSearchQuery.trim()
        if (query.isEmpty()) {
            byFilter
        } else {
            val digits = normalizePhoneNumber(query)
            byFilter.filter { entry ->
                entry.name.contains(query, ignoreCase = true) ||
                    entry.number.contains(query, ignoreCase = true) ||
                    (digits.isNotEmpty() && normalizePhoneNumber(entry.number).contains(digits))
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 680.dp)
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

        if (!state.hasReadCallLog) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(20.dp)
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Allow call log access",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = "See missed, incoming, and outgoing SIM calls here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Button(
                        onClick = onRequestPermissions,
                        modifier = Modifier.testTag("grant_call_log_button")
                    ) {
                        Text("Allow")
                    }
                }
            }
        }

        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(RecentsFilter.entries, key = { it.name }) { filter ->
                FilterChip(
                    selected = state.recentsFilter == filter,
                    onClick = { onSelectFilter(filter) },
                    label = { Text(filter.label) },
                    modifier = Modifier.testTag("recents_filter_${filter.name.lowercase()}")
                )
            }
        }

        val showFavouritesStrip = state.contactSearchQuery.isBlank()

        if (filtered.isEmpty()) {
            if (showFavouritesStrip) {
                RecentsFavouritesSection(
                    favourites = favourites,
                    expanded = isFavouritesExpanded,
                    onToggleExpand = { isFavouritesExpanded = !isFavouritesExpanded },
                    onTapFavourite = { selectedFavourite = it },
                    onRemoveFavourite = { onSetFavorite(it, false) },
                    onOpenContact = onOpenFavoriteContact,
                    onAddFavouriteClick = { showAddFavouriteSheet = true }
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Image(
                    painter = painterResource(id = emptyIllustrationRes),
                    contentDescription = "No recent calls",
                    modifier = Modifier.size(width = 210.dp, height = 158.dp),
                    contentScale = ContentScale.Fit
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = if (state.contactSearchQuery.isNotBlank()) {
                        "No matching calls"
                    } else if (state.recentsFilter == RecentsFilter.ALL) {
                        "No calls yet"
                    } else {
                        "No ${state.recentsFilter.label.lowercase()} calls yet"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Place a SIM call or VoIP Call from Keypad to see history here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (showFavouritesStrip) {
                    item(key = "favourites_strip", contentType = "favourites_strip") {
                        RecentsFavouritesSection(
                            favourites = favourites,
                            expanded = isFavouritesExpanded,
                            onToggleExpand = { isFavouritesExpanded = !isFavouritesExpanded },
                            onTapFavourite = { selectedFavourite = it },
                            onRemoveFavourite = { onSetFavorite(it, false) },
                            onOpenContact = onOpenFavoriteContact,
                            onAddFavouriteClick = { showAddFavouriteSheet = true }
                        )
                    }
                }
                items(filtered, key = { it.id }, contentType = { "recent_call" }) { entry ->
                    val norm = normalizePhoneNumber(entry.number)
                    val note = state.callNotes[norm]
                    val callerTag = state.callerTags[norm]
                    val isBlocked = state.blockedNumbers.contains(norm)
                    val isExpanded = expandedId == entry.id
                    val matchedRecording = remember(entry.id, entry.number, entry.timestampMillis, entry.durationSeconds, state.callRecordings) {
                        val windowMs = maxOf(entry.durationSeconds * 1000L, 120_000L) + 180_000L
                        state.callRecordings
                            .filter { rec ->
                                phoneNumbersMatch(rec.peerNumber, entry.number) &&
                                    abs(rec.timestampMillis - entry.timestampMillis) <= windowMs
                            }
                            .minByOrNull { abs(it.timestampMillis - entry.timestampMillis) }
                    }
                    val dismissState = rememberSwipeToDismissBoxState()
                    LaunchedEffect(dismissState.currentValue) {
                        if (dismissState.currentValue == SwipeToDismissBoxValue.EndToStart) {
                            deleteConfirmTarget = entry
                            dismissState.snapTo(SwipeToDismissBoxValue.Settled)
                        }
                    }

                    val showFeedbackPrompt = callerTag == null &&
                        !isBlocked &&
                        entry.number.isNotBlank() &&
                        safePositiveHashIndex(norm, 2) == 0
                    val promptIsSpam = abs(norm.hashCode()) % 4 == 2

                    SwipeToDismissBox(
                        state = dismissState,
                        enableDismissFromStartToEnd = false,
                        backgroundContent = {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(22.dp))
                                    .background(MaterialTheme.colorScheme.errorContainer)
                                    .padding(end = 20.dp),
                                contentAlignment = Alignment.CenterEnd
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Delete,
                                    contentDescription = "Delete call",
                                    tint = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    ) {
                        RecentCallCard(
                            entry = entry,
                            note = note,
                            callerTag = callerTag,
                            recording = matchedRecording,
                            recordingPlaybackState = recordingPlaybackState,
                            onToggleRecordingPlayback = { matchedRecording?.let(onToggleRecordingPlayback) },
                            onSeekRecording = { pos -> matchedRecording?.let { onSeekRecording(it.id, pos) } },
                            onShareRecording = {
                                matchedRecording?.let { rec ->
                                    val shareIntent = createRecordingShareIntent(rec)
                                    if (shareIntent != null) {
                                        runCatching {
                                            context.startActivity(Intent.createChooser(shareIntent, "Share call recording"))
                                        }.onFailure {
                                            onMessageToast("No app available to share audio")
                                        }
                                    } else {
                                        onMessageToast("Recording file not found")
                                    }
                                }
                            },
                            onDeleteRecording = { deleteRecordingTarget = matchedRecording },
                            showFeedbackPrompt = showFeedbackPrompt,
                            promptIsSpam = promptIsSpam,
                            isBlocked = isBlocked,
                            isExpanded = isExpanded,
                            onToggleExpand = { expandedId = if (isExpanded) null else entry.id },
                            onSimCall = { onSimCall(entry.number, state.selectedSimId) },
                            onVoipCall = { onVoipCall(entry.number) },
                            onVideoCall = { onVideoCall(entry.number) },
                            onMessage = { onMessage(entry.number) },
                            onCopyNumber = {
                                if (entry.number.isNotBlank()) {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    clipboard?.setPrimaryClip(ClipData.newPlainText("Phone number", entry.number))
                                    onMessageToast("Number copied")
                                }
                            },
                            onEditNumberBeforeCall = {
                                if (entry.number.isNotBlank()) {
                                    onEditNumberBeforeCall(entry.number)
                                }
                            },
                            onAddContact = { onAddContact(entry.number) },
                            onOpenContact = { onOpenContact(entry) },
                            onEditNote = {
                                noteText = note.orEmpty()
                                noteTarget = entry
                            },
                            onOpenFeedback = { suggestedType ->
                                feedbackInitialType = suggestedType
                                feedbackTarget = entry
                            },
                            onToggleBlock = { onToggleBlock(entry.number, entry.name) },
                            onRequestDelete = { deleteConfirmTarget = entry }
                        )
                    }
                }
            }
        }
    }

    feedbackTarget?.let { target ->
        val norm = normalizePhoneNumber(target.number)
        val existing = state.callerTags[norm]
        CallerFeedbackBottomSheet(
            entry = target,
            existingTag = existing,
            initialType = existing?.type ?: feedbackInitialType,
            onSave = { type, category, label, alsoBlock ->
                onSaveCallerFeedback(target.number, target.name, type, category, label, alsoBlock)
                feedbackTarget = null
            },
            onClear = {
                onClearCallerFeedback(target.number)
                feedbackTarget = null
            },
            onDismiss = { feedbackTarget = null }
        )
    }

    noteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { noteTarget = null },
            title = { Text("Call note for ${target.name}") },
            text = {
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text("Note") },
                    singleLine = false,
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    onSaveNote(target.number, noteText)
                    noteTarget = null
                }) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { noteTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    deleteConfirmTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteConfirmTarget = null },
            title = { Text("Delete call record?") },
            text = { Text("Remove this call with ${target.name} from your call history?") },
            confirmButton = {
                Button(
                    onClick = {
                        val toDelete = target
                        deleteConfirmTarget = null
                        onDeleteEntry(toDelete)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_delete_call_button")
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    deleteRecordingTarget?.let { rec ->
        AlertDialog(
            onDismissRequest = { deleteRecordingTarget = null },
            title = { Text("Delete call recording?") },
            text = { Text("Permanently remove the recording with ${rec.peerName.ifBlank { rec.peerNumber }}?") },
            confirmButton = {
                Button(
                    onClick = {
                        deleteRecordingTarget = null
                        onDeleteRecording(rec)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteRecordingTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    selectedFavourite?.let { fav ->
        val primaryNumber = fav.numbers.firstOrNull()?.number.orEmpty()
        ChooseHowToCallSheet(
            contact = fav,
            primaryNumber = primaryNumber,
            simLabel = state.simSlots.firstOrNull { it.subscriptionId == state.selectedSimId }?.shortLabel,
            onDismiss = { selectedFavourite = null },
            onSimCall = {
                selectedFavourite = null
                if (primaryNumber.isNotBlank()) onSimCall(primaryNumber, state.selectedSimId)
            },
            onVideoCall = {
                selectedFavourite = null
                if (primaryNumber.isNotBlank()) onVideoCall(primaryNumber)
            },
            onVoipCall = {
                selectedFavourite = null
                if (primaryNumber.isNotBlank()) onVoipCall(primaryNumber)
            },
            onMessage = {
                selectedFavourite = null
                if (primaryNumber.isNotBlank()) onMessage(primaryNumber)
            },
            onOpenContact = {
                selectedFavourite = null
                onOpenFavoriteContact(fav)
            }
        )
    }

    if (showAddFavouriteSheet) {
        val candidates = remember(state.contacts) {
            val result = mutableListOf<DeviceContact>()
            val seenIds = mutableSetOf<String>()
            state.contacts
                .filter { !it.isFavorite && it.numbers.isNotEmpty() }
                .sortedByDescending { !it.photoUri.isNullOrBlank() }
                .forEach { contact ->
                    val isDupId = !seenIds.add(contact.id)
                    val isDupNumber = contact.numbers.any { num ->
                        result.any { existing ->
                            existing.numbers.any { phoneNumbersMatch(it.number, num.number) }
                        }
                    }
                    if (!isDupId && !isDupNumber) {
                        result.add(contact)
                    }
                }
            result
        }
        AddFavouritePickerSheet(
            candidates = candidates,
            onDismiss = { showAddFavouriteSheet = false },
            onPickContact = { contact ->
                showAddFavouriteSheet = false
                onSetFavorite(contact, true)
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CallerFeedbackBottomSheet(
    entry: CallLogEntry,
    existingTag: CallerFeedbackTag?,
    initialType: String,
    onSave: (type: String, category: String, label: String, alsoBlock: Boolean) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    var selectedType by remember(entry.id, initialType) { mutableStateOf(initialType.uppercase()) }
    var selectedCategory by remember(entry.id, existingTag) { mutableStateOf(existingTag?.category.orEmpty()) }
    var labelText by remember(entry.id, existingTag) { mutableStateOf(existingTag?.label.orEmpty()) }
    var alsoBlock by remember(entry.id) { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp)
                .windowInsetsPadding(WindowInsets.navigationBars),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "About this caller",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = entry.name.ifBlank { entry.number },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedType == "BUSINESS",
                    onClick = { selectedType = "BUSINESS" },
                    leadingIcon = { Icon(Icons.Filled.Business, null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Business") },
                    modifier = Modifier.testTag("feedback_type_business")
                )
                FilterChip(
                    selected = selectedType == "SPAM",
                    onClick = { selectedType = "SPAM" },
                    leadingIcon = { Icon(Icons.Filled.Report, null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Spam") },
                    modifier = Modifier.testTag("feedback_type_spam")
                )
                FilterChip(
                    selected = selectedType == "PERSONAL",
                    onClick = { selectedType = "PERSONAL" },
                    leadingIcon = { Icon(Icons.Filled.Person, null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Personal") },
                    modifier = Modifier.testTag("feedback_type_personal")
                )
            }

            AnimatedVisibility(visible = selectedType == "BUSINESS") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "What kind of business?",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        BusinessCategories.forEach { category ->
                            FilterChip(
                                selected = selectedCategory == category,
                                onClick = {
                                    selectedCategory = if (selectedCategory == category) "" else category
                                },
                                label = { Text(category) }
                            )
                        }
                    }
                }
            }

            if (selectedType == "BUSINESS" || selectedType == "SPAM") {
                OutlinedTextField(
                    value = labelText,
                    onValueChange = { labelText = it },
                    label = {
                        Text(if (selectedType == "BUSINESS") "Business name (optional)" else "Reason (optional)")
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("feedback_label_input")
                )
            }

            if (selectedType == "SPAM") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { alsoBlock = !alsoBlock }
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = alsoBlock,
                        onCheckedChange = { alsoBlock = it }
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Also block this number",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (existingTag != null) {
                    TextButton(
                        onClick = onClear,
                        modifier = Modifier.testTag("feedback_clear_button")
                    ) {
                        Text("Remove tag")
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
                Button(
                    onClick = {
                        onSave(
                            selectedType,
                            if (selectedType == "BUSINESS") selectedCategory else "",
                            if (selectedType == "PERSONAL") "" else labelText,
                            alsoBlock
                        )
                    },
                    modifier = Modifier.testTag("feedback_save_button")
                ) {
                    Text("Save")
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecentCallCard(
    entry: CallLogEntry,
    note: String?,
    callerTag: CallerFeedbackTag?,
    recording: CallRecordingEntity?,
    recordingPlaybackState: CallRecordingPlaybackState,
    onToggleRecordingPlayback: () -> Unit,
    onSeekRecording: (Int) -> Unit,
    onShareRecording: () -> Unit,
    onDeleteRecording: () -> Unit,
    showFeedbackPrompt: Boolean,
    promptIsSpam: Boolean,
    isBlocked: Boolean,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onSimCall: () -> Unit,
    onVoipCall: () -> Unit,
    onVideoCall: () -> Unit,
    onMessage: () -> Unit,
    onCopyNumber: () -> Unit,
    onEditNumberBeforeCall: () -> Unit,
    onAddContact: () -> Unit,
    onOpenContact: () -> Unit,
    onEditNote: () -> Unit,
    onOpenFeedback: (String) -> Unit,
    onToggleBlock: () -> Unit,
    onRequestDelete: () -> Unit
) {
    var contextMenuExpanded by remember { mutableStateOf(false) }

    val directionIcon = when (entry.direction) {
        CallDirection.OUTGOING -> Icons.AutoMirrored.Filled.CallMade
        CallDirection.MISSED, CallDirection.REJECTED -> Icons.AutoMirrored.Filled.CallMissed
        CallDirection.BLOCKED -> Icons.Filled.Block
        CallDirection.INCOMING -> Icons.AutoMirrored.Filled.CallReceived
    }
    val directionColor = when (entry.direction) {
        CallDirection.MISSED, CallDirection.REJECTED, CallDirection.BLOCKED -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val isMarkedSpam = callerTag?.type?.equals("SPAM", ignoreCase = true) == true
    val badgeText = callerTag?.displayBadge()
    val timeLabel = remember(entry.timestampMillis) {
        DateUtils.getRelativeTimeSpanString(
            entry.timestampMillis,
            System.currentTimeMillis(),
            DateUtils.MINUTE_IN_MILLIS
        ).toString()
    }

    Box {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .combinedClickable(
                    onClick = onToggleExpand,
                    onLongClick = { contextMenuExpanded = true }
                ),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(22.dp)
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                ChannelPillBadge(
                    channel = entry.channel,
                    simLabel = entry.simLabel,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 8.dp, end = 12.dp)
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 8.dp, top = 24.dp, bottom = 10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onOpenContact)
                                .testTag("recent_avatar_${entry.id}"),
                            contentAlignment = Alignment.Center
                        ) {
                            AvatarCircle(name = entry.name, size = 44.dp, photoUri = entry.photoUri)
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = if (entry.direction == CallDirection.MISSED || isMarkedSpam) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = directionIcon,
                                contentDescription = entry.direction.name,
                                tint = directionColor,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "$timeLabel · ${formatDuration(entry.durationSeconds)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (recording != null) {
                                Icon(
                                    imageVector = Icons.Filled.Mic,
                                    contentDescription = "Has call recording",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                        if (!badgeText.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Surface(
                                onClick = { onOpenFeedback(callerTag.type) },
                                color = if (isMarkedSpam) {
                                    MaterialTheme.colorScheme.errorContainer
                                } else {
                                    MaterialTheme.colorScheme.secondaryContainer
                                },
                                shape = RoundedCornerShape(50)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isMarkedSpam) Icons.Filled.Report else Icons.Filled.Business,
                                        contentDescription = badgeText,
                                        tint = if (isMarkedSpam) {
                                            MaterialTheme.colorScheme.onErrorContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSecondaryContainer
                                        },
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = badgeText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isMarkedSpam) {
                                            MaterialTheme.colorScheme.onErrorContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSecondaryContainer
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        if (!note.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = note,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(
                        onClick = onVideoCall,
                        modifier = Modifier.testTag("recent_video_call_${entry.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Videocam,
                            contentDescription = "Video call ${entry.name}",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(
                        onClick = onSimCall,
                        modifier = Modifier.testTag("recent_voice_call_${entry.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Call,
                            contentDescription = "Call ${entry.name}",
                            tint = MaterialTheme.colorScheme.secondary
                        )
                    }
                }

                if (showFeedbackPrompt && !isExpanded) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 56.dp, top = 2.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(50))
                                .clickable { onOpenFeedback(if (promptIsSpam) "SPAM" else "BUSINESS") }
                                .testTag("recent_feedback_prompt_${entry.id}"),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Feedback,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = if (promptIsSpam) "Is this spam?" else "Was this a business?",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }

                AnimatedVisibility(visible = isExpanded) {
                    Column(modifier = Modifier.padding(top = 12.dp)) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        if (recording != null) {
                            Spacer(modifier = Modifier.height(10.dp))
                            InlineRecordingPlayerCard(
                                recording = recording,
                                playbackState = recordingPlaybackState,
                                onTogglePlay = onToggleRecordingPlayback,
                                onSeek = onSeekRecording,
                                onShare = onShareRecording,
                                onDelete = onDeleteRecording
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item {
                                QuickActionPill(Icons.Filled.WifiCalling3, "VoIP Call", onVoipCall)
                            }
                            item {
                                QuickActionPill(Icons.Filled.Videocam, "Video", onVideoCall)
                            }
                            item {
                                QuickActionPill(Icons.AutoMirrored.Filled.Message, "Message", onMessage)
                            }
                            item {
                                QuickActionPill(Icons.Filled.PersonAdd, "Save", onAddContact)
                            }
                            item {
                                QuickActionPill(
                                    Icons.Outlined.Feedback,
                                    if (callerTag == null) "Caller info" else "Edit tag",
                                    { onOpenFeedback(callerTag?.type ?: "BUSINESS") }
                                )
                            }
                            item {
                                QuickActionPill(Icons.Filled.EditNote, "Note", onEditNote)
                            }
                            item {
                                QuickActionPill(Icons.Filled.Block, if (isBlocked) "Unblock" else "Block", onToggleBlock)
                            }
                            item {
                                QuickActionPill(Icons.Filled.Delete, "Delete", onRequestDelete)
                            }
                        }
                    }
                }
            }
            }
        }

        DropdownMenu(
            expanded = contextMenuExpanded,
            onDismissRequest = { contextMenuExpanded = false }
        ) {
            DropdownMenuItem(
                text = { Text("Call") },
                leadingIcon = { Icon(Icons.Filled.Call, null) },
                onClick = {
                    contextMenuExpanded = false
                    onSimCall()
                }
            )
            DropdownMenuItem(
                text = { Text("Video call") },
                leadingIcon = { Icon(Icons.Filled.Videocam, null) },
                onClick = {
                    contextMenuExpanded = false
                    onVideoCall()
                }
            )
            DropdownMenuItem(
                text = { Text("VoIP Call") },
                leadingIcon = { Icon(Icons.Filled.WifiCalling3, null) },
                onClick = {
                    contextMenuExpanded = false
                    onVoipCall()
                }
            )
            DropdownMenuItem(
                text = { Text("Message") },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.Message, null) },
                onClick = {
                    contextMenuExpanded = false
                    onMessage()
                }
            )
            DropdownMenuItem(
                text = { Text("Copy number") },
                leadingIcon = { Icon(Icons.Filled.ContentCopy, null) },
                modifier = Modifier.testTag("recent_menu_copy_number"),
                onClick = {
                    contextMenuExpanded = false
                    onCopyNumber()
                }
            )
            DropdownMenuItem(
                text = { Text("Edit number before call") },
                leadingIcon = { Icon(Icons.Filled.Dialpad, null) },
                modifier = Modifier.testTag("recent_menu_edit_number"),
                onClick = {
                    contextMenuExpanded = false
                    onEditNumberBeforeCall()
                }
            )
            DropdownMenuItem(
                text = { Text(if (callerTag == null) "Business / spam info" else "Edit caller tag") },
                leadingIcon = { Icon(Icons.Outlined.Feedback, null) },
                onClick = {
                    contextMenuExpanded = false
                    onOpenFeedback(callerTag?.type ?: "BUSINESS")
                }
            )
            DropdownMenuItem(
                text = { Text(if (isBlocked) "Unblock" else "Block") },
                leadingIcon = { Icon(Icons.Filled.Block, null) },
                onClick = {
                    contextMenuExpanded = false
                    onToggleBlock()
                }
            )
            DropdownMenuItem(
                text = { Text("Delete") },
                leadingIcon = { Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error) },
                onClick = {
                    contextMenuExpanded = false
                    onRequestDelete()
                }
            )
        }
    }
}

@Composable
private fun QuickActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(50),
        modifier = Modifier.heightIn(min = 48.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurface)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun InlineRecordingPlayerCard(
    recording: CallRecordingEntity,
    playbackState: CallRecordingPlaybackState,
    onTogglePlay: () -> Unit,
    onSeek: (Int) -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    val isActive = playbackState.activeId == recording.id
    val isPlaying = isActive && playbackState.isPlaying
    val durationMs = if (isActive && playbackState.durationMillis > 0) {
        playbackState.durationMillis
    } else {
        recording.durationSeconds * 1000
    }
    val positionMs = if (isActive) playbackState.positionMillis.coerceIn(0, durationMs.coerceAtLeast(1)) else 0

    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("recent_recording_player_${recording.id}")
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                IconButton(
                    onClick = onTogglePlay,
                    modifier = Modifier.testTag("recent_recording_play_${recording.id}")
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Pause recording" else "Play recording",
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (recording.isTwoWay) "Recorded call · 2-way" else "Recorded call",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = "${formatMillis(positionMs)} / ${formatMillis(durationMs)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                    )
                }
                IconButton(
                    onClick = onShare,
                    modifier = Modifier.testTag("recent_recording_share_${recording.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Share,
                        contentDescription = "Share recording",
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("recent_recording_delete_${recording.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "Delete recording",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
            Slider(
                value = if (durationMs > 0) positionMs.toFloat() else 0f,
                onValueChange = { newPos ->
                    if (isActive) onSeek(newPos.toInt())
                },
                valueRange = 0f..durationMs.coerceAtLeast(1).toFloat(),
                enabled = isActive,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
            )
        }
    }
}

private fun formatMillis(millis: Int): String {
    val totalSec = (millis / 1000).coerceAtLeast(0)
    val mins = totalSec / 60
    val secs = totalSec % 60
    return "%d:%02d".format(mins, secs)
}

private fun formatDuration(seconds: Long): String {
    if (seconds <= 0L) return "0s"
    val mins = seconds / 60
    val secs = seconds % 60
    return if (mins > 0) "${mins}m ${secs}s" else "${secs}s"
}
