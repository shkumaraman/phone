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
    val email: String = "",
    val note: String = "",
    val updatedAtMillis: Long = System.currentTimeMillis()
)

enum class WebRtcMessageStatus {
    QUEUED,
    SENDING,
    SENT,
    DELIVERED,
    FAILED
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
    val mediaSizeBytes: Int = 0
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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: WebRtcMessageEntity)

    @Query("UPDATE webrtc_messages SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: String, status: String)

    @Query("UPDATE webrtc_messages SET isRead = 1 WHERE peerNumber = :peerNumber AND isOutgoing = 0")
    suspend fun markConversationRead(peerNumber: String)

    @Query("DELETE FROM webrtc_messages WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM webrtc_messages WHERE peerNumber = :peerNumber")
    suspend fun deleteConversation(peerNumber: String)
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

@Database(
    entities = [
        CallNoteEntity::class,
        VirtualContactEntity::class,
        WebRtcMessageEntity::class,
        VirtualCallRecordEntity::class,
        BlockedNumberEntity::class,
        CallerFeedbackEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class PhoneDatabase : RoomDatabase() {
    abstract fun callNoteDao(): CallNoteDao
    abstract fun virtualContactDao(): VirtualContactDao
    abstract fun webRtcMessageDao(): WebRtcMessageDao
    abstract fun virtualCallRecordDao(): VirtualCallRecordDao
    abstract fun blockedNumberDao(): BlockedNumberDao
    abstract fun callerFeedbackDao(): CallerFeedbackDao
}
