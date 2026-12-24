package com.ska.phone.core.webrtc

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Environment
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

object PhoneStorageHelper {
    private const val APP_FOLDER = "Phone"

    fun externalDataRoot(context: Context): File {
        val base = context.getExternalFilesDir(APP_FOLDER)
            ?: File(context.filesDir, APP_FOLDER)
        if (!base.exists()) base.mkdirs()
        ensureNoMedia(base)
        return base
    }

    fun externalCacheRoot(context: Context): File {
        val extCache = context.externalCacheDir?.let { File(it, APP_FOLDER) }
        val base = extCache ?: File(context.cacheDir, APP_FOLDER)
        if (!base.exists()) base.mkdirs()
        ensureNoMedia(base)
        return base
    }

    @Suppress("DEPRECATION")
    fun externalMediaRoot(context: Context): File {
        val mediaParent = context.externalMediaDirs
            ?.firstOrNull { dir ->
                dir != null &&
                    (runCatching { Environment.getExternalStorageState(dir) == Environment.MEDIA_MOUNTED }.getOrDefault(true))
            }
        val base = if (mediaParent != null) {
            File(mediaParent, APP_FOLDER)
        } else {
            File(externalDataRoot(context), "MediaRoot")
        }
        if (!base.exists()) base.mkdirs()
        return base
    }

    fun dataDatabasesDir(context: Context): File =
        File(externalDataRoot(context), "Databases").apply { mkdirs() }

    fun dataPreferencesDir(context: Context): File =
        File(externalDataRoot(context), "Preferences").apply { mkdirs() }

    fun linkPreviewsDir(context: Context): File =
        File(externalDataRoot(context), "LinkPreviews").apply {
            mkdirs()
            ensureNoMedia(this)
        }

    fun timedMediaDir(context: Context): File =
        File(externalDataRoot(context), "TimedMedia").apply {
            mkdirs()
            ensureNoMedia(this)
        }

    fun callAudioCuesDir(context: Context): File =
        File(externalCacheRoot(context), "CallAudioCues").apply { mkdirs() }

    fun mediaDir(context: Context): File =
        File(File(externalMediaRoot(context), "Media"), "Phone Images").apply { mkdirs() }

    fun voicemailDir(context: Context): File =
        File(File(externalMediaRoot(context), "Media"), "Phone Voice Notes").apply {
            mkdirs()
            ensureNoMedia(this)
        }

    fun callRecordingsDir(context: Context): File =
        File(File(externalMediaRoot(context), "Media"), "Phone Call Recordings").apply {
            mkdirs()
            ensureNoMedia(this)
        }

    fun mediaDatabasesBackupDir(context: Context): File =
        File(externalMediaRoot(context), "Databases").apply {
            mkdirs()
            ensureNoMedia(this)
        }

    fun initializeHierarchy(context: Context) {
        dataDatabasesDir(context)
        dataPreferencesDir(context)
        linkPreviewsDir(context)
        timedMediaDir(context)
        callAudioCuesDir(context)
        mediaDir(context)
        voicemailDir(context)
        callRecordingsDir(context)
        mediaDatabasesBackupDir(context)
    }

    fun saveLinkPreviewThumbnail(context: Context, imageUrl: String, bitmap: Bitmap): String? {
        return runCatching {
            val file = File(linkPreviewsDir(context), "${sha256Hex(imageUrl)}.jpg")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
            }
            file.absolutePath
        }.getOrNull()
    }

    fun loadBitmapFromPath(path: String?): Bitmap? {
        if (path.isNullOrBlank()) return null
        return runCatching {
            val file = File(path)
            if (file.exists() && file.isFile) {
                BitmapFactory.decodeFile(file.absolutePath)
            } else {
                null
            }
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    fun deleteMediaFileIfLocal(context: Context, uriOrPath: String?) {
        val raw = uriOrPath?.trim().orEmpty()
        if (raw.isBlank()) return
        runCatching {
            val file = when {
                raw.startsWith("file://", ignoreCase = true) -> Uri.parse(raw).path?.let(::File)
                raw.startsWith("/") -> File(raw)
                else -> null
            } ?: return@runCatching
            val canonical = file.canonicalFile
            val appDirs = buildList {
                context.filesDir?.canonicalFile?.let(::add)
                context.cacheDir?.canonicalFile?.let(::add)
                context.getExternalFilesDir(null)?.canonicalFile?.let(::add)
                context.externalCacheDir?.canonicalFile?.let(::add)
                context.externalMediaDirs?.forEach { dir ->
                    dir?.canonicalFile?.let(::add)
                }
            }
            val isOwned = appDirs.any { dir ->
                canonical.path.startsWith(dir.path + File.separator)
            }
            if (isOwned && canonical.exists()) {
                canonical.delete()
            }
        }
    }

    fun formatDisappearingDuration(seconds: Long): String {
        return when {
            seconds <= 0L -> "Off"
            seconds < 3600L -> "${(seconds / 60L).coerceAtLeast(1L)} min"
            seconds == 3600L -> "1 hour"
            seconds < 86400L -> "${seconds / 3600L} hours"
            seconds == 86400L -> "24 hours"
            seconds == 604800L -> "7 days"
            seconds == 7776000L -> "90 days"
            else -> "${seconds / 86400L} days"
        }
    }

    fun resolveDatabaseFile(context: Context): File {
        val dbDir = dataDatabasesDir(context)
        val target = File(dbDir, "phone_local.db")
        if (!target.exists()) {
            migrateLegacyDatabaseFiles(context, target)
        }
        return target
    }

    fun syncDatabaseSnapshot(context: Context, database: PhoneDatabase) {
        runCatching {
            val backupDir = mediaDatabasesBackupDir(context)
            val backupFile = File(backupDir, "phone_local.db")
            val ageMs = System.currentTimeMillis() - backupFile.lastModified()
            if (backupFile.exists() && backupFile.length() > 0L && ageMs in 0L..900_000L) {
                return
            }
            val tmpFile = File(backupDir, "phone_local.db.tmp")
            if (tmpFile.exists()) tmpFile.delete()
            val db = database.openHelper.writableDatabase
            runCatching {
                db.query("PRAGMA wal_checkpoint(PASSIVE)").use { it.moveToFirst() }
            }
            val escaped = tmpFile.absolutePath.replace("'", "''")
            val vacuumOk = runCatching {
                db.execSQL("VACUUM INTO '$escaped'")
                true
            }.getOrDefault(false)
            if (!vacuumOk || !tmpFile.exists() || tmpFile.length() <= 0L) {
                val liveDb = resolveDatabaseFile(context)
                if (liveDb.exists()) {
                    liveDb.copyTo(tmpFile, overwrite = true)
                }
            }
            if (tmpFile.exists() && tmpFile.length() > 0L) {
                if (backupFile.exists()) backupFile.delete()
                tmpFile.renameTo(backupFile)
            }
        }
    }

    private fun migrateLegacyDatabaseFiles(context: Context, targetMain: File) {
        runCatching {
            val legacyMain = context.getDatabasePath("phone_local.db")
            if (!legacyMain.exists() || legacyMain.length() <= 0L) return
            val tmpMain = File(targetMain.parentFile, "phone_local.db.migrating")
            legacyMain.copyTo(tmpMain, overwrite = true)
            listOf("-wal", "-shm").forEach { suffix ->
                val legacySide = File(legacyMain.path + suffix)
                if (legacySide.exists()) {
                    val targetSide = File(targetMain.path + suffix)
                    runCatching { legacySide.copyTo(targetSide, overwrite = true) }
                }
            }
            tmpMain.renameTo(targetMain)
        }
    }

    private fun ensureNoMedia(dir: File) {
        runCatching {
            val nomedia = File(dir, ".nomedia")
            if (!nomedia.exists()) {
                nomedia.createNewFile()
            }
        }
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }
}
