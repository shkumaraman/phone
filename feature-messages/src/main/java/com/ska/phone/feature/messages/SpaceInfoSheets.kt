package com.ska.phone.feature.messages

import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.WifiCalling3
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ska.phone.core.telecom.DeviceContact
import com.ska.phone.core.telecom.normalizePhoneNumber
import com.ska.phone.core.telecom.phoneNumbersMatch
import com.ska.phone.core.webrtc.IndianVirtualNumberGenerator
import com.ska.phone.core.webrtc.SPACE_SLOW_MODE_OPTIONS
import com.ska.phone.core.webrtc.SpaceBannedMember
import com.ska.phone.core.webrtc.SpaceEffectivePermissions
import com.ska.phone.core.webrtc.SpaceEntity
import com.ska.phone.core.webrtc.SpaceMemberEntity
import com.ska.phone.core.webrtc.SpaceRole
import com.ska.phone.core.webrtc.network.PeerAvailability

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ParticipantActionSheet(
    member: SpaceMemberEntity,
    photoUri: String?,
    displayName: String,
    isSelf: Boolean,
    viewerPermissions: SpaceEffectivePermissions?,
    onDismiss: () -> Unit,
    onSimCall: (String) -> Unit,
    onVoipCall: (String) -> Unit,
    onVideoCall: (String) -> Unit,
    onMessage: (String) -> Unit,
    onViewContact: (String) -> Unit,
    onOpenAdminRights: () -> Unit,
    onOpenRestrictSheet: () -> Unit,
    onRequestTransferOwnership: () -> Unit,
    onRemoveMember: () -> Unit,
    onBanMember: () -> Unit = {}
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RecipientAvatar(name = displayName, photoUri = photoUri, size = 54.dp)
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isSelf) "$displayName (You)" else displayName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = IndianVirtualNumberGenerator.formatDisplay(member.memberNumber),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SpaceRoleBadge(member.spaceRole, member.isRestricted)
                        if (!member.isRegisteredOnSmsip) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(50)
                            ) {
                                Text(
                                    text = "Not on SMSIP",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (!isSelf) {
                Spacer(modifier = Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SheetActionTile(
                        icon = Icons.Filled.Call,
                        label = "Call",
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("participant_action_sim_call"),
                        onClick = { onDismiss(); onSimCall(member.memberNumber) }
                    )
                    SheetActionTile(
                        icon = Icons.Filled.WifiCalling3,
                        label = "VoIP",
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("participant_action_voip_call"),
                        onClick = { onDismiss(); onVoipCall(member.memberNumber) }
                    )
                    SheetActionTile(
                        icon = Icons.Filled.Videocam,
                        label = "Video",
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("participant_action_video_call"),
                        onClick = { onDismiss(); onVideoCall(member.memberNumber) }
                    )
                    SheetActionTile(
                        icon = Icons.AutoMirrored.Filled.Message,
                        label = "Message",
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("participant_action_message"),
                        onClick = { onDismiss(); onMessage(member.memberNumber) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Spacer(modifier = Modifier.height(4.dp))

            SheetListActionRow(
                icon = Icons.Filled.Person,
                title = "View contact",
                onClick = { onDismiss(); onViewContact(member.memberNumber) }
            )

            val canManageAdmins = !isSelf && member.spaceRole != SpaceRole.OWNER && viewerPermissions?.canManageAdmins == true
            val canRestrict = !isSelf && member.spaceRole == SpaceRole.MEMBER && viewerPermissions?.canRestrictMembers == true
            val canTransfer = !isSelf && viewerPermissions?.canTransferOwnership == true
            val canRemove = !isSelf && member.spaceRole != SpaceRole.OWNER && (
                viewerPermissions?.role == SpaceRole.OWNER ||
                    (viewerPermissions?.canRestrictMembers == true && member.spaceRole == SpaceRole.MEMBER)
                )

            if (canManageAdmins) {
                SheetListActionRow(
                    icon = Icons.Filled.AdminPanelSettings,
                    title = if (member.spaceRole == SpaceRole.ADMIN) "Edit admin permissions" else "Make Space admin",
                    onClick = { onDismiss(); onOpenAdminRights() },
                    testTag = "participant_action_manage_admin"
                )
            }
            if (canRestrict) {
                SheetListActionRow(
                    icon = Icons.Filled.DoNotDisturbOn,
                    title = if (member.isRestricted) "Edit restrictions" else "Restrict member",
                    onClick = { onDismiss(); onOpenRestrictSheet() },
                    testTag = "participant_action_restrict"
                )
            }
            if (canTransfer) {
                SheetListActionRow(
                    icon = Icons.Filled.SwapHoriz,
                    title = "Transfer ownership",
                    onClick = { onDismiss(); onRequestTransferOwnership() },
                    testTag = "participant_action_transfer_ownership"
                )
            }
            if (canRemove) {
                SheetListActionRow(
                    icon = Icons.Filled.PersonRemove,
                    title = "Remove from Space",
                    tint = MaterialTheme.colorScheme.error,
                    onClick = { onDismiss(); onRemoveMember() },
                    testTag = "participant_action_remove"
                )
                SheetListActionRow(
                    icon = Icons.Filled.Block,
                    title = "Block & remove from Space",
                    tint = MaterialTheme.colorScheme.error,
                    onClick = { onDismiss(); onBanMember() },
                    testTag = "participant_action_ban"
                )
            }
        }
    }
}

@Composable
private fun SheetActionTile(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
        color = containerColor,
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(icon, contentDescription = label, tint = contentColor, modifier = Modifier.size(22.dp))
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SheetListActionRow(
    icon: ImageVector,
    title: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    testTag: String? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .let { if (testTag != null) it.testTag(testTag) else it }
            .padding(horizontal = 8.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.width(14.dp))
        Text(text = title, style = MaterialTheme.typography.bodyLarge, color = tint)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SpaceRulesSheet(
    space: SpaceEntity,
    onDismiss: () -> Unit,
    onSave: (Boolean, Boolean, Boolean, Boolean, Boolean, Boolean, Int) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val scrollState = rememberScrollState()
    val canScrollBody by remember {
        derivedStateOf {
            sheetState.currentValue == SheetValue.Expanded || scrollState.value > 0
        }
    }
    var sendMessages by remember(space) { mutableStateOf(space.canSendMessages) }
    var sendMedia by remember(space) { mutableStateOf(space.canSendMedia) }
    var sendLinks by remember(space) { mutableStateOf(space.canSendLinks) }
    var addMembers by remember(space) { mutableStateOf(space.canAddMembers) }
    var editInfo by remember(space) { mutableStateOf(space.canEditInfo) }
    var pinMessages by remember(space) { mutableStateOf(space.canPinMessages) }
    var slowMode by remember(space) { mutableIntStateOf(space.slowModeSeconds) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Space rules & permissions",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "Close")
                }
            }

            CompositionLocalProvider(LocalOverscrollFactory provides null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(state = scrollState, enabled = canScrollBody)
                        .padding(horizontal = 20.dp)
                        .padding(top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Turn off \"Send messages\" to make this Space broadcast-only (admins post, members read).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    RuleToggleRow("Send messages", "Allow members to post in this Space", sendMessages) { sendMessages = it }
                    RuleToggleRow("Send media & photos", "Allow members to attach photos", sendMedia, enabled = sendMessages) { sendMedia = it }
                    RuleToggleRow("Send links", "Allow URLs in member messages", sendLinks, enabled = sendMessages) { sendLinks = it }
                    RuleToggleRow("Add members", "Allow members to invite others", addMembers) { addMembers = it }
                    RuleToggleRow("Change Space info", "Allow members to edit name & bio", editInfo) { editInfo = it }
                    RuleToggleRow("Pin messages", "Allow members to pin messages", pinMessages) { pinMessages = it }

                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Slow mode (members)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        SPACE_SLOW_MODE_OPTIONS.forEach { (sec, label) ->
                            FilterChip(
                                selected = slowMode == sec,
                                onClick = { slowMode = sec },
                                label = { Text(label) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = {
                            onSave(sendMessages, sendMedia, sendLinks, addMembers, editInfo, pinMessages, slowMode)
                            onDismiss()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("space_rules_save_button")
                    ) {
                        Text("Save rules")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminPermissionsSheet(
    member: SpaceMemberEntity,
    displayName: String,
    onDismiss: () -> Unit,
    onSaveAdmin: (Boolean, Boolean, Boolean, Boolean, Boolean, Boolean) -> Unit,
    onDismissAdmin: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val scrollState = rememberScrollState()
    val canScrollBody by remember {
        derivedStateOf {
            sheetState.currentValue == SheetValue.Expanded || scrollState.value > 0
        }
    }
    var editInfo by remember(member) { mutableStateOf(if (member.spaceRole == SpaceRole.ADMIN) member.adminCanEditInfo else true) }
    var deleteMsgs by remember(member) { mutableStateOf(if (member.spaceRole == SpaceRole.ADMIN) member.adminCanDeleteMessages else true) }
    var restrict by remember(member) { mutableStateOf(if (member.spaceRole == SpaceRole.ADMIN) member.adminCanRestrictMembers else true) }
    var pinMsgs by remember(member) { mutableStateOf(if (member.spaceRole == SpaceRole.ADMIN) member.adminCanPinMessages else true) }
    var addMembers by remember(member) { mutableStateOf(if (member.spaceRole == SpaceRole.ADMIN) member.adminCanAddMembers else true) }
    var manageRules by remember(member) { mutableStateOf(if (member.spaceRole == SpaceRole.ADMIN) member.adminCanManageRules else false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (member.spaceRole == SpaceRole.ADMIN) "Admin rights · $displayName" else "Promote $displayName to Admin",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "Close")
                }
            }

            CompositionLocalProvider(LocalOverscrollFactory provides null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(state = scrollState, enabled = canScrollBody)
                        .padding(horizontal = 20.dp)
                        .padding(top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    RuleToggleRow("Change Space info", "Edit Space name and description", editInfo) { editInfo = it }
                    RuleToggleRow("Delete messages", "Delete any member's message", deleteMsgs) { deleteMsgs = it }
                    RuleToggleRow("Restrict & remove members", "Mute or remove regular members", restrict) { restrict = it }
                    RuleToggleRow("Pin messages", "Pin or unpin Space messages", pinMsgs) { pinMsgs = it }
                    RuleToggleRow("Add members", "Invite new participants", addMembers) { addMembers = it }
                    RuleToggleRow("Manage Space rules", "Change permissions & slow mode", manageRules) { manageRules = it }

                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = {
                            onSaveAdmin(editInfo, deleteMsgs, restrict, pinMsgs, addMembers, manageRules)
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (member.spaceRole == SpaceRole.ADMIN) "Save admin rights" else "Make Admin")
                    }
                    if (member.spaceRole == SpaceRole.ADMIN) {
                        TextButton(
                            onClick = {
                                onDismissAdmin()
                                onDismiss()
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Dismiss admin")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RestrictMemberSheet(
    member: SpaceMemberEntity,
    displayName: String,
    onDismiss: () -> Unit,
    onSave: (isRestricted: Boolean, canSendMessages: Boolean, canSendMedia: Boolean, canSendLinks: Boolean) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    var restricted by remember(member) { mutableStateOf(member.isRestricted) }
    var canMsg by remember(member) { mutableStateOf(if (member.isRestricted) member.restrictedCanSendMessages else false) }
    var canMedia by remember(member) { mutableStateOf(if (member.isRestricted) member.restrictedCanSendMedia else false) }
    var canLinks by remember(member) { mutableStateOf(if (member.isRestricted) member.restrictedCanSendLinks else false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Permissions · $displayName",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            RuleToggleRow("Restrict this member", "Override Space rules for this user", restricted) { restricted = it }
            if (restricted) {
                RuleToggleRow("Allow sending messages", "Can post text messages", canMsg) { canMsg = it }
                RuleToggleRow("Allow sending media", "Can attach photos", canMedia, enabled = canMsg) { canMedia = it }
                RuleToggleRow("Allow sending links", "Can post URLs", canLinks, enabled = canMsg) { canLinks = it }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Button(
                onClick = {
                    onSave(restricted, canMsg, canMedia, canLinks)
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Apply permissions")
            }
        }
    }
}

@Composable
private fun RuleToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
fun EditSpaceInfoDialog(
    currentName: String,
    currentDescription: String,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit
) {
    var name by remember(currentName) { mutableStateOf(currentName) }
    var desc by remember(currentDescription) { mutableStateOf(currentDescription) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Space info") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Space name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text("Description") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name.trim(), desc.trim()); onDismiss() },
                enabled = name.isNotBlank()
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddSpaceMembersSheet(
    contacts: List<DeviceContact>,
    existingMemberNumbers: Set<String>,
    smsipStatuses: Map<String, PeerAvailability>,
    onCheckSmsipStatus: (String) -> Unit,
    onDismiss: () -> Unit,
    onAddSelected: (List<Pair<String, String>>) -> Unit,
    ownNumbers: Set<String> = emptySet(),
    bannedMembers: List<SpaceBannedMember> = emptyList()
) {
    var query by remember { mutableStateOf("") }
    val selected = remember { mutableStateMapOf<String, String>() }

    val normExisting = remember(existingMemberNumbers) {
        existingMemberNumbers.map { IndianVirtualNumberGenerator.normalizeToE164(it) }
            .filter { it.isNotBlank() }
            .toSet()
    }
    val normOwn = remember(ownNumbers) {
        ownNumbers.map { IndianVirtualNumberGenerator.normalizeToE164(it) }
            .filter { it.isNotBlank() }
            .toSet()
    }
    val normBanned = remember(bannedMembers) {
        bannedMembers.map { IndianVirtualNumberGenerator.normalizeToE164(it.memberNumber) }
            .filter { it.isNotBlank() }
            .toSet()
    }

    fun isOwn(raw: String): Boolean {
        val norm = IndianVirtualNumberGenerator.normalizeToE164(raw)
        return norm.isNotBlank() && normOwn.any { it == norm || phoneNumbersMatch(it, raw) }
    }

    fun isExisting(raw: String): Boolean {
        val norm = IndianVirtualNumberGenerator.normalizeToE164(raw)
        return norm.isNotBlank() && normExisting.any { it == norm || phoneNumbersMatch(it, raw) }
    }

    fun isBanned(raw: String): Boolean {
        val norm = IndianVirtualNumberGenerator.normalizeToE164(raw)
        return norm.isNotBlank() && normBanned.any { it == norm || phoneNumbersMatch(it, raw) }
    }

    fun firstEligibleNumber(contact: DeviceContact): String {
        return contact.numbers
            .map { it.number }
            .firstOrNull { it.isNotBlank() && !isOwn(it) && !isExisting(it) }
            .orEmpty()
    }

    val trimmedQuery = query.trim()
    val queryIsOwn = remember(trimmedQuery, normOwn) {
        trimmedQuery.count { it.isDigit() } >= 7 && isOwn(trimmedQuery)
    }
    val queryIsBanned = remember(trimmedQuery, normBanned) {
        trimmedQuery.count { it.isDigit() } >= 7 && isBanned(trimmedQuery)
    }
    val canAddManual = remember(trimmedQuery, contacts, queryIsOwn, queryIsBanned, normExisting) {
        trimmedQuery.count { it.isDigit() } >= 7 &&
            !queryIsOwn &&
            !queryIsBanned &&
            !isExisting(trimmedQuery) &&
            contacts.none { c -> c.numbers.any { phoneNumbersMatch(it.number, trimmedQuery) } }
    }

    val filtered = remember(contacts, normExisting, normOwn, trimmedQuery) {
        val normQ = normalizePhoneNumber(trimmedQuery)
        contacts.filter { c ->
            val raw = firstEligibleNumber(c)
            raw.isNotBlank() && (
                trimmedQuery.isEmpty() ||
                    c.displayName.contains(trimmedQuery, true) ||
                    c.numbers.any { n ->
                        !isOwn(n.number) && !isExisting(n.number) && (
                            n.number.contains(trimmedQuery, true) ||
                                (normQ.isNotEmpty() && normalizePhoneNumber(n.number).contains(normQ))
                            )
                    }
                )
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val listState = rememberLazyListState()
    val canScrollList by remember {
        derivedStateOf {
            sheetState.currentValue == SheetValue.Expanded ||
                listState.firstVisibleItemIndex > 0 ||
                listState.firstVisibleItemScrollOffset > 0
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Add participants",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        onAddSelected(selected.entries.map { it.key to it.value })
                        onDismiss()
                    },
                    enabled = selected.isNotEmpty()
                ) {
                    Text("Add (${selected.size})")
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(50)
            ) {
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = {
                        Text(
                            text = "Search or enter number",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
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
                        .testTag("add_space_members_search_input")
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            CompositionLocalProvider(LocalOverscrollFactory provides null) {
                LazyColumn(
                    state = listState,
                    userScrollEnabled = canScrollList,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                if (queryIsOwn) {
                    item(key = "add_own_notice") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(
                                text = "You're already in this Space.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
                if (queryIsBanned) {
                    item(key = "add_banned_notice") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(
                                text = "This number is blocked. Unblock from Space info first.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
                if (canAddManual) {
                    item(key = "add_manual_number") {
                        val norm = IndianVirtualNumberGenerator.normalizeToE164(trimmedQuery)
                        val isSel = selected.containsKey(norm)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    if (isSel) selected.remove(norm)
                                    else {
                                        selected[norm] = trimmedQuery
                                        onCheckSmsipStatus(norm)
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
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
                                    imageVector = if (isSel) Icons.Filled.Check else Icons.Filled.PersonAdd,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Add $trimmedQuery", style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("Include this number in the Space", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                items(filtered, key = { "add_${it.id}" }) { contact ->
                    val raw = firstEligibleNumber(contact)
                    val norm = IndianVirtualNumberGenerator.normalizeToE164(raw)
                    val blocked = isBanned(raw)
                    val isSel = selected.containsKey(norm)
                    val st = smsipStatuses[norm]
                    val notReg = st == PeerAvailability.UNREGISTERED || st == PeerAvailability.INACTIVE
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(enabled = !blocked) {
                                if (isSel) selected.remove(norm)
                                else {
                                    selected[norm] = contact.displayName
                                    onCheckSmsipStatus(norm)
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RecipientAvatar(name = contact.displayName, photoUri = contact.photoUri, size = 40.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = contact.displayName,
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (blocked) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f) else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(raw, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (blocked) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("· Blocked", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                } else if (isSel && notReg) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Icon(Icons.Filled.WarningAmber, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(2.dp))
                                    Text("Not on SMSIP", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                        if (isSel && !blocked) {
                            Box(
                                modifier = Modifier.size(26.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
                }
            }
        }
    }
}

@Composable
internal fun SpaceRoleBadge(role: SpaceRole, isRestricted: Boolean) {
    val label = when {
        role == SpaceRole.OWNER -> "Owner"
        role == SpaceRole.ADMIN -> "Admin"
        isRestricted -> "Restricted"
        else -> return
    }
    val (bg, fg) = when {
        role == SpaceRole.OWNER -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        role == SpaceRole.ADMIN -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    }
    Surface(color = bg, shape = RoundedCornerShape(50)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}
