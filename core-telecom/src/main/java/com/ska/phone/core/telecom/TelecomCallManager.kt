package com.ska.phone.core.telecom

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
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

    @SuppressLint("MissingPermission")
    suspend fun placeSimCall(number: String, subscriptionId: Int? = null): Result<Unit> {
        val trimmed = number.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Enter a phone number to call."))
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
            if (subscriptionId != null && subscriptionId >= 0 && telecomManager != null) {
                val slots = simManager.getActiveSimSlots()
                val slotIndex = slots.firstOrNull { it.subscriptionId == subscriptionId }?.slotIndex
                val handle = telecomManager.callCapablePhoneAccounts.firstOrNull { accountHandle ->
                    accountHandle.id.contains(subscriptionId.toString()) ||
                        (slotIndex != null && accountHandle.id == slotIndex.toString())
                }
                if (handle != null) {
                    extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
                }
            }
            if (telecomManager != null) {
                telecomManager.placeCall(uri, extras)
            } else {
                val callIntent = Intent(Intent.ACTION_CALL, uri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(callIntent)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
