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
        val ext = runCatching { context.getExternalFilesDir(APP_FOLDER) }.getOrNull()
        val base = ext ?: File(context.filesDir, APP_FOLDER)
        runCatching {
            if (!base.exists()) base.mkdirs()
            ensureNoMedia(base)
        }
        return base
    }

    fun externalCacheRoot(context: Context): File {
        val extCache = runCatching { context.externalCacheDir?.let { File(it, APP_FOLDER) } }.getOrNull()
        val base = extCache ?: File(context.cacheDir, APP_FOLDER)
        runCatching {
            if (!base.exists()) base.mkdirs()
            ensureNoMedia(base)
        }
        return base
    }

    @Suppress("DEPRECATION")
    fun externalMediaRoot(context: Context): File {
        val mediaParent = runCatching {
            context.externalMediaDirs
                ?.firstOrNull { dir ->
                    dir != null &&
                        (runCatching { Environment.getExternalStorageState(dir) == Environment.MEDIA_MOUNTED }.getOrDefault(true))
                }
        }.getOrNull()
        val base = if (mediaParent != null) {
            File(mediaParent, APP_FOLDER)
        } else {
            File(externalDataRoot(context), "MediaRoot")
        }
        runCatching {
            if (!base.exists()) base.mkdirs()
        }
        return base
    }

    fun dataDatabasesDir(context: Context): File =
        File(externalDataRoot(context), "Databases").apply {
            runCatching { mkdirs() }
            ensureNoMedia(this)
        }

    fun dataPreferencesDir(context: Context): File =
        File(externalDataRoot(context), "Preferences").apply {
            runCatching { mkdirs() }
            ensureNoMedia(this)
        }

    fun linkPreviewsDir(context: Context): File =
        File(externalDataRoot(context), "LinkPreviews").apply {
            runCatching { mkdirs() }
            ensureNoMedia(this)
        }

    fun timedMediaDir(context: Context): File =
        File(externalDataRoot(context), "TimedMedia").apply {
            runCatching { mkdirs() }
            ensureNoMedia(this)
        }

    fun callAudioCuesDir(context: Context): File =
        File(externalCacheRoot(context), "CallAudioCues").apply { runCatching { mkdirs() } }

    fun mediaDir(context: Context): File =
        File(File(externalMediaRoot(context), "Media"), "Phone Images").apply { runCatching { mkdirs() } }

    fun voicemailDir(context: Context): File =
        File(File(externalMediaRoot(context), "Media"), "Phone Voice Notes").apply {
            runCatching { mkdirs() }
            ensureNoMedia(this)
        }

    fun callRecordingsDir(context: Context): File =
        File(File(externalMediaRoot(context), "Media"), "Phone Call Recordings").apply {
            runCatching { mkdirs() }
            ensureNoMedia(this)
        }

    fun mediaDatabasesBackupDir(context: Context): File =
        File(externalMediaRoot(context), "Databases").apply {
            runCatching { mkdirs() }
            ensureNoMedia(this)
        }

    fun initializeHierarchy(context: Context) {
        runCatching { dataDatabasesDir(context) }
        runCatching { dataPreferencesDir(context) }
        runCatching { linkPreviewsDir(context) }
        runCatching { timedMediaDir(context) }
        runCatching { callAudioCuesDir(context) }
        runCatching { mediaDir(context) }
        runCatching { voicemailDir(context) }
        runCatching { callRecordingsDir(context) }
        runCatching { mediaDatabasesBackupDir(context) }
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

    /**
     * Live Room SQLite database stays on fast internal flash (`databases/phone_local.db`)
     * so WAL `-shm` mmap never hits Android 11+ FUSE `SQLITE_IOERR_SHMMAP` crashes.
     * Any legacy external DB from an older build is safely migrated back once if internal DB is absent.
     */
    fun ensureInternalDatabaseReady(context: Context): String {
        val dbName = "phone_local.db"
        runCatching {
            val internalMain = context.getDatabasePath(dbName)
            if (!internalMain.exists() || internalMain.length() <= 0L) {
                val externalMain = File(dataDatabasesDir(context), dbName)
                if (externalMain.exists() && externalMain.length() > 0L) {
                    internalMain.parentFile?.mkdirs()
                    val tmpMain = File(internalMain.parentFile, "$dbName.recover")
                    externalMain.copyTo(tmpMain, overwrite = true)
                    listOf("-wal", "-shm").forEach { suffix ->
                        File(internalMain.path + suffix).delete()
                    }
                    tmpMain.renameTo(internalMain)
                }
            }
        }
        return dbName
    }

    /**
     * WhatsApp-style background snapshot: checkpoints WAL and writes clean snapshots
     * into both Android/data/<pkg>/files/Phone/Databases and Android/media/<pkg>/Phone/Databases.
     */
    fun syncDatabaseSnapshot(context: Context, database: PhoneDatabase) {
        runCatching {
            val dataBackupDir = dataDatabasesDir(context)
            val mediaBackupDir = mediaDatabasesBackupDir(context)
            val dataBackupFile = File(dataBackupDir, "phone_local.db")
            val mediaBackupFile = File(mediaBackupDir, "phone_local.db")

            val ageMs = System.currentTimeMillis() - mediaBackupFile.lastModified()
            if (
                dataBackupFile.exists() && dataBackupFile.length() > 0L &&
                mediaBackupFile.exists() && mediaBackupFile.length() > 0L &&
                ageMs in 0L..900_000L
            ) {
                return
            }

            val stageDir = context.cacheDir ?: dataBackupDir
            val stageTmp = File(stageDir, "phone_local_snapshot.db.tmp")
            if (stageTmp.exists()) stageTmp.delete()

            val db = database.openHelper.writableDatabase
            runCatching {
                db.query("PRAGMA wal_checkpoint(PASSIVE)").use { it.moveToFirst() }
            }
            val escaped = stageTmp.absolutePath.replace("'", "''")
            val vacuumOk = runCatching {
                db.execSQL("VACUUM INTO '$escaped'")
                true
            }.getOrDefault(false)

            if (!vacuumOk || !stageTmp.exists() || stageTmp.length() <= 0L) {
                val liveDb = context.getDatabasePath("phone_local.db")
                if (liveDb.exists() && liveDb.length() > 0L) {
                    liveDb.copyTo(stageTmp, overwrite = true)
                }
            }

            if (stageTmp.exists() && stageTmp.length() > 0L) {
                listOf(dataBackupFile, mediaBackupFile).forEach { target ->
                    runCatching {
                        val tmp = File(target.parentFile, "${target.name}.tmp")
                        stageTmp.copyTo(tmp, overwrite = true)
                        if (target.exists()) target.delete()
                        tmp.renameTo(target)
                    }
                }
            }
            if (stageTmp.exists()) stageTmp.delete()
        }
    }

    fun syncPreferencesSnapshot(context: Context) {
        runCatching {
            val livePrefs = File(File(context.filesDir, "datastore"), "phone_preferences.preferences_pb")
            if (!livePrefs.exists() || livePrefs.length() <= 0L) return
            val backupDir = dataPreferencesDir(context)
            val backupFile = File(backupDir, "phone_preferences.preferences_pb")
            val tmp = File(backupDir, "phone_preferences.preferences_pb.tmp")
            livePrefs.copyTo(tmp, overwrite = true)
            if (backupFile.exists()) backupFile.delete()
            tmp.renameTo(backupFile)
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
