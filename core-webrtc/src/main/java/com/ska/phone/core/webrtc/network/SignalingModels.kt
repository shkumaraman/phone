package com.ska.phone.core.webrtc.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

enum class SignalingConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR
}

enum class PeerAvailability {
    CHECKING,
    ONLINE,
    OFFLINE,
    INACTIVE,
    UNREGISTERED,
    UNKNOWN
}

@JsonClass(generateAdapter = true)
data class HealthResponse(
    val status: String = "ok",
    val version: String? = null,
    @Json(name = "active_numbers") val activeNumbers: Int? = null,
    @Json(name = "inactive_numbers") val inactiveNumbers: Int? = null,
    @Json(name = "retention_days") val retentionDays: Int? = null,
    @Json(name = "fcm_configured") val fcmConfigured: Boolean? = null
)

@JsonClass(generateAdapter = true)
data class RegisterNumberRequest(
    @Json(name = "virtual_number") val virtualNumber: String,
    @Json(name = "device_id") val deviceId: String,
    @Json(name = "fcm_token") val fcmToken: String? = null,
    @Json(name = "replace_existing") val replaceExisting: Boolean = false,
    @Json(name = "sim_numbers") val simNumbers: List<String> = emptyList()
)

@JsonClass(generateAdapter = true)
data class RegisterAliasesRequest(
    @Json(name = "virtual_number") val virtualNumber: String,
    @Json(name = "device_id") val deviceId: String,
    @Json(name = "sim_numbers") val simNumbers: List<String> = emptyList(),
    @Json(name = "fcm_token") val fcmToken: String? = null,
    @Json(name = "replace_existing") val replaceExisting: Boolean = false
)

@JsonClass(generateAdapter = true)
data class RegisterNumberResponse(
    @Json(name = "virtual_number") val virtualNumber: String,
    @Json(name = "device_id") val deviceId: String? = null,
    val registered: Boolean = true,
    val active: Boolean = true,
    val restored: Boolean = false,
    @Json(name = "deactivated_numbers") val deactivatedNumbers: List<String> = emptyList(),
    @Json(name = "registered_sim_numbers") val registeredSimNumbers: List<String> = emptyList(),
    @Json(name = "rejected_sim_numbers") val rejectedSimNumbers: List<String> = emptyList()
)

@JsonClass(generateAdapter = true)
data class PeerStatusResponse(
    @Json(name = "virtual_number") val virtualNumber: String,
    val registered: Boolean? = null,
    val active: Boolean? = null,
    val online: Boolean = false,
    @Json(name = "last_seen_at") val lastSeenAt: Long? = null,
    val status: String? = null
) {
    fun toAvailability(): PeerAvailability {
        return when (status?.lowercase()) {
            "online" -> PeerAvailability.ONLINE
            "offline" -> PeerAvailability.OFFLINE
            "inactive" -> PeerAvailability.INACTIVE
            "unregistered" -> PeerAvailability.UNREGISTERED
            else -> when {
                registered == false -> PeerAvailability.UNREGISTERED
                active == false -> PeerAvailability.INACTIVE
                online -> PeerAvailability.ONLINE
                registered == true && active == true -> PeerAvailability.OFFLINE
                else -> PeerAvailability.UNKNOWN
            }
        }
    }
}

@JsonClass(generateAdapter = true)
data class SendMessageRestRequest(
    val id: String,
    @Json(name = "from_number") val fromNumber: String,
    @Json(name = "to_number") val toNumber: String,
    val body: String,
    val timestamp: Long,
    @Json(name = "media_base64") val mediaBase64: String? = null,
    @Json(name = "media_mime_type") val mediaMimeType: String? = null,
    @Json(name = "photo_timer_mode") val photoTimerMode: String = "ALWAYS",
    @Json(name = "disappearing_ttl_seconds") val disappearingTtlSeconds: Long = 0L
)

@JsonClass(generateAdapter = true)
data class PendingMessageDto(
    val id: String,
    @Json(name = "from_number") val fromNumber: String,
    @Json(name = "to_number") val toNumber: String,
    val body: String,
    val timestamp: Long,
    @Json(name = "media_base64") val mediaBase64: String? = null,
    @Json(name = "media_mime_type") val mediaMimeType: String? = null,
    @Json(name = "photo_timer_mode") val photoTimerMode: String = "ALWAYS",
    @Json(name = "disappearing_ttl_seconds") val disappearingTtlSeconds: Long = 0L
)

@JsonClass(generateAdapter = true)
data class DeleteMessageRequest(
    @Json(name = "message_id") val messageId: String,
    @Json(name = "from_number") val fromNumber: String,
    @Json(name = "to_number") val toNumber: String,
    val timestamp: Long = System.currentTimeMillis()
)

@JsonClass(generateAdapter = true)
data class PendingDeleteDto(
    val type: String = "delete_message",
    val id: String,
    val from: String = "",
    val to: String = "",
    val timestamp: Long = 0L
)

@JsonClass(generateAdapter = true)
data class SignalingEnvelope(
    val type: String,
    val id: String = "",
    @Json(name = "from") val from: String = "",
    @Json(name = "to") val to: String = "",
    val sdp: String? = null,
    val candidate: String? = null,
    @Json(name = "sdp_mid") val sdpMid: String? = null,
    @Json(name = "sdp_mline_index") val sdpMLineIndex: Int? = null,
    val body: String? = null,
    val status: String? = null,
    val video: Boolean = false,
    @Json(name = "media_base64") val mediaBase64: String? = null,
    @Json(name = "media_mime_type") val mediaMimeType: String? = null,
    @Json(name = "photo_timer_mode") val photoTimerMode: String? = null,
    @Json(name = "disappearing_ttl_seconds") val disappearingTtlSeconds: Long? = null,
    val timestamp: Long = System.currentTimeMillis()
)

@JsonClass(generateAdapter = true)
data class IceServerDto(
    val urls: List<String> = emptyList(),
    val username: String? = null,
    val credential: String? = null
)

@JsonClass(generateAdapter = true)
data class IceServersResponse(
    @Json(name = "ice_servers") val iceServers: List<IceServerDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class UploadGreetingRequest(
    @Json(name = "owner_number") val ownerNumber: String,
    @Json(name = "audio_base64") val audioBase64: String,
    @Json(name = "mime_type") val mimeType: String = "audio/mp4",
    @Json(name = "duration_seconds") val durationSeconds: Int = 0
)

@JsonClass(generateAdapter = true)
data class VoicemailGreetingDto(
    @Json(name = "owner_number") val ownerNumber: String,
    @Json(name = "audio_base64") val audioBase64: String,
    @Json(name = "mime_type") val mimeType: String = "audio/mp4",
    @Json(name = "duration_seconds") val durationSeconds: Int = 0,
    @Json(name = "updated_at") val updatedAt: Long = 0L
)

@JsonClass(generateAdapter = true)
data class UploadGreetingResponse(
    val status: String = "ok",
    @Json(name = "owner_number") val ownerNumber: String = "",
    @Json(name = "duration_seconds") val durationSeconds: Int = 0,
    @Json(name = "updated_at") val updatedAt: Long = 0L
)

@JsonClass(generateAdapter = true)
data class LeaveVoicemailRequest(
    val id: String,
    @Json(name = "from_number") val fromNumber: String,
    @Json(name = "to_number") val toNumber: String,
    @Json(name = "audio_base64") val audioBase64: String,
    @Json(name = "mime_type") val mimeType: String = "audio/mp4",
    @Json(name = "duration_seconds") val durationSeconds: Int = 0,
    val timestamp: Long
)

@JsonClass(generateAdapter = true)
data class VoicemailDto(
    val id: String,
    @Json(name = "from_number") val fromNumber: String,
    @Json(name = "to_number") val toNumber: String,
    @Json(name = "audio_base64") val audioBase64: String,
    @Json(name = "mime_type") val mimeType: String = "audio/mp4",
    @Json(name = "duration_seconds") val durationSeconds: Int = 0,
    @Json(name = "created_at") val createdAt: Long = 0L
)

@JsonClass(generateAdapter = true)
data class ReceiptAckRequest(
    @Json(name = "receipt_type") val receiptType: String,
    @Json(name = "message_id") val messageId: String,
    @Json(name = "from_number") val fromNumber: String,
    @Json(name = "to_number") val toNumber: String,
    val status: String,
    val timestamp: Long = System.currentTimeMillis()
)

@JsonClass(generateAdapter = true)
data class PendingReceiptDto(
    val type: String,
    val id: String,
    val from: String,
    val to: String,
    val status: String,
    val timestamp: Long = 0L
)
