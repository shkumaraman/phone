package com.ska.phone.core.webrtc

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.phoneDataStore by preferencesDataStore(name = "phone_preferences")

enum class PreferredCallMode {
    SIM,
    VOIP
}

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK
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
    val favoriteNumbers: Set<String> = emptySet()
)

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
    }

    val preferencesFlow: Flow<AppPreferencesState> = context.phoneDataStore.data.map { prefs ->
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
            favoriteNumbers = prefs[Keys.FAVORITE_NUMBERS] ?: emptySet()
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
        context.phoneDataStore.edit { prefs ->
            prefs[Keys.VIRTUAL_NUMBER] = resolvedNumber
            prefs[Keys.DEVICE_ID] = resolvedDeviceId
        }
        return current.copy(virtualNumber = resolvedNumber, deviceId = resolvedDeviceId)
    }

    suspend fun setVirtualNumber(number: String) {
        val normalized = IndianVirtualNumberGenerator.normalizeToE164(number)
        if (normalized.isBlank()) return
        context.phoneDataStore.edit { prefs ->
            prefs[Keys.VIRTUAL_NUMBER] = normalized
        }
    }

    suspend fun regenerateVirtualNumber(): String {
        val next = IndianVirtualNumberGenerator.generateE164()
        context.phoneDataStore.edit { prefs ->
            prefs[Keys.VIRTUAL_NUMBER] = next
        }
        return next
    }

    suspend fun setDefaultCallMode(mode: PreferredCallMode) {
        context.phoneDataStore.edit { it[Keys.DEFAULT_CALL_MODE] = mode.name }
    }

    suspend fun setDefaultCallSimId(subscriptionId: Int) {
        context.phoneDataStore.edit { it[Keys.DEFAULT_CALL_SIM_ID] = subscriptionId }
    }

    suspend fun setDefaultSmsSimId(subscriptionId: Int) {
        context.phoneDataStore.edit { it[Keys.DEFAULT_SMS_SIM_ID] = subscriptionId }
    }

    suspend fun setSignalingUrls(restUrl: String, wsUrl: String) {
        val normalizedRest = restUrl.trim().let {
            if (it.isBlank()) DEFAULT_SIGNALING_REST_URL else if (it.endsWith("/")) it else "$it/"
        }
        val normalizedWs = wsUrl.trim().let {
            if (it.isBlank()) DEFAULT_SIGNALING_WS_URL else if (it.endsWith("/")) it else "$it/"
        }
        context.phoneDataStore.edit { prefs ->
            prefs[Keys.SIGNALING_REST_URL] = normalizedRest
            prefs[Keys.SIGNALING_WS_URL] = normalizedWs
        }
    }

    suspend fun setUseDynamicColor(enabled: Boolean) {
        context.phoneDataStore.edit { it[Keys.USE_DYNAMIC_COLOR] = enabled }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.phoneDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setVoicemailNumber(number: String) {
        context.phoneDataStore.edit { it[Keys.VOICEMAIL_NUMBER] = number.trim() }
    }

    suspend fun setVoicemailNotificationsEnabled(enabled: Boolean) {
        context.phoneDataStore.edit { it[Keys.VOICEMAIL_NOTIFICATIONS] = enabled }
    }

    suspend fun setVisualVoicemailEnabled(enabled: Boolean) {
        context.phoneDataStore.edit { it[Keys.VISUAL_VOICEMAIL] = enabled }
    }

    suspend fun setDialpadTonesEnabled(enabled: Boolean) {
        context.phoneDataStore.edit { it[Keys.DIALPAD_TONES] = enabled }
    }

    suspend fun setCallVibrationEnabled(enabled: Boolean) {
        context.phoneDataStore.edit { it[Keys.CALL_VIBRATION] = enabled }
    }

    suspend fun setFcmToken(token: String) {
        context.phoneDataStore.edit { it[Keys.FCM_TOKEN] = token.trim() }
    }

    suspend fun setCustomVoicemailGreeting(path: String, durationSeconds: Int) {
        context.phoneDataStore.edit {
            it[Keys.CUSTOM_VM_GREETING_PATH] = path.trim()
            it[Keys.CUSTOM_VM_GREETING_DURATION] = durationSeconds.coerceAtLeast(0)
        }
    }

    suspend fun setCallRecordingAutoDeleteDays(days: Int) {
        context.phoneDataStore.edit {
            it[Keys.CALL_REC_AUTO_DELETE_DAYS] = days.coerceAtLeast(0)
        }
    }

    suspend fun setAlwaysRecordAll(enabled: Boolean) {
        context.phoneDataStore.edit {
            it[Keys.ALWAYS_RECORD_ALL] = enabled
        }
    }

    suspend fun setAlwaysRecordUnknown(enabled: Boolean) {
        context.phoneDataStore.edit {
            it[Keys.ALWAYS_RECORD_UNKNOWN] = enabled
        }
    }

    suspend fun addAlwaysRecordNumber(number: String) {
        val cleaned = number.trim()
        if (cleaned.isEmpty()) return
        context.phoneDataStore.edit { prefs ->
            val current = prefs[Keys.ALWAYS_RECORD_NUMBERS] ?: emptySet()
            prefs[Keys.ALWAYS_RECORD_NUMBERS] = current + cleaned
        }
    }

    suspend fun removeAlwaysRecordNumber(number: String) {
        context.phoneDataStore.edit { prefs ->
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
        context.phoneDataStore.edit { prefs ->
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
