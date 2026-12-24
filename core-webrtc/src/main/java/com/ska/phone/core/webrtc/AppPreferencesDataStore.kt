package com.ska.phone.core.webrtc

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

private object PhoneDataStoreHolder {
    @Volatile
    private var instance: DataStore<Preferences>? = null

    fun get(context: Context): DataStore<Preferences> {
        return instance ?: synchronized(this) {
            instance ?: PreferenceDataStoreFactory.create(
                produceFile = {
                    val internalDir = File(context.filesDir, "datastore").apply { mkdirs() }
                    val target = File(internalDir, "phone_preferences.preferences_pb")
                    if (!target.exists() || target.length() <= 0L) {
                        runCatching {
                            val externalBackup = File(
                                PhoneStorageHelper.dataPreferencesDir(context),
                                "phone_preferences.preferences_pb"
                            )
                            if (externalBackup.exists() && externalBackup.length() > 0L) {
                                val tmp = File(internalDir, "phone_preferences.preferences_pb.recover")
                                externalBackup.copyTo(tmp, overwrite = true)
                                tmp.renameTo(target)
                            }
                        }
                    }
                    target
                }
            ).also { instance = it }
        }
    }
}

enum class PreferredCallMode {
    SIM,
    VOIP
}

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

enum class SpaceAddPrivacy(
    val apiValue: String,
    val label: String,
    val subtitle: String
) {
    EVERYONE(
        apiValue = "EVERYONE",
        label = "Everyone",
        subtitle = "Anyone on SMSIP can add you to a Space"
    ),
    SHARED_SPACES(
        apiValue = "SHARED_SPACES",
        label = "People in my Spaces",
        subtitle = "Only people who share a Space with you"
    ),
    NOBODY(
        apiValue = "NOBODY",
        label = "Nobody",
        subtitle = "Block others from adding you directly"
    );

    companion object {
        fun fromApiValue(raw: String?): SpaceAddPrivacy {
            val upper = raw?.trim()?.uppercase().orEmpty()
            return entries.firstOrNull { it.apiValue == upper || it.name == upper } ?: EVERYONE
        }
    }
}

const val DEFAULT_SIGNALING_REST_URL = "https://phone-uy82.onrender.com/"
const val DEFAULT_SIGNALING_WS_URL = "wss://phone-uy82.onrender.com/ws/"

data class AppPreferencesState(
    val virtualNumber: String = "",
    val deviceId: String = "",
    val defaultCallMode: PreferredCallMode = PreferredCallMode.SIM,
    val defaultCallSimId: Int = -1,
    val defaultSmsSimId: Int = -1,
    val signalingRestUrl: String = DEFAULT_SIGNALING_REST_URL,
    val signalingWsUrl: String = DEFAULT_SIGNALING_WS_URL,
    val useDynamicColor: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val voicemailNumber: String = "",
    val voicemailNotificationsEnabled: Boolean = true,
    val visualVoicemailEnabled: Boolean = false,
    val dialpadTonesEnabled: Boolean = true,
    val callVibrationEnabled: Boolean = true,
    val fcmToken: String = "",
    val customVoicemailGreetingPath: String = "",
    val customVoicemailGreetingDurationSec: Int = 0,
    val callRecordingAutoDeleteDays: Int = 0, // 0 = Never (OFF by default)
    val alwaysRecordAll: Boolean = false,
    val alwaysRecordUnknown: Boolean = false,
    val alwaysRecordNumbers: Set<String> = emptySet(),
    val favoriteNumbers: Set<String> = emptySet(),
    val registeredSimNumbers: Set<String> = emptySet(),
    val peerReplyIdentities: Map<String, String> = emptyMap(),
    val defaultDisappearingSeconds: Long = 0L,
    val messageTextZoomScale: Float = 1.0f,
    val spaceAddPrivacy: SpaceAddPrivacy = SpaceAddPrivacy.EVERYONE
) {
    fun ownVoipIdentities(): Set<String> {
        return buildSet {
            val v = IndianVirtualNumberGenerator.normalizeToE164(virtualNumber)
            if (v.isNotBlank()) add(v)
            registeredSimNumbers.forEach { raw ->
                val n = IndianVirtualNumberGenerator.normalizeToE164(raw)
                if (n.isNotBlank()) add(n)
            }
        }
    }

    fun resolveOutgoingIdentity(peerNumber: String): String {
        val normPeer = IndianVirtualNumberGenerator.normalizeToE164(peerNumber)
        val mapped = peerReplyIdentities[normPeer].orEmpty()
        val ownSet = ownVoipIdentities()
        return if (mapped.isNotBlank() && mapped in ownSet) mapped else virtualNumber
    }
}

@Singleton
class AppPreferencesDataStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private object Keys {
        val VIRTUAL_NUMBER = stringPreferencesKey("virtual_number")
        val DEVICE_ID = stringPreferencesKey("device_id")
        val DEFAULT_CALL_MODE = stringPreferencesKey("default_call_mode")
        val DEFAULT_CALL_SIM_ID = intPreferencesKey("default_call_sim_id")
        val DEFAULT_SMS_SIM_ID = intPreferencesKey("default_sms_sim_id")
        val SIGNALING_REST_URL = stringPreferencesKey("signaling_rest_url")
        val SIGNALING_WS_URL = stringPreferencesKey("signaling_ws_url")
        val USE_DYNAMIC_COLOR = booleanPreferencesKey("use_dynamic_color")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val VOICEMAIL_NUMBER = stringPreferencesKey("voicemail_number")
        val VOICEMAIL_NOTIFICATIONS = booleanPreferencesKey("voicemail_notifications")
        val VISUAL_VOICEMAIL = booleanPreferencesKey("visual_voicemail")
        val DIALPAD_TONES = booleanPreferencesKey("dialpad_tones")
        val CALL_VIBRATION = booleanPreferencesKey("call_vibration")
        val FCM_TOKEN = stringPreferencesKey("fcm_token")
        val CUSTOM_VM_GREETING_PATH = stringPreferencesKey("custom_vm_greeting_path")
        val CUSTOM_VM_GREETING_DURATION = intPreferencesKey("custom_vm_greeting_duration")
        val CALL_REC_AUTO_DELETE_DAYS = intPreferencesKey("call_rec_auto_delete_days")
        val ALWAYS_RECORD_ALL = booleanPreferencesKey("always_record_all")
        val ALWAYS_RECORD_UNKNOWN = booleanPreferencesKey("always_record_unknown")
        val ALWAYS_RECORD_NUMBERS = stringSetPreferencesKey("always_record_numbers")
        val FAVORITE_NUMBERS = stringSetPreferencesKey("favorite_numbers")
        val REGISTERED_SIM_NUMBERS = stringSetPreferencesKey("registered_sim_numbers")
        val PEER_REPLY_IDENTITIES = stringSetPreferencesKey("peer_reply_identities")
        val DEFAULT_DISAPPEARING_SECONDS = longPreferencesKey("default_disappearing_seconds")
        val MESSAGE_TEXT_ZOOM_SCALE = floatPreferencesKey("message_text_zoom_scale")
        val SPACE_ADD_PRIVACY = stringPreferencesKey("space_add_privacy")
    }

    private val dataStore: DataStore<Preferences> = PhoneDataStoreHolder.get(context)

    val preferencesFlow: Flow<AppPreferencesState> = dataStore.data.map { prefs ->
        AppPreferencesState(
            virtualNumber = prefs[Keys.VIRTUAL_NUMBER].orEmpty(),
            deviceId = prefs[Keys.DEVICE_ID].orEmpty(),
            defaultCallMode = runCatching {
                PreferredCallMode.valueOf(prefs[Keys.DEFAULT_CALL_MODE] ?: PreferredCallMode.SIM.name)
            }.getOrDefault(PreferredCallMode.SIM),
            defaultCallSimId = prefs[Keys.DEFAULT_CALL_SIM_ID] ?: -1,
            defaultSmsSimId = prefs[Keys.DEFAULT_SMS_SIM_ID] ?: -1,
            signalingRestUrl = prefs[Keys.SIGNALING_REST_URL].orEmpty().trim().let {
                if (it.isBlank() || it == "/") DEFAULT_SIGNALING_REST_URL else it
            },
            signalingWsUrl = prefs[Keys.SIGNALING_WS_URL].orEmpty().trim().let {
                if (it.isBlank() || it == "/") DEFAULT_SIGNALING_WS_URL else it
            },
            useDynamicColor = prefs[Keys.USE_DYNAMIC_COLOR] ?: true,
            themeMode = runCatching {
                ThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.name)
            }.getOrDefault(ThemeMode.SYSTEM),
            voicemailNumber = prefs[Keys.VOICEMAIL_NUMBER].orEmpty(),
            voicemailNotificationsEnabled = prefs[Keys.VOICEMAIL_NOTIFICATIONS] ?: true,
            visualVoicemailEnabled = prefs[Keys.VISUAL_VOICEMAIL] ?: false,
            dialpadTonesEnabled = prefs[Keys.DIALPAD_TONES] ?: true,
            callVibrationEnabled = prefs[Keys.CALL_VIBRATION] ?: true,
            fcmToken = prefs[Keys.FCM_TOKEN].orEmpty(),
            customVoicemailGreetingPath = prefs[Keys.CUSTOM_VM_GREETING_PATH].orEmpty(),
            customVoicemailGreetingDurationSec = prefs[Keys.CUSTOM_VM_GREETING_DURATION] ?: 0,
            callRecordingAutoDeleteDays = prefs[Keys.CALL_REC_AUTO_DELETE_DAYS] ?: 0,
            alwaysRecordAll = prefs[Keys.ALWAYS_RECORD_ALL] ?: false,
            alwaysRecordUnknown = prefs[Keys.ALWAYS_RECORD_UNKNOWN] ?: false,
            alwaysRecordNumbers = prefs[Keys.ALWAYS_RECORD_NUMBERS] ?: emptySet(),
            favoriteNumbers = prefs[Keys.FAVORITE_NUMBERS] ?: emptySet(),
            registeredSimNumbers = prefs[Keys.REGISTERED_SIM_NUMBERS] ?: emptySet(),
            peerReplyIdentities = (prefs[Keys.PEER_REPLY_IDENTITIES] ?: emptySet())
                .mapNotNull { entry ->
                    val sep = entry.indexOf('=')
                    if (sep > 0 && sep < entry.length - 1) {
                        entry.substring(0, sep) to entry.substring(sep + 1)
                    } else {
                        null
                    }
                }
                .toMap(),
            defaultDisappearingSeconds = (prefs[Keys.DEFAULT_DISAPPEARING_SECONDS] ?: 0L).coerceAtLeast(0L),
            messageTextZoomScale = (prefs[Keys.MESSAGE_TEXT_ZOOM_SCALE] ?: 1.0f).coerceIn(1.0f, 2.0f),
            spaceAddPrivacy = SpaceAddPrivacy.fromApiValue(prefs[Keys.SPACE_ADD_PRIVACY])
        )
    }

    suspend fun ensureProvisioned(): AppPreferencesState {
        val current = preferencesFlow.first()
        val resolvedDeviceId = DeviceIdProvider.resolvePermanentDeviceId(context)
            ?: current.deviceId.ifBlank { DeviceIdProvider.generateFallbackDeviceId() }
        val resolvedNumber = current.virtualNumber.ifBlank { IndianVirtualNumberGenerator.generateE164() }
        if (current.virtualNumber == resolvedNumber && current.deviceId == resolvedDeviceId) {
            return current
        }
        dataStore.edit { prefs ->
            prefs[Keys.VIRTUAL_NUMBER] = resolvedNumber
            prefs[Keys.DEVICE_ID] = resolvedDeviceId
        }
        return current.copy(virtualNumber = resolvedNumber, deviceId = resolvedDeviceId)
    }

    suspend fun setVirtualNumber(number: String) {
        val normalized = IndianVirtualNumberGenerator.normalizeToE164(number)
        if (normalized.isBlank()) return
        dataStore.edit { prefs ->
            prefs[Keys.VIRTUAL_NUMBER] = normalized
        }
    }

    suspend fun regenerateVirtualNumber(): String {
        val next = IndianVirtualNumberGenerator.generateE164()
        dataStore.edit { prefs ->
            prefs[Keys.VIRTUAL_NUMBER] = next
        }
        return next
    }

    suspend fun setDefaultCallMode(mode: PreferredCallMode) {
        dataStore.edit { it[Keys.DEFAULT_CALL_MODE] = mode.name }
    }

    suspend fun setDefaultCallSimId(subscriptionId: Int) {
        dataStore.edit { it[Keys.DEFAULT_CALL_SIM_ID] = subscriptionId }
    }

    suspend fun setDefaultSmsSimId(subscriptionId: Int) {
        dataStore.edit { it[Keys.DEFAULT_SMS_SIM_ID] = subscriptionId }
    }

    suspend fun setSignalingUrls(restUrl: String, wsUrl: String) {
        val normalizedRest = restUrl.trim().let {
            if (it.isBlank()) DEFAULT_SIGNALING_REST_URL else if (it.endsWith("/")) it else "$it/"
        }
        val normalizedWs = wsUrl.trim().let {
            if (it.isBlank()) DEFAULT_SIGNALING_WS_URL else if (it.endsWith("/")) it else "$it/"
        }
        dataStore.edit { prefs ->
            prefs[Keys.SIGNALING_REST_URL] = normalizedRest
            prefs[Keys.SIGNALING_WS_URL] = normalizedWs
        }
    }

    suspend fun setUseDynamicColor(enabled: Boolean) {
        dataStore.edit { it[Keys.USE_DYNAMIC_COLOR] = enabled }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setVoicemailNumber(number: String) {
        dataStore.edit { it[Keys.VOICEMAIL_NUMBER] = number.trim() }
    }

    suspend fun setVoicemailNotificationsEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.VOICEMAIL_NOTIFICATIONS] = enabled }
    }

    suspend fun setVisualVoicemailEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.VISUAL_VOICEMAIL] = enabled }
    }

    suspend fun setDialpadTonesEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.DIALPAD_TONES] = enabled }
    }

    suspend fun setCallVibrationEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.CALL_VIBRATION] = enabled }
    }

    suspend fun setFcmToken(token: String) {
        dataStore.edit { it[Keys.FCM_TOKEN] = token.trim() }
    }

    suspend fun setCustomVoicemailGreeting(path: String, durationSeconds: Int) {
        dataStore.edit {
            it[Keys.CUSTOM_VM_GREETING_PATH] = path.trim()
            it[Keys.CUSTOM_VM_GREETING_DURATION] = durationSeconds.coerceAtLeast(0)
        }
    }

    suspend fun setCallRecordingAutoDeleteDays(days: Int) {
        dataStore.edit {
            it[Keys.CALL_REC_AUTO_DELETE_DAYS] = days.coerceAtLeast(0)
        }
    }

    suspend fun setAlwaysRecordAll(enabled: Boolean) {
        dataStore.edit {
            it[Keys.ALWAYS_RECORD_ALL] = enabled
        }
    }

    suspend fun setAlwaysRecordUnknown(enabled: Boolean) {
        dataStore.edit {
            it[Keys.ALWAYS_RECORD_UNKNOWN] = enabled
        }
    }

    suspend fun addAlwaysRecordNumber(number: String) {
        val cleaned = number.trim()
        if (cleaned.isEmpty()) return
        dataStore.edit { prefs ->
            val current = prefs[Keys.ALWAYS_RECORD_NUMBERS] ?: emptySet()
            prefs[Keys.ALWAYS_RECORD_NUMBERS] = current + cleaned
        }
    }

    suspend fun removeAlwaysRecordNumber(number: String) {
        dataStore.edit { prefs ->
            val current = prefs[Keys.ALWAYS_RECORD_NUMBERS] ?: emptySet()
            prefs[Keys.ALWAYS_RECORD_NUMBERS] = current.filterNot { it == number }.toSet()
        }
    }

    suspend fun setFavoriteNumber(normalizedNumber: String, favorite: Boolean) {
        setFavoriteNumbers(listOf(normalizedNumber), favorite)
    }

    suspend fun setFavoriteNumbers(numbers: Collection<String>, favorite: Boolean) {
        val cleaned = numbers.map { normalizePhoneKey(it) }.filter { it.isNotEmpty() }.distinct()
        if (cleaned.isEmpty()) return
        dataStore.edit { prefs ->
            var updated = (prefs[Keys.FAVORITE_NUMBERS] ?: emptySet()).toSet()
            if (favorite) {
                cleaned.forEach { num ->
                    if (updated.none { favoriteNumbersMatch(it, num) }) {
                        updated = updated + num
                    }
                }
            } else {
                updated = updated.filterNot { existing ->
                    cleaned.any { target -> favoriteNumbersMatch(existing, target) }
                }.toSet()
            }
            prefs[Keys.FAVORITE_NUMBERS] = updated
        }
    }

    suspend fun setRegisteredSimNumbers(numbers: Collection<String>) {
        val cleaned = numbers
            .map { IndianVirtualNumberGenerator.normalizeToE164(it) }
            .filter { it.count { ch -> ch.isDigit() } >= 7 }
            .toSet()
        dataStore.edit { prefs ->
            prefs[Keys.REGISTERED_SIM_NUMBERS] = cleaned
        }
    }

    suspend fun rememberReplyIdentity(peerNumber: String, ownIdentity: String) {
        val normPeer = IndianVirtualNumberGenerator.normalizeToE164(peerNumber)
        val normOwn = IndianVirtualNumberGenerator.normalizeToE164(ownIdentity)
        if (normPeer.isBlank() || normOwn.isBlank()) return
        dataStore.edit { prefs ->
            val current = (prefs[Keys.PEER_REPLY_IDENTITIES] ?: emptySet())
                .filterNot { it.startsWith("$normPeer=") }
            val next = (current + "$normPeer=$normOwn").takeLast(400).toSet()
            prefs[Keys.PEER_REPLY_IDENTITIES] = next
        }
    }

    suspend fun setDefaultDisappearingSeconds(seconds: Long) {
        dataStore.edit { prefs ->
            prefs[Keys.DEFAULT_DISAPPEARING_SECONDS] = seconds.coerceAtLeast(0L)
        }
    }

    suspend fun setMessageTextZoomScale(scale: Float) {
        dataStore.edit { prefs ->
            prefs[Keys.MESSAGE_TEXT_ZOOM_SCALE] = scale.coerceIn(1.0f, 2.0f)
        }
    }

    suspend fun setSpaceAddPrivacy(policy: SpaceAddPrivacy) {
        dataStore.edit { prefs ->
            prefs[Keys.SPACE_ADD_PRIVACY] = policy.apiValue
        }
    }

    private fun normalizePhoneKey(raw: String): String {
        val trimmed = raw.trim()
        val hasPlus = trimmed.startsWith("+")
        val digits = trimmed.filter { it.isDigit() }
        return if (hasPlus && digits.isNotEmpty()) "+$digits" else digits
    }

    private fun favoriteNumbersMatch(first: String, second: String): Boolean {
        val a = normalizePhoneKey(first)
        val b = normalizePhoneKey(second)
        if (a.isEmpty() || b.isEmpty()) return false
        if (a == b) return true
        val aDigits = a.filter { it.isDigit() }
        val bDigits = b.filter { it.isDigit() }
        if (aDigits.length >= 7 && bDigits.length >= 7) {
            val len = minOf(10, aDigits.length, bDigits.length)
            return aDigits.endsWith(bDigits.takeLast(len)) || bDigits.endsWith(aDigits.takeLast(len))
        }
        return false
    }
}
