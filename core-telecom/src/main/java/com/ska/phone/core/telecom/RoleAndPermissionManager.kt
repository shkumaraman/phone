package com.ska.phone.core.telecom

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Telephony
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RoleAndPermissionManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun requiredRuntimePermissions(): List<String> {
        val list = mutableListOf(
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.WRITE_CALL_LOG,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.WRITE_CONTACTS,
            Manifest.permission.GET_ACCOUNTS,
            Manifest.permission.SEND_SMS,
            Manifest.permission.RECEIVE_SMS,
            Manifest.permission.READ_SMS,
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CAMERA
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            list.add(Manifest.permission.READ_PHONE_NUMBERS)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        return list
    }

    fun isGranted(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    fun getPermissionStatuses(): List<PermissionStatusItem> {
        val items = mutableListOf(
            PermissionStatusItem(
                Manifest.permission.READ_PHONE_STATE,
                "Phone State & Dual SIM",
                "Detect active SIM slots and call states",
                isGranted(Manifest.permission.READ_PHONE_STATE)
            ),
            PermissionStatusItem(
                Manifest.permission.CALL_PHONE,
                "Make Calls",
                "Place outgoing cellular SIM calls",
                isGranted(Manifest.permission.CALL_PHONE)
            ),
            PermissionStatusItem(
                Manifest.permission.READ_CALL_LOG,
                "Read Call Log",
                "Display missed, incoming, and outgoing recents",
                isGranted(Manifest.permission.READ_CALL_LOG)
            ),
            PermissionStatusItem(
                Manifest.permission.WRITE_CALL_LOG,
                "Write Call Log",
                "Remove or update call history entries",
                isGranted(Manifest.permission.WRITE_CALL_LOG)
            ),
            PermissionStatusItem(
                Manifest.permission.READ_CONTACTS,
                "Read Contacts",
                "Show saved Phone, SIM, and Gmail contacts",
                isGranted(Manifest.permission.READ_CONTACTS)
            ),
            PermissionStatusItem(
                Manifest.permission.WRITE_CONTACTS,
                "Save & Edit Contacts",
                "Add or edit contacts directly inside Phone",
                isGranted(Manifest.permission.WRITE_CONTACTS)
            ),
            PermissionStatusItem(
                Manifest.permission.GET_ACCOUNTS,
                "Device Accounts",
                "List Gmail accounts in the Save to picker",
                isGranted(Manifest.permission.GET_ACCOUNTS)
            ),
            PermissionStatusItem(
                Manifest.permission.SEND_SMS,
                "Send SMS",
                "Send text messages using SIM 1 or SIM 2",
                isGranted(Manifest.permission.SEND_SMS)
            ),
            PermissionStatusItem(
                Manifest.permission.RECEIVE_SMS,
                "Receive SMS",
                "Receive incoming text messages in real time",
                isGranted(Manifest.permission.RECEIVE_SMS)
            ),
            PermissionStatusItem(
                Manifest.permission.READ_SMS,
                "Read SMS",
                "Load conversation threads inside Messages",
                isGranted(Manifest.permission.READ_SMS)
            ),
            PermissionStatusItem(
                Manifest.permission.RECORD_AUDIO,
                "Microphone",
                "Audio capture for VoIP Call sessions",
                isGranted(Manifest.permission.RECORD_AUDIO)
            ),
            PermissionStatusItem(
                Manifest.permission.CAMERA,
                "Camera",
                "Video capture for WebRTC Video Calls",
                isGranted(Manifest.permission.CAMERA)
            )
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            items.add(
                PermissionStatusItem(
                    Manifest.permission.READ_PHONE_NUMBERS,
                    "Read Phone Numbers",
                    "Auto-detect your SIM numbers for online VoIP & SMSIP",
                    isGranted(Manifest.permission.READ_PHONE_NUMBERS)
                )
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            items.add(
                PermissionStatusItem(
                    Manifest.permission.POST_NOTIFICATIONS,
                    "Notifications",
                    "Show incoming call and message alerts",
                    isGranted(Manifest.permission.POST_NOTIFICATIONS)
                )
            )
        }
        return items
    }

    fun getRoleStatus(): RoleStatusState {
        val isDialer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            context.getSystemService(RoleManager::class.java)
                ?.isRoleHeld(RoleManager.ROLE_DIALER) == true
        } else {
            context.getSystemService(TelecomManager::class.java)
                ?.defaultDialerPackage == context.packageName
        }
        val isSms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            context.getSystemService(RoleManager::class.java)
                ?.isRoleHeld(RoleManager.ROLE_SMS) == true
        } else {
            Telephony.Sms.getDefaultSmsPackage(context) == context.packageName
        }
        return RoleStatusState(
            isDefaultDialer = isDialer,
            isDefaultSms = isSms
        )
    }

    fun createRequestDefaultDialerIntent(): Intent? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = context.getSystemService(RoleManager::class.java) ?: return null
            if (roleManager.isRoleAvailable(RoleManager.ROLE_DIALER) &&
                !roleManager.isRoleHeld(RoleManager.ROLE_DIALER)
            ) {
                roleManager.createRequestRoleIntent(RoleManager.ROLE_DIALER)
            } else {
                null
            }
        } else {
            @Suppress("DEPRECATION")
            Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER).apply {
                putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, context.packageName)
            }
        }
    }

    fun createRequestDefaultSmsIntent(): Intent? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = context.getSystemService(RoleManager::class.java) ?: return null
            if (roleManager.isRoleAvailable(RoleManager.ROLE_SMS) &&
                !roleManager.isRoleHeld(RoleManager.ROLE_SMS)
            ) {
                roleManager.createRequestRoleIntent(RoleManager.ROLE_SMS)
            } else {
                null
            }
        } else {
            Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT).apply {
                putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, context.packageName)
            }
        }
    }
}
