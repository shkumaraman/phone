package com.ska.phone.core.webrtc.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

enum class SignalingConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR
}

@JsonClass(generateAdapter = true)
data class HealthResponse(
    val status: String = "ok",
    val version: String? = null
)

@JsonClass(generateAdapter = true)
data class RegisterNumberRequest(
    @Json(name = "virtual_number") val virtualNumber: String,
    @Json(name = "device_id") val deviceId: String,
    @Json(name = "fcm_token") val fcmToken: String? = null
)

@JsonClass(generateAdapter = true)
data class RegisterNumberResponse(
    @Json(name = "virtual_number") val virtualNumber: String,
    val registered: Boolean = true
)

@JsonClass(generateAdapter = true)
data class PeerStatusResponse(
    @Json(name = "virtual_number") val virtualNumber: String,
    val online: Boolean = false
)

@JsonClass(generateAdapter = true)
data class SendMessageRestRequest(
    val id: String,
    @Json(name = "from_number") val fromNumber: String,
    @Json(name = "to_number") val toNumber: String,
    val body: String,
    val timestamp: Long,
    @Json(name = "media_base64") val mediaBase64: String? = null,
    @Json(name = "media_mime_type") val mediaMimeType: String? = null
)

@JsonClass(generateAdapter = true)
data class PendingMessageDto(
    val id: String,
    @Json(name = "from_number") val fromNumber: String,
    @Json(name = "to_number") val toNumber: String,
    val body: String,
    val timestamp: Long,
    @Json(name = "media_base64") val mediaBase64: String? = null,
    @Json(name = "media_mime_type") val mediaMimeType: String? = null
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
