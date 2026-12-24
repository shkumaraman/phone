package com.ska.phone.core.webrtc.network

import com.squareup.moshi.Moshi
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import javax.inject.Inject
import javax.inject.Singleton

enum class RestSendOutcome {
    DELIVERED,
    QUEUED,
    UNREGISTERED,
    INACTIVE,
    NETWORK_ERROR
}

interface SignalingRepository {
    val connectionStatus: StateFlow<SignalingConnectionStatus>
    val lastError: StateFlow<String?>
    val incomingEvents: SharedFlow<SignalingEnvelope>

    fun connectSocket(wsBaseUrl: String, virtualNumber: String)
    fun disconnectSocket()
    fun sendSignal(envelope: SignalingEnvelope): Boolean

    suspend fun checkHealth(restBaseUrl: String): Result<HealthResponse>
    suspend fun registerNumber(
        restBaseUrl: String,
        virtualNumber: String,
        deviceId: String,
        fcmToken: String? = null,
        replaceExisting: Boolean = false
    ): Result<RegisterNumberResponse>
    suspend fun registerNumberAndAliases(
        restBaseUrl: String,
        virtualNumber: String,
        deviceId: String,
        simNumbers: List<String>,
        fcmToken: String? = null,
        replaceExisting: Boolean = false
    ): Result<RegisterNumberResponse>
    suspend fun checkPeerStatus(restBaseUrl: String, peerNumber: String): Result<PeerStatusResponse>
    suspend fun fetchPendingMessages(
        restBaseUrl: String,
        virtualNumber: String,
        deviceId: String? = null
    ): Result<List<PendingMessageDto>>
    suspend fun sendRestMessage(restBaseUrl: String, request: SendMessageRestRequest): RestSendOutcome
    suspend fun deleteMessageForEveryone(restBaseUrl: String, request: DeleteMessageRequest): Result<String>
    suspend fun fetchPendingDeletes(
        restBaseUrl: String,
        virtualNumber: String,
        deviceId: String? = null
    ): Result<List<PendingDeleteDto>>
    suspend fun fetchIceServers(restBaseUrl: String): Result<List<IceServerDto>>
    suspend fun uploadVoicemailGreeting(restBaseUrl: String, request: UploadGreetingRequest): Result<Unit>
    suspend fun fetchVoicemailGreeting(restBaseUrl: String, virtualNumber: String): Result<VoicemailGreetingDto>
    suspend fun deleteVoicemailGreeting(restBaseUrl: String, virtualNumber: String): Result<Unit>
    suspend fun leaveVoicemail(restBaseUrl: String, request: LeaveVoicemailRequest): Result<String>
    suspend fun fetchVoicemailInbox(
        restBaseUrl: String,
        virtualNumber: String,
        deviceId: String? = null
    ): Result<List<VoicemailDto>>
    suspend fun deleteRemoteVoicemail(restBaseUrl: String, voicemailId: String): Result<Unit>
    suspend fun sendReceiptAck(restBaseUrl: String, request: ReceiptAckRequest): Result<Unit>
    suspend fun fetchPendingReceipts(
        restBaseUrl: String,
        virtualNumber: String,
        deviceId: String? = null
    ): Result<List<PendingReceiptDto>>
}

@Singleton
class DefaultSignalingRepository @Inject constructor(
    private val socketClient: SignalingSocketClient,
    private val okHttpClient: OkHttpClient,
    private val moshi: Moshi
) : SignalingRepository {

    override val connectionStatus: StateFlow<SignalingConnectionStatus> = socketClient.connectionStatus
    override val lastError: StateFlow<String?> = socketClient.lastError
    override val incomingEvents: SharedFlow<SignalingEnvelope> = socketClient.events

    private var cachedBaseUrl: String = ""
    private var cachedApi: SignalingApi? = null

    private fun apiFor(restBaseUrl: String): SignalingApi {
        val normalized = restBaseUrl.trim().let { if (it.endsWith("/")) it else "$it/" }
        val existing = cachedApi
        if (existing != null && cachedBaseUrl == normalized) {
            return existing
        }
        val created = Retrofit.Builder()
            .baseUrl(normalized)
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(SignalingApi::class.java)
        cachedBaseUrl = normalized
        cachedApi = created
        return created
    }

    override fun connectSocket(wsBaseUrl: String, virtualNumber: String) {
        socketClient.connect(wsBaseUrl, virtualNumber)
    }

    override fun disconnectSocket() {
        socketClient.disconnect()
    }

    override fun sendSignal(envelope: SignalingEnvelope): Boolean {
        return socketClient.send(envelope)
    }

    override suspend fun checkHealth(restBaseUrl: String): Result<HealthResponse> {
        return runCatching { apiFor(restBaseUrl).health() }
    }

    override suspend fun registerNumber(
        restBaseUrl: String,
        virtualNumber: String,
        deviceId: String,
        fcmToken: String?,
        replaceExisting: Boolean
    ): Result<RegisterNumberResponse> {
        return runCatching {
            apiFor(restBaseUrl).registerNumber(
                RegisterNumberRequest(
                    virtualNumber = virtualNumber,
                    deviceId = deviceId,
                    fcmToken = fcmToken?.takeIf { it.isNotBlank() },
                    replaceExisting = replaceExisting
                )
            )
        }
    }

    override suspend fun registerNumberAndAliases(
        restBaseUrl: String,
        virtualNumber: String,
        deviceId: String,
        simNumbers: List<String>,
        fcmToken: String?,
        replaceExisting: Boolean
    ): Result<RegisterNumberResponse> {
        val cleanToken = fcmToken?.takeIf { it.isNotBlank() }
        return try {
            Result.success(
                apiFor(restBaseUrl).registerAliases(
                    RegisterAliasesRequest(
                        virtualNumber = virtualNumber,
                        deviceId = deviceId,
                        simNumbers = simNumbers,
                        fcmToken = cleanToken,
                        replaceExisting = replaceExisting
                    )
                )
            )
        } catch (http: HttpException) {
            if (http.code() == 404 || http.code() == 405) {
                registerNumber(
                    restBaseUrl = restBaseUrl,
                    virtualNumber = virtualNumber,
                    deviceId = deviceId,
                    fcmToken = cleanToken,
                    replaceExisting = replaceExisting
                )
            } else {
                Result.failure(http)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun checkPeerStatus(restBaseUrl: String, peerNumber: String): Result<PeerStatusResponse> {
        return runCatching { apiFor(restBaseUrl).getPeerStatus(peerNumber) }
    }

    override suspend fun fetchPendingMessages(
        restBaseUrl: String,
        virtualNumber: String,
        deviceId: String?
    ): Result<List<PendingMessageDto>> {
        return runCatching {
            apiFor(restBaseUrl).getPendingMessages(
                number = virtualNumber,
                deviceId = deviceId?.takeIf { it.isNotBlank() }
            )
        }
    }

    override suspend fun sendRestMessage(
        restBaseUrl: String,
        request: SendMessageRestRequest
    ): RestSendOutcome {
        return try {
            val response = apiFor(restBaseUrl).sendMessage(request)
            when (response["status"]?.lowercase()) {
                "delivered" -> RestSendOutcome.DELIVERED
                "unregistered" -> RestSendOutcome.UNREGISTERED
                "inactive" -> RestSendOutcome.INACTIVE
                else -> RestSendOutcome.QUEUED
            }
        } catch (http: HttpException) {
            when (http.code()) {
                404 -> RestSendOutcome.UNREGISTERED
                410 -> RestSendOutcome.INACTIVE
                else -> RestSendOutcome.NETWORK_ERROR
            }
        } catch (_: Exception) {
            RestSendOutcome.NETWORK_ERROR
        }
    }

    override suspend fun deleteMessageForEveryone(
        restBaseUrl: String,
        request: DeleteMessageRequest
    ): Result<String> {
        return runCatching {
            apiFor(restBaseUrl).deleteMessage(request)["status"].orEmpty().ifBlank { "queued" }
        }
    }

    override suspend fun fetchPendingDeletes(
        restBaseUrl: String,
        virtualNumber: String,
        deviceId: String?
    ): Result<List<PendingDeleteDto>> {
        return runCatching {
            apiFor(restBaseUrl).getPendingDeletes(
                number = virtualNumber,
                deviceId = deviceId?.takeIf { it.isNotBlank() }
            )
        }
    }

    override suspend fun fetchIceServers(restBaseUrl: String): Result<List<IceServerDto>> {
        return runCatching { apiFor(restBaseUrl).getIceServers().iceServers }
    }

    override suspend fun uploadVoicemailGreeting(
        restBaseUrl: String,
        request: UploadGreetingRequest
    ): Result<Unit> {
        return runCatching {
            apiFor(restBaseUrl).uploadVoicemailGreeting(request)
        }.map { }
    }

    override suspend fun fetchVoicemailGreeting(
        restBaseUrl: String,
        virtualNumber: String
    ): Result<VoicemailGreetingDto> {
        return runCatching { apiFor(restBaseUrl).getVoicemailGreeting(virtualNumber) }
    }

    override suspend fun deleteVoicemailGreeting(
        restBaseUrl: String,
        virtualNumber: String
    ): Result<Unit> {
        return runCatching {
            apiFor(restBaseUrl).deleteVoicemailGreeting(virtualNumber)
        }.map { }
    }

    override suspend fun leaveVoicemail(
        restBaseUrl: String,
        request: LeaveVoicemailRequest
    ): Result<String> {
        return runCatching {
            apiFor(restBaseUrl).leaveVoicemail(request)["status"].orEmpty().ifBlank { "queued" }
        }
    }

    override suspend fun fetchVoicemailInbox(
        restBaseUrl: String,
        virtualNumber: String,
        deviceId: String?
    ): Result<List<VoicemailDto>> {
        return runCatching {
            apiFor(restBaseUrl).getVoicemailInbox(
                number = virtualNumber,
                deviceId = deviceId?.takeIf { it.isNotBlank() }
            )
        }
    }

    override suspend fun deleteRemoteVoicemail(
        restBaseUrl: String,
        voicemailId: String
    ): Result<Unit> {
        return runCatching {
            apiFor(restBaseUrl).deleteVoicemail(voicemailId)
        }.map { }
    }

    override suspend fun sendReceiptAck(
        restBaseUrl: String,
        request: ReceiptAckRequest
    ): Result<Unit> {
        return runCatching {
            apiFor(restBaseUrl).postReceiptAck(request)
        }.map { }
    }

    override suspend fun fetchPendingReceipts(
        restBaseUrl: String,
        virtualNumber: String,
        deviceId: String?
    ): Result<List<PendingReceiptDto>> {
        return runCatching {
            apiFor(restBaseUrl).getPendingReceipts(
                number = virtualNumber,
                deviceId = deviceId?.takeIf { it.isNotBlank() }
            )
        }
    }
}
