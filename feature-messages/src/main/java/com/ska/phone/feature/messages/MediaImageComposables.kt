package com.ska.phone.feature.messages

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.ska.phone.core.telecom.MediaCompressionHelper
import com.ska.phone.core.webrtc.PhotoTimerMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
internal fun rememberLocalImageBitmap(uriString: String?, maxDim: Int = 900): ImageBitmap? {
    val context = LocalContext.current
    var imageBitmap by remember(uriString, maxDim) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(uriString, maxDim) {
        if (uriString.isNullOrBlank()) {
            imageBitmap = null
            return@LaunchedEffect
        }
        imageBitmap = withContext(Dispatchers.IO) {
            runCatching {
                val uri = Uri.parse(uriString)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
                var sample = 1
                while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
                    sample *= 2
                }
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                val bmp: Bitmap? = context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)
                }
                bmp?.asImageBitmap()
            }.getOrNull()
        }
    }
    return imageBitmap
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MediaPickerSheet(
    onPickGallery: () -> Unit,
    onTakePhoto: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Attach image",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Photos are compressed automatically for fast SMSIP and MMS sending.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    onClick = {
                        onDismiss()
                        onPickGallery()
                    },
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("attach_gallery_option")
                ) {
                    Column(
                        modifier = Modifier.padding(vertical = 20.dp, horizontal = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PhotoLibrary,
                            contentDescription = "Gallery",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(28.dp)
                        )
                        Text(
                            text = "Gallery",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
                Surface(
                    onClick = {
                        onDismiss()
                        onTakePhoto()
                    },
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("attach_camera_option")
                ) {
                    Column(
                        modifier = Modifier.padding(vertical = 20.dp, horizontal = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CameraAlt,
                            contentDescription = "Camera",
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(28.dp)
                        )
                        Text(
                            text = "Camera",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
internal fun AttachmentPreviewStrip(
    attachment: PendingMediaAttachment?,
    isCompressing: Boolean,
    modeLabel: String,
    photoTimerBadge: String? = null,
    onRemove: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(18.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isCompressing) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                }
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "Compressing image...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
            } else if (attachment != null) {
                val mimeLower = attachment.mimeType.lowercase()
                val isImage = mimeLower.startsWith("image/")
                val isAudio = mimeLower.startsWith("audio/")
                if (isImage) {
                    val bmp = rememberLocalImageBitmap(attachment.localUri, maxDim = 256)
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                        contentAlignment = Alignment.Center
                    ) {
                        if (bmp != null) {
                            Image(
                                bitmap = bmp,
                                contentDescription = "Selected photo preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(Icons.Filled.BrokenImage, contentDescription = null)
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isAudio) Icons.Filled.Mic else Icons.Filled.Description,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when {
                            !isImage && !attachment.displayName.isNullOrBlank() -> attachment.displayName
                            photoTimerBadge != null -> "Ready to send via $modeLabel · $photoTimerBadge"
                            else -> "Ready to send via $modeLabel"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                    Text(
                        text = if (isImage) {
                            "Compressed · ${MediaCompressionHelper.formatFileSize(attachment.sizeBytes)}"
                        } else {
                            "${if (isAudio) "Audio" else "File"} · ${MediaCompressionHelper.formatFileSize(attachment.sizeBytes)} · $modeLabel"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.testTag("remove_attachment_button")
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Remove attachment")
                }
            }
        }
    }
}

@Composable
internal fun InlineBubbleImage(
    uriString: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bmp = rememberLocalImageBitmap(uriString, maxDim = 720)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(210.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black.copy(alpha = 0.08f))
            .clickable(onClick = onClick)
            .testTag("bubble_image_preview"),
        contentAlignment = Alignment.Center
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = "Message image attachment",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Filled.BrokenImage,
                contentDescription = "Image unavailable",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun FullScreenImageViewerDialog(
    uriString: String,
    mimeType: String,
    photoTimerMode: PhotoTimerMode = PhotoTimerMode.ALWAYS,
    consumeOnFinish: Boolean = false,
    onDismiss: () -> Unit,
    onExpirePhoto: () -> Unit = {},
    onShareError: (String) -> Unit
) {
    val context = LocalContext.current
    val bmp = rememberLocalImageBitmap(uriString, maxDim = 1600)
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    val isProtected = photoTimerMode != PhotoTimerMode.ALWAYS
    val totalDurationMs = photoTimerMode.durationSeconds * 1000L
    var countdownProgress by remember(uriString, photoTimerMode) { mutableFloatStateOf(1f) }
    var remainingSeconds by remember(uriString, photoTimerMode) { mutableIntStateOf(photoTimerMode.durationSeconds) }
    var expirationDispatched by remember(uriString, photoTimerMode) { mutableStateOf(false) }

    val dispatchExpireOnce: () -> Unit = {
        if (consumeOnFinish && !expirationDispatched) {
            expirationDispatched = true
            onExpirePhoto()
        }
    }

    Dialog(
        onDismissRequest = {
            if (photoTimerMode == PhotoTimerMode.ONCE) {
                dispatchExpireOnce()
            }
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val dialogView = LocalView.current
        val hostActivity = remember(context) { context.findActivity() }

        DisposableEffect(isProtected, dialogView, hostActivity) {
            if (!isProtected) {
                onDispose {}
            } else {
                val dialogWindow = (dialogView.parent as? DialogWindowProvider)?.window
                val activityWindow = hostActivity?.window
                val dialogHadSecure = dialogWindow != null &&
                    (dialogWindow.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
                val activityHadSecure = activityWindow != null &&
                    (activityWindow.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
                dialogWindow?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                activityWindow?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                onDispose {
                    if (!dialogHadSecure) {
                        dialogWindow?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    }
                    if (!activityHadSecure) {
                        activityWindow?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    }
                }
            }
        }

        if (photoTimerMode == PhotoTimerMode.ONCE && consumeOnFinish) {
            DisposableEffect(uriString, photoTimerMode) {
                onDispose {
                    dispatchExpireOnce()
                }
            }
        }

        if (totalDurationMs > 0L) {
            LaunchedEffect(uriString, photoTimerMode) {
                val startMs = SystemClock.elapsedRealtime()
                while (true) {
                    val elapsed = SystemClock.elapsedRealtime() - startMs
                    val remaining = (totalDurationMs - elapsed).coerceAtLeast(0L)
                    countdownProgress = remaining.toFloat() / totalDurationMs.toFloat()
                    remainingSeconds = ((remaining + 999L) / 1000L).toInt().coerceAtLeast(0)
                    if (remaining <= 0L) {
                        dispatchExpireOnce()
                        onDismiss()
                        break
                    }
                    delay(40L)
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(1f, 4f)
                        scale = nextScale
                        if (nextScale > 1f) {
                            offsetX += pan.x
                            offsetY += pan.y
                        } else {
                            offsetX = 0f
                            offsetY = 0f
                        }
                    }
                }
        ) {
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = "Full screen image",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offsetX
                            translationY = offsetY
                        }
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.BrokenImage,
                    contentDescription = "Image unavailable",
                    tint = Color.White,
                    modifier = Modifier
                        .size(48.dp)
                        .align(Alignment.Center)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
            ) {
                if (isProtected) {
                    LinearProgressIndicator(
                        progress = { if (photoTimerMode == PhotoTimerMode.ONCE) 1f else countdownProgress },
                        color = Color.White,
                        trackColor = Color.White.copy(alpha = 0.25f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .testTag("timed_photo_progress_bar")
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            if (photoTimerMode == PhotoTimerMode.ONCE) {
                                dispatchExpireOnce()
                            }
                            onDismiss()
                        },
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.5f))
                            .testTag("viewer_close_button")
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Close viewer", tint = Color.White)
                    }

                    if (isProtected) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.testTag("timed_photo_viewer_pill")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Lock,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = when (photoTimerMode) {
                                        PhotoTimerMode.ONCE -> "View once"
                                        else -> "${remainingSeconds}s"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White
                                )
                            }
                        }
                    } else {
                        IconButton(
                            onClick = {
                                val shareUri = MediaCompressionHelper.toShareableUri(context, uriString)
                                if (shareUri != null) {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = mimeType
                                        putExtra(Intent.EXTRA_STREAM, shareUri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    runCatching {
                                        context.startActivity(Intent.createChooser(shareIntent, "Share image"))
                                    }.onFailure {
                                        onShareError("Unable to share image")
                                    }
                                } else {
                                    onShareError("Image file not found")
                                }
                            },
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.5f))
                                .testTag("viewer_share_button")
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = "Share image", tint = Color.White)
                        }
                    }
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? {
    return when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}
