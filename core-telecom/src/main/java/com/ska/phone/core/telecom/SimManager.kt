package com.ska.phone.core.telecom

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SimManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val subscriptionManager: SubscriptionManager?
        get() = context.getSystemService(SubscriptionManager::class.java)

    fun hasReadPhoneState(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    suspend fun getActiveSimSlots(): List<SimSlotInfo> = withContext(Dispatchers.IO) {
        if (!hasReadPhoneState()) {
            return@withContext emptyList()
        }
        val manager = subscriptionManager ?: return@withContext emptyList()
        val list: List<SubscriptionInfo> = try {
            manager.activeSubscriptionInfoList.orEmpty()
        } catch (_: SecurityException) {
            emptyList()
        } catch (_: Exception) {
            emptyList()
        }
        list.sortedBy { it.simSlotIndex }.map { info ->
            val phoneNumber = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    manager.getPhoneNumber(info.subscriptionId)
                } else {
                    @Suppress("DEPRECATION")
                    info.number.orEmpty()
                }
            } catch (_: SecurityException) {
                ""
            } catch (_: Exception) {
                ""
            }
            SimSlotInfo(
                subscriptionId = info.subscriptionId,
                slotIndex = info.simSlotIndex,
                displayName = info.displayName?.toString().orEmpty().ifBlank { "SIM ${info.simSlotIndex + 1}" },
                carrierName = info.carrierName?.toString().orEmpty().ifBlank { "Mobile Network" },
                number = phoneNumber
            )
        }
    }

    fun getSlotLabel(slots: List<SimSlotInfo>, subscriptionId: Int?): String? {
        if (subscriptionId == null) return null
        return slots.firstOrNull { it.subscriptionId == subscriptionId }?.shortLabel
    }
}
