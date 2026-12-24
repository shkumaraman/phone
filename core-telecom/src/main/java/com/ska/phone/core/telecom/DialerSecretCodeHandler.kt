package com.ska.phone.core.telecom

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.TelephonyManager

sealed interface SpecialDialCodeResult {
    data class Handled(val message: String? = null) : SpecialDialCodeResult
    data class RequiresDefaultDialer(val message: String) : SpecialDialCodeResult
    data class Failed(val message: String) : SpecialDialCodeResult
    data object NotSpecialCode : SpecialDialCodeResult
}

object DialerSecretCodeHandler {
    private val SECRET_CODE_REGEX = Regex("""^\*#\*#([0-9A-Za-z]+)#\*#\*$""")
    private val MMI_OR_USSD_REGEX = Regex("""^[\*#][0-9\*#]+#$""")
    private val AUTO_TRIGGER_MMI_CODES = setOf("*#06#", "*#07#")

    fun extractSecretCode(rawInput: String): String? {
        val cleaned = rawInput.trim()
        return SECRET_CODE_REGEX.matchEntire(cleaned)?.groupValues?.getOrNull(1)
    }

    fun isImeiOrInfoMmi(rawInput: String): Boolean {
        return rawInput.trim() in AUTO_TRIGGER_MMI_CODES
    }

    fun isMmiOrUssdCode(rawInput: String): Boolean {
        val cleaned = rawInput.trim()
        return cleaned.length >= 3 && MMI_OR_USSD_REGEX.matches(cleaned)
    }

    fun shouldAutoTriggerOnTyping(rawInput: String): Boolean {
        val cleaned = rawInput.trim()
        return extractSecretCode(cleaned) != null || isImeiOrInfoMmi(cleaned)
    }

    fun isDefaultDialer(context: Context): Boolean {
        val tm = context.getSystemService(TelecomManager::class.java) ?: return false
        return runCatching { tm.defaultDialerPackage == context.packageName }.getOrDefault(false)
    }

    /**
     * Dispatches Android dialer secret codes like `*#*#4636#*#*`.
     * Official Android API (`sendDialerSpecialCode`) requires this app to hold `ROLE_DIALER`.
     */
    @SuppressLint("MissingPermission")
    fun dispatchSecretCode(context: Context, rawInput: String): SpecialDialCodeResult {
        val code = extractSecretCode(rawInput) ?: return SpecialDialCodeResult.NotSpecialCode
        if (!isDefaultDialer(context)) {
            return SpecialDialCodeResult.RequiresDefaultDialer(
                "Set Phone as your default dialer to run *#*#$code#*#*"
            )
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val telephonyManager = context.getSystemService(TelephonyManager::class.java)
                ?: return SpecialDialCodeResult.Failed("Telephony service unavailable")
            runCatching {
                telephonyManager.sendDialerSpecialCode(code)
                SpecialDialCodeResult.Handled()
            }.getOrElse { err ->
                if (err is SecurityException) {
                    SpecialDialCodeResult.RequiresDefaultDialer(
                        "Set Phone as your default dialer to run *#*#$code#*#*"
                    )
                } else {
                    SpecialDialCodeResult.Failed("Unable to run *#*#$code#*#* on this device")
                }
            }
        } else {
            runCatching {
                val broadcast = Intent(
                    "android.provider.Telephony.SECRET_CODE",
                    Uri.parse("android_secret_code://$code")
                )
                context.sendBroadcast(broadcast)
                SpecialDialCodeResult.Handled()
            }.getOrElse {
                SpecialDialCodeResult.Failed("Unable to run *#*#$code#*#* on this device")
            }
        }
    }

    /**
     * Dispatches MMI / USSD codes like `*#06#` (IMEI) or `*#07#` (SAR info).
     * Uses `TelecomManager.handleMmi` when available, falling back to system `ACTION_DIAL`.
     */
    @SuppressLint("MissingPermission")
    fun dispatchMmiCode(
        context: Context,
        rawInput: String,
        phoneAccountHandle: PhoneAccountHandle? = null
    ): SpecialDialCodeResult {
        val cleaned = rawInput.trim()
        if (!isMmiOrUssdCode(cleaned)) return SpecialDialCodeResult.NotSpecialCode

        val telecomManager = context.getSystemService(TelecomManager::class.java)
        if (telecomManager != null && isDefaultDialer(context)) {
            val handled = runCatching {
                if (phoneAccountHandle != null) {
                    telecomManager.handleMmi(cleaned, phoneAccountHandle)
                } else {
                    telecomManager.handleMmi(cleaned)
                }
            }.getOrDefault(false)
            if (handled) {
                return SpecialDialCodeResult.Handled()
            }
        }

        if (isImeiOrInfoMmi(cleaned)) {
            val dialIntent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", cleaned, null)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return runCatching {
                context.startActivity(dialIntent)
                SpecialDialCodeResult.Handled()
            }.getOrElse {
                SpecialDialCodeResult.Failed("Unable to open $cleaned")
            }
        }

        return SpecialDialCodeResult.NotSpecialCode
    }

    fun dispatchAutoCode(
        context: Context,
        rawInput: String,
        phoneAccountHandle: PhoneAccountHandle? = null
    ): SpecialDialCodeResult {
        val cleaned = rawInput.trim()
        if (extractSecretCode(cleaned) != null) {
            return dispatchSecretCode(context, cleaned)
        }
        if (isImeiOrInfoMmi(cleaned)) {
            return dispatchMmiCode(context, cleaned, phoneAccountHandle)
        }
        return SpecialDialCodeResult.NotSpecialCode
    }
}
