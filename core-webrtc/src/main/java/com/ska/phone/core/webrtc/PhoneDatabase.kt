package com.ska.phone.core.webrtc

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "call_notes")
data class CallNoteEntity(
    @PrimaryKey val normalizedNumber: String,
    val note: String,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "virtual_contacts")
data class VirtualContactEntity(
    @PrimaryKey val id: String,
    val firstName: String,
    val lastName: String,
    val displayName: String,
    val phoneNumber: String,
    val primaryLabel: String = "VoIP",
    val extraNumbersJson: String = "",
    val email: String = "",
    val note: String = "",
    val updatedAtMillis: Long = System.currentTimeMillis()
)

fun encodeVirtualExtraNumbers(extras: List<Pair<String, String>>): String {
    val clean = extras.mapNotNull { (rawNum, rawLabel) ->
        val num = rawNum.trim()
        if (num.isBlank()) null else num to rawLabel.ifBlank { "Mobile" }
    }
    if (clean.isEmpty()) return ""
    val array = org.json.JSONArray()
    clean.forEach { (num, label) ->
        val obj = org.json.JSONObject()
        obj.put("number", num)
        obj.put("label", label)
        array.put(obj)
    }
    return array.toString()
}

fun VirtualContactEntity.allNumberPairs(defaultLabel: String = primaryLabel): List<Pair<String, String>> {
    val result = mutableListOf(phoneNumber to defaultLabel.ifBlank { "VoIP" })
    if (extraNumbersJson.isNotBlank()) {
        runCatching {
            val array = org.json.JSONArray(extraNumbersJson)
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val num = obj.optString("number").trim()
                if (num.isNotBlank()) {
                    val label = obj.optString("label").ifBlank { "Mobile" }
                    result.add(num to label)
                }
            }
        }
    }
    return result
}

enum class WebRtcMessageStatus {
    QUEUED,
    SENDING,
    SENT,
    DELIVERED,
    READ,
    FAILED
}

enum class PhotoTimerMode(
    val shortBadge: String,
    val displayLabel: String,
    val durationSeconds: Int
) {
    ALWAYS("A", "Always", 0),
    ONCE("1", "Once", 0),
    SEC_10("10s", "10 seconds", 10),
    SEC_30("30s", "30 seconds", 30);

    fun nextMode(): PhotoTimerMode {
        val values = entries
        return values[(ordinal + 1) % values.size]
    }

    companion object {
        fun fromRaw(raw: String?): PhotoTimerMode {
            return when (raw?.trim()?.uppercase()) {
                "ONCE", "1" -> ONCE
                "SEC_10", "10S", "10" -> SEC_10
                "SEC_30", "30S", "30" -> SEC_30
                else -> ALWAYS
            }
        }
    }
}

@Entity(tableName = "webrtc_messages")
data class WebRtcMessageEntity(
    @PrimaryKey val id: String,
    val peerNumber: String,
    val body: String,
    val isOutgoing: Boolean,
    val status: String,
    val isRead: Boolean,
    val timestampMillis: Long,
    val mediaUri: String? = null,
    val mediaMimeType: String? = null,
    val mediaSizeBytes: Int = 0,
    val photoTimerMode: String = PhotoTimerMode.ALWAYS.name,
    val photoExpired: Boolean = false,
    val disappearingTtlSeconds: Long = 0L,
    val expiresAtMillis: Long? = null,
    val deletedForEveryone: Boolean = false
)

@Entity(tableName = "chat_disappearing_settings")
data class ChatDisappearingSettingEntity(
    @PrimaryKey val normalizedPeerNumber: String,
    val durationSeconds: Long,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "cached_link_previews")
data class CachedLinkPreviewEntity(
    @PrimaryKey val url: String,
    val domain: String,
    val title: String,
    val description: String? = null,
    val imageUrl: String? = null,
    val localThumbnailPath: String? = null,
    val fetchedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "virtual_call_records")
data class VirtualCallRecordEntity(
    @PrimaryKey val id: String,
    val peerNumber: String,
    val peerName: String,
    val direction: String,
    val timestampMillis: Long,
    val durationSeconds: Long
)

@Entity(tableName = "blocked_numbers")
data class BlockedNumberEntity(
    @PrimaryKey val normalizedNumber: String,
    val displayNumber: String,
    val label: String = "",
    val blockedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "caller_feedback")
data class CallerFeedbackEntity(
    @PrimaryKey val normalizedNumber: String,
    val feedbackType: String,
    val category: String = "",
    val label: String = "",
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Dao
interface CallNoteDao {
    @Query("SELECT * FROM call_notes")
    fun observeAll(): Flow<List<CallNoteEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: CallNoteEntity)

    @Query("DELETE FROM call_notes WHERE normalizedNumber = :number")
    suspend fun deleteByNumber(number: String)
}

@Dao
interface VirtualContactDao {
    @Query("SELECT * FROM virtual_contacts ORDER BY displayName ASC")
    fun observeAll(): Flow<List<VirtualContactEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: VirtualContactEntity)

    @Query("DELETE FROM virtual_contacts WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface WebRtcMessageDao {
    @Query("SELECT * FROM webrtc_messages ORDER BY timestampMillis DESC")
    fun observeAll(): Flow<List<WebRtcMessageEntity>>

    @Query("SELECT * FROM webrtc_messages WHERE peerNumber = :peerNumber ORDER BY timestampMillis ASC")
    fun observeConversation(peerNumber: String): Flow<List<WebRtcMessageEntity>>

    @Query("SELECT * FROM webrtc_messages WHERE status = :status ORDER BY timestampMillis ASC")
    suspend fun getByStatus(status: String): List<WebRtcMessageEntity>

    @Query("SELECT * FROM webrtc_messages WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): WebRtcMessageEntity?

    @Query("SELECT id FROM webrtc_messages WHERE peerNumber = :peerNumber AND isOutgoing = 0 AND isRead = 0")
    suspend fun getUnreadIncomingIds(peerNumber: String): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: WebRtcMessageEntity)

    @Query("UPDATE webrtc_messages SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: String, status: String)

    @Query("UPDATE webrtc_messages SET isRead = 1 WHERE peerNumber = :peerNumber AND isOutgoing = 0")
    suspend fun markConversationRead(peerNumber: String)

    @Query("UPDATE webrtc_messages SET photoExpired = 1, mediaUri = NULL WHERE id = :id")
    suspend fun markPhotoExpired(id: String)

    @Query("UPDATE webrtc_messages SET deletedForEveryone = 1, body = '', mediaUri = NULL, mediaMimeType = NULL, mediaSizeBytes = 0 WHERE id = :id")
    suspend fun markDeletedForEveryone(id: String)

    @Query("SELECT * FROM webrtc_messages WHERE expiresAtMillis IS NOT NULL AND expiresAtMillis > 0 AND expiresAtMillis <= :nowMillis")
    suspend fun getExpiredMessages(nowMillis: Long): List<WebRtcMessageEntity>

    @Query("DELETE FROM webrtc_messages WHERE expiresAtMillis IS NOT NULL AND expiresAtMillis > 0 AND expiresAtMillis <= :nowMillis")
    suspend fun deleteExpiredMessages(nowMillis: Long)

    @Query("DELETE FROM webrtc_messages WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM webrtc_messages WHERE peerNumber = :peerNumber")
    suspend fun deleteConversation(peerNumber: String)
}

@Dao
interface ChatDisappearingSettingDao {
    @Query("SELECT * FROM chat_disappearing_settings")
    fun observeAll(): Flow<List<ChatDisappearingSettingEntity>>

    @Query("SELECT * FROM chat_disappearing_settings WHERE normalizedPeerNumber = :peerNumber LIMIT 1")
    suspend fun getForPeer(peerNumber: String): ChatDisappearingSettingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ChatDisappearingSettingEntity)

    @Query("DELETE FROM chat_disappearing_settings WHERE normalizedPeerNumber = :peerNumber")
    suspend fun deleteForPeer(peerNumber: String)
}

@Dao
interface CachedLinkPreviewDao {
    @Query("SELECT * FROM cached_link_previews WHERE url = :url LIMIT 1")
    suspend fun getByUrl(url: String): CachedLinkPreviewEntity?

    @Query("SELECT * FROM cached_link_previews WHERE imageUrl = :imageUrl LIMIT 1")
    suspend fun getByImageUrl(imageUrl: String): CachedLinkPreviewEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: CachedLinkPreviewEntity)

    @Query("UPDATE cached_link_previews SET localThumbnailPath = :localPath WHERE imageUrl = :imageUrl")
    suspend fun updateLocalThumbnailPath(imageUrl: String, localPath: String)
}

@Dao
interface VirtualCallRecordDao {
    @Query("SELECT * FROM virtual_call_records ORDER BY timestampMillis DESC")
    fun observeAll(): Flow<List<VirtualCallRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: VirtualCallRecordEntity)

    @Query("DELETE FROM virtual_call_records WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM virtual_call_records")
    suspend fun clearAll()
}

@Dao
interface BlockedNumberDao {
    @Query("SELECT * FROM blocked_numbers ORDER BY blockedAtMillis DESC")
    fun observeAll(): Flow<List<BlockedNumberEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: BlockedNumberEntity)

    @Query("DELETE FROM blocked_numbers WHERE normalizedNumber = :number")
    suspend fun deleteByNumber(number: String)
}

@Dao
interface CallerFeedbackDao {
    @Query("SELECT * FROM caller_feedback")
    fun observeAll(): Flow<List<CallerFeedbackEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: CallerFeedbackEntity)

    @Query("DELETE FROM caller_feedback WHERE normalizedNumber = :number")
    suspend fun deleteByNumber(number: String)
}

enum class ScheduledMessageStatus {
    SCHEDULED,
    SENT,
    FAILED,
    CANCELLED
}

@Entity(tableName = "scheduled_messages")
data class ScheduledMessageEntity(
    @PrimaryKey val id: String,
    val peerAddress: String,
    val peerName: String,
    val body: String,
    val channel: String,
    val simSubscriptionId: Int? = null,
    val scheduledAtMillis: Long,
    val status: String = ScheduledMessageStatus.SCHEDULED.name,
    val errorMessage: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Dao
interface ScheduledMessageDao {
    @Query("SELECT * FROM scheduled_messages ORDER BY scheduledAtMillis ASC")
    fun observeAll(): Flow<List<ScheduledMessageEntity>>

    @Query("SELECT * FROM scheduled_messages WHERE status = :status ORDER BY scheduledAtMillis ASC")
    suspend fun getByStatus(status: String): List<ScheduledMessageEntity>

    @Query("SELECT * FROM scheduled_messages WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ScheduledMessageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ScheduledMessageEntity)

    @Query("UPDATE scheduled_messages SET status = :status, errorMessage = :errorMessage WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, errorMessage: String? = null)

    @Query("DELETE FROM scheduled_messages WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Entity(tableName = "voicemails")
data class VoicemailEntity(
    @PrimaryKey val id: String,
    val peerNumber: String,
    val peerName: String,
    val audioUri: String,
    val durationSeconds: Int,
    val timestampMillis: Long,
    val isRead: Boolean = false,
    val isOutgoing: Boolean = false
)

@Dao
interface VoicemailDao {
    @Query("SELECT * FROM voicemails ORDER BY timestampMillis DESC")
    fun observeAll(): Flow<List<VoicemailEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: VoicemailEntity)

    @Query("UPDATE voicemails SET isRead = 1 WHERE id = :id")
    suspend fun markRead(id: String)

    @Query("DELETE FROM voicemails WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Entity(tableName = "call_recordings")
data class CallRecordingEntity(
    @PrimaryKey val id: String,
    val peerNumber: String,
    val peerName: String,
    val channel: String,
    val filePath: String,
    val durationSeconds: Int,
    val fileSizeBytes: Long,
    val timestampMillis: Long,
    val isTwoWay: Boolean = false
)

@Dao
interface CallRecordingDao {
    @Query("SELECT * FROM call_recordings ORDER BY timestampMillis DESC")
    fun observeAll(): Flow<List<CallRecordingEntity>>

    @Query("SELECT * FROM call_recordings WHERE timestampMillis < :cutoffMillis")
    suspend fun getOlderThan(cutoffMillis: Long): List<CallRecordingEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: CallRecordingEntity)

    @Query("DELETE FROM call_recordings WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM call_recordings")
    suspend fun clearAll()
}

@Database(
    entities = [
        CallNoteEntity::class,
        VirtualContactEntity::class,
        WebRtcMessageEntity::class,
        VirtualCallRecordEntity::class,
        BlockedNumberEntity::class,
        CallerFeedbackEntity::class,
        ScheduledMessageEntity::class,
        VoicemailEntity::class,
        CallRecordingEntity::class,
        ChatDisappearingSettingEntity::class,
        CachedLinkPreviewEntity::class,
        SpaceEntity::class,
        SpaceMemberEntity::class,
        SpaceMessageEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class PhoneDatabase : RoomDatabase() {
    abstract fun callNoteDao(): CallNoteDao
    abstract fun virtualContactDao(): VirtualContactDao
    abstract fun webRtcMessageDao(): WebRtcMessageDao
    abstract fun virtualCallRecordDao(): VirtualCallRecordDao
    abstract fun blockedNumberDao(): BlockedNumberDao
    abstract fun callerFeedbackDao(): CallerFeedbackDao
    abstract fun scheduledMessageDao(): ScheduledMessageDao
    abstract fun voicemailDao(): VoicemailDao
    abstract fun callRecordingDao(): CallRecordingDao
    abstract fun chatDisappearingSettingDao(): ChatDisappearingSettingDao
    abstract fun cachedLinkPreviewDao(): CachedLinkPreviewDao
    abstract fun spaceDao(): SpaceDao
    abstract fun spaceMemberDao(): SpaceMemberDao
    abstract fun spaceMessageDao(): SpaceMessageDao
}
