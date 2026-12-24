package com.ska.phone.core.webrtc

import android.content.Context
import android.net.Uri
import android.util.Base64
import android.webkit.MimeTypeMap
import com.ska.phone.core.webrtc.network.AddSpaceMembersRestRequest
import com.ska.phone.core.webrtc.network.BanSpaceMemberRestRequest
import com.ska.phone.core.webrtc.network.CreateSpaceRestRequest
import com.ska.phone.core.webrtc.network.DeleteSpaceMessageRestRequest
import com.ska.phone.core.webrtc.network.PinSpaceMessageRestRequest
import com.ska.phone.core.webrtc.network.SendSpaceMessageRestRequest
import com.ska.phone.core.webrtc.network.SignalingApi
import com.ska.phone.core.webrtc.network.SignalingEnvelope
import com.ska.phone.core.webrtc.network.SpaceDto
import com.ska.phone.core.webrtc.network.SpaceMemberInputDto
import com.ska.phone.core.webrtc.network.TransferOwnershipRestRequest
import com.ska.phone.core.webrtc.network.UpdateMemberRoleRestRequest
import com.ska.phone.core.webrtc.network.UpdateSpaceInfoRestRequest
import com.ska.phone.core.webrtc.network.UpdateSpacePrivacyRestRequest
import com.ska.phone.core.webrtc.network.UpdateSpaceRulesRestRequest
import com.squareup.moshi.Moshi
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import okhttp3.OkHttpClient
import org.json.JSONObject
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SpaceRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val spaceDao: SpaceDao,
    private val spaceMemberDao: SpaceMemberDao,
    private val spaceMessageDao: SpaceMessageDao,
    private val preferencesDataStore: AppPreferencesDataStore,
    private val networkMonitor: NetworkMonitor,
    private val okHttpClient: OkHttpClient,
    private val moshi: Moshi
) {
    val allSpaces: Flow<List<SpaceEntity>> = spaceDao.observeAll()
    val allSpaceMembers: Flow<List<SpaceMemberEntity>> = spaceMemberDao.observeAll()
    val allSpaceMessages: Flow<List<SpaceMessageEntity>> = spaceMessageDao.observeAll()

    fun observeSpace(spaceId: String): Flow<SpaceEntity?> = spaceDao.observeById(spaceId)
    fun observeMembers(spaceId: String): Flow<List<SpaceMemberEntity>> = spaceMemberDao.observeForSpace(spaceId)
    fun observeMessages(spaceId: String): Flow<List<SpaceMessageEntity>> = spaceMessageDao.observeForSpace(spaceId)

    @Volatile
    var activeOpenSpaceId: String = ""

    private var cachedBaseUrl: String = ""
    private var cachedApi: SignalingApi? = null

    private fun apiFor(restBaseUrl: String): SignalingApi {
        val normalized = restBaseUrl.trim().let { if (it.endsWith("/")) it else "$it/" }
        val existing = cachedApi
        if (existing != null && cachedBaseUrl == normalized) return existing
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

    private fun parseHttpError(t: Throwable): String {
        if (t is HttpException) {
            val raw = runCatching { t.response()?.errorBody()?.string().orEmpty() }.getOrDefault("")
            val detail = runCatching { JSONObject(raw).optString("detail") }.getOrDefault("")
            if (detail.isNotBlank()) return detail
        }
        return t.message?.takeIf { it.isNotBlank() } ?: "Unable to reach server"
    }

    private fun safeAvatarFile(spaceId: String): File {
        val safe = spaceId.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80).ifBlank { "space" }
        return File(PhoneStorageHelper.spaceAvatarsDir(context), "$safe.jpg")
    }

    private fun deleteLocalAvatarFile(spaceId: String, currentPath: String?) {
        runCatching {
            if (!currentPath.isNullOrBlank()) {
                PhoneStorageHelper.deleteMediaFileIfLocal(context, currentPath)
            }
            val file = safeAvatarFile(spaceId)
            if (file.exists()) file.delete()
        }
    }

    private suspend fun fetchAndCacheSpaceAvatar(spaceId: String, expectedUpdatedAt: Long): String? {
        val prefs = preferencesDataStore.ensureProvisioned()
        if (!networkMonitor.checkCurrentlyOnline() || spaceId.isBlank()) return null
        return runCatching {
            val response = apiFor(prefs.signalingRestUrl).getSpaceAvatar(spaceId)
            val clean = response.avatarBase64.substringAfter("base64,", response.avatarBase64).trim()
            val bytes = Base64.decode(clean, Base64.DEFAULT)
            if (bytes.isEmpty()) return@runCatching null
            val outFile = safeAvatarFile(spaceId)
            FileOutputStream(outFile).use { fos ->
                fos.write(bytes)
                fos.flush()
            }
            val ts = response.avatarUpdatedAt.takeIf { it > 0L } ?: expectedUpdatedAt
            spaceDao.updateAvatarLocal(spaceId, outFile.absolutePath, ts)
            outFile.absolutePath
        }.getOrNull()
    }

    private suspend fun persistSpaceDto(dto: SpaceDto, skipAvatarFetch: Boolean = false): SpaceEntity {
        if (dto.spaceId.isBlank()) return dto.toEntity()
        val existing = spaceDao.getById(dto.spaceId)
        val localPath = existing?.avatarLocalUri
        val localFileExists = !localPath.isNullOrBlank() && File(Uri.parse(localPath).path ?: localPath).let { it.exists() && it.length() > 0L }
        val serverAvatarTs = dto.avatarUpdatedAt

        val keptPath = if (serverAvatarTs > 0L && localFileExists) localPath else null
        val keptTs = if (serverAvatarTs > 0L && localFileExists) existing?.avatarUpdatedAtMillis ?: 0L else 0L
        val entity = dto.toEntity(
            existingAvatarLocalUri = keptPath,
            existingAvatarUpdatedAtMillis = keptTs
        )
        spaceDao.upsert(entity)
        val members = dto.toMemberEntities()
        spaceMemberDao.deleteAllForSpace(dto.spaceId)
        if (members.isNotEmpty()) {
            spaceMemberDao.upsertAll(members)
        }

        if (serverAvatarTs <= 0L) {
            if (!localPath.isNullOrBlank()) {
                deleteLocalAvatarFile(dto.spaceId, localPath)
            }
            return entity
        }

        if (!skipAvatarFetch && (!localFileExists || serverAvatarTs > (existing?.avatarUpdatedAtMillis ?: 0L))) {
            val fetchedPath = fetchAndCacheSpaceAvatar(dto.spaceId, serverAvatarTs)
            if (!fetchedPath.isNullOrBlank()) {
                return entity.copy(avatarLocalUri = fetchedPath, avatarUpdatedAtMillis = serverAvatarTs)
            }
        }
        return entity
    }

    private suspend fun addSystemEvent(
        spaceId: String,
        text: String,
        timestamp: Long = System.currentTimeMillis(),
        eventId: String? = null
    ) {
        if (spaceId.isBlank() || text.isBlank()) return
        val resolvedId = eventId?.takeIf { it.isNotBlank() } ?: "sys_${UUID.randomUUID()}"
        spaceMessageDao.upsert(
            SpaceMessageEntity(
                id = resolvedId,
                spaceId = spaceId,
                senderNumber = "",
                senderName = "",
                body = text,
                isOutgoing = false,
                isSystemEvent = true,
                status = WebRtcMessageStatus.DELIVERED.name,
                isRead = true,
                timestampMillis = timestamp
            )
        )
    }

    suspend fun syncPendingEventsAndSpaces() {
        val prefs = preferencesDataStore.ensureProvisioned()
        if (!networkMonitor.checkCurrentlyOnline()) return
        val identities = buildList {
            prefs.ownVoipIdentities().forEach { n ->
                if (n.isNotBlank() && n !in this) add(n)
            }
            if (prefs.virtualNumber.isNotBlank() && prefs.virtualNumber !in this) {
                add(prefs.virtualNumber)
            }
        }
        if (identities.isEmpty() && prefs.deviceId.isBlank()) return
        val queryNumbers = identities.ifEmpty { listOf(prefs.virtualNumber) }
        val api = apiFor(prefs.signalingRestUrl)
        val mergedSpaces = linkedMapOf<String, SpaceDto>()
        var allQueriesSucceeded = true
        queryNumbers.forEach { number ->
            runCatching {
                api.getMySpaces(number, prefs.deviceId)
            }.onSuccess { spaces ->
                spaces.forEach { dto ->
                    if (dto.spaceId.isNotBlank()) {
                        mergedSpaces[dto.spaceId] = dto
                    }
                }
            }.onFailure {
                allQueriesSucceeded = false
            }
        }
        mergedSpaces.values.forEach { dto -> persistSpaceDto(dto) }
        if (allQueriesSucceeded && queryNumbers.isNotEmpty()) {
            val remoteIds = mergedSpaces.keys
            spaceDao.getAll().forEach { localSpace ->
                if (localSpace.spaceId !in remoteIds) {
                    deleteLocalAvatarFile(localSpace.spaceId, localSpace.avatarLocalUri)
                    spaceMessageDao.deleteAllForSpace(localSpace.spaceId)
                    spaceMemberDao.deleteAllForSpace(localSpace.spaceId)
                    spaceDao.deleteById(localSpace.spaceId)
                }
            }
        }

        val seenEventIds = mutableSetOf<String>()
        queryNumbers.forEach { number ->
            runCatching {
                api.getPendingSpaceEvents(number, prefs.deviceId)
            }.onSuccess { envelopes ->
                envelopes.forEach { env ->
                    val key = env.id.trim()
                    if (key.isBlank() || seenEventIds.add(key)) {
                        handleIncomingEnvelope(env)
                    }
                }
            }
        }
    }

    suspend fun syncSpacePrivacy(): Result<SpaceAddPrivacy> {
        val prefs = preferencesDataStore.ensureProvisioned()
        if (!networkMonitor.checkCurrentlyOnline()) {
            return Result.success(prefs.spaceAddPrivacy)
        }
        return runCatching {
            val response = apiFor(prefs.signalingRestUrl).getSpacePrivacy(
                number = prefs.virtualNumber,
                deviceId = prefs.deviceId
            )
            val resolved = SpaceAddPrivacy.fromApiValue(response.whoCanAdd)
            preferencesDataStore.setSpaceAddPrivacy(resolved)
            resolved
        }.recoverCatching { throw IllegalStateException(parseHttpError(it)) }
    }

    suspend fun updateSpacePrivacy(policy: SpaceAddPrivacy): Result<SpaceAddPrivacy> {
        val prefs = preferencesDataStore.ensureProvisioned()
        preferencesDataStore.setSpaceAddPrivacy(policy)
        if (!networkMonitor.checkCurrentlyOnline()) {
            return Result.failure(IllegalStateException("Saved on device; will sync when online"))
        }
        return runCatching {
            val response = apiFor(prefs.signalingRestUrl).updateSpacePrivacy(
                UpdateSpacePrivacyRestRequest(
                    actorNumber = prefs.virtualNumber,
                    deviceId = prefs.deviceId,
                    whoCanAdd = policy.apiValue
                )
            )
            val resolved = SpaceAddPrivacy.fromApiValue(response.whoCanAdd)
            preferencesDataStore.setSpaceAddPrivacy(resolved)
            resolved
        }.recoverCatching { err ->
            if (err is HttpException && err.code() == 404) {
                throw IllegalStateException("Saved on device; update signaling server to enforce")
            }
            throw IllegalStateException(parseHttpError(err))
        }
    }

    suspend fun refreshSpace(spaceId: String): Result<SpaceEntity> {
        val prefs = preferencesDataStore.ensureProvisioned()
        if (!networkMonitor.checkCurrentlyOnline()) {
            val local = spaceDao.getById(spaceId)
            return if (local != null) Result.success(local) else Result.failure(IllegalStateException("Offline"))
        }
        return runCatching {
            val dto = apiFor(prefs.signalingRestUrl).getSpace(spaceId)
            persistSpaceDto(dto)
        }.recoverCatching { throw IllegalStateException(parseHttpError(it)) }
    }

    suspend fun createSpace(
        name: String,
        description: String,
        members: List<Pair<String, String>>,
        avatarTintIndex: Int = kotlin.math.abs(name.hashCode()) % 6
    ): Result<Pair<SpaceEntity, String?>> {
        val cleanName = name.trim()
        if (cleanName.isBlank()) return Result.failure(IllegalArgumentException("Enter a Space name"))
        val prefs = preferencesDataStore.ensureProvisioned()
        if (!networkMonitor.checkCurrentlyOnline()) {
            return Result.failure(IllegalStateException("Internet connection required to create a Space"))
        }
        val ownNums = prefs.ownVoipIdentities()
        val memberDtos = members.map { (num, disp) ->
            SpaceMemberInputDto(
                memberNumber = IndianVirtualNumberGenerator.normalizeToE164(num),
                displayName = disp.trim().ifBlank { num }
            )
        }.filter { it.memberNumber.isNotBlank() && it.memberNumber !in ownNums }
            .distinctBy { it.memberNumber }
        if (memberDtos.isEmpty()) {
            return Result.failure(IllegalArgumentException("Select at least one other participant"))
        }

        return runCatching {
            val dto = apiFor(prefs.signalingRestUrl).createSpace(
                CreateSpaceRestRequest(
                    name = cleanName,
                    description = description.trim(),
                    ownerNumber = prefs.virtualNumber,
                    ownerName = IndianVirtualNumberGenerator.formatDisplay(prefs.virtualNumber).ifBlank { "You" },
                    avatarTintIndex = avatarTintIndex,
                    members = memberDtos
                )
            )
            val saved = persistSpaceDto(dto)
            addSystemEvent(dto.spaceId, "You created \"$cleanName\"", dto.createdAt.takeIf { it > 0L } ?: System.currentTimeMillis())
            saved to dto.skippedSummary?.takeIf { it.isNotBlank() }
        }.recoverCatching { throw IllegalStateException(parseHttpError(it)) }
    }

    suspend fun updateSpaceInfo(
        spaceId: String,
        name: String,
        description: String,
        avatarTintIndex: Int? = null,
        avatarLocalTempPath: String? = null,
        removeAvatar: Boolean = false
    ): Result<Unit> {
        val prefs = preferencesDataStore.ensureProvisioned()
        val tempFile = avatarLocalTempPath?.takeIf { it.isNotBlank() && !removeAvatar }?.let {
            File(Uri.parse(it).path ?: it)
        }?.takeIf { it.exists() && it.length() > 0L }
        val encodedAvatar = tempFile?.let { file ->
            runCatching { Base64.encodeToString(file.readBytes(), Base64.NO_WRAP) }.getOrNull()
        }
        if (encodedAvatar != null && encodedAvatar.length > MAX_SPACE_AVATAR_BASE64_CHARS) {
            return Result.failure(IllegalArgumentException("Space photo is too large. Please pick another image."))
        }
        return runCatching {
            val dto = apiFor(prefs.signalingRestUrl).updateSpaceInfo(
                spaceId,
                UpdateSpaceInfoRestRequest(
                    actorNumber = prefs.virtualNumber,
                    name = name.trim(),
                    description = description.trim(),
                    avatarTintIndex = avatarTintIndex,
                    avatarBase64 = encodedAvatar,
                    removeAvatar = removeAvatar
                )
            )
            if (removeAvatar) {
                deleteLocalAvatarFile(spaceId, spaceDao.getById(spaceId)?.avatarLocalUri)
                persistSpaceDto(dto, skipAvatarFetch = true)
                spaceDao.updateAvatarLocal(spaceId, null, 0L)
            } else if (tempFile != null) {
                val destFile = safeAvatarFile(spaceId)
                runCatching {
                    if (tempFile.canonicalPath != destFile.canonicalPath) {
                        tempFile.copyTo(destFile, overwrite = true)
                        tempFile.delete()
                    }
                }
                persistSpaceDto(dto, skipAvatarFetch = true)
                spaceDao.updateAvatarLocal(
                    spaceId,
                    destFile.absolutePath,
                    dto.avatarUpdatedAt.takeIf { it > 0L } ?: System.currentTimeMillis()
                )
            } else {
                persistSpaceDto(dto)
            }
            addSystemEvent(spaceId, "Space info updated")
        }.recoverCatching { throw IllegalStateException(parseHttpError(it)) }
    }

    suspend fun updateSpaceRules(
        spaceId: String,
        canSendMessages: Boolean,
        canSendMedia: Boolean,
        canSendLinks: Boolean,
        canAddMembers: Boolean,
        canEditInfo: Boolean,
        canPinMessages: Boolean,
        slowModeSeconds: Int
    ): Result<Unit> {
        val prefs = preferencesDataStore.ensureProvisioned()
        return runCatching {
            val dto = apiFor(prefs.signalingRestUrl).updateSpaceRules(
                spaceId,
                UpdateSpaceRulesRestRequest(
                    actorNumber = prefs.virtualNumber,
                    canSendMessages = canSendMessages,
                    canSendMedia = canSendMedia,
                    canSendLinks = canSendLinks,
                    canAddMembers = canAddMembers,
                    canEditInfo = canEditInfo,
                    canPinMessages = canPinMessages,
                    slowModeSeconds = slowModeSeconds
                )
            )
            persistSpaceDto(dto)
            addSystemEvent(spaceId, "Space rules updated")
        }.recoverCatching { throw IllegalStateException(parseHttpError(it)) }
    }

    suspend fun addMembers(spaceId: String, members: List<Pair<String, String>>): Result<String?> {
        val prefs = preferencesDataStore.ensureProvisioned()
        val ownNums = prefs.ownVoipIdentities()
        val existingNumbers = spaceMemberDao.getForSpace(spaceId)
            .map { IndianVirtualNumberGenerator.normalizeToE164(it.memberNumber).ifBlank { it.memberNumber.trim() } }
            .toSet()
        val inputs = members.map { (num, disp) ->
            SpaceMemberInputDto(
                memberNumber = IndianVirtualNumberGenerator.normalizeToE164(num),
                displayName = disp.trim().ifBlank { num }
            )
        }.filter { it.memberNumber.isNotBlank() && it.memberNumber !in ownNums }
            .distinctBy { it.memberNumber }
        if (inputs.isEmpty()) return Result.failure(IllegalArgumentException("You are already in this Space"))
        return runCatching {
            val dto = apiFor(prefs.signalingRestUrl).addSpaceMembers(
                spaceId,
                AddSpaceMembersRestRequest(
                    actorNumber = prefs.virtualNumber,
                    members = inputs
                )
            )
            persistSpaceDto(dto)
            val updatedNumbers = dto.members
                .map { IndianVirtualNumberGenerator.normalizeToE164(it.memberNumber).ifBlank { it.memberNumber.trim() } }
                .toSet()
            val actuallyAdded = inputs.filter { it.memberNumber in updatedNumbers && it.memberNumber !in existingNumbers }
            if (actuallyAdded.isNotEmpty()) {
                addSystemEvent(spaceId, "Added ${actuallyAdded.joinToString { it.displayName }}")
            }
            dto.skippedSummary?.takeIf { it.isNotBlank() }
        }.recoverCatching { throw IllegalStateException(parseHttpError(it)) }
    }

    suspend fun removeMember(spaceId: String, memberNumber: String): Result<Unit> {
        val prefs = preferencesDataStore.ensureProvisioned()
        val targetNorm = IndianVirtualNumberGenerator.normalizeToE164(memberNumber)
        return runCatching {
            val dto = apiFor(prefs.signalingRestUrl).removeSpaceMember(
                spaceId = spaceId,
                memberNumber = targetNorm,
                actorNumber = prefs.virtualNumber
            )
            persistSpaceDto(dto)
            addSystemEvent(spaceId, "Removed member")
        }.recoverCatching { throw IllegalStateException(parseHttpError(it)) }
    }

    suspend fun banMember(spaceId: String, memberNumber: String, displayName: String = ""): Result<Unit> {
        val prefs = preferencesDataStore.ensureProvisioned()
        val targetNorm = IndianVirtualNumberGenerator.normalizeToE164(memberNumber)
        return runCatching {
            val dto = apiFor(prefs.signalingRestUrl).banSpaceMember(
                spaceId = spaceId,
                memberNumber = targetNorm,
                request = BanSpaceMemberRestRequest(
                    actorNumber = prefs.virtualNumber,
                    displayName = displayName
                )
            )
            persistSpaceDto(dto)
            addSystemEvent(spaceId, "Blocked ${displayName.ifBlank { "member" }}")
        }.recoverCatching { throw IllegalStateException(parseHttpError(it)) }
    }

    suspend fun unbanMember(spaceId: String, memberNumber: String): Result<Unit> {
        val prefs = preferencesDataStore.ensureProvisioned()
        val targetNorm = IndianVirtualNumberGenerator.normalizeToE164(memberNumber)
        return runCatching {
            val dto = apiFor(prefs.signalingRestUrl).unbanSpaceMember(
                spaceId = spaceId,
                memberNumber = targetNorm,
                actorNumber = prefs.virtualNumber
            )
            persistSpaceDto(dto)
            addSystemEvent(spaceId, "Unblocked member")
        }.recoverCatching { throw IllegalStateException(parseHttpError(it)) }
    }

    suspend fun leaveSpace(spaceId: String): Result<Unit> {
        val prefs = preferencesDataStore.ensureProvisioned()
        return runCatching {
            runCatching {
                apiFor(prefs.signalingRestUrl).removeSpaceMember(
                    spaceId = spaceId,
                    memberNumber = prefs.virtualNumber,
                    actorNumber = prefs.virtualNumber
                )
            }.onFailure { err ->
                if (err is HttpException && err.code() == 409) {
                    throw IllegalStateException(parseHttpError(err))
                }
                if (err is HttpException && err.code() != 404) {
                    throw IllegalStateException(parseHttpError(err))
                }
            }
            val existingAvatar = spaceDao.getById(spaceId)?.avatarLocalUri
            deleteLocalAvatarFile(spaceId, existingAvatar)
            spaceMessageDao.deleteAllForSpace(spaceId)
            spaceMemberDao.deleteAllForSpace(spaceId)
            spaceDao.deleteById(spaceId)
        }
    }

    suspend fun updateMemberRoleAndPermissions(
        spaceId: String,
        memberNumber: String,
        role: SpaceRole,
        adminCanEditInfo: Boolean = false,
        adminCanDeleteMessages: Boolean = false,
        adminCanRestrictMembers: Boolean = false,
        adminCanPinMessages: Boolean = false,
        adminCanAddMembers: Boolean = false,
        adminCanManageRules: Boolean = false,
        isRestricted: Boolean = false,
        restrictedCanSendMessages: Boolean = false,
        restrictedCanSendMedia: Boolean = false,
        restrictedCanSendLinks: Boolean = false
    ): Result<Unit> {
        val prefs = preferencesDataStore.ensureProvisioned()
        val targetNorm = IndianVirtualNumberGenerator.normalizeToE164(memberNumber)
        return runCatching {
            val dto = apiFor(prefs.signalingRestUrl).updateSpaceMemberRole(
                spaceId = spaceId,
                memberNumber = targetNorm,
                request = UpdateMemberRoleRestRequest(
                    actorNumber = prefs.virtualNumber,
                    role = role.name,
                    adminCanEditInfo = adminCanEditInfo,
                    adminCanDeleteMessages = adminCanDeleteMessages,
                    adminCanRestrictMembers = adminCanRestrictMembers,
                    adminCanPinMessages = adminCanPinMessages,
                    adminCanAddMembers = adminCanAddMembers,
                    adminCanManageRules = adminCanManageRules,
                    isRestricted = isRestricted,
                    restrictedCanSendMessages = restrictedCanSendMessages,
                    restrictedCanSendMedia = restrictedCanSendMedia,
                    restrictedCanSendLinks = restrictedCanSendLinks
                )
            )
            persistSpaceDto(dto)
            Unit
        }.recoverCatching { throw IllegalStateException(parseHttpError(it)) }
    }

    suspend fun transferOwnership(spaceId: String, newOwnerNumber: String): Result<Unit> {
        val prefs = preferencesDataStore.ensureProvisioned()
        val targetNorm = IndianVirtualNumberGenerator.normalizeToE164(newOwnerNumber)
        return runCatching {
            val dto = apiFor(prefs.signalingRestUrl).transferSpaceOwnership(
                spaceId = spaceId,
                request = TransferOwnershipRestRequest(
                    actorNumber = prefs.virtualNumber,
                    newOwnerNumber = targetNorm
                )
            )
            persistSpaceDto(dto)
            addSystemEvent(spaceId, "Ownership transferred")
        }.recoverCatching { throw IllegalStateException(parseHttpError(it)) }
    }

    suspend fun pinMessage(
        spaceId: String,
        messageId: String?,
        preview: String?,
        senderName: String?
    ): Result<Unit> {
        val prefs = preferencesDataStore.ensureProvisioned()
        return runCatching {
            val dto = apiFor(prefs.signalingRestUrl).pinSpaceMessage(
                spaceId = spaceId,
                request = PinSpaceMessageRestRequest(
                    actorNumber = prefs.virtualNumber,
                    messageId = messageId,
                    preview = preview,
                    senderName = senderName
                )
            )
            persistSpaceDto(dto)
            addSystemEvent(spaceId, if (messageId != null) "Pinned a message" else "Unpinned message")
        }.recoverCatching { throw IllegalStateException(parseHttpError(it)) }
    }

    suspend fun sendMessage(
        spaceId: String,
        body: String,
        mediaUri: String? = null,
        mediaMimeType: String? = null,
        mediaSizeBytes: Int = 0
    ): Result<SpaceMessageEntity> {
        val prefs = preferencesDataStore.ensureProvisioned()
        val space = spaceDao.getById(spaceId)
            ?: return Result.failure(IllegalStateException("Space not found"))
        val ownNums = prefs.ownVoipIdentities()
        val members = spaceMemberDao.getForSpace(spaceId)
        val selfMember = members.firstOrNull { it.memberNumber in ownNums }
        val perms = evaluateSpacePermissions(space, selfMember)

        if (!perms.canSendMessages) {
            return Result.failure(IllegalStateException(perms.disabledReason ?: "You cannot send messages here"))
        }
        val hasMedia = !mediaUri.isNullOrBlank()
        if (hasMedia && !perms.canSendMedia) {
            return Result.failure(IllegalStateException("Sending media is disabled in this Space"))
        }
        if (!perms.canSendLinks && containsUrl(body)) {
            return Result.failure(IllegalStateException("Sending links is disabled in this Space"))
        }
        val now = System.currentTimeMillis()
        if (!perms.isSlowModeExempt && space.slowModeSeconds > 0 && selfMember != null && selfMember.lastSentAtMillis > 0L) {
            val elapsed = now - selfMember.lastSentAtMillis
            if (elapsed < space.slowModeSeconds * 1000L) {
                val waitSec = ((space.slowModeSeconds * 1000L - elapsed + 999L) / 1000L).toInt()
                return Result.failure(IllegalStateException("Slow mode active. Wait ${waitSec}s"))
            }
        }

        val encodedMedia = mediaUri?.takeIf { it.isNotBlank() }?.let { raw ->
            runCatching {
                val file = File(Uri.parse(raw).path ?: raw)
                if (file.exists() && file.length() > 0L) {
                    Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
                } else null
            }.getOrNull()
        }

        val msgId = "smsg_${UUID.randomUUID()}"
        val senderNum = selfMember?.memberNumber ?: prefs.virtualNumber
        val senderName = selfMember?.displayName?.ifBlank { "You" } ?: "You"
        val optimistic = SpaceMessageEntity(
            id = msgId,
            spaceId = spaceId,
            senderNumber = senderNum,
            senderName = senderName,
            body = body,
            isOutgoing = true,
            status = WebRtcMessageStatus.SENDING.name,
            isRead = true,
            timestampMillis = now,
            mediaUri = mediaUri,
            mediaMimeType = mediaMimeType,
            mediaSizeBytes = mediaSizeBytes
        )
        spaceMessageDao.upsert(optimistic)
        spaceDao.touchUpdatedAt(spaceId, now)

        if (!networkMonitor.checkCurrentlyOnline()) {
            spaceMessageDao.updateStatus(msgId, WebRtcMessageStatus.FAILED.name)
            return Result.failure(IllegalStateException("No internet connection"))
        }

        return runCatching {
            apiFor(prefs.signalingRestUrl).sendSpaceMessage(
                spaceId = spaceId,
                request = SendSpaceMessageRestRequest(
                    id = msgId,
                    senderNumber = senderNum,
                    senderName = senderName,
                    body = body,
                    timestamp = now,
                    mediaBase64 = encodedMedia,
                    mediaMimeType = if (encodedMedia != null) mediaMimeType ?: "image/jpeg" else null
                )
            )
            spaceMessageDao.updateStatus(msgId, WebRtcMessageStatus.SENT.name)
            spaceMemberDao.updateLastSentAt(spaceId, senderNum, now)
            optimistic.copy(status = WebRtcMessageStatus.SENT.name)
        }.recoverCatching { err ->
            spaceMessageDao.updateStatus(msgId, WebRtcMessageStatus.FAILED.name)
            throw IllegalStateException(parseHttpError(err))
        }
    }

    suspend fun deleteMessageForMe(messageId: String) {
        val existing = spaceMessageDao.getById(messageId)
        if (existing != null) {
            PhoneStorageHelper.deleteMediaFileIfLocal(context, existing.mediaUri)
        }
        spaceMessageDao.deleteById(messageId)
    }

    suspend fun deleteMessageForEveryone(spaceId: String, message: SpaceMessageEntity): Result<Unit> {
        val prefs = preferencesDataStore.ensureProvisioned()
        return runCatching {
            apiFor(prefs.signalingRestUrl).deleteSpaceMessage(
                spaceId = spaceId,
                request = DeleteSpaceMessageRestRequest(
                    actorNumber = prefs.virtualNumber,
                    messageId = message.id,
                    senderNumber = message.senderNumber
                )
            )
            PhoneStorageHelper.deleteMediaFileIfLocal(context, message.mediaUri)
            spaceMessageDao.markDeletedForEveryone(message.id)
        }.recoverCatching { throw IllegalStateException(parseHttpError(it)) }
    }

    suspend fun markSpaceRead(spaceId: String) {
        spaceMessageDao.markSpaceRead(spaceId)
    }

    suspend fun handleIncomingEnvelope(envelope: SignalingEnvelope): LiveNotificationEvent.SpaceMessage? {
        val prefs = preferencesDataStore.ensureProvisioned()
        val ownNums = prefs.ownVoipIdentities()
        when (envelope.type) {
            "space_event" -> {
                val json = runCatching { JSONObject(envelope.body.orEmpty()) }.getOrNull() ?: return null
                val eventType = json.optString("event_type")
                val note = json.optString("note")
                val spaceJson = json.optJSONObject("space") ?: return null
                val adapter = moshi.adapter(SpaceDto::class.java)
                val dto = runCatching { adapter.fromJson(spaceJson.toString()) }.getOrNull() ?: return null
                val stillMember = dto.members.any {
                    val normMember = IndianVirtualNumberGenerator.normalizeToE164(it.memberNumber)
                        .ifBlank { it.memberNumber.trim() }
                    normMember in ownNums
                }
                if ((eventType == "space_member_removed" || eventType == "space_member_banned") && !stillMember) {
                    val existingAvatar = spaceDao.getById(dto.spaceId)?.avatarLocalUri
                    deleteLocalAvatarFile(dto.spaceId, existingAvatar)
                    spaceMessageDao.deleteAllForSpace(dto.spaceId)
                    spaceMemberDao.deleteAllForSpace(dto.spaceId)
                    spaceDao.deleteById(dto.spaceId)
                    return null
                }
                persistSpaceDto(dto)
                if (note.isNotBlank()) {
                    val deterministicEventId = envelope.id.trim().takeIf { it.isNotBlank() }?.let { "sys_$it" }
                    addSystemEvent(
                        spaceId = dto.spaceId,
                        text = note,
                        timestamp = envelope.timestamp.takeIf { it > 0L } ?: System.currentTimeMillis(),
                        eventId = deterministicEventId
                    )
                }
                return null
            }
            "space_message" -> {
                val spaceId = envelope.to.trim()
                if (spaceId.isBlank()) return null
                val senderNorm = IndianVirtualNumberGenerator.normalizeToE164(envelope.from)
                val isOwn = senderNorm in ownNums
                val savedMedia = envelope.mediaBase64?.takeIf { it.isNotBlank() }?.let { b64 ->
                    saveSpaceMedia(b64, envelope.mediaMimeType)
                }
                val isOpen = activeOpenSpaceId == spaceId
                val ts = envelope.timestamp.takeIf { it > 0L } ?: System.currentTimeMillis()
                val senderName = envelope.status?.takeIf { it.isNotBlank() }
                    ?: IndianVirtualNumberGenerator.formatDisplay(senderNorm)
                val bodyText = envelope.body.orEmpty()
                spaceMessageDao.upsert(
                    SpaceMessageEntity(
                        id = envelope.id.ifBlank { "smsg_${UUID.randomUUID()}" },
                        spaceId = spaceId,
                        senderNumber = senderNorm,
                        senderName = senderName,
                        body = bodyText,
                        isOutgoing = isOwn,
                        status = WebRtcMessageStatus.DELIVERED.name,
                        isRead = isOpen || isOwn,
                        timestampMillis = ts,
                        mediaUri = savedMedia,
                        mediaMimeType = if (savedMedia != null) envelope.mediaMimeType ?: "image/jpeg" else null
                    )
                )
                spaceDao.touchUpdatedAt(spaceId, ts)
                val space = spaceDao.getById(spaceId) ?: refreshSpace(spaceId).getOrNull()
                if (!isOpen && !isOwn) {
                    val mime = envelope.mediaMimeType.orEmpty().lowercase()
                    val mediaLabel = when {
                        mime.startsWith("audio/") -> "Voice note"
                        mime.isNotBlank() && !mime.startsWith("image/") -> "File"
                        else -> "Photo"
                    }
                    val preview = when {
                        !savedMedia.isNullOrBlank() && bodyText.isNotBlank() -> "$mediaLabel · $bodyText"
                        !savedMedia.isNullOrBlank() -> mediaLabel
                        else -> bodyText.ifBlank { "New message" }
                    }
                    return LiveNotificationEvent.SpaceMessage(
                        spaceId = spaceId,
                        spaceName = space?.name.orEmpty().ifBlank { "Space" },
                        senderNumber = senderNorm,
                        senderName = senderName,
                        preview = preview
                    )
                }
                return null
            }
            "space_message_deleted" -> {
                val msgId = envelope.id.trim()
                if (msgId.isNotBlank()) {
                    val existing = spaceMessageDao.getById(msgId)
                    if (existing != null) {
                        PhoneStorageHelper.deleteMediaFileIfLocal(context, existing.mediaUri)
                    }
                    spaceMessageDao.markDeletedForEveryone(msgId)
                }
                return null
            }
            else -> return null
        }
    }

    private fun saveSpaceMedia(base64Data: String, mimeType: String?): String? {
        return runCatching {
            val clean = base64Data.substringAfter("base64,", base64Data).trim()
            val bytes = Base64.decode(clean, Base64.DEFAULT)
            if (bytes.isEmpty()) return@runCatching null
            val mime = mimeType?.trim()?.lowercase().orEmpty()
            val isAudio = mime.startsWith("audio/")
            val ext = when {
                mime == "audio/mp4" || mime == "audio/x-m4a" || mime == "audio/aac" -> "m4a"
                mime == "audio/mpeg" -> "mp3"
                mime == "audio/ogg" -> "ogg"
                mime == "audio/wav" || mime == "audio/x-wav" -> "wav"
                mime.contains("png") -> "png"
                mime.contains("webp") -> "webp"
                mime.startsWith("image/") -> "jpg"
                mime.isNotBlank() -> MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)?.takeIf { it.isNotBlank() } ?: "bin"
                else -> "jpg"
            }
            val dir = if (isAudio) PhoneStorageHelper.voicemailDir(context) else PhoneStorageHelper.mediaDir(context)
            val prefix = when {
                isAudio -> "sp_voice_"
                mime.isNotBlank() && !mime.startsWith("image/") -> "sp_file_"
                else -> "sp_"
            }
            val outFile = File(dir, "$prefix${UUID.randomUUID()}.$ext")
            FileOutputStream(outFile).use { fos ->
                fos.write(bytes)
                fos.flush()
            }
            Uri.fromFile(outFile).toString()
        }.getOrNull()
    }

    companion object {
        const val MAX_SPACE_AVATAR_BASE64_CHARS = 260_000
    }
}
