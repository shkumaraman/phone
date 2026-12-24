package com.ska.phone.feature.messages

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ska.phone.core.webrtc.PhoneStorageHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
internal fun SpaceAvatarCropperOverlay(
    sourceUri: Uri,
    onCancel: () -> Unit,
    onCropped: (String) -> Unit,
    onError: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var baseBitmap by remember(sourceUri) { mutableStateOf<Bitmap?>(null) }
    var rotationSteps by remember(sourceUri) { mutableIntStateOf(0) }
    var isLoading by remember(sourceUri) { mutableStateOf(true) }
    var isExporting by remember { mutableStateOf(false) }

    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(sourceUri) {
        isLoading = true
        val decoded = withContext(Dispatchers.IO) {
            decodeOrientationCorrectedBitmap(context, sourceUri, maxDimension = 1440)
        }
        isLoading = false
        if (decoded == null) {
            onError("Could not open selected photo")
            onCancel()
        } else {
            baseBitmap = decoded
        }
    }

    val rotatedBitmap = remember(baseBitmap, rotationSteps) {
        val src = baseBitmap ?: return@remember null
        val deg = (rotationSteps % 4) * 90f
        if (deg == 0f) {
            src
        } else {
            val matrix = Matrix().apply { postRotate(deg) }
            runCatching { Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true) }.getOrDefault(src)
        }
    }

    val imageBitmap = remember(rotatedBitmap) { rotatedBitmap?.asImageBitmap() }

    val cropDiameter = remember(viewportSize) {
        if (viewportSize.width == 0 || viewportSize.height == 0) 0f
        else min(viewportSize.width, viewportSize.height) * 0.82f
    }

    val minScale = remember(rotatedBitmap, cropDiameter) {
        val bmp = rotatedBitmap ?: return@remember 1f
        if (cropDiameter <= 0f || bmp.width <= 0 || bmp.height <= 0) 1f
        else max(cropDiameter / bmp.width.toFloat(), cropDiameter / bmp.height.toFloat())
    }

    fun clampOffsets(rawX: Float, rawY: Float, currentScale: Float, bmp: Bitmap?): Pair<Float, Float> {
        if (bmp == null || cropDiameter <= 0f) return 0f to 0f
        val drawnW = bmp.width * currentScale
        val drawnH = bmp.height * currentScale
        val maxX = max(0f, (drawnW - cropDiameter) / 2f)
        val maxY = max(0f, (drawnH - cropDiameter) / 2f)
        return rawX.coerceIn(-maxX, maxX) to rawY.coerceIn(-maxY, maxY)
    }

    LaunchedEffect(rotatedBitmap, minScale) {
        scale = minScale
        offsetX = 0f
        offsetY = 0f
    }

    Dialog(
        onDismissRequest = { if (!isExporting) onCancel() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = onCancel,
                    enabled = !isExporting,
                    modifier = Modifier.testTag("cropper_cancel_button")
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Cancel", tint = Color.White)
                }
                Text(
                    text = "Crop Space photo",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )
                IconButton(
                    onClick = { rotationSteps = (rotationSteps + 1) % 4 },
                    enabled = !isExporting && rotatedBitmap != null,
                    modifier = Modifier.testTag("cropper_rotate_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.RotateRight,
                        contentDescription = "Rotate 90 degrees",
                        tint = Color.White
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onSizeChanged { viewportSize = it }
                    .pointerInput(rotatedBitmap, minScale, cropDiameter) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val bmp = rotatedBitmap ?: return@detectTransformGestures
                            val nextScale = (scale * zoom).coerceIn(minScale, minScale * 5f)
                            val clamped = clampOffsets(offsetX + pan.x, offsetY + pan.y, nextScale, bmp)
                            scale = nextScale
                            offsetX = clamped.first
                            offsetY = clamped.second
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                if (isLoading || imageBitmap == null || rotatedBitmap == null) {
                    CircularProgressIndicator(color = Color.White)
                } else {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val drawnW = rotatedBitmap.width * scale
                        val drawnH = rotatedBitmap.height * scale
                        val left = (cx - drawnW / 2f + offsetX).roundToInt()
                        val top = (cy - drawnH / 2f + offsetY).roundToInt()
                        drawImage(
                            image = imageBitmap,
                            dstOffset = IntOffset(left, top),
                            dstSize = IntSize(drawnW.roundToInt().coerceAtLeast(1), drawnH.roundToInt().coerceAtLeast(1))
                        )
                    }

                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                    ) {
                        val radius = cropDiameter / 2f
                        val center = Offset(size.width / 2f, size.height / 2f)
                        drawRect(color = Color.Black.copy(alpha = 0.64f))
                        drawCircle(
                            color = Color.Transparent,
                            radius = radius,
                            center = center,
                            blendMode = BlendMode.Clear
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.9f),
                            radius = radius,
                            center = center,
                            style = Stroke(width = 2.dp.toPx())
                        )
                        val third = radius * 2f / 3f
                        val left = center.x - radius
                        val top = center.y - radius
                        val lineColor = Color.White.copy(alpha = 0.28f)
                        for (i in 1..2) {
                            val x = left + third * i
                            val y = top + third * i
                            val dy = kotlin.math.sqrt((radius * radius - (x - center.x) * (x - center.x)).coerceAtLeast(0f))
                            drawLine(
                                color = lineColor,
                                start = Offset(x, center.y - dy),
                                end = Offset(x, center.y + dy),
                                strokeWidth = 1.dp.toPx()
                            )
                            val dx = kotlin.math.sqrt((radius * radius - (y - center.y) * (y - center.y)).coerceAtLeast(0f))
                            drawLine(
                                color = lineColor,
                                start = Offset(center.x - dx, y),
                                end = Offset(center.x + dx, y),
                                strokeWidth = 1.dp.toPx()
                            )
                        }
                        drawRect(
                            color = Color.Transparent,
                            topLeft = Offset.Zero,
                            size = Size(0f, 0f)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(
                    onClick = {
                        rotationSteps = 0
                        scale = minScale
                        offsetX = 0f
                        offsetY = 0f
                    },
                    enabled = !isExporting,
                    colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
                    modifier = Modifier.testTag("cropper_reset_button")
                ) {
                    Text("Reset")
                }

                Button(
                    onClick = {
                        val bmp = rotatedBitmap ?: return@Button
                        if (cropDiameter <= 0f || isExporting) return@Button
                        isExporting = true
                        val snapshotScale = scale
                        val snapshotOffsetX = offsetX
                        val snapshotOffsetY = offsetY
                        val snapshotDiameter = cropDiameter
                        scope.launch {
                            val savedPath = withContext(Dispatchers.IO) {
                                exportCircularCroppedSquare(
                                    context = context,
                                    source = bmp,
                                    scale = snapshotScale,
                                    offsetX = snapshotOffsetX,
                                    offsetY = snapshotOffsetY,
                                    cropDiameterPx = snapshotDiameter
                                )
                            }
                            isExporting = false
                            if (savedPath != null) {
                                onCropped(savedPath)
                            } else {
                                onError("Failed to save cropped photo")
                            }
                        }
                    },
                    enabled = !isExporting && rotatedBitmap != null,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.testTag("cropper_done_button")
                ) {
                    if (isExporting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text("Done")
                }
            }
        }
    }
}

private fun decodeOrientationCorrectedBitmap(
    context: Context,
    uri: Uri,
    maxDimension: Int
): Bitmap? {
    return runCatching {
        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

        var sample = 1
        while (bounds.outWidth / sample > maxDimension || bounds.outHeight / sample > maxDimension) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, opts)
        } ?: return@runCatching null

        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees == 0f) {
            decoded
        } else {
            val matrix = Matrix().apply { postRotate(degrees) }
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        }
    }.getOrNull()
}

private fun exportCircularCroppedSquare(
    context: Context,
    source: Bitmap,
    scale: Float,
    offsetX: Float,
    offsetY: Float,
    cropDiameterPx: Float
): String? {
    return runCatching {
        val targetSize = 512
        val output = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(android.graphics.Color.WHITE)
        val ratio = targetSize.toFloat() / cropDiameterPx
        val matrix = Matrix().apply {
            postTranslate(-source.width / 2f, -source.height / 2f)
            postScale(scale, scale)
            postTranslate(offsetX, offsetY)
            postScale(ratio, ratio)
            postTranslate(targetSize / 2f, targetSize / 2f)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, matrix, paint)

        val qualitySteps = listOf(86, 74, 62, 50, 40)
        var bytes = ByteArray(0)
        for (q in qualitySteps) {
            val baos = ByteArrayOutputStream()
            output.compress(Bitmap.CompressFormat.JPEG, q, baos)
            bytes = baos.toByteArray()
            if (bytes.size <= 120_000) break
        }
        output.recycle()
        if (bytes.isEmpty()) return@runCatching null

        val outFile = File(PhoneStorageHelper.spaceAvatarsDir(context), "tmp_crop_${System.currentTimeMillis()}.jpg")
        FileOutputStream(outFile).use { fos ->
            fos.write(bytes)
            fos.flush()
        }
        outFile.absolutePath
    }.getOrNull()
}
