package com.ska.phone.core.webrtc.network

import com.ska.phone.core.webrtc.IndianVirtualNumberGenerator
import com.ska.phone.core.webrtc.SpaceBannedMember
import com.ska.phone.core.webrtc.SpaceEntity
import com.ska.phone.core.webrtc.SpaceMemberEntity
import com.ska.phone.core.webrtc.encodeSpaceBannedMembers
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class SpaceMemberInputDto(
    @Json(name = "member_number") val memberNumber: String,
    @Json(name = "display_name") val displayName: String = ""
)

@JsonClass(generateAdapter = true)
data class SpaceMemberDto(
    @Json(name = "space_id") val spaceId: String = "",
    @Json(name = "member_number") val memberNumber: String = "",
    @Json(name = "display_name") val displayName: String = "",
    val role: String = "MEMBER",
    @Json(name = "is_registered_on_smsip") val isRegisteredOnSmsip: Boolean = false,
    @Json(name = "admin_can_edit_info") val adminCanEditInfo: Boolean = false,
    @Json(name = "admin_can_delete_messages") val adminCanDeleteMessages: Boolean = false,
    @Json(name = "admin_can_restrict_members") val adminCanRestrictMembers: Boolean = false,
    @Json(name = "admin_can_pin_messages") val adminCanPinMessages: Boolean = false,
    @Json(name = "admin_can_add_members") val adminCanAddMembers: Boolean = false,
    @Json(name = "admin_can_manage_rules") val adminCanManageRules: Boolean = false,
    @Json(name = "is_restricted") val isRestricted: Boolean = false,
    @Json(name = "restricted_can_send_messages") val restrictedCanSendMessages: Boolean = false,
    @Json(name = "restricted_can_send_media") val restrictedCanSendMedia: Boolean = false,
    @Json(name = "restricted_can_send_links") val restrictedCanSendLinks: Boolean = false,
    @Json(name = "last_sent_at") val lastSentAt: Long = 0L,
    @Json(name = "joined_at") val joinedAt: Long = 0L
) {
    fun toEntity(fallbackSpaceId: String): SpaceMemberEntity {
        val normalizedNumber = IndianVirtualNumberGenerator.normalizeToE164(memberNumber)
            .ifBlank { memberNumber.trim() }
        return SpaceMemberEntity(
            spaceId = spaceId.ifBlank { fallbackSpaceId },
            memberNumber = normalizedNumber,
            displayName = displayName.ifBlank { normalizedNumber },
            role = role.uppercase(),
        isRegisteredOnSmsip = isRegisteredOnSmsip,
        adminCanEditInfo = adminCanEditInfo,
        adminCanDeleteMessages = adminCanDeleteMessages,
        adminCanRestrictMembers = adminCanRestrictMembers,
        adminCanPinMessages = adminCanPinMessages,
        adminCanAddMembers = adminCanAddMembers,
        adminCanManageRules = adminCanManageRules,
        isRestricted = isRestricted,
        restrictedCanSendMessages = restrictedCanSendMessages,
        restrictedCanSendMedia = restrictedCanSendMedia,
        restrictedCanSendLinks = restrictedCanSendLinks,
            lastSentAtMillis = lastSentAt,
            joinedAtMillis = joinedAt
        )
    }
}

@JsonClass(generateAdapter = true)
data class SpaceBannedMemberDto(
    @Json(name = "space_id") val spaceId: String = "",
    @Json(name = "member_number") val memberNumber: String = "",
    @Json(name = "display_name") val displayName: String = "",
    @Json(name = "banned_by") val bannedBy: String = "",
    @Json(name = "banned_at") val bannedAt: Long = 0L
) {
    fun toModel(fallbackSpaceId: String): SpaceBannedMember {
        val normalizedNumber = IndianVirtualNumberGenerator.normalizeToE164(memberNumber)
            .ifBlank { memberNumber.trim() }
        val normalizedBannedBy = IndianVirtualNumberGenerator.normalizeToE164(bannedBy)
            .ifBlank { bannedBy.trim() }
        return SpaceBannedMember(
            spaceId = spaceId.ifBlank { fallbackSpaceId },
            memberNumber = normalizedNumber,
            displayName = displayName.ifBlank { normalizedNumber },
            bannedBy = normalizedBannedBy,
            bannedAtMillis = bannedAt
        )
    }
}

@JsonClass(generateAdapter = true)
data class SpaceDto(
    @Json(name = "space_id") val spaceId: String = "",
    val name: String = "",
    val description: String = "",
    @Json(name = "owner_number") val ownerNumber: String = "",
    @Json(name = "avatar_tint_index") val avatarTintIndex: Int = 0,
    @Json(name = "avatar_updated_at") val avatarUpdatedAt: Long = 0L,
    @Json(name = "can_send_messages") val canSendMessages: Boolean = true,
    @Json(name = "can_send_media") val canSendMedia: Boolean = true,
    @Json(name = "can_send_links") val canSendLinks: Boolean = true,
    @Json(name = "can_add_members") val canAddMembers: Boolean = true,
    @Json(name = "can_edit_info") val canEditInfo: Boolean = false,
    @Json(name = "can_pin_messages") val canPinMessages: Boolean = false,
    @Json(name = "slow_mode_seconds") val slowModeSeconds: Int = 0,
    @Json(name = "pinned_message_id") val pinnedMessageId: String? = null,
    @Json(name = "pinned_message_preview") val pinnedMessagePreview: String? = null,
    @Json(name = "pinned_message_sender") val pinnedMessageSender: String? = null,
    @Json(name = "created_at") val createdAt: Long = 0L,
    @Json(name = "updated_at") val updatedAt: Long = 0L,
    val members: List<SpaceMemberDto> = emptyList(),
    @Json(name = "banned_members") val bannedMembers: List<SpaceBannedMemberDto> = emptyList(),
    @Json(name = "skipped_summary") val skippedSummary: String? = null
) {
    fun toEntity(
        existingAvatarLocalUri: String? = null,
        existingAvatarUpdatedAtMillis: Long = 0L
    ): SpaceEntity = SpaceEntity(
        spaceId = spaceId,
        name = name,
        description = description,
        ownerNumber = IndianVirtualNumberGenerator.normalizeToE164(ownerNumber)
            .ifBlank { ownerNumber.trim() },
        avatarTintIndex = avatarTintIndex,
        avatarLocalUri = if (avatarUpdatedAt > 0L) existingAvatarLocalUri else null,
        avatarUpdatedAtMillis = if (avatarUpdatedAt > 0L) existingAvatarUpdatedAtMillis else 0L,
        canSendMessages = canSendMessages,
        canSendMedia = canSendMedia,
        canSendLinks = canSendLinks,
        canAddMembers = canAddMembers,
        canEditInfo = canEditInfo,
        canPinMessages = canPinMessages,
        slowModeSeconds = slowModeSeconds,
        pinnedMessageId = pinnedMessageId,
        pinnedMessagePreview = pinnedMessagePreview,
        pinnedMessageSender = pinnedMessageSender,
        bannedMembersJson = encodeSpaceBannedMembers(bannedMembers.map { it.toModel(spaceId) }),
        createdAtMillis = createdAt,
        updatedAtMillis = updatedAt
    )

    fun toMemberEntities(): List<SpaceMemberEntity> = members.map { it.toEntity(spaceId) }
}

@JsonClass(generateAdapter = true)
data class CreateSpaceRestRequest(
    @Json(name = "space_id") val spaceId: String? = null,
    val name: String,
    val description: String = "",
    @Json(name = "owner_number") val ownerNumber: String,
    @Json(name = "owner_name") val ownerName: String = "",
    @Json(name = "avatar_tint_index") val avatarTintIndex: Int = 0,
    val members: List<SpaceMemberInputDto> = emptyList(),
    @Json(name = "can_send_messages") val canSendMessages: Boolean = true,
    @Json(name = "can_send_media") val canSendMedia: Boolean = true,
    @Json(name = "can_send_links") val canSendLinks: Boolean = true,
    @Json(name = "can_add_members") val canAddMembers: Boolean = true,
    @Json(name = "can_edit_info") val canEditInfo: Boolean = false,
    @Json(name = "can_pin_messages") val canPinMessages: Boolean = false,
    @Json(name = "slow_mode_seconds") val slowModeSeconds: Int = 0
)

@JsonClass(generateAdapter = true)
data class UpdateSpaceInfoRestRequest(
    @Json(name = "actor_number") val actorNumber: String,
    val name: String,
    val description: String = "",
    @Json(name = "avatar_tint_index") val avatarTintIndex: Int? = null,
    @Json(name = "avatar_base64") val avatarBase64: String? = null,
    @Json(name = "remove_avatar") val removeAvatar: Boolean = false
)

@JsonClass(generateAdapter = true)
data class SpaceAvatarResponse(
    @Json(name = "space_id") val spaceId: String = "",
    @Json(name = "avatar_base64") val avatarBase64: String = "",
    @Json(name = "avatar_updated_at") val avatarUpdatedAt: Long = 0L
)

@JsonClass(generateAdapter = true)
data class UpdateSpaceRulesRestRequest(
    @Json(name = "actor_number") val actorNumber: String,
    @Json(name = "can_send_messages") val canSendMessages: Boolean,
    @Json(name = "can_send_media") val canSendMedia: Boolean,
    @Json(name = "can_send_links") val canSendLinks: Boolean,
    @Json(name = "can_add_members") val canAddMembers: Boolean,
    @Json(name = "can_edit_info") val canEditInfo: Boolean,
    @Json(name = "can_pin_messages") val canPinMessages: Boolean,
    @Json(name = "slow_mode_seconds") val slowModeSeconds: Int
)

@JsonClass(generateAdapter = true)
data class AddSpaceMembersRestRequest(
    @Json(name = "actor_number") val actorNumber: String,
    val members: List<SpaceMemberInputDto>
)

@JsonClass(generateAdapter = true)
data class UpdateMemberRoleRestRequest(
    @Json(name = "actor_number") val actorNumber: String,
    val role: String,
    @Json(name = "admin_can_edit_info") val adminCanEditInfo: Boolean = false,
    @Json(name = "admin_can_delete_messages") val adminCanDeleteMessages: Boolean = false,
    @Json(name = "admin_can_restrict_members") val adminCanRestrictMembers: Boolean = false,
    @Json(name = "admin_can_pin_messages") val adminCanPinMessages: Boolean = false,
    @Json(name = "admin_can_add_members") val adminCanAddMembers: Boolean = false,
    @Json(name = "admin_can_manage_rules") val adminCanManageRules: Boolean = false,
    @Json(name = "is_restricted") val isRestricted: Boolean = false,
    @Json(name = "restricted_can_send_messages") val restrictedCanSendMessages: Boolean = false,
    @Json(name = "restricted_can_send_media") val restrictedCanSendMedia: Boolean = false,
    @Json(name = "restricted_can_send_links") val restrictedCanSendLinks: Boolean = false
)

@JsonClass(generateAdapter = true)
data class TransferOwnershipRestRequest(
    @Json(name = "actor_number") val actorNumber: String,
    @Json(name = "new_owner_number") val newOwnerNumber: String
)

@JsonClass(generateAdapter = true)
data class PinSpaceMessageRestRequest(
    @Json(name = "actor_number") val actorNumber: String,
    @Json(name = "message_id") val messageId: String? = null,
    val preview: String? = null,
    @Json(name = "sender_name") val senderName: String? = null
)

@JsonClass(generateAdapter = true)
data class SendSpaceMessageRestRequest(
    val id: String,
    @Json(name = "sender_number") val senderNumber: String,
    @Json(name = "sender_name") val senderName: String = "",
    val body: String = "",
    val timestamp: Long,
    @Json(name = "media_base64") val mediaBase64: String? = null,
    @Json(name = "media_mime_type") val mediaMimeType: String? = null
)

@JsonClass(generateAdapter = true)
data class DeleteSpaceMessageRestRequest(
    @Json(name = "actor_number") val actorNumber: String,
    @Json(name = "message_id") val messageId: String,
    @Json(name = "sender_number") val senderNumber: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)

@JsonClass(generateAdapter = true)
data class SendSpaceMessageResponse(
    val status: String = "ok",
    val id: String = ""
)

@JsonClass(generateAdapter = true)
data class BanSpaceMemberRestRequest(
    @Json(name = "actor_number") val actorNumber: String,
    @Json(name = "display_name") val displayName: String = ""
)

@JsonClass(generateAdapter = true)
data class SpacePrivacyResponse(
    @Json(name = "who_can_add") val whoCanAdd: String = "EVERYONE",
    @Json(name = "updated_at") val updatedAt: Long = 0L
)

@JsonClass(generateAdapter = true)
data class UpdateSpacePrivacyRestRequest(
    @Json(name = "actor_number") val actorNumber: String,
    @Json(name = "device_id") val deviceId: String = "",
    @Json(name = "who_can_add") val whoCanAdd: String
)
