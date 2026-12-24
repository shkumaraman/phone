package com.ska.phone.core.webrtc.network

import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

interface SignalingApi {
    @GET("health")
    suspend fun health(): HealthResponse

    @POST("api/v1/numbers/register")
    suspend fun registerNumber(@Body request: RegisterNumberRequest): RegisterNumberResponse

    @POST("api/v1/numbers/register-aliases")
    suspend fun registerAliases(@Body request: RegisterAliasesRequest): RegisterNumberResponse

    @GET("api/v1/peers/{number}")
    suspend fun getPeerStatus(@Path("number") number: String): PeerStatusResponse

    @GET("api/v1/messages/pending")
    suspend fun getPendingMessages(
        @Query("number") number: String,
        @Query("device_id") deviceId: String? = null
    ): List<PendingMessageDto>

    @POST("api/v1/messages/send")
    suspend fun sendMessage(@Body request: SendMessageRestRequest): Map<String, String>

    @POST("api/v1/messages/delete")
    suspend fun deleteMessage(@Body request: DeleteMessageRequest): Map<String, String>

    @GET("api/v1/messages/deletes/pending")
    suspend fun getPendingDeletes(
        @Query("number") number: String,
        @Query("device_id") deviceId: String? = null
    ): List<PendingDeleteDto>

    @GET("api/v1/ice-servers")
    suspend fun getIceServers(): IceServersResponse

    @PUT("api/v1/voicemail/greeting")
    suspend fun uploadVoicemailGreeting(@Body request: UploadGreetingRequest): UploadGreetingResponse

    @GET("api/v1/voicemail/greeting/{number}")
    suspend fun getVoicemailGreeting(@Path("number") number: String): VoicemailGreetingDto

    @DELETE("api/v1/voicemail/greeting/{number}")
    suspend fun deleteVoicemailGreeting(@Path("number") number: String): Map<String, String>

    @POST("api/v1/voicemail/leave")
    suspend fun leaveVoicemail(@Body request: LeaveVoicemailRequest): Map<String, String>

    @GET("api/v1/voicemail/inbox/{number}")
    suspend fun getVoicemailInbox(
        @Path("number") number: String,
        @Query("device_id") deviceId: String? = null
    ): List<VoicemailDto>

    @DELETE("api/v1/voicemail/{id}")
    suspend fun deleteVoicemail(@Path("id") id: String): Map<String, String>

    @POST("api/v1/receipts/ack")
    suspend fun postReceiptAck(@Body request: ReceiptAckRequest): Map<String, String>

    @GET("api/v1/receipts/pending")
    suspend fun getPendingReceipts(
        @Query("number") number: String,
        @Query("device_id") deviceId: String? = null
    ): List<PendingReceiptDto>
}
