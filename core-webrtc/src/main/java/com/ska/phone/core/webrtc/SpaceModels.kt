package com.ska.phone.core.webrtc

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

enum class SpaceRole {
    OWNER,
    ADMIN,
    MEMBER;

    companion object {
        fun fromRaw(raw: String?): SpaceRole {
            return when (raw?.trim()?.uppercase()) {
                "OWNER" -> OWNER
                "ADMIN" -> ADMIN
                else -> MEMBER
            }
        }
    }
}

val SPACE_SLOW_MODE_OPTIONS: List<Pair<Int, String>> = listOf(
    0 to "Off",
    10 to "10s",
    30 to "30s",
    60 to "1m",
    300 to "5m",
    900 to "15m",
    3600 to "1h"
)

fun formatSlowModeLabel(seconds: Int): String {
    return when {
        seconds <= 0 -> "Off"
        seconds < 60 -> "${seconds}s"
        seconds == 60 -> "1m"
        seconds < 3600 -> "${seconds / 60}m"
        else -> "${seconds / 3600}h"
    }
}

@Entity(tableName = "spaces")
data class SpaceEntity(
    @PrimaryKey val spaceId: String,
    val name: String,
    val description: String = "",
    val ownerNumber: String,
    val avatarTintIndex: Int = 0,
    val avatarLocalUri: String? = null,
    val avatarUpdatedAtMillis: Long = 0L,
    val canSendMessages: Boolean = true,
    val canSendMedia: Boolean = true,
    val canSendLinks: Boolean = true,
    val canAddMembers: Boolean = true,
    val canEditInfo: Boolean = false,
    val canPinMessages: Boolean = false,
    val slowModeSeconds: Int = 0,
    val pinnedMessageId: String? = null,
    val pinnedMessagePreview: String? = null,
    val pinnedMessageSender: String? = null,
    val bannedMembersJson: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

data class SpaceBannedMember(
    val spaceId: String,
    val memberNumber: String,
    val displayName: String,
    val bannedBy: String = "",
    val bannedAtMillis: Long = 0L
)

fun encodeSpaceBannedMembers(items: List<SpaceBannedMember>): String {
    if (items.isEmpty()) return ""
    val array = org.json.JSONArray()
    items.forEach { item ->
        val obj = org.json.JSONObject()
        obj.put("space_id", item.spaceId)
        obj.put("member_number", item.memberNumber)
        obj.put("display_name", item.displayName)
        obj.put("banned_by", item.bannedBy)
        obj.put("banned_at", item.bannedAtMillis)
        array.put(obj)
    }
    return array.toString()
}

fun decodeSpaceBannedMembers(rawJson: String): List<SpaceBannedMember> {
    if (rawJson.isBlank()) return emptyList()
    return runCatching {
        val array = org.json.JSONArray(rawJson)
        buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val num = obj.optString("member_number").trim()
                if (num.isNotBlank()) {
                    add(
                        SpaceBannedMember(
                            spaceId = obj.optString("space_id"),
                            memberNumber = num,
                            displayName = obj.optString("display_name").ifBlank { num },
                            bannedBy = obj.optString("banned_by"),
                            bannedAtMillis = obj.optLong("banned_at", 0L)
                        )
                    )
                }
            }
        }
    }.getOrDefault(emptyList())
}

@Entity(
    tableName = "space_members",
    primaryKeys = ["spaceId", "memberNumber"]
)
data class SpaceMemberEntity(
    val spaceId: String,
    val memberNumber: String,
    val displayName: String = "",
    val role: String = SpaceRole.MEMBER.name,
    val isRegisteredOnSmsip: Boolean = true,
    val adminCanEditInfo: Boolean = false,
    val adminCanDeleteMessages: Boolean = false,
    val adminCanRestrictMembers: Boolean = false,
    val adminCanPinMessages: Boolean = false,
    val adminCanAddMembers: Boolean = false,
    val adminCanManageRules: Boolean = false,
    val isRestricted: Boolean = false,
    val restrictedCanSendMessages: Boolean = false,
    val restrictedCanSendMedia: Boolean = false,
    val restrictedCanSendLinks: Boolean = false,
    val lastSentAtMillis: Long = 0L,
    val joinedAtMillis: Long = System.currentTimeMillis()
) {
    val spaceRole: SpaceRole get() = SpaceRole.fromRaw(role)
}

@Entity(tableName = "space_messages")
data class SpaceMessageEntity(
    @PrimaryKey val id: String,
    val spaceId: String,
    val senderNumber: String,
    val senderName: String = "",
    val body: String,
    val isOutgoing: Boolean,
    val isSystemEvent: Boolean = false,
    val status: String = WebRtcMessageStatus.SENT.name,
    val isRead: Boolean = false,
    val timestampMillis: Long = System.currentTimeMillis(),
    val mediaUri: String? = null,
    val mediaMimeType: String? = null,
    val mediaSizeBytes: Int = 0,
    val deletedForEveryone: Boolean = false
)

data class SpaceEffectivePermissions(
    val role: SpaceRole,
    val canSendMessages: Boolean,
    val canSendMedia: Boolean,
    val canSendLinks: Boolean,
    val canAddMembers: Boolean,
    val canEditInfo: Boolean,
    val canPinMessages: Boolean,
    val canDeleteAnyMessage: Boolean,
    val canRestrictMembers: Boolean,
    val canManageRules: Boolean,
    val canManageAdmins: Boolean,
    val canTransferOwnership: Boolean,
    val isSlowModeExempt: Boolean,
    val disabledReason: String? = null
)

fun evaluateSpacePermissions(
    space: SpaceEntity,
    member: SpaceMemberEntity?
): SpaceEffectivePermissions {
    val role = member?.spaceRole ?: SpaceRole.MEMBER
    if (role == SpaceRole.OWNER) {
        return SpaceEffectivePermissions(
            role = SpaceRole.OWNER,
            canSendMessages = true,
            canSendMedia = true,
            canSendLinks = true,
            canAddMembers = true,
            canEditInfo = true,
            canPinMessages = true,
            canDeleteAnyMessage = true,
            canRestrictMembers = true,
            canManageRules = true,
            canManageAdmins = true,
            canTransferOwnership = true,
            isSlowModeExempt = true
        )
    }
    if (role == SpaceRole.ADMIN && member != null) {
        return SpaceEffectivePermissions(
            role = SpaceRole.ADMIN,
            canSendMessages = true,
            canSendMedia = true,
            canSendLinks = true,
            canAddMembers = space.canAddMembers || member.adminCanAddMembers,
            canEditInfo = space.canEditInfo || member.adminCanEditInfo,
            canPinMessages = space.canPinMessages || member.adminCanPinMessages,
            canDeleteAnyMessage = member.adminCanDeleteMessages,
            canRestrictMembers = member.adminCanRestrictMembers,
            canManageRules = member.adminCanManageRules,
            canManageAdmins = false,
            canTransferOwnership = false,
            isSlowModeExempt = true
        )
    }
    val restricted = member?.isRestricted == true
    val canSend = if (restricted) {
        space.canSendMessages && member.restrictedCanSendMessages
    } else {
        space.canSendMessages
    }
    val canMedia = canSend && if (restricted) {
        space.canSendMedia && member.restrictedCanSendMedia
    } else {
        space.canSendMedia
    }
    val canLinks = canSend && if (restricted) {
        space.canSendLinks && member.restrictedCanSendLinks
    } else {
        space.canSendLinks
    }
    val reason = when {
        !space.canSendMessages -> "Only admins can send messages"
        restricted && !member.restrictedCanSendMessages -> "You are restricted from sending messages"
        else -> null
    }
    return SpaceEffectivePermissions(
        role = SpaceRole.MEMBER,
        canSendMessages = canSend,
        canSendMedia = canMedia,
        canSendLinks = canLinks,
        canAddMembers = space.canAddMembers && !restricted,
        canEditInfo = space.canEditInfo && !restricted,
        canPinMessages = space.canPinMessages && !restricted,
        canDeleteAnyMessage = false,
        canRestrictMembers = false,
        canManageRules = false,
        canManageAdmins = false,
        canTransferOwnership = false,
        isSlowModeExempt = false,
        disabledReason = reason
    )
}

fun containsUrl(text: String): Boolean {
    val regex = Regex("""(https?://\S+|www\.\S+|[a-zA-Z0-9-]+\.(com|in|org|net|io|co|me|dev|app|ai)\b)""", RegexOption.IGNORE_CASE)
    return regex.containsMatchIn(text)
}

@Dao
interface SpaceDao {
    @Query("SELECT * FROM spaces ORDER BY updatedAtMillis DESC")
    fun observeAll(): Flow<List<SpaceEntity>>

    @Query("SELECT * FROM spaces")
    suspend fun getAll(): List<SpaceEntity>

    @Query("SELECT * FROM spaces WHERE spaceId = :spaceId LIMIT 1")
    fun observeById(spaceId: String): Flow<SpaceEntity?>

    @Query("SELECT * FROM spaces WHERE spaceId = :spaceId LIMIT 1")
    suspend fun getById(spaceId: String): SpaceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(space: SpaceEntity)

    @Query("DELETE FROM spaces WHERE spaceId = :spaceId")
    suspend fun deleteById(spaceId: String)

    @Query("UPDATE spaces SET updatedAtMillis = :updatedAtMillis WHERE spaceId = :spaceId")
    suspend fun touchUpdatedAt(spaceId: String, updatedAtMillis: Long)

    @Query("UPDATE spaces SET avatarLocalUri = :avatarLocalUri, avatarUpdatedAtMillis = :avatarUpdatedAtMillis WHERE spaceId = :spaceId")
    suspend fun updateAvatarLocal(spaceId: String, avatarLocalUri: String?, avatarUpdatedAtMillis: Long)
}

@Dao
interface SpaceMemberDao {
    @Query("SELECT * FROM space_members ORDER BY joinedAtMillis ASC")
    fun observeAll(): Flow<List<SpaceMemberEntity>>

    @Query("SELECT * FROM space_members WHERE spaceId = :spaceId ORDER BY CASE role WHEN 'OWNER' THEN 0 WHEN 'ADMIN' THEN 1 ELSE 2 END, displayName ASC, joinedAtMillis ASC")
    fun observeForSpace(spaceId: String): Flow<List<SpaceMemberEntity>>

    @Query("SELECT * FROM space_members WHERE spaceId = :spaceId")
    suspend fun getForSpace(spaceId: String): List<SpaceMemberEntity>

    @Query("SELECT * FROM space_members WHERE spaceId = :spaceId AND memberNumber = :memberNumber LIMIT 1")
    suspend fun getMember(spaceId: String, memberNumber: String): SpaceMemberEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(member: SpaceMemberEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(members: List<SpaceMemberEntity>)

    @Query("DELETE FROM space_members WHERE spaceId = :spaceId AND memberNumber = :memberNumber")
    suspend fun deleteMember(spaceId: String, memberNumber: String)

    @Query("DELETE FROM space_members WHERE spaceId = :spaceId")
    suspend fun deleteAllForSpace(spaceId: String)

    @Query("UPDATE space_members SET lastSentAtMillis = :timestampMillis WHERE spaceId = :spaceId AND memberNumber = :memberNumber")
    suspend fun updateLastSentAt(spaceId: String, memberNumber: String, timestampMillis: Long)
}

@Dao
interface SpaceMessageDao {
    @Query("SELECT * FROM space_messages ORDER BY timestampMillis DESC")
    fun observeAll(): Flow<List<SpaceMessageEntity>>

    @Query("SELECT * FROM space_messages WHERE spaceId = :spaceId ORDER BY timestampMillis ASC")
    fun observeForSpace(spaceId: String): Flow<List<SpaceMessageEntity>>

    @Query("SELECT * FROM space_messages WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): SpaceMessageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(message: SpaceMessageEntity)

    @Query("UPDATE space_messages SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: String, status: String)

    @Query("UPDATE space_messages SET isRead = 1 WHERE spaceId = :spaceId AND isOutgoing = 0")
    suspend fun markSpaceRead(spaceId: String)

    @Query("UPDATE space_messages SET deletedForEveryone = 1, body = '', mediaUri = NULL, mediaMimeType = NULL, mediaSizeBytes = 0 WHERE id = :id")
    suspend fun markDeletedForEveryone(id: String)

    @Query("DELETE FROM space_messages WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM space_messages WHERE spaceId = :spaceId")
    suspend fun deleteAllForSpace(spaceId: String)
}
