package com.example

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.automirrored.outlined.Message
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.People
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.ska.phone.core.telecom.CallChannel
import com.ska.phone.core.telecom.CallPhase
import com.ska.phone.core.telecom.DeviceContact
import com.ska.phone.core.telecom.LabeledPhoneNumber
import com.ska.phone.core.telecom.findByPhoneNumber
import com.ska.phone.core.telecom.normalizePhoneNumber
import com.ska.phone.core.telecom.phoneNumbersMatch
import com.ska.phone.feature.dialer.ClearCallHistoryDialog
import com.ska.phone.feature.dialer.AddToContactsBottomSheet
import com.ska.phone.feature.dialer.ContactDetailScreen
import com.ska.phone.feature.dialer.ContactDraft
import com.ska.phone.feature.dialer.ContactsScreen
import com.ska.phone.feature.dialer.CreateEditContactScreen
import com.ska.phone.feature.dialer.DialerViewModel
import com.ska.phone.feature.dialer.HelpFeedbackSheet
import com.ska.phone.feature.dialer.KeypadScreen
import com.ska.phone.feature.dialer.RecentsScreen
import com.ska.phone.feature.dialer.SimCallFallbackSheet
import com.ska.phone.feature.messages.CreateSpaceScreen
import com.ska.phone.feature.messages.MessageThreadScreen
import com.ska.phone.feature.messages.MessagesInboxScreen
import com.ska.phone.feature.messages.MessagesViewModel
import com.ska.phone.feature.messages.NewChatScreen
import com.ska.phone.feature.messages.SpaceInfoScreen
import com.ska.phone.feature.messages.SpaceThreadScreen
import com.ska.phone.feature.messages.SpacesViewModel
import com.ska.phone.feature.settings.AdvancedSignalingScreen
import com.ska.phone.feature.settings.BlockedNumbersScreen
import com.ska.phone.feature.settings.CallRecordingSettingsScreen
import com.ska.phone.feature.settings.CallingAccountsScreen
import com.ska.phone.feature.settings.PermissionsManagerScreen
import com.ska.phone.feature.settings.SettingsScreen
import com.ska.phone.feature.settings.SettingsViewModel
import com.ska.phone.core.webrtc.LiveNotificationEvent
import com.ska.phone.feature.settings.SoundVibrationScreen
import com.ska.phone.feature.settings.VoicemailSettingsScreen
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable data object RouteKeypad
@Serializable data object RouteRecents
@Serializable data object RouteContacts
@Serializable data object RouteMessages
@Serializable data object RouteContactDetail
@Serializable data object RouteCreateEditContact
@Serializable data object RouteNewChat
@Serializable data object RouteMessageThread
@Serializable data object RouteCreateSpace
@Serializable data object RouteSpaceThread
@Serializable data object RouteSpaceInfo
@Serializable data object RouteSettings
@Serializable data object RouteCallingAccounts
@Serializable data object RouteSoundVibration
@Serializable data object RouteVoicemail
@Serializable data object RouteCallRecording
@Serializable data object RouteBlockedNumbers
@Serializable data object RoutePermissionsManager
@Serializable data object RouteAdvancedSignaling

private data class TopLevelDestination(
    val route: Any,
    val qualifiedName: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val TopDestinations = listOf(
    TopLevelDestination(RouteRecents, RouteRecents::class.qualifiedName.orEmpty(), "Recents", Icons.Filled.History, Icons.Outlined.History, "nav_recents"),
    TopLevelDestination(RouteKeypad, RouteKeypad::class.qualifiedName.orEmpty(), "Keypad", Icons.Filled.Dialpad, Icons.Outlined.Dialpad, "nav_keypad"),
    TopLevelDestination(RouteContacts, RouteContacts::class.qualifiedName.orEmpty(), "Contacts", Icons.Filled.People, Icons.Outlined.People, "nav_contacts"),
    TopLevelDestination(RouteMessages, RouteMessages::class.qualifiedName.orEmpty(), "Messages", Icons.AutoMirrored.Filled.Message, Icons.AutoMirrored.Outlined.Message, "nav_messages")
)

@Composable
fun PhoneAppScaffold(
    callViewModel: CallOrchestratorViewModel,
    initialDialNumber: String? = null,
    initialSmsAddress: String? = null,
    initialSmsPreferVoip: Boolean = false,
    initialSpaceId: String? = null,
    isInPipMode: Boolean = false,
    onEnterPip: () -> Boolean = { false }
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val dialerViewModel: DialerViewModel = hiltViewModel()
    val messagesViewModel: MessagesViewModel = hiltViewModel()
    val spacesViewModel: SpacesViewModel = hiltViewModel()
    val settingsViewModel: SettingsViewModel = hiltViewModel()

    val dialerState by dialerViewModel.uiState.collectAsStateWithLifecycle()
    val messagesState by messagesViewModel.uiState.collectAsStateWithLifecycle()
    val spaceState by spacesViewModel.uiState.collectAsStateWithLifecycle()
    val settingsState by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val activeCall by callViewModel.activeCall.collectAsStateWithLifecycle()
    val localVideoTrack by callViewModel.localVideoTrack.collectAsStateWithLifecycle()
    val remoteVideoTrack by callViewModel.remoteVideoTrack.collectAsStateWithLifecycle()
    val pendingFallback by callViewModel.pendingFallback.collectAsStateWithLifecycle()
    val pendingVoicemailPrompt by callViewModel.pendingVoicemailPrompt.collectAsStateWithLifecycle()
    val callVoicemailPlayback by callViewModel.voicemailPlaybackState.collectAsStateWithLifecycle()
    val settingsVoicemailPlayback by settingsViewModel.voicemailPlaybackState.collectAsStateWithLifecycle()
    val callRecordingState by callViewModel.recordingState.collectAsStateWithLifecycle()
    val recentsRecordingPlayback by dialerViewModel.recordingPlaybackState.collectAsStateWithLifecycle()
    val settingsRecordingPlayback by settingsViewModel.callRecordingPlaybackState.collectAsStateWithLifecycle()
    val contactDetailContext by dialerViewModel.contactDetailContext.collectAsStateWithLifecycle()
    val callFeedback by callViewModel.messageFeedback.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    var selectedContact by remember { mutableStateOf<DeviceContact?>(null) }
    var editingContact by remember { mutableStateOf<DeviceContact?>(null) }
    var prefillContactNumber by remember { mutableStateOf("") }
    var contactEditorDraft by remember { mutableStateOf<ContactDraft?>(null) }
    var showQuickAddSheet by remember { mutableStateOf(false) }
    var showClearHistoryDialog by remember { mutableStateOf(false) }
    var showHelpFeedbackSheet by remember { mutableStateOf(false) }
    var pendingVideoCallNumber by remember { mutableStateOf<String?>(null) }
    var pendingVideoToggleInCall by remember { mutableStateOf(false) }
    var isCallMinimized by remember { mutableStateOf(false) }
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }

    LaunchedEffect(activeCall.phase) {
        if (activeCall.phase == CallPhase.IDLE || activeCall.phase == CallPhase.ENDED || activeCall.phase == CallPhase.RINGING_INCOMING) {
            isCallMinimized = false
        }
    }

    LaunchedEffect(spaceState.toastMessage) {
        val msg = spaceState.toastMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            spacesViewModel.clearToast()
        }
    }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasCameraPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        dialerViewModel.refreshAll()
        messagesViewModel.refreshInbox()
        settingsViewModel.refreshSystemState()
        callViewModel.syncSimIdentities()
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        settingsViewModel.refreshSystemState()
        dialerViewModel.refreshAll()
        if (granted) {
            val number = pendingVideoCallNumber
            pendingVideoCallNumber = null
            if (number != null) {
                callViewModel.placeVoipCall(number, dialerState.selectedSimId, withVideo = true)
            } else if (pendingVideoToggleInCall) {
                pendingVideoToggleInCall = false
                callViewModel.toggleCamera()
            }
        } else {
            pendingVideoCallNumber = null
            pendingVideoToggleInCall = false
            coroutineScope.launch {
                snackbarHostState.showSnackbar("Camera permission is needed for video calling")
            }
        }
    }

    val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        settingsViewModel.refreshSystemState()
        dialerViewModel.refreshAll()
        if (granted) {
            callViewModel.toggleCallRecording()
        } else {
            coroutineScope.launch {
                snackbarHostState.showSnackbar("Microphone permission is needed to record calls")
            }
        }
    }

    val startVideoCall: (String) -> Unit = { number ->
        val hasCamera = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        hasCameraPermission = hasCamera
        when {
            !hasMic -> {
                permissionsLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA))
                coroutineScope.launch {
                    snackbarHostState.showSnackbar("Allow microphone and camera permissions for video calling")
                }
            }
            hasCamera -> {
                callViewModel.placeVoipCall(number, dialerState.selectedSimId, withVideo = true)
            }
            else -> {
                pendingVideoCallNumber = number
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
        }
    }

    val toastMessage: (String) -> Unit = { msg ->
        coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
    }

    LaunchedEffect(initialDialNumber) {
        if (!initialDialNumber.isNullOrBlank()) {
            dialerViewModel.setDialNumber(initialDialNumber)
            navController.navigate(RouteKeypad) { launchSingleTop = true }
        }
    }

    LaunchedEffect(initialSmsAddress, initialSmsPreferVoip) {
        if (!initialSmsAddress.isNullOrBlank()) {
            val channel = if (initialSmsPreferVoip) CallChannel.VOIP else CallChannel.SIM
            messagesViewModel.openThread(initialSmsAddress, channel)
            navController.navigate(RouteMessageThread) { launchSingleTop = true }
        }
    }

    LaunchedEffect(initialSpaceId) {
        if (!initialSpaceId.isNullOrBlank()) {
            spacesViewModel.openSpace(initialSpaceId)
            navController.navigate(RouteSpaceThread) { launchSingleTop = true }
        }
    }

    LaunchedEffect(Unit) {
        callViewModel.liveNotificationEvents.collect { event ->
            when (event) {
                is LiveNotificationEvent.ChatMessage -> {
                    MessageNotificationHelper.postChatMessage(
                        context = context,
                        fromNumber = event.fromNumber,
                        preview = event.preview,
                        rawBody = event.rawBody
                    )
                }
                is LiveNotificationEvent.SpaceMessage -> {
                    MessageNotificationHelper.postSpaceMessage(
                        context = context,
                        spaceId = event.spaceId,
                        spaceName = event.spaceName,
                        senderNumber = event.senderNumber,
                        senderName = event.senderName,
                        preview = event.preview
                    )
                }
            }
        }
    }

    LaunchedEffect(dialerState.statusMessage) {
        dialerState.statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            dialerViewModel.clearStatusMessage()
        }
    }
    LaunchedEffect(messagesState.statusMessage) {
        messagesState.statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            messagesViewModel.clearStatusMessage()
        }
    }
    LaunchedEffect(settingsState.statusMessage) {
        settingsState.statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            settingsViewModel.clearStatusMessage()
        }
    }
    LaunchedEffect(callFeedback) {
        callFeedback?.let {
            snackbarHostState.showSnackbar(it)
            callViewModel.clearFeedback()
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route.orEmpty()
    val isTopLevel = TopDestinations.any { currentRoute.contains(it.qualifiedName) } || currentRoute.isEmpty()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (isTopLevel && !useRail) {
                    NavigationBar {
                        TopDestinations.forEach { dest ->
                            val selected = currentRoute.contains(dest.qualifiedName)
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(dest.route) {
                                        popUpTo(RouteRecents) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
            ) {
                if (isTopLevel && useRail) {
                    NavigationRail {
                        TopDestinations.forEach { dest ->
                            val selected = currentRoute.contains(dest.qualifiedName)
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(dest.route) {
                                        popUpTo(RouteRecents) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag("rail_${dest.testTag}")
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = RouteRecents
                    ) {
                        composable<RouteKeypad> {
                            KeypadScreen(
                                state = dialerState,
                                onSearchChange = dialerViewModel::updateContactSearch,
                                onDigit = dialerViewModel::appendDigit,
                                onSetDialNumber = dialerViewModel::setDialNumber,
                                onInsertDialText = dialerViewModel::insertInDialNumber,
                                onDeleteAtCursor = dialerViewModel::deleteAtDialCursor,
                                onUpdateDialField = dialerViewModel::updateDialField,
                                onUpdateDialSelection = dialerViewModel::updateDialSelection,
                                onBackspace = dialerViewModel::backspace,
                                onClear = dialerViewModel::clearDialNumber,
                                onSelectSim = dialerViewModel::selectSim,
                                onSimCall = { number, simId -> callViewModel.placeSimCall(number, simId) },
                                onVoipCall = { number -> callViewModel.placeVoipCall(number, dialerState.selectedSimId) },
                                onVideoCall = startVideoCall,
                                onAddContact = { number ->
                                    editingContact = null
                                    contactEditorDraft = null
                                    prefillContactNumber = number
                                    showQuickAddSheet = true
                                },
                                onOpenSettings = {
                                    settingsViewModel.refreshSystemState()
                                    navController.navigate(RouteSettings)
                                },
                                onClearCallHistory = { showClearHistoryDialog = true },
                                onOpenHelpFeedback = {
                                    dialerViewModel.refreshAll()
                                    showHelpFeedbackSheet = true
                                },
                                onMessageToast = toastMessage
                            )
                        }

                        composable<RouteRecents> {
                            RecentsScreen(
                                state = dialerState,
                                emptyIllustrationRes = R.drawable.ic_empty_calls,
                                onSearchChange = dialerViewModel::updateContactSearch,
                                onSelectFilter = dialerViewModel::selectRecentsFilter,
                                onSimCall = { number, simId -> callViewModel.placeSimCall(number, simId) },
                                onVoipCall = { number -> callViewModel.placeVoipCall(number, dialerState.selectedSimId) },
                                onVideoCall = startVideoCall,
                                onMessage = { number ->
                                    messagesViewModel.openThread(number)
                                    navController.navigate(RouteMessageThread)
                                },
                                onEditNumberBeforeCall = { number ->
                                    dialerViewModel.setDialNumber(number)
                                    navController.navigate(RouteKeypad) {
                                        popUpTo(RouteRecents) { saveState = true }
                                        launchSingleTop = true
                                    }
                                },
                                onAddContact = { number ->
                                    editingContact = null
                                    contactEditorDraft = null
                                    prefillContactNumber = number
                                    showQuickAddSheet = true
                                },
                                onOpenContact = { entry ->
                                    val saved = dialerState.contacts.findByPhoneNumber(entry.number)
                                    val target = saved ?: DeviceContact(
                                        id = "unsaved:${normalizePhoneNumber(entry.number)}",
                                        rawContactId = null,
                                        firstName = "",
                                        lastName = "",
                                        displayName = entry.name.ifBlank { entry.number },
                                        numbers = listOf(
                                            LabeledPhoneNumber(
                                                number = entry.number,
                                                label = if (entry.channel == CallChannel.VOIP) "VoIP" else "Mobile"
                                            )
                                        ),
                                        photoUri = entry.photoUri,
                                        isFavorite = dialerState.favoriteNumbers.any { phoneNumbersMatch(it, entry.number) },
                                        isSaved = false
                                    )
                                    selectedContact = target
                                    navController.navigate(RouteContactDetail)
                                },
                                onOpenFavoriteContact = { contact ->
                                    selectedContact = contact
                                    navController.navigate(RouteContactDetail)
                                },
                                onToggleFavorite = dialerViewModel::toggleFavorite,
                                onSetFavorite = dialerViewModel::setFavorite,
                                onSaveNote = dialerViewModel::saveCallNote,
                                onSaveCallerFeedback = dialerViewModel::saveCallerFeedback,
                                onClearCallerFeedback = dialerViewModel::clearCallerFeedback,
                                onToggleBlock = dialerViewModel::toggleBlock,
                                onDeleteEntry = dialerViewModel::deleteCallEntry,
                                onRequestPermissions = { permissionsLauncher.launch(dialerViewModel.requiredPermissions()) },
                                onOpenSettings = {
                                    settingsViewModel.refreshSystemState()
                                    navController.navigate(RouteSettings)
                                },
                                onClearCallHistory = { showClearHistoryDialog = true },
                                onOpenHelpFeedback = {
                                    dialerViewModel.refreshAll()
                                    showHelpFeedbackSheet = true
                                },
                                onMessageToast = toastMessage,
                                recordingPlaybackState = recentsRecordingPlayback,
                                onToggleRecordingPlayback = dialerViewModel::toggleRecordingPlayback,
                                onSeekRecording = dialerViewModel::seekRecording,
                                onDeleteRecording = dialerViewModel::deleteRecording,
                                createRecordingShareIntent = dialerViewModel::createRecordingShareIntent
                            )
                        }

                        composable<RouteContacts> {
                            ContactsScreen(
                                state = dialerState,
                                emptyIllustrationRes = R.drawable.ic_empty_contacts,
                                onSearchChange = dialerViewModel::updateContactSearch,
                                onSelectAccountFilter = dialerViewModel::selectContactAccountFilter,
                                onImportVCard = dialerViewModel::prepareVCardImport,
                                onDismissImport = dialerViewModel::dismissPendingImport,
                                onConfirmImport = dialerViewModel::confirmImportContacts,
                                onExportVCard = dialerViewModel::exportContactsToVCard,
                                onBulkCopyMove = dialerViewModel::copyOrMoveBulkContacts,
                                onCleanDuplicateGroup = dialerViewModel::cleanDuplicateGroup,
                                onCleanAllDuplicates = dialerViewModel::cleanAllDuplicates,
                                onContactClick = { contact ->
                                    selectedContact = contact
                                    navController.navigate(RouteContactDetail)
                                },
                                onAddContact = {
                                    editingContact = null
                                    contactEditorDraft = null
                                    prefillContactNumber = ""
                                    showQuickAddSheet = true
                                },
                                onRequestPermissions = { permissionsLauncher.launch(dialerViewModel.requiredPermissions()) },
                                onOpenSettings = {
                                    settingsViewModel.refreshSystemState()
                                    navController.navigate(RouteSettings)
                                },
                                onClearCallHistory = { showClearHistoryDialog = true },
                                onOpenHelpFeedback = {
                                    dialerViewModel.refreshAll()
                                    showHelpFeedbackSheet = true
                                },
                                onMessageToast = toastMessage,
                                onMessageSelf = { ownNumber ->
                                    messagesViewModel.openThread(ownNumber, CallChannel.VOIP)
                                    navController.navigate(RouteMessageThread)
                                }
                            )
                        }

                        composable<RouteContactDetail> {
                            val current = selectedContact?.let { sel ->
                                val matchedSaved = if (sel.isSaved) {
                                    dialerState.contacts.firstOrNull { it.id == sel.id }
                                } else {
                                    sel.numbers.firstOrNull()?.number?.let { num ->
                                        dialerState.contacts.findByPhoneNumber(num)
                                    }
                                }
                                matchedSaved ?: sel.copy(
                                    isFavorite = sel.numbers.any { num ->
                                        dialerState.favoriteNumbers.any { fav -> phoneNumbersMatch(fav, num.number) }
                                    }
                                )
                            }
                            if (current != null) {
                                val primaryNum = current.numbers.firstOrNull()?.number.orEmpty()
                                val isBlocked = dialerState.blockedNumbers.contains(normalizePhoneNumber(primaryNum))
                                LaunchedEffect(current.id, primaryNum, current.isSaved, dialerState.hasReadContacts) {
                                    dialerViewModel.loadContactDetailContext(current)
                                }
                                ContactDetailScreen(
                                    contact = current,
                                    isBlocked = isBlocked,
                                    selectedSimId = dialerState.selectedSimId,
                                    storageTargets = dialerState.storageTargets,
                                    callHistory = dialerState.callLog,
                                    recordings = dialerState.callRecordings,
                                    detailContext = contactDetailContext,
                                    recordingPlaybackState = recentsRecordingPlayback,
                                    onBack = { navController.popBackStack() },
                                    onToggleFavorite = { dialerViewModel.toggleFavorite(current) },
                                    onEdit = {
                                        editingContact = current
                                        contactEditorDraft = null
                                        prefillContactNumber = ""
                                        navController.navigate(RouteCreateEditContact)
                                    },
                                    onSaveUnsavedContact = {
                                        editingContact = null
                                        contactEditorDraft = null
                                        prefillContactNumber = primaryNum
                                        showQuickAddSheet = true
                                    },
                                    onDelete = {
                                        dialerViewModel.deleteContact(current) {
                                            navController.popBackStack()
                                        }
                                    },
                                    onCopyMove = { destination, move ->
                                        dialerViewModel.copyOrMoveSingleContact(current, destination, move) { ok ->
                                            if (ok && move) {
                                                navController.popBackStack()
                                            }
                                        }
                                    },
                                    onToggleBlock = {
                                        if (primaryNum.isNotBlank()) {
                                            dialerViewModel.toggleBlock(primaryNum, current.displayName)
                                        }
                                    },
                                    onSimCall = { number, simId -> callViewModel.placeSimCall(number, simId) },
                                    onVoipCall = { number -> callViewModel.placeVoipCall(number, dialerState.selectedSimId) },
                                    onVideoCall = startVideoCall,
                                    onMessage = { number ->
                                        messagesViewModel.openThread(number)
                                        navController.navigate(RouteMessageThread)
                                    },
                                    onRequestSmsPermission = {
                                        permissionsLauncher.launch(arrayOf(Manifest.permission.READ_SMS))
                                    },
                                    onToggleRecordingPlayback = dialerViewModel::toggleRecordingPlayback,
                                    onSeekRecording = dialerViewModel::seekRecording,
                                    onDeleteRecording = dialerViewModel::deleteRecording,
                                    createRecordingShareIntent = dialerViewModel::createRecordingShareIntent,
                                    onSetDisappearingDuration = { duration ->
                                        if (primaryNum.isNotBlank()) {
                                            dialerViewModel.setContactDisappearingDuration(primaryNum, duration)
                                        }
                                    },
                                    onMessageToast = toastMessage
                                )
                            } else {
                                LaunchedEffect(Unit) { navController.popBackStack() }
                            }
                        }

                        composable<RouteCreateEditContact> {
                            CreateEditContactScreen(
                                initialContact = editingContact,
                                initialDraft = contactEditorDraft,
                                prefillNumber = prefillContactNumber,
                                storageTargets = dialerState.storageTargets,
                                hasWriteContacts = dialerState.hasWriteContacts,
                                onRequestWritePermission = {
                                    permissionsLauncher.launch(dialerViewModel.requiredPermissions())
                                },
                                onSave = { request ->
                                    dialerViewModel.saveContact(request) { ok, _ ->
                                        if (ok) {
                                            contactEditorDraft = null
                                            navController.popBackStack()
                                        }
                                    }
                                },
                                onCancel = {
                                    contactEditorDraft = null
                                    navController.popBackStack()
                                }
                            )
                        }

                        composable<RouteMessages> {
                            MessagesInboxScreen(
                                state = messagesState,
                                emptyIllustrationRes = R.drawable.ic_empty_messages,
                                onSearchChange = messagesViewModel::updateSearch,
                                onOpenThread = { address, channel ->
                                    messagesViewModel.openThread(address, channel)
                                    navController.navigate(RouteMessageThread)
                                },
                                onOpenSpace = { spaceId ->
                                    spacesViewModel.openSpace(spaceId)
                                    navController.navigate(RouteSpaceThread)
                                },
                                onStartChat = {
                                    messagesViewModel.refreshInbox()
                                    navController.navigate(RouteNewChat)
                                },
                                onDeleteThread = messagesViewModel::deleteThread,
                                onLeaveSpace = { spaceId -> spacesViewModel.leaveSpace(spaceId) },
                                onRequestPermissions = { permissionsLauncher.launch(dialerViewModel.requiredPermissions()) },
                                onOpenSettings = {
                                    settingsViewModel.refreshSystemState()
                                    navController.navigate(RouteSettings)
                                },
                                onSendScheduledNow = messagesViewModel::sendScheduledMessageNow,
                                onCancelScheduled = messagesViewModel::cancelScheduledMessage,
                                onRescheduleMessage = messagesViewModel::rescheduleMessage,
                                onDeleteScheduled = messagesViewModel::deleteScheduledMessage,
                                onVoiceUnavailable = toastMessage
                            )
                        }

                        composable<RouteNewChat> {
                            NewChatScreen(
                                contacts = messagesState.contacts,
                                onBack = { navController.popBackStack() },
                                onSelectRecipient = { number ->
                                    messagesViewModel.openThread(number)
                                    navController.navigate(RouteMessageThread) {
                                        popUpTo(RouteNewChat) { inclusive = true }
                                    }
                                },
                                onCreateSpace = {
                                    navController.navigate(RouteCreateSpace)
                                }
                            )
                        }

                        composable<RouteCreateSpace> {
                            val combinedOwnNumbers = remember(spaceState.ownNumbers, messagesState.simSlots) {
                                spaceState.ownNumbers + messagesState.simSlots.map { it.number }.filter { it.isNotBlank() }
                            }
                            CreateSpaceScreen(
                                contacts = messagesState.contacts,
                                smsipStatuses = spaceState.smsipStatuses,
                                isBusy = spaceState.isBusy,
                                ownNumbers = combinedOwnNumbers,
                                onCheckSmsipStatus = spacesViewModel::checkSmsipStatus,
                                onCreateSpace = { name, description, members ->
                                    spacesViewModel.createSpace(name, description, members) {
                                        navController.navigate(RouteSpaceThread) {
                                            popUpTo(RouteNewChat) { inclusive = true }
                                        }
                                    }
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable<RouteSpaceThread> {
                            SpaceThreadScreen(
                                state = spaceState,
                                contacts = messagesState.contacts,
                                onBack = {
                                    spacesViewModel.closeSpace()
                                    navController.popBackStack()
                                },
                                onOpenInfo = { navController.navigate(RouteSpaceInfo) },
                                onSendMessage = spacesViewModel::sendMessage,
                                onAttachMedia = spacesViewModel::attachMedia,
                                onAttachFile = spacesViewModel::attachFile,
                                onStartVoiceRecording = spacesViewModel::startVoiceRecording,
                                onCancelVoiceRecording = spacesViewModel::cancelVoiceRecording,
                                onStopAndSendVoiceNote = spacesViewModel::stopAndSendVoiceNote,
                                onToggleVoicePlayback = spacesViewModel::toggleVoicePlayback,
                                onClearAttachment = spacesViewModel::clearAttachment,
                                onPinMessage = spacesViewModel::pinMessage,
                                onUnpinMessage = spacesViewModel::unpinMessage,
                                onDeleteForMe = spacesViewModel::deleteMessageForMe,
                                onDeleteForEveryone = spacesViewModel::deleteMessageForEveryone,
                                onDeleteMessages = spacesViewModel::deleteMessages,
                                availableThreads = messagesState.threads,
                                onForwardMessages = messagesViewModel::forwardMessages,
                                onToast = toastMessage,
                                onOpenSenderContact = { addr ->
                                    val saved = dialerState.contacts.findByPhoneNumber(addr)
                                    val target = saved ?: DeviceContact(
                                        id = "unsaved:${normalizePhoneNumber(addr)}",
                                        rawContactId = null,
                                        firstName = "",
                                        lastName = "",
                                        displayName = addr,
                                        numbers = listOf(LabeledPhoneNumber(number = addr, label = "Mobile")),
                                        isFavorite = dialerState.favoriteNumbers.any { phoneNumbersMatch(it, addr) },
                                        isSaved = false
                                    )
                                    selectedContact = target
                                    navController.navigate(RouteContactDetail)
                                }
                            )
                        }

                        composable<RouteSpaceInfo> {
                            val combinedOwnNumbers = remember(spaceState.ownNumbers, messagesState.simSlots) {
                                spaceState.ownNumbers + messagesState.simSlots.map { it.number }.filter { it.isNotBlank() }
                            }
                            SpaceInfoScreen(
                                state = spaceState,
                                contacts = messagesState.contacts,
                                ownNumbers = combinedOwnNumbers,
                                onBack = { navController.popBackStack() },
                                onUpdateInfo = spacesViewModel::updateSpaceInfo,
                                onToast = toastMessage,
                                onUpdateRules = spacesViewModel::updateSpaceRules,
                                onAddMembers = spacesViewModel::addMembers,
                                onRemoveMember = spacesViewModel::removeMember,
                                onBanMember = spacesViewModel::banMember,
                                onUnbanMember = spacesViewModel::unbanMember,
                                onMakeOrUpdateAdmin = { num, e, d, r, p, a, m ->
                                    spacesViewModel.updateMemberRole(
                                        memberNumber = num,
                                        role = com.ska.phone.core.webrtc.SpaceRole.ADMIN,
                                        adminCanEditInfo = e,
                                        adminCanDeleteMessages = d,
                                        adminCanRestrictMembers = r,
                                        adminCanPinMessages = p,
                                        adminCanAddMembers = a,
                                        adminCanManageRules = m
                                    )
                                },
                                onDismissAdmin = { num ->
                                    spacesViewModel.updateMemberRole(
                                        memberNumber = num,
                                        role = com.ska.phone.core.webrtc.SpaceRole.MEMBER
                                    )
                                },
                                onRestrictMember = { num, isRest, msg, media, links ->
                                    spacesViewModel.updateMemberRole(
                                        memberNumber = num,
                                        role = com.ska.phone.core.webrtc.SpaceRole.MEMBER,
                                        isRestricted = isRest,
                                        restrictedCanSendMessages = msg,
                                        restrictedCanSendMedia = media,
                                        restrictedCanSendLinks = links
                                    )
                                },
                                onTransferOwnership = spacesViewModel::transferOwnership,
                                onUnpinMessage = spacesViewModel::unpinMessage,
                                onLeaveSpace = {
                                    spacesViewModel.leaveSpace(spaceState.activeSpaceId) {
                                        navController.popBackStack(RouteMessages, inclusive = false)
                                    }
                                },
                                onCheckSmsipStatus = spacesViewModel::checkSmsipStatus,
                                onSimCall = { number -> callViewModel.placeSimCall(number, messagesState.selectedSimId) },
                                onVoipCall = { number -> callViewModel.placeVoipCall(number, messagesState.selectedSimId) },
                                onVideoCall = startVideoCall,
                                onMessageMember = { number ->
                                    spacesViewModel.closeSpace()
                                    messagesViewModel.openThread(number)
                                    navController.navigate(RouteMessageThread)
                                },
                                onViewContact = { addr ->
                                    val saved = dialerState.contacts.findByPhoneNumber(addr)
                                    val target = saved ?: DeviceContact(
                                        id = "unsaved:${normalizePhoneNumber(addr)}",
                                        rawContactId = null,
                                        firstName = "",
                                        lastName = "",
                                        displayName = addr,
                                        numbers = listOf(LabeledPhoneNumber(number = addr, label = "Mobile")),
                                        isFavorite = dialerState.favoriteNumbers.any { phoneNumbersMatch(it, addr) },
                                        isSaved = false
                                    )
                                    selectedContact = target
                                    navController.navigate(RouteContactDetail)
                                }
                            )
                        }

                        composable<RouteMessageThread> {
                            MessageThreadScreen(
                                state = messagesState,
                                onBack = {
                                    messagesViewModel.closeThread()
                                    navController.popBackStack()
                                },
                                onSelectChannel = messagesViewModel::selectComposerChannel,
                                onSelectSim = messagesViewModel::selectSim,
                                onAttachImage = messagesViewModel::attachImage,
                                onRemoveAttachment = messagesViewModel::clearAttachment,
                                onSend = messagesViewModel::sendMessage,
                                onDeleteMessage = messagesViewModel::deleteMessage,
                                onDeleteMessages = messagesViewModel::deleteMessages,
                                onForwardMessages = messagesViewModel::forwardMessages,
                                onCyclePhotoTimerMode = messagesViewModel::cyclePhotoTimerMode,
                                onSelectPhotoTimerMode = messagesViewModel::setPhotoTimerMode,
                                onConsumeTimedPhoto = messagesViewModel::consumeTimedPhoto,
                                onTextZoomScaleChanged = messagesViewModel::updateTextZoomScale,
                                onTextZoomScaleCommit = messagesViewModel::commitTextZoomScale,
                                onSimCall = { number, simId -> callViewModel.placeSimCall(number, simId) },
                                onVoipCall = { number -> callViewModel.placeVoipCall(number, messagesState.selectedSimId) },
                                onVideoCall = startVideoCall,
                                onFallbackUseSim = messagesViewModel::confirmFallbackUseSim,
                                onFallbackQueue = messagesViewModel::confirmFallbackQueueVoip,
                                onFallbackDismiss = messagesViewModel::dismissFallback,
                                onCreateMmsFallbackIntent = messagesViewModel::createMmsFallbackIntent,
                                onSendMmsViaSmsip = messagesViewModel::sendMmsFallbackViaSmsip,
                                onDismissMmsFallback = messagesViewModel::dismissMmsFallback,
                                loadPreviewBitmap = messagesViewModel::loadPreviewBitmap,
                                onScheduleMessage = messagesViewModel::scheduleMessage,
                                onSendScheduledNow = messagesViewModel::sendScheduledMessageNow,
                                onCancelScheduled = messagesViewModel::cancelScheduledMessage,
                                onRescheduleMessage = messagesViewModel::rescheduleMessage,
                                onDeleteScheduled = messagesViewModel::deleteScheduledMessage,
                                onCopyMessage = toastMessage,
                                onAttachFile = messagesViewModel::attachFile,
                                onStartVoiceRecording = messagesViewModel::startVoiceRecording,
                                onCancelVoiceRecording = messagesViewModel::cancelVoiceRecording,
                                onStopAndSendVoiceNote = messagesViewModel::stopAndSendVoiceNote,
                                onToggleVoicePlayback = messagesViewModel::toggleVoicePlayback,
                                onOpenContact = {
                                    val addr = messagesState.activePeerAddress.trim()
                                    if (addr.isNotEmpty()) {
                                        val saved = dialerState.contacts.findByPhoneNumber(addr)
                                        val target = saved ?: DeviceContact(
                                            id = "unsaved:${normalizePhoneNumber(addr)}",
                                            rawContactId = null,
                                            firstName = "",
                                            lastName = "",
                                            displayName = messagesState.activePeerName.ifBlank { addr },
                                            numbers = listOf(
                                                LabeledPhoneNumber(
                                                    number = addr,
                                                    label = "Mobile"
                                                )
                                            ),
                                            photoUri = messagesState.activePeerPhotoUri,
                                            isFavorite = dialerState.favoriteNumbers.any { phoneNumbersMatch(it, addr) },
                                            isSaved = false
                                        )
                                        selectedContact = target
                                        navController.navigate(RouteContactDetail)
                                    }
                                }
                            )
                        }

                        composable<RouteSettings> {
                            SettingsScreen(
                                state = settingsState,
                                onBack = { navController.popBackStack() },
                                onRegenerateVirtualNumber = settingsViewModel::regenerateVirtualNumber,
                                onSetDynamicColor = settingsViewModel::setDynamicColor,
                                onSetThemeMode = settingsViewModel::setThemeMode,
                                onSetDefaultDisappearingSeconds = settingsViewModel::setDefaultDisappearingSeconds,
                                onSetSpaceAddPrivacy = settingsViewModel::setSpaceAddPrivacy,
                                onOpenCallingAccounts = {
                                    settingsViewModel.refreshSystemState()
                                    navController.navigate(RouteCallingAccounts)
                                },
                                onOpenSoundVibration = {
                                    navController.navigate(RouteSoundVibration)
                                },
                                onOpenVoicemail = {
                                    navController.navigate(RouteVoicemail)
                                },
                                onOpenCallRecording = {
                                    navController.navigate(RouteCallRecording)
                                },
                                onOpenPermissionsManager = {
                                    settingsViewModel.refreshSystemState()
                                    navController.navigate(RoutePermissionsManager)
                                },
                                onOpenBlockedNumbers = {
                                    navController.navigate(RouteBlockedNumbers)
                                },
                                onOpenHelpFeedback = {
                                    dialerViewModel.refreshAll()
                                    showHelpFeedbackSheet = true
                                },
                                onOpenAdvancedSignaling = {
                                    navController.navigate(RouteAdvancedSignaling)
                                },
                                onCopyMessage = toastMessage
                            )
                        }

                        composable<RouteCallingAccounts> {
                            CallingAccountsScreen(
                                state = settingsState,
                                onRefreshSystem = {
                                    settingsViewModel.refreshSystemState()
                                    dialerViewModel.refreshAll()
                                    messagesViewModel.refreshInbox()
                                },
                                onSelectDefaultCallMode = settingsViewModel::setDefaultCallMode,
                                onSelectDefaultCallSim = settingsViewModel::setDefaultCallSim,
                                onSelectDefaultSmsSim = settingsViewModel::setDefaultSmsSim,
                                dialerRoleIntentFactory = settingsViewModel.roleAndPermissionManager::createRequestDefaultDialerIntent,
                                smsRoleIntentFactory = settingsViewModel.roleAndPermissionManager::createRequestDefaultSmsIntent,
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable<RouteSoundVibration> {
                            SoundVibrationScreen(
                                state = settingsState,
                                onSetDialpadTones = settingsViewModel::setDialpadTonesEnabled,
                                onSetCallVibration = settingsViewModel::setCallVibrationEnabled,
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable<RouteVoicemail> {
                            VoicemailSettingsScreen(
                                state = settingsState,
                                playbackState = settingsVoicemailPlayback,
                                audioManager = settingsViewModel.voicemailAudioManager,
                                onSaveVoicemailNumber = settingsViewModel::setVoicemailNumber,
                                onSetVoicemailNotifications = settingsViewModel::setVoicemailNotificationsEnabled,
                                onSetVisualVoicemail = settingsViewModel::setVisualVoicemailEnabled,
                                onUploadCustomGreeting = settingsViewModel::uploadCustomGreeting,
                                onDeleteCustomGreeting = settingsViewModel::deleteCustomGreeting,
                                onSyncVoicemails = settingsViewModel::syncVoicemails,
                                onToggleVoicemailPlayback = settingsViewModel::toggleVoicemailPlayback,
                                onDeleteVoicemail = settingsViewModel::deleteVoicemail,
                                onStopPlayback = settingsViewModel::stopVoicemailPlayback,
                                onVoipCall = { number -> callViewModel.placeVoipCall(number, dialerState.selectedSimId) },
                                onMessageToast = toastMessage,
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable<RouteCallRecording> {
                            CallRecordingSettingsScreen(
                                state = settingsState,
                                playbackState = settingsRecordingPlayback,
                                onSetAutoDeleteDays = settingsViewModel::setCallRecordingAutoDeleteDays,
                                onSetAlwaysRecordAll = settingsViewModel::setAlwaysRecordAll,
                                onSetAlwaysRecordUnknown = settingsViewModel::setAlwaysRecordUnknown,
                                onAddAlwaysRecordNumber = settingsViewModel::addAlwaysRecordNumber,
                                onRemoveAlwaysRecordNumber = settingsViewModel::removeAlwaysRecordNumber,
                                onTogglePlayback = settingsViewModel::toggleCallRecordingPlayback,
                                onSeek = settingsViewModel::seekCallRecording,
                                onStopPlayback = settingsViewModel::stopCallRecordingPlayback,
                                onDeleteRecording = settingsViewModel::deleteCallRecording,
                                onDeleteAllRecordings = settingsViewModel::deleteAllCallRecordings,
                                createShareIntent = settingsViewModel::createCallRecordingShareIntent,
                                onMessageToast = toastMessage,
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable<RouteBlockedNumbers> {
                            BlockedNumbersScreen(
                                state = settingsState,
                                onBlockNumber = settingsViewModel::blockNumber,
                                onUnblockNumber = settingsViewModel::unblockNumber,
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable<RoutePermissionsManager> {
                            PermissionsManagerScreen(
                                state = settingsState,
                                allPermissionsArray = {
                                    settingsViewModel.roleAndPermissionManager.requiredRuntimePermissions().toTypedArray()
                                },
                                onRefreshSystem = {
                                    hasCameraPermission = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.CAMERA
                                    ) == PackageManager.PERMISSION_GRANTED
                                    settingsViewModel.refreshSystemState()
                                    dialerViewModel.refreshAll()
                                    messagesViewModel.refreshInbox()
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable<RouteAdvancedSignaling> {
                            AdvancedSignalingScreen(
                                state = settingsState,
                                onSaveSignalingUrls = settingsViewModel::saveAndReconnectSignaling,
                                onTestHealth = settingsViewModel::testHealth,
                                onReconnectSignaling = settingsViewModel::reconnectSignaling,
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showClearHistoryDialog) {
        ClearCallHistoryDialog(
            onConfirm = {
                showClearHistoryDialog = false
                dialerViewModel.clearAllCallHistory()
            },
            onDismiss = { showClearHistoryDialog = false }
        )
    }

    if (showHelpFeedbackSheet) {
        HelpFeedbackSheet(
            state = dialerState,
            onCopyMessage = toastMessage,
            onDismiss = { showHelpFeedbackSheet = false }
        )
    }

    pendingFallback?.let { fallback ->
        SimCallFallbackSheet(
            targetNumber = fallback.number,
            simLabel = fallback.simLabel,
            onUseSim = callViewModel::confirmFallbackToSim,
            onDismiss = callViewModel::dismissFallback
        )
    }

    val hasActiveCall = activeCall.phase != CallPhase.IDLE && activeCall.phase != CallPhase.ENDED
    val enrichedActiveCall = remember(activeCall, callRecordingState, dialerState.contacts, dialerState.callerTags) {
        val matched = dialerState.contacts.findByPhoneNumber(activeCall.remoteNumber)
        val matchedTag = if (activeCall.remoteNumber.isNotBlank()) {
            dialerState.callerTags.values.firstOrNull { tag ->
                com.ska.phone.core.telecom.phoneNumbersMatch(tag.normalizedNumber, activeCall.remoteNumber)
            }
        } else {
            null
        }
        val isSpam = matchedTag?.type.equals("SPAM", ignoreCase = true)
        val spamDetail = if (isSpam) {
            listOf(matchedTag?.category.orEmpty(), matchedTag?.label.orEmpty())
                .filter { it.isNotBlank() }
                .joinToString(" · ")
                .ifBlank { null }
        } else {
            null
        }
        val tagBadge = matchedTag?.displayBadge()
        val resolvedName = if (matched != null && (activeCall.remoteName.isBlank() || activeCall.remoteName == activeCall.remoteNumber)) {
            matched.displayName
        } else {
            activeCall.remoteName
        }
        activeCall.copy(
            remoteName = resolvedName,
            remotePhotoUri = activeCall.remotePhotoUri ?: matched?.photoUri,
            remoteLabel = activeCall.remoteLabel ?: tagBadge,
            isSpamWarning = isSpam,
            spamDetail = spamDetail,
            isRecording = callRecordingState.isRecording,
            isRecordingTwoWay = callRecordingState.isTwoWay,
            recordingStartedAtMillis = callRecordingState.startedAtMillis
        )
    }

    var lastVisibleCallState by remember { mutableStateOf(enrichedActiveCall) }
    LaunchedEffect(hasActiveCall, enrichedActiveCall) {
        if (hasActiveCall && (enrichedActiveCall.remoteNumber.isNotBlank() || enrichedActiveCall.remoteName.isNotBlank())) {
            lastVisibleCallState = enrichedActiveCall
        } else if (hasActiveCall && lastVisibleCallState.phase == CallPhase.IDLE) {
            lastVisibleCallState = enrichedActiveCall
        }
    }
    val overlayCallState = if (hasActiveCall) enrichedActiveCall else lastVisibleCallState

    AnimatedVisibility(
        visible = hasActiveCall && isCallMinimized && !isInPipMode,
        enter = fadeIn(),
        exit = fadeOut()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 16.dp, vertical = 6.dp)
        ) {
            Surface(
                onClick = { isCallMinimized = false },
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(50),
                shadowElevation = 4.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("return_to_call_banner")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Call,
                        contentDescription = "Return to call",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Tap to return to call · ${overlayCallState.remoteName.ifBlank { overlayCallState.remoteNumber }.ifBlank { "Call" }}",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1
                    )
                }
            }
        }
    }

    AnimatedVisibility(
        visible = hasActiveCall && (!isCallMinimized || isInPipMode),
        enter = fadeIn(),
        exit = fadeOut()
    ) {
        ActiveCallOverlay(
            callState = overlayCallState,
            localVideoTrack = localVideoTrack,
            remoteVideoTrack = remoteVideoTrack,
            eglBaseContext = callViewModel.getEglBaseContext(),
            hasCameraPermission = hasCameraPermission,
            onRequestCameraPermission = {
                pendingVideoToggleInCall = true
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            },
            onAnswer = callViewModel::answer,
            onDeclineOrEnd = callViewModel::declineOrEnd,
            onDeclineWithMessage = { reply ->
                val targetNumber = overlayCallState.remoteNumber
                val isVoipCall = overlayCallState.channel == CallChannel.VOIP
                callViewModel.declineWithMessage(reply, targetNumberOverride = targetNumber)
                if (!isVoipCall) {
                    toastMessage("Declined with message")
                }
            },
            onAddCall = {
                isCallMinimized = true
                navController.navigate(RouteKeypad) { launchSingleTop = true }
            },
            onToggleMute = callViewModel::toggleMute,
            onToggleSpeaker = callViewModel::toggleSpeaker,
            onToggleHold = callViewModel::toggleHold,
            onToggleRecording = {
                if (callRecordingState.isRecording) {
                    callViewModel.toggleCallRecording(overlayCallState.remoteName)
                } else {
                    val hasMic = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    if (hasMic) {
                        callViewModel.toggleCallRecording(overlayCallState.remoteName)
                    } else {
                        recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }
            },
            onToggleCamera = callViewModel::toggleCamera,
            onSwitchCamera = callViewModel::switchCamera,
            onSwap = callViewModel::swapCalls,
            onDtmfDigit = callViewModel::sendDtmf,
            isInPipMode = isInPipMode,
            onEnterPip = onEnterPip,
            onMinimize = { isCallMinimized = true }
        )
    }

    if (!hasActiveCall) {
        pendingVoicemailPrompt?.let { prompt ->
            LeaveVoicemailSheet(
                prompt = prompt,
                audioManager = callViewModel.voicemailAudioManager,
                playbackState = callVoicemailPlayback,
                fetchGreeting = callViewModel::fetchCalleeGreeting,
                onSendVoicemail = { file, durationSec ->
                    callViewModel.sendVoicemailNote(
                        peerNumber = prompt.peerNumber,
                        peerName = prompt.peerName,
                        audioFile = file,
                        durationSeconds = durationSec
                    )
                },
                onMessageToast = toastMessage,
                onDismiss = callViewModel::dismissVoicemailPrompt
            )
        }
    }

    if (showQuickAddSheet) {
        AddToContactsBottomSheet(
            prefillNumber = prefillContactNumber,
            storageTargets = dialerState.storageTargets,
            hasWriteContacts = dialerState.hasWriteContacts,
            existingContacts = dialerState.contacts,
            onRequestWritePermission = {
                permissionsLauncher.launch(dialerViewModel.requiredPermissions())
            },
            onSave = { request ->
                dialerViewModel.saveContact(request) { ok, _ ->
                    if (ok) {
                        showQuickAddSheet = false
                        contactEditorDraft = null
                    }
                }
            },
            onMoreDetails = { draft ->
                showQuickAddSheet = false
                editingContact = draft.existingContact
                contactEditorDraft = draft
                prefillContactNumber = draft.primaryNumber
                navController.navigate(RouteCreateEditContact)
            },
            onDismiss = { showQuickAddSheet = false }
        )
    }
}
