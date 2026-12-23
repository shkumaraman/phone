package com.ska.phone.core.webrtc.network

import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface SignalingApi {
    @GET("health")
    suspend fun health(): HealthResponse

    @POST("api/v1/numbers/register")
    suspend fun registerNumber(@Body request: RegisterNumberRequest): RegisterNumberResponse

    @GET("api/v1/peers/{number}")
    suspend fun getPeerStatus(@Path("number") number: String): PeerStatusResponse

    @GET("api/v1/messages/pending")
    suspend fun getPendingMessages(@Query("number") number: String): List<PendingMessageDto>

    @POST("api/v1/messages/send")
    suspend fun sendMessage(@Body request: SendMessageRestRequest): Map<String, String>

    @GET("api/v1/ice-servers")
    suspend fun getIceServers(): IceServersResponse
}
