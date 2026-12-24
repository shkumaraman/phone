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

    @GET("api/v1/spaces/events/pending")
    suspend fun getPendingSpaceEvents(
        @Query("number") number: String,
        @Query("device_id") deviceId: String? = null
    ): List<SignalingEnvelope>

    @GET("api/v1/spaces/mine")
    suspend fun getMySpaces(
        @Query("number") number: String,
        @Query("device_id") deviceId: String? = null
    ): List<SpaceDto>

    @POST("api/v1/spaces")
    suspend fun createSpace(@Body request: CreateSpaceRestRequest): SpaceDto

    @GET("api/v1/spaces/{spaceId}")
    suspend fun getSpace(@Path("spaceId") spaceId: String): SpaceDto

    @GET("api/v1/spaces/{spaceId}/avatar")
    suspend fun getSpaceAvatar(@Path("spaceId") spaceId: String): SpaceAvatarResponse

    @PUT("api/v1/spaces/{spaceId}/info")
    suspend fun updateSpaceInfo(
        @Path("spaceId") spaceId: String,
        @Body request: UpdateSpaceInfoRestRequest
    ): SpaceDto

    @PUT("api/v1/spaces/{spaceId}/rules")
    suspend fun updateSpaceRules(
        @Path("spaceId") spaceId: String,
        @Body request: UpdateSpaceRulesRestRequest
    ): SpaceDto

    @POST("api/v1/spaces/{spaceId}/members")
    suspend fun addSpaceMembers(
        @Path("spaceId") spaceId: String,
        @Body request: AddSpaceMembersRestRequest
    ): SpaceDto

    @DELETE("api/v1/spaces/{spaceId}/members/{memberNumber}")
    suspend fun removeSpaceMember(
        @Path("spaceId") spaceId: String,
        @Path("memberNumber") memberNumber: String,
        @Query("actor_number") actorNumber: String
    ): SpaceDto

    @POST("api/v1/spaces/{spaceId}/members/{memberNumber}/ban")
    suspend fun banSpaceMember(
        @Path("spaceId") spaceId: String,
        @Path("memberNumber") memberNumber: String,
        @Body request: BanSpaceMemberRestRequest
    ): SpaceDto

    @DELETE("api/v1/spaces/{spaceId}/bans/{memberNumber}")
    suspend fun unbanSpaceMember(
        @Path("spaceId") spaceId: String,
        @Path("memberNumber") memberNumber: String,
        @Query("actor_number") actorNumber: String
    ): SpaceDto

    @PUT("api/v1/spaces/{spaceId}/members/{memberNumber}/role")
    suspend fun updateSpaceMemberRole(
        @Path("spaceId") spaceId: String,
        @Path("memberNumber") memberNumber: String,
        @Body request: UpdateMemberRoleRestRequest
    ): SpaceDto

    @POST("api/v1/spaces/{spaceId}/transfer-ownership")
    suspend fun transferSpaceOwnership(
        @Path("spaceId") spaceId: String,
        @Body request: TransferOwnershipRestRequest
    ): SpaceDto

    @PUT("api/v1/spaces/{spaceId}/pin")
    suspend fun pinSpaceMessage(
        @Path("spaceId") spaceId: String,
        @Body request: PinSpaceMessageRestRequest
    ): SpaceDto

    @POST("api/v1/spaces/{spaceId}/messages")
    suspend fun sendSpaceMessage(
        @Path("spaceId") spaceId: String,
        @Body request: SendSpaceMessageRestRequest
    ): SendSpaceMessageResponse

    @POST("api/v1/spaces/{spaceId}/messages/delete")
    suspend fun deleteSpaceMessage(
        @Path("spaceId") spaceId: String,
        @Body request: DeleteSpaceMessageRestRequest
    ): Map<String, String>

    @GET("api/v1/spaces/privacy")
    suspend fun getSpacePrivacy(
        @Query("number") number: String,
        @Query("device_id") deviceId: String? = null
    ): SpacePrivacyResponse

    @PUT("api/v1/spaces/privacy")
    suspend fun updateSpacePrivacy(
        @Body request: UpdateSpacePrivacyRestRequest
    ): SpacePrivacyResponse
}
