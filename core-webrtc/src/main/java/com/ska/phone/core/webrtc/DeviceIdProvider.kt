package com.ska.phone.core.webrtc

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import java.security.MessageDigest
import java.util.UUID

object DeviceIdProvider {
    private const val PREFIX = "DEV-"
    private const val HEX_LENGTH = 20
    private const val EMULATOR_SENTINEL = "9774d56d682e549c"

    @SuppressLint("HardwareIds")
    fun resolvePermanentDeviceId(context: Context): String? {
        val raw = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull()?.trim().orEmpty()
        if (raw.isEmpty() || raw.equals(EMULATOR_SENTINEL, ignoreCase = true)) {
            return null
        }
        return hashToDeviceId("ska.phone:$raw")
    }

    fun generateFallbackDeviceId(): String {
        val seed = UUID.randomUUID().toString().replace("-", "")
        return "$PREFIX${seed.take(HEX_LENGTH).uppercase()}"
    }

    private fun hashToDeviceId(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        val hex = buildString(digest.size * 2) {
            digest.forEach { byte ->
                val value = byte.toInt() and 0xFF
                append(HEX_CHARS[value ushr 4])
                append(HEX_CHARS[value and 0x0F])
            }
        }
        return "$PREFIX${hex.take(HEX_LENGTH)}"
    }

    private const val HEX_CHARS = "0123456789ABCDEF"
}
