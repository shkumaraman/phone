package com.ska.phone.core.telecom

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object ContactPhotoCache {
    private val cache = object : LruCache<String, Bitmap>(128) {}

    fun getCached(uri: String): Bitmap? = cache.get(uri)

    suspend fun load(context: Context, uriString: String): Bitmap? = withContext(Dispatchers.IO) {
        if (uriString.isBlank()) return@withContext null
        cache.get(uriString)?.let { return@withContext it }
        val loaded = runCatching {
            val uri = Uri.parse(uriString)
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            }
        }.getOrNull()
        if (loaded != null) {
            cache.put(uriString, loaded)
        }
        loaded
    }
}
