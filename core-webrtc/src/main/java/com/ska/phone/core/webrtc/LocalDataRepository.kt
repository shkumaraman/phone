package com.ska.phone.core.webrtc

import kotlinx.coroutines.flow.Flow
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LocalDataRepository @Inject constructor(
    private val callNoteDao: CallNoteDao,
    private val virtualContactDao: VirtualContactDao,
    private val webRtcMessageDao: WebRtcMessageDao,
    private val virtualCallRecordDao: VirtualCallRecordDao,
    private val blockedNumberDao: BlockedNumberDao,
    private val callerFeedbackDao: CallerFeedbackDao,
    private val scheduledMessageDao: ScheduledMessageDao,
    private val voicemailDao: VoicemailDao,
    private val callRecordingDao: CallRecordingDao
) {
    val callNotes: Flow<List<CallNoteEntity>> = callNoteDao.observeAll()
    val virtualContacts: Flow<List<VirtualContactEntity>> = virtualContactDao.observeAll()
    val allWebRtcMessages: Flow<List<WebRtcMessageEntity>> = webRtcMessageDao.observeAll()
    val virtualCallRecords: Flow<List<VirtualCallRecordEntity>> = virtualCallRecordDao.observeAll()
    val blockedNumbers: Flow<List<BlockedNumberEntity>> = blockedNumberDao.observeAll()
    val callerFeedback: Flow<List<CallerFeedbackEntity>> = callerFeedbackDao.observeAll()
    val scheduledMessages: Flow<List<ScheduledMessageEntity>> = scheduledMessageDao.observeAll()
    val voicemails: Flow<List<VoicemailEntity>> = voicemailDao.observeAll()
    val callRecordings: Flow<List<CallRecordingEntity>> = callRecordingDao.observeAll()

    fun observeWebRtcConversation(peerNumber: String): Flow<List<WebRtcMessageEntity>> {
        val normalized = IndianVirtualNumberGenerator.normalizeToE164(peerNumber)
        return webRtcMessageDao.observeConversation(normalized)
    }

    suspend fun saveCallNote(number: String, note: String) {
        val normalized = normalizeDigits(number)
        if (normalized.isBlank()) return
        if (note.isBlank()) {
            callNoteDao.deleteByNumber(normalized)
        } else {
            callNoteDao.upsert(
                CallNoteEntity(
                    normalizedNumber = normalized,
                    note = note.trim(),
                    updatedAtMillis = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun saveVirtualContact(
        id: String?,
        firstName: String,
        lastName: String,
        phoneNumber: String,
        email: String,
        note: String
    ): String {
        val finalId = id?.takeIf { it.isNotBlank() } ?: "vc_${UUID.randomUUID()}"
        val display = listOf(firstName.trim(), lastName.trim()).filter { it.isNotEmpty() }.joinToString(" ")
            .ifBlank { phoneNumber.trim() }
        val formattedNumber = IndianVirtualNumberGenerator.formatDisplay(phoneNumber)
        virtualContactDao.upsert(
            VirtualContactEntity(
                id = finalId,
                firstName = firstName.trim(),
                lastName = lastName.trim(),
                displayName = display,
                phoneNumber = formattedNumber,
                email = email.trim(),
                note = note.trim(),
                updatedAtMillis = System.currentTimeMillis()
            )
        )
        return finalId
    }

    suspend fun deleteVirtualContact(id: String) {
        virtualContactDao.deleteById(id)
    }

    suspend fun saveWebRtcMessage(entity: WebRtcMessageEntity) {
        webRtcMessageDao.upsert(entity)
    }

    suspend fun updateWebRtcMessageStatus(id: String, status: WebRtcMessageStatus) {
        val current = webRtcMessageDao.getById(id)?.status
        if (current != null && !canAdvanceMessageStatus(current, status)) {
            return
        }
        webRtcMessageDao.updateStatus(id, status.name)
    }

    private fun canAdvanceMessageStatus(currentRaw: String, next: WebRtcMessageStatus): Boolean {
        val current = runCatching { WebRtcMessageStatus.valueOf(currentRaw.uppercase()) }.getOrNull()
            ?: return true
        if (current == next) return false
        if (current == WebRtcMessageStatus.READ) return false
        if (next == WebRtcMessageStatus.FAILED) {
            return current == WebRtcMessageStatus.QUEUED || current == WebRtcMessageStatus.SENDING
        }
        val rank = { s: WebRtcMessageStatus ->
            when (s) {
                WebRtcMessageStatus.FAILED -> 0
                WebRtcMessageStatus.QUEUED -> 1
                WebRtcMessageStatus.SENDING -> 2
                WebRtcMessageStatus.SENT -> 3
                WebRtcMessageStatus.DELIVERED -> 4
                WebRtcMessageStatus.READ -> 5
            }
        }
        return rank(next) >= rank(current)
    }

    suspend fun getQueuedMessages(): List<WebRtcMessageEntity> {
        return webRtcMessageDao.getByStatus(WebRtcMessageStatus.QUEUED.name)
    }

    suspend fun getUnreadIncomingIds(peerNumber: String): List<String> {
        val normalized = IndianVirtualNumberGenerator.normalizeToE164(peerNumber)
        return webRtcMessageDao.getUnreadIncomingIds(normalized)
    }

    suspend fun markWebRtcConversationRead(peerNumber: String) {
        val normalized = IndianVirtualNumberGenerator.normalizeToE164(peerNumber)
        webRtcMessageDao.markConversationRead(normalized)
    }

    suspend fun deleteWebRtcMessage(id: String) {
        webRtcMessageDao.deleteById(id)
    }

    suspend fun deleteWebRtcConversation(peerNumber: String) {
        val normalized = IndianVirtualNumberGenerator.normalizeToE164(peerNumber)
        webRtcMessageDao.deleteConversation(normalized)
    }

    suspend fun recordVirtualCall(
        peerNumber: String,
        peerName: String,
        direction: String,
        durationSeconds: Long
    ) {
        virtualCallRecordDao.insert(
            VirtualCallRecordEntity(
                id = "voip_${UUID.randomUUID()}",
                peerNumber = IndianVirtualNumberGenerator.normalizeToE164(peerNumber),
                peerName = peerName.ifBlank { peerNumber },
                direction = direction,
                timestampMillis = System.currentTimeMillis(),
                durationSeconds = durationSeconds
            )
        )
    }

    suspend fun deleteVirtualCallRecord(id: String) {
        virtualCallRecordDao.deleteById(id)
    }

    suspend fun clearAllVirtualCallRecords() {
        virtualCallRecordDao.clearAll()
    }

    suspend fun blockNumber(number: String, label: String = "") {
        val normalized = normalizeDigits(number)
        if (normalized.isBlank()) return
        blockedNumberDao.upsert(
            BlockedNumberEntity(
                normalizedNumber = normalized,
                displayNumber = number.trim(),
                label = label.trim(),
                blockedAtMillis = System.currentTimeMillis()
            )
        )
    }

    suspend fun unblockNumber(number: String) {
        val normalized = normalizeDigits(number)
        blockedNumberDao.deleteByNumber(normalized)
    }

    suspend fun saveCallerFeedback(
        number: String,
        feedbackType: String,
        category: String = "",
        label: String = ""
    ) {
        val normalized = normalizeDigits(number)
        if (normalized.isBlank()) return
        callerFeedbackDao.upsert(
            CallerFeedbackEntity(
                normalizedNumber = normalized,
                feedbackType = feedbackType.trim().uppercase(),
                category = category.trim(),
                label = label.trim(),
                updatedAtMillis = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteCallerFeedback(number: String) {
        val normalized = normalizeDigits(number)
        if (normalized.isBlank()) return
        callerFeedbackDao.deleteByNumber(normalized)
    }

    suspend fun saveScheduledMessage(entity: ScheduledMessageEntity) {
        scheduledMessageDao.upsert(entity)
    }

    suspend fun getPendingScheduledMessages(): List<ScheduledMessageEntity> {
        return scheduledMessageDao.getByStatus(ScheduledMessageStatus.SCHEDULED.name)
    }

    suspend fun getScheduledMessageById(id: String): ScheduledMessageEntity? {
        return scheduledMessageDao.getById(id)
    }

    suspend fun updateScheduledMessageStatus(
        id: String,
        status: ScheduledMessageStatus,
        errorMessage: String? = null
    ) {
        scheduledMessageDao.updateStatus(id, status.name, errorMessage)
    }

    suspend fun deleteScheduledMessage(id: String) {
        scheduledMessageDao.deleteById(id)
    }

    suspend fun saveVoicemail(entity: VoicemailEntity) {
        voicemailDao.upsert(entity)
    }

    suspend fun markVoicemailRead(id: String) {
        voicemailDao.markRead(id)
    }

    suspend fun deleteVoicemail(id: String) {
        voicemailDao.deleteById(id)
    }

    suspend fun saveCallRecording(entity: CallRecordingEntity) {
        callRecordingDao.upsert(entity)
    }

    suspend fun deleteCallRecording(id: String) {
        callRecordingDao.deleteById(id)
    }

    suspend fun clearAllCallRecordings() {
        callRecordingDao.clearAll()
    }

    suspend fun getCallRecordingsOlderThan(cutoffMillis: Long): List<CallRecordingEntity> {
        return callRecordingDao.getOlderThan(cutoffMillis)
    }

    private fun normalizeDigits(raw: String): String {
        val trimmed = raw.trim()
        val hasPlus = trimmed.startsWith("+")
        val digits = trimmed.filter { it.isDigit() }
        return if (hasPlus && digits.isNotEmpty()) "+$digits" else digits
    }
}
