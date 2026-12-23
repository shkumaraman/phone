package com.ska.phone.core.telecom

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

data class CompressedMediaResult(
    val file: File,
    val contentUri: Uri,
    val localUriString: String,
    val mimeType: String,
    val sizeBytes: Int,
    val width: Int,
    val height: Int
)

object MediaCompressionHelper {
    private const val CAMERA_DIR = "camera_captures"
    private const val MMS_OUTBOX_DIR = "mms_outbox"
    private const val MEDIA_DIR = "media_messages"

    fun fileProviderAuthority(context: Context): String = "${context.packageName}.fileprovider"

    fun createCameraCaptureUri(context: Context): Uri {
        val dir = File(context.cacheDir, CAMERA_DIR).apply { mkdirs() }
        val file = File(dir, "capture_${System.currentTimeMillis()}.jpg")
        return FileProvider.getUriForFile(context, fileProviderAuthority(context), file)
    }

    fun createMmsPduFile(context: Context): Pair<File, Uri> {
        val dir = File(context.cacheDir, MMS_OUTBOX_DIR).apply { mkdirs() }
        val file = File(dir, "send_${UUID.randomUUID()}.mms")
        val uri = FileProvider.getUriForFile(context, fileProviderAuthority(context), file)
        return file to uri
    }

    suspend fun compressAndSave(
        context: Context,
        sourceUri: Uri,
        maxDimension: Int = 1280,
        maxBytes: Int = 350_000
    ): Result<CompressedMediaResult> = withContext(Dispatchers.IO) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(sourceUri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                throw IllegalArgumentException("Unable to read selected image")
            }

            var sampleSize = 1
            while (
                bounds.outWidth / sampleSize > maxDimension * 2 ||
                bounds.outHeight / sampleSize > maxDimension * 2
            ) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = context.contentResolver.openInputStream(sourceUri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: throw IllegalArgumentException("Unable to decode image")

            val oriented = applyExifOrientation(context, sourceUri, decoded)
            val scaled = scaleDownIfNeeded(oriented, maxDimension)

            var quality = 84
            val baos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, baos)
            while (baos.size() > maxBytes && quality > 30) {
                baos.reset()
                quality -= 10
                scaled.compress(Bitmap.CompressFormat.JPEG, quality, baos)
            }

            val bytes = baos.toByteArray()
            val finalWidth = scaled.width
            val finalHeight = scaled.height
            if (scaled !== oriented) scaled.recycle()
            if (oriented !== decoded) oriented.recycle()
            decoded.recycle()

            val dir = File(context.filesDir, MEDIA_DIR).apply { mkdirs() }
            val outFile = File(dir, "img_${UUID.randomUUID()}.jpg")
            FileOutputStream(outFile).use { fos ->
                fos.write(bytes)
                fos.flush()
            }

            val contentUri = FileProvider.getUriForFile(context, fileProviderAuthority(context), outFile)
            CompressedMediaResult(
                file = outFile,
                contentUri = contentUri,
                localUriString = Uri.fromFile(outFile).toString(),
                mimeType = "image/jpeg",
                sizeBytes = bytes.size,
                width = finalWidth,
                height = finalHeight
            )
        }
    }

    suspend fun saveBase64ToMedia(
        context: Context,
        base64Data: String,
        mimeType: String?
    ): String? = withContext(Dispatchers.IO) {
        runCatching {
            val clean = base64Data.substringAfter("base64,", base64Data).trim()
            val bytes = Base64.decode(clean, Base64.DEFAULT)
            if (bytes.isEmpty()) return@runCatching null
            val ext = if (mimeType?.contains("png", ignoreCase = true) == true) "png" else "jpg"
            val dir = File(context.filesDir, MEDIA_DIR).apply { mkdirs() }
            val outFile = File(dir, "rx_${UUID.randomUUID()}.$ext")
            FileOutputStream(outFile).use { fos ->
                fos.write(bytes)
                fos.flush()
            }
            Uri.fromFile(outFile).toString()
        }.getOrNull()
    }

    suspend fun encodeFileToBase64(uriString: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val uri = Uri.parse(uriString)
            val path = uri.path ?: return@runCatching null
            val file = File(path)
            if (!file.exists()) return@runCatching null
            Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
        }.getOrNull()
    }

    suspend fun recompressForMms(
        context: Context,
        sourceUriString: String,
        maxDimension: Int = 800,
        maxBytes: Int = 260_000
    ): Result<CompressedMediaResult> {
        return compressAndSave(context, Uri.parse(sourceUriString), maxDimension, maxBytes)
    }

    fun toShareableUri(context: Context, uriString: String): Uri? {
        return runCatching {
            val parsed = Uri.parse(uriString)
            if (parsed.scheme == "content") {
                parsed
            } else {
                val path = parsed.path ?: return@runCatching null
                val file = File(path)
                if (!file.exists()) return@runCatching null
                FileProvider.getUriForFile(context, fileProviderAuthority(context), file)
            }
        }.getOrNull()
    }

    fun formatFileSize(bytes: Int): String {
        return when {
            bytes >= 1_048_576 -> String.format("%.1f MB", bytes / 1_048_576f)
            bytes >= 1024 -> "${(bytes / 1024f).roundToInt()} KB"
            else -> "$bytes B"
        }
    }

    private fun applyExifOrientation(context: Context, uri: Uri, bitmap: Bitmap): Bitmap {
        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            else -> return bitmap
        }
        return runCatching {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }.getOrDefault(bitmap)
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDimension: Int): Bitmap {
        val largest = max(bitmap.width, bitmap.height)
        if (largest <= maxDimension) return bitmap
        val ratio = maxDimension.toFloat() / largest.toFloat()
        val targetW = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val targetH = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }
}
