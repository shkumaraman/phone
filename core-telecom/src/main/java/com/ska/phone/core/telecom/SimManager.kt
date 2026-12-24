package com.ska.phone.core.telecom

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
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

    fun hasReadPhoneNumbers(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_PHONE_NUMBERS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            hasReadPhoneState()
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun getActiveSimSlots(): List<SimSlotInfo> = withContext(Dispatchers.IO) {
        if (!hasReadPhoneState() && !hasReadPhoneNumbers()) {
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
            val rawNumber = try {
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
            val cleanedNumber = sanitizeDetectedSimNumber(rawNumber)
            SimSlotInfo(
                subscriptionId = info.subscriptionId,
                slotIndex = info.simSlotIndex,
                displayName = info.displayName?.toString().orEmpty().ifBlank { "SIM ${info.simSlotIndex + 1}" },
                carrierName = info.carrierName?.toString().orEmpty().ifBlank { "Mobile Network" },
                number = cleanedNumber
            )
        }
    }

    fun observeSubscriptionChanges(): Flow<Unit> = callbackFlow {
        val manager = subscriptionManager
        if (manager == null) {
            close()
            return@callbackFlow
        }
        val mainHandler = Handler(Looper.getMainLooper())
        val listener = object : SubscriptionManager.OnSubscriptionsChangedListener() {
            override fun onSubscriptionsChanged() {
                trySend(Unit)
            }
        }
        val registered = runCatching {
            mainHandler.post {
                runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        manager.addOnSubscriptionsChangedListener(context.mainExecutor, listener)
                    } else {
                        @Suppress("DEPRECATION")
                        manager.addOnSubscriptionsChangedListener(listener)
                    }
                }
            }
            true
        }.getOrDefault(false)

        if (!registered) {
            close()
            return@callbackFlow
        }

        awaitClose {
            mainHandler.post {
                runCatching {
                    manager.removeOnSubscriptionsChangedListener(listener)
                }
            }
        }
    }

    fun getSlotLabel(slots: List<SimSlotInfo>, subscriptionId: Int?): String? {
        if (subscriptionId == null) return null
        return slots.firstOrNull { it.subscriptionId == subscriptionId }?.shortLabel
    }

    private fun sanitizeDetectedSimNumber(raw: String?): String {
        val trimmed = raw.orEmpty().trim()
        val digitsCount = trimmed.count { it.isDigit() }
        return if (digitsCount >= 7) trimmed else ""
    }
}

