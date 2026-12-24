package com.ska.phone.feature.messages

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.WifiCalling3
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ska.phone.core.telecom.SmartMessageParser
import com.ska.phone.core.telecom.TextMatchSpan
import com.ska.phone.core.webrtc.LinkPreviewData

private const val TAG_OTP = "smart_otp"
private const val TAG_PHONE = "smart_phone"
private const val TAG_URL = "smart_url"

@Composable
internal fun SmartMessageText(
    text: String,
    detectedOtp: String?,
    urlSpans: List<TextMatchSpan>,
    contentColor: Color,
    isOutgoing: Boolean,
    onOtpClick: (String) -> Unit,
    onPhoneClick: (String) -> Unit,
    onUrlClick: (String) -> Unit,
    onLongPress: () -> Unit,
    textScale: Float = 1.0f,
    modifier: Modifier = Modifier
) {
    val otpSpan = remember(text, detectedOtp) {
        detectedOtp?.let { SmartMessageParser.findOtpSpan(text, it) }
    }
    val phoneSpans = remember(text, detectedOtp, urlSpans) {
        SmartMessageParser.extractPhoneNumbers(text, ignoreOtp = detectedOtp, urlSpans = urlSpans)
    }

    val linkColor = if (isOutgoing) contentColor else MaterialTheme.colorScheme.primary
    val otpBgColor = if (isOutgoing) {
        contentColor.copy(alpha = 0.22f)
    } else {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
    }
    val otpFgColor = if (isOutgoing) contentColor else MaterialTheme.colorScheme.onPrimaryContainer

    val annotated = remember(text, otpSpan, phoneSpans, urlSpans, linkColor, otpBgColor, otpFgColor) {
        buildAnnotatedString {
            append(text)
            urlSpans.forEach { span ->
                addStyle(
                    style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline),
                    start = span.start,
                    end = span.end
                )
                addStringAnnotation(TAG_URL, span.value, span.start, span.end)
            }
            phoneSpans.forEach { span ->
                addStyle(
                    style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline),
                    start = span.start,
                    end = span.end
                )
                addStringAnnotation(TAG_PHONE, span.value, span.start, span.end)
            }
            otpSpan?.let { span ->
                addStyle(
                    style = SpanStyle(
                        color = otpFgColor,
                        background = otpBgColor,
                        fontWeight = FontWeight.Bold
                    ),
                    start = span.start,
                    end = span.end
                )
                addStringAnnotation(TAG_OTP, span.value, span.start, span.end)
            }
        }
    }

    var layoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
    val baseStyle = MaterialTheme.typography.bodyLarge
    val safeScale = textScale.coerceIn(1.0f, 2.0f)
    val scaledStyle = if (safeScale > 1.001f) {
        val baseFontSize = baseStyle.fontSize
        val baseLineHeight = baseStyle.lineHeight
        baseStyle.copy(
            fontSize = baseFontSize * safeScale,
            lineHeight = if (baseLineHeight.isSp) baseLineHeight * safeScale else baseFontSize * safeScale * 1.35f
        )
    } else {
        baseStyle
    }

    Text(
        text = annotated,
        style = scaledStyle,
        color = contentColor,
        onTextLayout = { layoutResult = it },
        modifier = modifier.pointerInput(annotated) {
            detectTapGestures(
                onLongPress = { onLongPress() },
                onTap = { position ->
                    val layout = layoutResult ?: return@detectTapGestures
                    val offset = layout.getOffsetForPosition(position)
                    val otpHit = annotated.getStringAnnotations(TAG_OTP, offset, offset).firstOrNull()
                    if (otpHit != null) {
                        onOtpClick(otpHit.item)
                        return@detectTapGestures
                    }
                    val phoneHit = annotated.getStringAnnotations(TAG_PHONE, offset, offset).firstOrNull()
                    if (phoneHit != null) {
                        onPhoneClick(phoneHit.item)
                        return@detectTapGestures
                    }
                    val urlHit = annotated.getStringAnnotations(TAG_URL, offset, offset).firstOrNull()
                    if (urlHit != null) {
                        onUrlClick(urlHit.item)
                    }
                }
            )
        }
    )
}

@Composable
internal fun OtpQuickCopyChip(
    otp: String,
    onCopy: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onCopy,
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier
            .padding(top = 4.dp)
            .heightIn(min = 48.dp)
            .testTag("otp_quick_copy_chip")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.ContentCopy,
                contentDescription = "Copy OTP",
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "Copy $otp",
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1
            )
        }
    }
}

@Composable
internal fun OpenGraphLinkPreviewCard(
    preview: LinkPreviewData,
    loadBitmap: suspend (String) -> Bitmap?,
    onOpenUrl: (String) -> Unit,
    textScale: Float = 1.0f,
    modifier: Modifier = Modifier
) {
    var thumbnail by remember(preview.imageUrl) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(preview.imageUrl) {
        val url = preview.imageUrl
        thumbnail = if (!url.isNullOrBlank()) {
            loadBitmap(url)?.asImageBitmap()
        } else {
            null
        }
    }

    Surface(
        onClick = { onOpenUrl(preview.url) },
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 1.dp,
        modifier = modifier
            .padding(top = 6.dp)
            .widthIn(max = 300.dp)
            .fillMaxWidth()
            .testTag("og_link_preview_card")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            thumbnail?.let { bmp ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(148.dp)
                        .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                ) {
                    Image(
                        bitmap = bmp,
                        contentDescription = preview.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val safeScale = textScale.coerceIn(1.0f, 2.0f)
                val titleStyle = MaterialTheme.typography.titleSmall.let { st ->
                    if (safeScale > 1.001f) st.copy(fontSize = st.fontSize * (1f + (safeScale - 1f) * 0.6f)) else st
                }
                val descStyle = MaterialTheme.typography.bodySmall.let { st ->
                    if (safeScale > 1.001f) st.copy(fontSize = st.fontSize * (1f + (safeScale - 1f) * 0.6f)) else st
                }
                Text(
                    text = preview.title,
                    style = titleStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!preview.description.isNullOrBlank()) {
                    Text(
                        text = preview.description.orEmpty(),
                        style = descStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Link,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = preview.domain,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PhoneNumberActionSheet(
    phoneNumber: String,
    onCopy: () -> Unit,
    onSimCall: () -> Unit,
    onVoipCall: () -> Unit,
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
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text(
                text = phoneNumber,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
            )
            ActionSheetRow(
                icon = Icons.Filled.ContentCopy,
                label = "Copy number",
                testTag = "smart_phone_copy_action",
                onClick = {
                    onDismiss()
                    onCopy()
                }
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            ActionSheetRow(
                icon = Icons.Filled.Call,
                label = "Call (SIM)",
                testTag = "smart_phone_sim_call_action",
                onClick = {
                    onDismiss()
                    onSimCall()
                }
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            ActionSheetRow(
                icon = Icons.Filled.WifiCalling3,
                label = "VoIP Call",
                testTag = "smart_phone_voip_call_action",
                onClick = {
                    onDismiss()
                    onVoipCall()
                }
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ActionSheetRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 14.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
internal fun ReadOnlySenderBanner(
    senderAddress: String,
    modifier: Modifier = Modifier
) {
    val isAlphanumeric = remember(senderAddress) { senderAddress.any { it.isLetter() } }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("read_only_sender_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = if (isAlphanumeric) {
                    "You can't reply to this sender"
                } else {
                    "You can't reply to this short code"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
