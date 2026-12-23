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

    private val preferredPackageOrder = listOf(
        "com.google.android.apps.tachyon",
        "com.google.android.apps.meetings",
        "com.whatsapp",
        "com.whatsapp.w4b",
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "com.aratai.chat",
        "com.zoho.arattai",
        "org.thoughtcrime.securesms"
    )

    private val displayNameOverrides = mapOf(
        "com.google.android.apps.tachyon" to "Meet",
        "com.google.android.apps.meetings" to "Meet",
        "com.whatsapp" to "WhatsApp",
        "com.whatsapp.w4b" to "WhatsApp Business",
        "org.telegram.messenger" to "Telegram",
        "org.telegram.messenger.web" to "Telegram",
        "com.aratai.chat" to "Arattai",
        "com.zoho.arattai" to "Arattai",
        "org.thoughtcrime.securesms" to "Signal"
    )

    suspend fun resolveConnectedApps(
        context: Context,
        contact: DeviceContact,
        primaryNumber: String
    ): List<ConnectedAppInfo> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val canReadContacts = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED

        // Only query real synced contact rows (just like Google Dialer/Contacts).
        // Never assume a number is on WhatsApp, Meet, etc. just because the app is installed.
        if (!contact.isSaved || !canReadContacts || contact.id.toLongOrNull() == null) {
            return@withContext emptyList()
        }

        val mimeActionsByPkg = linkedMapOf<String, MutableList<ConnectedAppAction>>()
        runCatching {
            context.contentResolver.query(
                ContactsContract.Data.CONTENT_URI,
                arrayOf(
                    ContactsContract.Data._ID,
                    ContactsContract.Data.MIMETYPE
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

        if (mimeActionsByPkg.isEmpty()) {
            return@withContext emptyList()
        }

        val orderedPackages = mimeActionsByPkg.keys.sortedBy { pkg ->
            val idx = preferredPackageOrder.indexOf(pkg)
            if (idx >= 0) idx else Int.MAX_VALUE
        }

        val results = mutableListOf<ConnectedAppInfo>()
        orderedPackages.forEach { pkg ->
            val actions = mimeActionsByPkg[pkg].orEmpty()
            if (actions.isEmpty()) return@forEach
            if (!isPackageInstalled(pm, pkg)) return@forEach

            val resolvableActions = actions.filter { canResolve(pm, it.intent) }
            if (resolvableActions.isEmpty()) return@forEach

            val icon = runCatching { pm.getApplicationIcon(pkg) }.getOrNull()
            val fallbackName = displayNameOverrides[pkg] ?: pkg
            val label = runCatching {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            }.getOrDefault(fallbackName).ifBlank { fallbackName }

            results.add(
                ConnectedAppInfo(
                    id = pkg,
                    packageName = pkg,
                    appName = label,
                    icon = icon,
                    actions = resolvableActions.sortedBy { it.type.ordinal }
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

            "vnd.android.cursor.item/vnd.com.google.android.apps.tachyon.phone",
            "vnd.android.cursor.item/vnd.com.google.android.apps.tachyon.phone.video" ->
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
                    lower.contains("com.google.android.apps.meetings") -> {
                        val type = if (lower.contains("audio") || lower.contains("voice")) {
                            ConnectedAppActionType.VOICE
                        } else {
                            ConnectedAppActionType.VIDEO
                        }
                        val label = if (type == ConnectedAppActionType.VOICE) "Voice call" else "Video call"
                        "com.google.android.apps.meetings" to ConnectedAppAction(type, label, viewIntent)
                    }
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
