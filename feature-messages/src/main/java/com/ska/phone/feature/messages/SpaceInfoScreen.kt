package com.ska.phone.feature.messages

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Rule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ska.phone.core.telecom.ContactPhoneIndex
import com.ska.phone.core.telecom.DeviceContact
import com.ska.phone.core.telecom.phoneNumbersMatch
import com.ska.phone.core.webrtc.IndianVirtualNumberGenerator
import com.ska.phone.core.webrtc.SpaceMemberEntity
import com.ska.phone.core.webrtc.SpaceRole
import com.ska.phone.core.webrtc.formatSlowModeLabel

@Composable
fun SpaceInfoScreen(
    state: SpaceUiState,
    contacts: List<DeviceContact>,
    onBack: () -> Unit,
    onUpdateInfo: (name: String, description: String, avatarTintIndex: Int?, avatarLocalTempPath: String?, removeAvatar: Boolean, onSuccess: () -> Unit) -> Unit,
    onUpdateRules: (Boolean, Boolean, Boolean, Boolean, Boolean, Boolean, Int) -> Unit,
    onAddMembers: (List<Pair<String, String>>) -> Unit,
    onRemoveMember: (String) -> Unit,
    onMakeOrUpdateAdmin: (String, Boolean, Boolean, Boolean, Boolean, Boolean, Boolean) -> Unit,
    onDismissAdmin: (String) -> Unit,
    onRestrictMember: (String, Boolean, Boolean, Boolean, Boolean) -> Unit,
    onTransferOwnership: (String) -> Unit,
    onUnpinMessage: () -> Unit,
    onLeaveSpace: () -> Unit,
    onCheckSmsipStatus: (String) -> Unit,
    onSimCall: (String) -> Unit,
    onVoipCall: (String) -> Unit,
    onVideoCall: (String) -> Unit,
    onMessageMember: (String) -> Unit,
    onViewContact: (String) -> Unit,
    modifier: Modifier = Modifier,
    ownNumbers: Set<String> = state.ownNumbers,
    onBanMember: (String, String) -> Unit = { _, _ -> },
    onUnbanMember: (String) -> Unit = {},
    onToast: (String) -> Unit = {}
) {
    BackHandler(onBack = onBack)
    val space = state.activeSpace
    val perms = state.permissions
    val contactIndex = remember(contacts) { ContactPhoneIndex(contacts) }

    val cleanOwnNumbers = remember(ownNumbers, state.ownNumbers) {
        (ownNumbers + state.ownNumbers)
            .map { IndianVirtualNumberGenerator.normalizeToE164(it) }
            .filter { it.isNotBlank() }
            .toSet()
    }

    fun isSelfNumber(num: String): Boolean {
        val norm = IndianVirtualNumberGenerator.normalizeToE164(num)
        return norm.isNotBlank() && cleanOwnNumbers.any { it == norm || phoneNumbersMatch(it, num) }
    }

    var showEditDialog by remember { mutableStateOf(false) }
    var showRulesSheet by remember { mutableStateOf(false) }
    var showAddSheet by remember { mutableStateOf(false) }
    var showLeaveConfirm by remember { mutableStateOf(false) }
    var selectedParticipant by remember { mutableStateOf<SpaceMemberEntity?>(null) }
    var adminTarget by remember { mutableStateOf<SpaceMemberEntity?>(null) }
    var restrictTarget by remember { mutableStateOf<SpaceMemberEntity?>(null) }
    var transferTarget by remember { mutableStateOf<SpaceMemberEntity?>(null) }
    var banTarget by remember { mutableStateOf<SpaceMemberEntity?>(null) }

    fun resolveName(member: SpaceMemberEntity): String {
        return contactIndex.find(member.memberNumber)?.displayName
            ?: member.displayName.takeIf { it.isNotBlank() }
            ?: IndianVirtualNumberGenerator.formatDisplay(member.memberNumber)
    }

    fun resolvePhoto(member: SpaceMemberEntity): String? {
        return contactIndex.find(member.memberNumber)?.photoUri
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 640.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("space_info_back_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(
                text = "Space info",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            if (perms?.canEditInfo == true) {
                IconButton(
                    onClick = { showEditDialog = true },
                    modifier = Modifier.testTag("space_info_edit_button")
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = "Edit Space info")
                }
            } else {
                Spacer(modifier = Modifier.size(48.dp))
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        SpaceAvatar(
            name = space?.name.orEmpty(),
            tintIndex = space?.avatarTintIndex ?: 0,
            avatarLocalUri = space?.avatarLocalUri,
            versionKey = space?.avatarUpdatedAtMillis ?: 0L,
            size = 92.dp,
            modifier = Modifier
                .clip(CircleShape)
                .then(
                    if (perms?.canEditInfo == true) {
                        Modifier
                            .clickable { showEditDialog = true }
                            .testTag("space_info_hero_avatar_edit")
                    } else {
                        Modifier
                    }
                )
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = space?.name ?: "Space",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
        Text(
            text = "${state.members.size} participants",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (!space?.description.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = space?.description.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }

        Spacer(modifier = Modifier.height(18.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (perms?.canAddMembers == true) {
                QuickInfoTile(
                    icon = Icons.Filled.PersonAdd,
                    label = "Add",
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.weight(1f).testTag("space_info_add_members"),
                    onClick = { showAddSheet = true }
                )
            }
            if (perms?.canManageRules == true) {
                QuickInfoTile(
                    icon = Icons.Filled.Rule,
                    label = "Rules",
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.weight(1f).testTag("space_info_rules_button"),
                    onClick = { showRulesSheet = true }
                )
            }
            QuickInfoTile(
                icon = Icons.AutoMirrored.Filled.ExitToApp,
                label = "Leave",
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f).testTag("space_info_leave_button"),
                onClick = { showLeaveConfirm = true }
            )
        }

        Spacer(modifier = Modifier.height(14.dp))
        if (space != null) {
            val rulesSummary = buildString {
                append(if (space.canSendMessages) "Everyone can post" else "Only admins can post")
                if (!space.canSendMedia) append(" · No media")
                if (!space.canSendLinks) append(" · No links")
                if (space.slowModeSeconds > 0) append(" · Slow ${formatSlowModeLabel(space.slowModeSeconds)}")
            }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .clickable(enabled = perms?.canManageRules == true) { showRulesSheet = true },
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(20.dp)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Rule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Rules & Permissions", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(rulesSummary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        if (!space?.pinnedMessageId.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.tertiaryContainer,
                shape = RoundedCornerShape(20.dp)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.PushPin, contentDescription = null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Pinned · ${space?.pinnedMessageSender.orEmpty()}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        Text(
                            text = space?.pinnedMessagePreview.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (perms?.canPinMessages == true) {
                        TextButton(onClick = onUnpinMessage) { Text("Unpin") }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))
        Text(
            text = "${state.members.size} participants",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, bottom = 8.dp)
        )

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            state.members.forEachIndexed { idx, member ->
                val isSelf = isSelfNumber(member.memberNumber)
                val dispName = resolveName(member)
                val photoUri = resolvePhoto(member)
                val shape = when {
                    state.members.size <= 1 -> RoundedCornerShape(22.dp)
                    idx == 0 -> RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 6.dp, bottomEnd = 6.dp)
                    idx == state.members.lastIndex -> RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 22.dp, bottomEnd = 22.dp)
                    else -> RoundedCornerShape(6.dp)
                }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .clickable { selectedParticipant = member }
                        .testTag("space_participant_${member.memberNumber}"),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = shape
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RecipientAvatar(name = dispName, photoUri = photoUri, size = 44.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isSelf) "$dispName (You)" else dispName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = IndianVirtualNumberGenerator.formatDisplay(member.memberNumber),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            SpaceRoleBadge(member.spaceRole, member.isRestricted)
                            if (!member.isRegisteredOnSmsip) {
                                Text(
                                    text = "Not on SMSIP",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }
        if (perms?.canRestrictMembers == true && state.bannedMembers.isNotEmpty()) {
            Spacer(modifier = Modifier.height(18.dp))
            Text(
                text = "Blocked members (${state.bannedMembers.size})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, bottom = 8.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                state.bannedMembers.forEach { banned ->
                    val bName = contactIndex.find(banned.memberNumber)?.displayName
                        ?: banned.displayName.ifBlank { IndianVirtualNumberGenerator.formatDisplay(banned.memberNumber) }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Block,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(bName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = IndianVirtualNumberGenerator.formatDisplay(banned.memberNumber),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(
                                onClick = { onUnbanMember(banned.memberNumber) },
                                modifier = Modifier.testTag("space_unban_${banned.memberNumber}")
                            ) {
                                Text("Unblock")
                            }
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(28.dp))
    }

    selectedParticipant?.let { member ->
        ParticipantActionSheet(
            member = member,
            photoUri = resolvePhoto(member),
            displayName = resolveName(member),
            isSelf = isSelfNumber(member.memberNumber),
            viewerPermissions = perms,
            onDismiss = { selectedParticipant = null },
            onSimCall = onSimCall,
            onVoipCall = onVoipCall,
            onVideoCall = onVideoCall,
            onMessage = onMessageMember,
            onViewContact = onViewContact,
            onOpenAdminRights = { adminTarget = member },
            onOpenRestrictSheet = { restrictTarget = member },
            onRequestTransferOwnership = { transferTarget = member },
            onRemoveMember = { onRemoveMember(member.memberNumber) },
            onBanMember = { banTarget = member }
        )
    }

    adminTarget?.let { member ->
        AdminPermissionsSheet(
            member = member,
            displayName = resolveName(member),
            onDismiss = { adminTarget = null },
            onSaveAdmin = { e, d, r, p, a, m ->
                onMakeOrUpdateAdmin(member.memberNumber, e, d, r, p, a, m)
            },
            onDismissAdmin = { onDismissAdmin(member.memberNumber) }
        )
    }

    restrictTarget?.let { member ->
        RestrictMemberSheet(
            member = member,
            displayName = resolveName(member),
            onDismiss = { restrictTarget = null },
            onSave = { isRest, msg, media, links ->
                onRestrictMember(member.memberNumber, isRest, msg, media, links)
            }
        )
    }

    transferTarget?.let { member ->
        val name = resolveName(member)
        AlertDialog(
            onDismissRequest = { transferTarget = null },
            title = { Text("Transfer ownership?") },
            text = { Text("Make $name the new Owner of this Space? You will become an Admin.") },
            confirmButton = {
                Button(
                    onClick = {
                        transferTarget = null
                        onTransferOwnership(member.memberNumber)
                    },
                    modifier = Modifier.testTag("confirm_transfer_ownership_button")
                ) {
                    Text("Transfer")
                }
            },
            dismissButton = {
                TextButton(onClick = { transferTarget = null }) { Text("Cancel") }
            }
        )
    }

    banTarget?.let { member ->
        val name = resolveName(member)
        AlertDialog(
            onDismissRequest = { banTarget = null },
            title = { Text("Block & remove?") },
            text = { Text("Block $name from this Space? They will be removed and won't be able to be re-added until unblocked.") },
            confirmButton = {
                Button(
                    onClick = {
                        banTarget = null
                        onBanMember(member.memberNumber, name)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_ban_member_button")
                ) {
                    Text("Block")
                }
            },
            dismissButton = {
                TextButton(onClick = { banTarget = null }) { Text("Cancel") }
            }
        )
    }

    if (showEditDialog && space != null) {
        SpaceEditSheet(
            space = space,
            canManageRules = perms?.canManageRules == true,
            isSaving = state.isSavingSpaceInfo,
            onDismiss = { showEditDialog = false },
            onOpenRules = {
                showEditDialog = false
                showRulesSheet = true
            },
            onSave = { nextName, nextDesc, nextTint, tempAvatarPath, removeAvatar ->
                onUpdateInfo(nextName, nextDesc, nextTint, tempAvatarPath, removeAvatar) {
                    showEditDialog = false
                }
            },
            onError = onToast
        )
    }

    if (showRulesSheet && space != null) {
        SpaceRulesSheet(
            space = space,
            onDismiss = { showRulesSheet = false },
            onSave = onUpdateRules
        )
    }

    if (showAddSheet) {
        AddSpaceMembersSheet(
            contacts = contacts,
            existingMemberNumbers = state.members.map { it.memberNumber }.toSet(),
            smsipStatuses = state.smsipStatuses,
            onCheckSmsipStatus = onCheckSmsipStatus,
            onDismiss = { showAddSheet = false },
            onAddSelected = onAddMembers,
            ownNumbers = cleanOwnNumbers,
            bannedMembers = state.bannedMembers
        )
    }

    if (showLeaveConfirm) {
        val isOwnerWithOthers = perms?.role == SpaceRole.OWNER && state.members.size > 1
        AlertDialog(
            onDismissRequest = { showLeaveConfirm = false },
            title = { Text(if (isOwnerWithOthers) "Transfer ownership first" else "Leave Space?") },
            text = {
                Text(
                    if (isOwnerWithOthers) {
                        "Tap a participant and select \"Transfer ownership\" before leaving this Space."
                    } else {
                        "Leave ${space?.name ?: "this Space"} and clear its messages from this phone?"
                    }
                )
            },
            confirmButton = {
                if (isOwnerWithOthers) {
                    Button(onClick = { showLeaveConfirm = false }) { Text("OK") }
                } else {
                    Button(
                        onClick = { showLeaveConfirm = false; onLeaveSpace() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        )
                    ) {
                        Text("Leave")
                    }
                }
            },
            dismissButton = {
                if (!isOwnerWithOthers) {
                    TextButton(onClick = { showLeaveConfirm = false }) { Text("Cancel") }
                }
            }
        )
    }
}

@Composable
private fun QuickInfoTile(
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
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(icon, contentDescription = label, tint = contentColor, modifier = Modifier.size(22.dp))
            Spacer(modifier = Modifier.height(4.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = contentColor, maxLines = 1)
        }
    }
}
