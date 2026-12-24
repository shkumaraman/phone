package com.ska.phone.core.telecom

import android.content.Context
import android.os.Environment
import java.io.File

/**
 * WhatsApp-style folder hierarchy split across Android/data and Android/media
 * without requiring broad storage permissions:
 * - Android/data/<package>/files/Phone/ (Databases, Preferences, LinkPreviews, TimedMedia)
 * - Android/data/<package>/cache/Phone/ (CameraCaptures, MmsOutbox, SharedVCards, CallAudioCues)
 * - Android/media/<package>/Phone/Media/ (Phone Images, Phone Voice Notes, Phone Call Recordings)
 * - Android/media/<package>/Phone/Databases/ (Periodic SQLite backup snapshot)
 */
object AppStorageDirs {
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

    fun cameraCapturesDir(context: Context): File =
        File(externalCacheRoot(context), "CameraCaptures").apply { mkdirs() }

    fun mmsOutboxDir(context: Context): File =
        File(externalCacheRoot(context), "MmsOutbox").apply { mkdirs() }

    fun sharedVCardsDir(context: Context): File =
        File(externalCacheRoot(context), "SharedVCards").apply { mkdirs() }

    fun callAudioCuesDir(context: Context): File =
        File(externalCacheRoot(context), "CallAudioCues").apply { mkdirs() }

    fun mediaRootDir(context: Context): File =
        File(externalMediaRoot(context), "Media").apply { mkdirs() }

    fun mediaImagesDir(context: Context): File =
        File(mediaRootDir(context), "Phone Images").apply { mkdirs() }

    fun mediaVoiceNotesDir(context: Context): File =
        File(mediaRootDir(context), "Phone Voice Notes").apply {
            mkdirs()
            ensureNoMedia(this)
        }

    fun mediaCallRecordingsDir(context: Context): File =
        File(mediaRootDir(context), "Phone Call Recordings").apply {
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
        cameraCapturesDir(context)
        mmsOutboxDir(context)
        sharedVCardsDir(context)
        callAudioCuesDir(context)
        mediaImagesDir(context)
        mediaVoiceNotesDir(context)
        mediaCallRecordingsDir(context)
        mediaDatabasesBackupDir(context)
    }

    @Suppress("DEPRECATION")
    fun ownedStorageRoots(context: Context): List<File> {
        return buildList {
            context.filesDir?.canonicalFile?.let(::add)
            context.cacheDir?.canonicalFile?.let(::add)
            context.getExternalFilesDir(null)?.canonicalFile?.let(::add)
            context.externalCacheDir?.canonicalFile?.let(::add)
            context.externalMediaDirs?.forEach { dir ->
                dir?.canonicalFile?.let(::add)
            }
        }.distinct()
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
