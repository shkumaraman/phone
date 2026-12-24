package com.ska.phone.core.webrtc

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class LinkPreviewData(
    val url: String,
    val domain: String,
    val title: String,
    val description: String? = null,
    val imageUrl: String? = null
)

@Singleton
class LinkPreviewFetcher @Inject constructor(
    @ApplicationContext private val context: Context,
    private val localDataRepository: LocalDataRepository,
    okHttpClient: OkHttpClient
) {
    private val previewClient: OkHttpClient = okHttpClient.newBuilder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .writeTimeout(4, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val metadataCache = ConcurrentHashMap<String, CachedPreview>()
    private val bitmapCache = object : LruCache<String, Bitmap>(MAX_CACHED_BITMAPS) {}

    suspend fun fetchPreview(rawUrl: String): LinkPreviewData? = withContext(Dispatchers.IO) {
        val cleanedUrl = rawUrl.trim()
        if (!cleanedUrl.startsWith("http://", ignoreCase = true) &&
            !cleanedUrl.startsWith("https://", ignoreCase = true)
        ) {
            return@withContext null
        }

        metadataCache[cleanedUrl]?.let { return@withContext it.data }

        val stored = localDataRepository.getCachedLinkPreview(cleanedUrl)
        if (stored != null && (System.currentTimeMillis() - stored.fetchedAtMillis) <= CACHE_TTL_MS) {
            val fromDisk = LinkPreviewData(
                url = stored.url,
                domain = stored.domain,
                title = stored.title,
                description = stored.description,
                imageUrl = stored.imageUrl
            )
            metadataCache[cleanedUrl] = CachedPreview(fromDisk)
            return@withContext fromDisk
        }

        val parsed = runCatching {
            val request = Request.Builder()
                .url(cleanedUrl)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36")
                .header("Accept", "text/html,application/xhtml+xml")
                .build()

            previewClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body ?: return@use null
                val contentType = body.contentType()?.toString()?.lowercase().orEmpty()
                if (contentType.isNotEmpty() && !contentType.contains("html") && !contentType.contains("xml")) {
                    return@use null
                }
                val html = readCappedUtf8(body.byteStream(), MAX_HTML_BYTES)
                if (html.isBlank()) return@use null
                val finalUrl = response.request.url.toString()
                parseOpenGraph(cleanedUrl, finalUrl, html)
            }
        }.getOrNull()

        if (parsed != null) {
            localDataRepository.saveCachedLinkPreview(
                CachedLinkPreviewEntity(
                    url = parsed.url,
                    domain = parsed.domain,
                    title = parsed.title,
                    description = parsed.description,
                    imageUrl = parsed.imageUrl,
                    localThumbnailPath = stored?.localThumbnailPath,
                    fetchedAtMillis = System.currentTimeMillis()
                )
            )
        }
        metadataCache[cleanedUrl] = CachedPreview(parsed)
        parsed
    }

    suspend fun fetchPreviewBitmap(imageUrl: String): Bitmap? = withContext(Dispatchers.IO) {
        val cleaned = imageUrl.trim()
        if (!cleaned.startsWith("http://", ignoreCase = true) &&
            !cleaned.startsWith("https://", ignoreCase = true)
        ) {
            return@withContext null
        }
        synchronized(bitmapCache) {
            bitmapCache.get(cleaned)
        }?.let { return@withContext it }

        val stored = localDataRepository.getCachedLinkPreviewByImage(cleaned)
        val diskBitmap = PhoneStorageHelper.loadBitmapFromPath(stored?.localThumbnailPath)
        if (diskBitmap != null) {
            synchronized(bitmapCache) {
                bitmapCache.put(cleaned, diskBitmap)
            }
            return@withContext diskBitmap
        }

        val decoded = runCatching {
            val request = Request.Builder()
                .url(cleaned)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                .build()
            previewClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body ?: return@use null
                val bytes = readCappedBytes(body.byteStream(), MAX_IMAGE_BYTES) ?: return@use null
                decodeSampledBitmap(bytes, MAX_BITMAP_DIM)
            }
        }.getOrNull()

        if (decoded != null) {
            val savedPath = PhoneStorageHelper.saveLinkPreviewThumbnail(context, cleaned, decoded)
            if (!savedPath.isNullOrBlank()) {
                localDataRepository.updateLinkPreviewThumbnailPath(cleaned, savedPath)
            }
            synchronized(bitmapCache) {
                bitmapCache.put(cleaned, decoded)
            }
        }
        decoded
    }

    private fun parseOpenGraph(originalUrl: String, finalUrl: String, html: String): LinkPreviewData? {
        val headEnd = html.indexOf("</head>", ignoreCase = true)
        val snippet = if (headEnd > 0) html.substring(0, (headEnd + 7).coerceAtMost(html.length)) else html

        val metaMap = LinkedHashMap<String, String>()
        META_TAG_REGEX.findAll(snippet).forEach { match ->
            val attrs = match.groupValues[1]
            val key = (PROPERTY_ATTR_REGEX.find(attrs)?.groupValues?.getOrNull(1)
                ?: NAME_ATTR_REGEX.find(attrs)?.groupValues?.getOrNull(1))
                ?.trim()
                ?.lowercase()
                ?: return@forEach
            val content = CONTENT_ATTR_REGEX.find(attrs)?.groupValues?.getOrNull(1)?.trim() ?: return@forEach
            if (content.isNotBlank() && !metaMap.containsKey(key)) {
                metaMap[key] = decodeHtmlEntities(content)
            }
        }

        val pageTitle = TITLE_TAG_REGEX.find(snippet)?.groupValues?.getOrNull(1)
            ?.replace(WHITESPACE_REGEX, " ")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let { decodeHtmlEntities(it) }

        val title = metaMap["og:title"]
            ?: metaMap["twitter:title"]
            ?: pageTitle
            ?: return null

        val description = (metaMap["og:description"]
            ?: metaMap["twitter:description"]
            ?: metaMap["description"])
            ?.replace(WHITESPACE_REGEX, " ")
            ?.trim()
            ?.takeIf { it.isNotBlank() }

        val rawImage = metaMap["og:image:secure_url"]
            ?: metaMap["og:image"]
            ?: metaMap["twitter:image"]
            ?: metaMap["twitter:image:src"]
        val resolvedImage = rawImage?.let { resolveAbsoluteUrl(finalUrl, it) }

        val domain = metaMap["og:site_name"]?.takeIf { it.isNotBlank() }
            ?: extractDomain(finalUrl)
            ?: extractDomain(originalUrl)
            ?: originalUrl

        return LinkPreviewData(
            url = originalUrl,
            domain = domain,
            title = title.replace(WHITESPACE_REGEX, " ").trim(),
            description = description,
            imageUrl = resolvedImage
        )
    }

    private fun resolveAbsoluteUrl(baseUrl: String, candidate: String): String? {
        val trimmed = candidate.trim()
        if (trimmed.isBlank()) return null
        return runCatching {
            val resolved = when {
                trimmed.startsWith("//") -> "https:$trimmed"
                else -> URI(baseUrl).resolve(trimmed).toString()
            }
            if (resolved.startsWith("http://", true) || resolved.startsWith("https://", true)) {
                resolved
            } else {
                null
            }
        }.getOrNull()
    }

    private fun extractDomain(url: String): String? {
        return runCatching {
            URI(url).host?.removePrefix("www.")?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun readCappedUtf8(stream: java.io.InputStream, maxBytes: Int): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val read = stream.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (read <= 0) break
            out.write(buf, 0, read)
            total += read
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun readCappedBytes(stream: java.io.InputStream, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val read = stream.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (read <= 0) break
            out.write(buf, 0, read)
            total += read
        }
        return if (total > 0) out.toByteArray() else null
    }

    private fun decodeSampledBitmap(bytes: ByteArray, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun decodeHtmlEntities(input: String): String {
        var result = input
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
        result = NUMERIC_ENTITY_REGEX.replace(result) { m ->
            val code = m.groupValues[1].toIntOrNull()
            if (code != null && code in 32..0x10FFFF) {
                String(Character.toChars(code))
            } else {
                m.value
            }
        }
        return result
    }

    private data class CachedPreview(val data: LinkPreviewData?)

    companion object {
        private const val MAX_HTML_BYTES = 256 * 1024
        private const val MAX_IMAGE_BYTES = 2 * 1024 * 1024
        private const val MAX_BITMAP_DIM = 720
        private const val MAX_CACHED_BITMAPS = 24
        private const val CACHE_TTL_MS = 14L * 86_400_000L

        private val META_TAG_REGEX = Regex("""<meta\s+([^>]*?)/?>""", RegexOption.IGNORE_CASE)
        private val PROPERTY_ATTR_REGEX = Regex("""property\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        private val NAME_ATTR_REGEX = Regex("""name\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        private val CONTENT_ATTR_REGEX = Regex("""content\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
        private val TITLE_TAG_REGEX = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val WHITESPACE_REGEX = Regex("""\s+""")
        private val NUMERIC_ENTITY_REGEX = Regex("""&#(\d+);""")
    }
}
