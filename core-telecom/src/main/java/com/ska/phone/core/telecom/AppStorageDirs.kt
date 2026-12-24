package com.ska.phone.core.telecom

import android.content.Context
import android.os.Environment
import java.io.File

/**
 * WhatsApp-style folder hierarchy split across Android/data and Android/media
 * without requiring broad storage permissions:
 * - Android/data/<package>/files/Phone/ (Databases, Preferences, LinkPreviews)
 * - App private internal cache/TimedMedia (ephemeral view-once & timed photos, auto-deleted)
 * - Android/data/<package>/cache/Phone/ (CameraCaptures, MmsOutbox, SharedVCards, CallAudioCues)
 * - Android/media/<package>/Phone/Media/ (Phone Images, Phone Voice Notes, Phone Call Recordings)
 * - Android/media/<package>/Phone/Databases/ (Periodic SQLite backup snapshot)
 */
object AppStorageDirs {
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
        File(externalDataRoot(context), "Databases").apply { runCatching { mkdirs() } }

    fun dataPreferencesDir(context: Context): File =
        File(externalDataRoot(context), "Preferences").apply { runCatching { mkdirs() } }

    fun linkPreviewsDir(context: Context): File =
        File(externalDataRoot(context), "LinkPreviews").apply {
            runCatching { mkdirs() }
            ensureNoMedia(this)
        }

    fun timedMediaDir(context: Context): File =
        File(context.cacheDir, "TimedMedia").apply {
            runCatching { mkdirs() }
            ensureNoMedia(this)
        }

    fun cameraCapturesDir(context: Context): File =
        File(externalCacheRoot(context), "CameraCaptures").apply { runCatching { mkdirs() } }

    fun mmsOutboxDir(context: Context): File =
        File(externalCacheRoot(context), "MmsOutbox").apply { runCatching { mkdirs() } }

    fun sharedVCardsDir(context: Context): File =
        File(externalCacheRoot(context), "SharedVCards").apply { runCatching { mkdirs() } }

    fun callAudioCuesDir(context: Context): File =
        File(externalCacheRoot(context), "CallAudioCues").apply { runCatching { mkdirs() } }

    fun mediaRootDir(context: Context): File =
        File(externalMediaRoot(context), "Media").apply { runCatching { mkdirs() } }

    fun mediaImagesDir(context: Context): File =
        File(mediaRootDir(context), "Phone Images").apply { runCatching { mkdirs() } }

    fun mediaVoiceNotesDir(context: Context): File =
        File(mediaRootDir(context), "Phone Voice Notes").apply {
            runCatching { mkdirs() }
            ensureNoMedia(this)
        }

    fun mediaCallRecordingsDir(context: Context): File =
        File(mediaRootDir(context), "Phone Call Recordings").apply {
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
        runCatching { cameraCapturesDir(context) }
        runCatching { mmsOutboxDir(context) }
        runCatching { sharedVCardsDir(context) }
        runCatching { callAudioCuesDir(context) }
        runCatching { mediaImagesDir(context) }
        runCatching { mediaVoiceNotesDir(context) }
        runCatching { mediaCallRecordingsDir(context) }
        runCatching { mediaDatabasesBackupDir(context) }
        clearLegacyExternalTimedMedia(context)
    }

    fun clearLegacyExternalTimedMedia(context: Context) {
        runCatching {
            val legacy = File(externalDataRoot(context), "TimedMedia")
            if (legacy.exists() && legacy.isDirectory) {
                legacy.listFiles()?.forEach { child ->
                    runCatching { child.deleteRecursively() }
                }
                legacy.delete()
            }
        }
    }

    @Suppress("DEPRECATION")
    fun ownedStorageRoots(context: Context): List<File> {
        return runCatching {
            buildList {
                context.filesDir?.canonicalFile?.let(::add)
                context.cacheDir?.canonicalFile?.let(::add)
                context.getExternalFilesDir(null)?.canonicalFile?.let(::add)
                context.externalCacheDir?.canonicalFile?.let(::add)
                context.externalMediaDirs?.forEach { dir ->
                    dir?.canonicalFile?.let(::add)
                }
            }.distinct()
        }.getOrDefault(emptyList())
    }

    private fun ensureNoMedia(dir: File) {
        runCatching {
            val nomedia = File(dir, ".nomedia")
            if (!nomedia.exists()) {
                nomedia.createNewFile()
            }
        }
    }
}
