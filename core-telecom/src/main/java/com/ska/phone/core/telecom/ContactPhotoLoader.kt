package com.ska.phone.core.telecom

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Collections

object ContactPhotoCache {
    private const val MAX_DIMENSION_PX = 512
    private val cache = object : LruCache<String, Bitmap>(128) {}
    private val missingUris = Collections.synchronizedSet(mutableSetOf<String>())

    fun getCached(uri: String): Bitmap? = cache.get(uri)

    fun invalidate(uri: String? = null) {
        if (uri.isNullOrBlank()) {
            cache.evictAll()
            missingUris.clear()
        } else {
            cache.remove(uri)
            missingUris.remove(uri)
        }
    }

    suspend fun load(context: Context, uriString: String): Bitmap? = withContext(Dispatchers.IO) {
        if (uriString.isBlank()) return@withContext null
        cache.get(uriString)?.let { return@withContext it }
        if (missingUris.contains(uriString)) return@withContext null
        val loaded = runCatching {
            val uri = Uri.parse(uriString)
            decodeBounded(context, uri)
        }.getOrNull()
        if (loaded != null) {
            cache.put(uriString, loaded)
        } else {
            missingUris.add(uriString)
        }
        loaded
    }

    private fun decodeBounded(context: Context, uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            }
        }
        var sampleSize = 1
        while (bounds.outWidth / sampleSize > MAX_DIMENSION_PX || bounds.outHeight / sampleSize > MAX_DIMENSION_PX) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, options)
        }
    }
}
