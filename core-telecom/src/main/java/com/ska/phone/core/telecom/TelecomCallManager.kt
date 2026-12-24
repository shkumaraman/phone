package com.ska.phone.core.telecom

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.telecom.TelecomManager
import android.telephony.PhoneNumberUtils
import android.telephony.ServiceState
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TelecomCallManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val simManager: SimManager
) {
    fun hasCallPhone(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun isAirplaneModeOn(): Boolean {
        return runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
        }.getOrDefault(false)
    }

    fun isEmergencyNumber(number: String): Boolean {
        val cleaned = number.trim().filter { it.isDigit() || it == '+' }
        if (cleaned.isEmpty()) return false
        if (cleaned in setOf("112", "100", "101", "102", "108", "911")) return true
        return runCatching {
            @Suppress("DEPRECATION")
            PhoneNumberUtils.isEmergencyNumber(cleaned)
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    suspend fun checkSimCallReadiness(number: String, subscriptionId: Int?): String? {
        if (isEmergencyNumber(number)) {
            return null
        }
        if (isAirplaneModeOn()) {
            return "Airplane mode is on. Turn it off to place SIM calls."
        }
        val telephonyManager = context.getSystemService(TelephonyManager::class.java)
        val hasPhoneState = simManager.hasReadPhoneState()
        if (hasPhoneState) {
            val activeSims = simManager.getActiveSimSlots()
            if (activeSims.isEmpty()) {
                return "No SIM card detected. Insert a SIM card to place cellular calls."
            }
            if (subscriptionId != null && subscriptionId >= 0 && activeSims.none { it.subscriptionId == subscriptionId }) {
                return "Selected SIM card is no longer available."
            }
        } else if (telephonyManager != null && telephonyManager.simState == TelephonyManager.SIM_STATE_ABSENT) {
            return "No SIM card detected. Insert a SIM card to place cellular calls."
        }
        if (telephonyManager != null && hasPhoneState && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val scopedManager = if (subscriptionId != null && subscriptionId >= 0) {
                runCatching { telephonyManager.createForSubscriptionId(subscriptionId) }.getOrDefault(telephonyManager)
            } else {
                telephonyManager
            }
            val serviceState = runCatching { scopedManager.serviceState }.getOrNull()
            if (serviceState != null) {
                when (serviceState.state) {
                    ServiceState.STATE_POWER_OFF -> return "Mobile radio is turned off. Check Airplane mode and try again."
                    ServiceState.STATE_OUT_OF_SERVICE -> return "No cellular network available. Move to an area with signal."
                    ServiceState.STATE_EMERGENCY_ONLY -> return "Emergency calls only. No cellular service available."
                }
            }
        }
        return null
    }

    @SuppressLint("MissingPermission")
    suspend fun placeSimCall(number: String, subscriptionId: Int? = null): Result<Unit> {
        val trimmed = number.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Enter a phone number to call."))
        }

        if (DialerSecretCodeHandler.extractSecretCode(trimmed) != null) {
            return when (val result = DialerSecretCodeHandler.dispatchSecretCode(context, trimmed)) {
                is SpecialDialCodeResult.Handled -> Result.success(Unit)
                is SpecialDialCodeResult.RequiresDefaultDialer -> Result.failure(SecurityException(result.message))
                is SpecialDialCodeResult.Failed -> Result.failure(IllegalStateException(result.message))
                SpecialDialCodeResult.NotSpecialCode -> Result.failure(IllegalStateException("Unable to run secret code."))
            }
        }

        val isInfoMmi = DialerSecretCodeHandler.isImeiOrInfoMmi(trimmed)
        val isMmiOrUssd = DialerSecretCodeHandler.isMmiOrUssdCode(trimmed)
        if (!isInfoMmi) {
            val readinessError = checkSimCallReadiness(trimmed, subscriptionId)
            if (readinessError != null) {
                return Result.failure(IllegalStateException(readinessError))
            }
        }

        val uri = Uri.fromParts("tel", trimmed, null)
        if (!hasCallPhone()) {
            val dialIntent = Intent(Intent.ACTION_DIAL, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return try {
                context.startActivity(dialIntent)
                Result.success(Unit)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
        return try {
            val telecomManager = context.getSystemService(TelecomManager::class.java)
            val extras = Bundle()
            var slotLabel: String? = null
            var selectedHandle: android.telecom.PhoneAccountHandle? = null
            if (subscriptionId != null && subscriptionId >= 0 && telecomManager != null) {
                val slots = simManager.getActiveSimSlots()
                val slot = slots.firstOrNull { it.subscriptionId == subscriptionId }
                val slotIndex = slot?.slotIndex
                slotLabel = slot?.shortLabel
                val handle = telecomManager.callCapablePhoneAccounts.firstOrNull { accountHandle ->
                    accountHandle.id.contains(subscriptionId.toString()) ||
                        (slotIndex != null && accountHandle.id == slotIndex.toString())
                }
                if (handle != null) {
                    selectedHandle = handle
                    extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
                }
            }
            if (isMmiOrUssd) {
                when (val mmiResult = DialerSecretCodeHandler.dispatchMmiCode(context, trimmed, selectedHandle)) {
                    is SpecialDialCodeResult.Handled -> return Result.success(Unit)
                    is SpecialDialCodeResult.Failed -> if (isInfoMmi) return Result.failure(IllegalStateException(mmiResult.message))
                    is SpecialDialCodeResult.RequiresDefaultDialer -> if (isInfoMmi) return Result.failure(SecurityException(mmiResult.message))
                    SpecialDialCodeResult.NotSpecialCode -> Unit
                }
            }
            if (telecomManager != null) {
                val isDefaultDialer = telecomManager.defaultDialerPackage == context.packageName
                if (isDefaultDialer && !isMmiOrUssd) {
                    CallSessionBridge.prepareOutgoingCall(trimmed, slotLabel)
                }
                telecomManager.placeCall(uri, extras)
            } else {
                val callIntent = Intent(Intent.ACTION_CALL, uri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(callIntent)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            CallSessionBridge.clearPreparedCall()
            Result.failure(e)
        }
    }
}
