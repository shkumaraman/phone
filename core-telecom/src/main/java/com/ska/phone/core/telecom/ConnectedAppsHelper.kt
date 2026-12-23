package com.ska.phone.core.telecom

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class ConnectedAppActionType {
    MESSAGE,
    VOICE,
    VIDEO,
    OPEN
}

data class ConnectedAppAction(
    val type: ConnectedAppActionType,
    val label: String,
    val intent: Intent
)

data class ConnectedAppInfo(
    val id: String,
    val packageName: String,
    val appName: String,
    val icon: Drawable?,
    val actions: List<ConnectedAppAction>,
    val note: String? = null
)

object ConnectedAppsHelper {

    private data class KnownAppSpec(
        val id: String,
        val displayName: String,
        val packageNames: List<String>,
        val messageUriBuilder: ((String, String) -> Intent?)? = null,
        val supportsDirectContactFallbackNote: String? = null
    )

    private val knownApps = listOf(
        KnownAppSpec(
            id = "meet",
            displayName = "Meet",
            packageNames = listOf("com.google.android.apps.tachyon", "com.google.android.apps.meetings"),
            supportsDirectContactFallbackNote = "Opens Google Meet"
        ),
        KnownAppSpec(
            id = "whatsapp",
            displayName = "WhatsApp",
            packageNames = listOf("com.whatsapp"),
            messageUriBuilder = { digits, pkg ->
                if (digits.isNotBlank()) {
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://api.whatsapp.com/send?phone=$digits")).apply {
                        setPackage(pkg)
                    }
                } else null
            }
        ),
        KnownAppSpec(
            id = "whatsapp_business",
            displayName = "WhatsApp Business",
            packageNames = listOf("com.whatsapp.w4b"),
            messageUriBuilder = { digits, pkg ->
                if (digits.isNotBlank()) {
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://api.whatsapp.com/send?phone=$digits")).apply {
                        setPackage(pkg)
                    }
                } else null
            }
        ),
        KnownAppSpec(
            id = "telegram",
            displayName = "Telegram",
            packageNames = listOf("org.telegram.messenger", "org.telegram.messenger.web"),
            messageUriBuilder = { digits, pkg ->
                if (digits.isNotBlank()) {
                    Intent(Intent.ACTION_VIEW, Uri.parse("tg://resolve?phone=$digits")).apply {
                        setPackage(pkg)
                    }
                } else null
            }
        ),
        KnownAppSpec(
            id = "arattai",
            displayName = "Arattai",
            packageNames = listOf("com.aratai.chat", "com.zoho.arattai"),
            supportsDirectContactFallbackNote = "Direct contact call isn't exposed by Arattai"
        ),
        KnownAppSpec(
            id = "signal",
            displayName = "Signal",
            packageNames = listOf("org.thoughtcrime.securesms"),
            messageUriBuilder = { digits, pkg ->
                if (digits.isNotBlank()) {
                    Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:+$digits")).apply {
                        setPackage(pkg)
                    }
                } else null
            }
        )
    )

    suspend fun resolveConnectedApps(
        context: Context,
        contact: DeviceContact,
        primaryNumber: String
    ): List<ConnectedAppInfo> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val digitsOnly = primaryNumber.filter { it.isDigit() }
        val internationalDigits = when {
            digitsOnly.length == 10 -> "91$digitsOnly"
            digitsOnly.startsWith("0") && digitsOnly.length == 11 -> "91${digitsOnly.drop(1)}"
            else -> digitsOnly
        }

        // 1. Query exact ContactsContract.Data rows for saved device contacts
        val mimeActionsByPkg = mutableMapOf<String, MutableList<ConnectedAppAction>>()
        val canReadContacts = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED

        if (contact.isSaved && canReadContacts && contact.id.toLongOrNull() != null) {
            runCatching {
                context.contentResolver.query(
                    ContactsContract.Data.CONTENT_URI,
                    arrayOf(
                        ContactsContract.Data._ID,
                        ContactsContract.Data.MIMETYPE,
                        ContactsContract.Data.DATA2,
                        ContactsContract.Data.DATA3
                    ),
                    "${ContactsContract.Data.CONTACT_ID} = ?",
                    arrayOf(contact.id),
                    null
                )?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(ContactsContract.Data._ID)
                    val mimeIdx = cursor.getColumnIndex(ContactsContract.Data.MIMETYPE)
                    while (cursor.moveToNext()) {
                        val dataId = if (idIdx >= 0) cursor.getLong(idIdx) else continue
                        val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else continue
                        val mapped = mapMimeToAction(dataId, mime) ?: continue
                        val (pkg, action) = mapped
                        val list = mimeActionsByPkg.getOrPut(pkg) { mutableListOf() }
                        if (list.none { it.type == action.type }) {
                            list.add(action)
                        }
                    }
                }
            }
        }

        val results = mutableListOf<ConnectedAppInfo>()
        val usedPackages = mutableSetOf<String>()

        // 2. Build entries for known apps (always preserving order: Meet, WhatsApp, Telegram, Arattai, Signal)
        knownApps.forEach { spec ->
            val installedPkg = spec.packageNames.firstOrNull { isPackageInstalled(pm, it) } ?: return@forEach
            usedPackages.add(installedPkg)

            val icon = runCatching { pm.getApplicationIcon(installedPkg) }.getOrNull()
            val label = runCatching {
                pm.getApplicationLabel(pm.getApplicationInfo(installedPkg, 0)).toString()
            }.getOrDefault(spec.displayName).ifBlank { spec.displayName }

            val directActions = mimeActionsByPkg[installedPkg].orEmpty().toMutableList()
            val finalActions = mutableListOf<ConnectedAppAction>()

            // Message action
            val existingMsg = directActions.firstOrNull { it.type == ConnectedAppActionType.MESSAGE }
            if (existingMsg != null) {
                finalActions.add(existingMsg)
            } else {
                val built = spec.messageUriBuilder?.invoke(internationalDigits, installedPkg)
                if (built != null && canResolve(pm, built)) {
                    finalActions.add(ConnectedAppAction(ConnectedAppActionType.MESSAGE, "Message", built))
                }
            }

            // Voice action
            directActions.firstOrNull { it.type == ConnectedAppActionType.VOICE }?.let { finalActions.add(it) }

            // Video action
            directActions.firstOrNull { it.type == ConnectedAppActionType.VIDEO }?.let { finalActions.add(it) }

            // Launch fallback (essential for Arattai, Meet, or contacts without synced MIME rows)
            val launchIntent = pm.getLaunchIntentForPackage(installedPkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (launchIntent != null) {
                if (finalActions.isEmpty()) {
                    // For apps like Arattai & Meet that don't expose direct MIME call intents
                    finalActions.add(
                        ConnectedAppAction(
                            type = ConnectedAppActionType.MESSAGE,
                            label = "Open $label",
                            intent = launchIntent
                        )
                    )
                    if (internationalDigits.isNotBlank() && spec.id == "arattai") {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, primaryNumber)
                            setPackage(installedPkg)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        if (canResolve(pm, shareIntent)) {
                            finalActions.add(
                                ConnectedAppAction(
                                    type = ConnectedAppActionType.OPEN,
                                    label = "Share number",
                                    intent = shareIntent
                                )
                            )
                        }
                    }
                } else if (finalActions.none { it.type == ConnectedAppActionType.VOICE || it.type == ConnectedAppActionType.VIDEO }) {
                    finalActions.add(
                        ConnectedAppAction(
                            type = ConnectedAppActionType.OPEN,
                            label = "Open app",
                            intent = launchIntent
                        )
                    )
                }
            }

            if (finalActions.isNotEmpty()) {
                results.add(
                    ConnectedAppInfo(
                        id = spec.id,
                        packageName = installedPkg,
                        appName = label,
                        icon = icon,
                        actions = finalActions.sortedBy { it.type.ordinal },
                        note = if (directActions.isEmpty()) spec.supportsDirectContactFallbackNote else null
                    )
                )
            }
        }

        // 3. Add any other installed third-party apps that registered contact MIME rows (e.g. Viber, Duo variants)
        mimeActionsByPkg.forEach { (pkg, actions) ->
            if (pkg in usedPackages || actions.isEmpty()) return@forEach
            if (!isPackageInstalled(pm, pkg)) return@forEach
            val icon = runCatching { pm.getApplicationIcon(pkg) }.getOrNull()
            val label = runCatching {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            }.getOrDefault(pkg)
            results.add(
                ConnectedAppInfo(
                    id = pkg,
                    packageName = pkg,
                    appName = label,
                    icon = icon,
                    actions = actions.sortedBy { it.type.ordinal }
                )
            )
        }

        results
    }

    private fun mapMimeToAction(dataId: Long, mime: String): Pair<String, ConnectedAppAction>? {
        val dataUri = ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, dataId)
        val viewIntent = Intent(Intent.ACTION_VIEW, dataUri).apply {
            setDataAndType(dataUri, mime)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return when (mime) {
            "vnd.android.cursor.item/vnd.com.whatsapp.profile" ->
                "com.whatsapp" to ConnectedAppAction(ConnectedAppActionType.MESSAGE, "Message", viewIntent)
            "vnd.android.cursor.item/vnd.com.whatsapp.voip.call" ->
                "com.whatsapp" to ConnectedAppAction(ConnectedAppActionType.VOICE, "Voice call", viewIntent)
            "vnd.android.cursor.item/vnd.com.whatsapp.video.call" ->
                "com.whatsapp" to ConnectedAppAction(ConnectedAppActionType.VIDEO, "Video call", viewIntent)

            "vnd.android.cursor.item/vnd.com.whatsapp.w4b.profile" ->
                "com.whatsapp.w4b" to ConnectedAppAction(ConnectedAppActionType.MESSAGE, "Message", viewIntent)
            "vnd.android.cursor.item/vnd.com.whatsapp.w4b.voip.call" ->
                "com.whatsapp.w4b" to ConnectedAppAction(ConnectedAppActionType.VOICE, "Voice call", viewIntent)
            "vnd.android.cursor.item/vnd.com.whatsapp.w4b.video.call" ->
                "com.whatsapp.w4b" to ConnectedAppAction(ConnectedAppActionType.VIDEO, "Video call", viewIntent)

            "vnd.android.cursor.item/vnd.org.telegram.messenger.android.profile" ->
                "org.telegram.messenger" to ConnectedAppAction(ConnectedAppActionType.MESSAGE, "Message", viewIntent)
            "vnd.android.cursor.item/vnd.org.telegram.messenger.android.call" ->
                "org.telegram.messenger" to ConnectedAppAction(ConnectedAppActionType.VOICE, "Voice call", viewIntent)
            "vnd.android.cursor.item/vnd.org.telegram.messenger.android.call.video" ->
                "org.telegram.messenger" to ConnectedAppAction(ConnectedAppActionType.VIDEO, "Video call", viewIntent)

            "vnd.android.cursor.item/vnd.com.google.android.apps.tachyon.phone" ->
                "com.google.android.apps.tachyon" to ConnectedAppAction(ConnectedAppActionType.VIDEO, "Video call", viewIntent)
            "vnd.android.cursor.item/vnd.com.google.android.apps.tachyon.phone.audio" ->
                "com.google.android.apps.tachyon" to ConnectedAppAction(ConnectedAppActionType.VOICE, "Voice call", viewIntent)

            "vnd.android.cursor.item/vnd.org.thoughtcrime.securesms.contact" ->
                "org.thoughtcrime.securesms" to ConnectedAppAction(ConnectedAppActionType.MESSAGE, "Message", viewIntent)
            "vnd.android.cursor.item/vnd.org.thoughtcrime.securesms.call" ->
                "org.thoughtcrime.securesms" to ConnectedAppAction(ConnectedAppActionType.VOICE, "Voice call", viewIntent)

            else -> {
                val lower = mime.lowercase()
                when {
                    lower.contains("aratai") || lower.contains("arattai") -> {
                        val pkg = if (lower.contains("com.zoho.arattai")) "com.zoho.arattai" else "com.aratai.chat"
                        val type = when {
                            lower.contains("video") -> ConnectedAppActionType.VIDEO
                            lower.contains("call") || lower.contains("voice") -> ConnectedAppActionType.VOICE
                            else -> ConnectedAppActionType.MESSAGE
                        }
                        val label = when (type) {
                            ConnectedAppActionType.VIDEO -> "Video call"
                            ConnectedAppActionType.VOICE -> "Voice call"
                            else -> "Message"
                        }
                        pkg to ConnectedAppAction(type, label, viewIntent)
                    }
                    else -> null
                }
            }
        }
    }

    private fun isPackageInstalled(pm: PackageManager, packageName: String): Boolean {
        return runCatching {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, 0)
            true
        }.getOrDefault(false)
    }

    private fun canResolve(pm: PackageManager, intent: Intent): Boolean {
        return runCatching {
            intent.resolveActivity(pm) != null
        }.getOrDefault(false)
    }
}
