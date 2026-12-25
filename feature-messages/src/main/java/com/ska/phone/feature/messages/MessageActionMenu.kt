package com.ska.phone.feature.messages

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Forward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ska.phone.core.telecom.CallChannel
import kotlin.math.roundToInt

data class ForwardMessagePayload(
    val body: String,
    val mediaUri: String? = null,
    val mediaMimeType: String? = null,
    val mediaSizeBytes: Int = 0
)

data class HeldMessageAnchor(
    val id: String,
    val isOutgoing: Boolean,
    val boundsInRoot: Rect
)

fun Modifier.threadBlurWhenActive(active: Boolean): Modifier {
    if (!active) return this
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        this.blur(16.dp)
    } else {
        this
    }
}

@Composable
fun MessageHoldOverlay(
    anchor: HeldMessageAnchor,
    canForward: Boolean,
    canCopy: Boolean,
    canSelectMore: Boolean,
    onForward: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
    onSelectMore: () -> Unit,
    onDismiss: () -> Unit,
    focusedBubble: @Composable () -> Unit
) {
    BackHandler(onBack = onDismiss)
    val density = LocalDensity.current
    val isDark = isSystemInDarkTheme()
    val hasNativeBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val targetScrimAlpha = when {
        isDark && hasNativeBlur -> 0.42f
        isDark -> 0.62f
        hasNativeBlur -> 0.22f
        else -> 0.46f
    }

    val backdropProgress = remember { Animatable(0f) }
    val cardProgress = remember { Animatable(0f) }
    LaunchedEffect(anchor.id) {
        backdropProgress.snapTo(0f)
        cardProgress.snapTo(0f)
        backdropProgress.animateTo(1f, animationSpec = tween(durationMillis = 150))
        cardProgress.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = 0.82f,
                stiffness = Spring.StiffnessMediumLow
            )
        )
    }

    var overlayOriginInRoot by remember { mutableStateOf(Offset.Zero) }
    var bubbleWidthPx by remember { mutableIntStateOf(0) }
    var bubbleHeightPx by remember { mutableIntStateOf(0) }
    var menuWidthPx by remember { mutableIntStateOf(0) }
    var menuHeightPx by remember { mutableIntStateOf(0) }

    val horizontalMarginPx = with(density) { 16.dp.roundToPx() }
    val verticalGapPx = with(density) { 10.dp.roundToPx() }
    val statusTopPx = WindowInsets.statusBars.getTop(density)
    val navBottomPx = WindowInsets.navigationBars.getBottom(density)
    val menuColor = if (isDark) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surfaceContainerLowest
    }

    val actionCount = 1 +
        (if (canForward) 1 else 0) +
        (if (canCopy) 1 else 0) +
        (if (canSelectMore) 1 else 0)
    val fallbackMenuHeightPx = with(density) { ((actionCount * 52) + 16).dp.roundToPx() }
    val effectiveMenuHeightPx = if (menuHeightPx > 0) menuHeightPx else fallbackMenuHeightPx

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                overlayOriginInRoot = coords.positionInRoot()
            }
            .background(Color.Black.copy(alpha = targetScrimAlpha * backdropProgress.value))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .testTag("message_hold_overlay")
    ) {
        val containerWidthPx = with(density) { maxWidth.roundToPx() }
        val containerHeightPx = with(density) { maxHeight.roundToPx() }
        val topSafePx = statusTopPx + with(density) { 12.dp.roundToPx() }
        val bottomSafePx = containerHeightPx - navBottomPx - with(density) { 14.dp.roundToPx() }
        val maxAvailableForBothPx = (bottomSafePx - topSafePx).coerceAtLeast(with(density) { 200.dp.roundToPx() })
        val maxBubbleHeightPx = (maxAvailableForBothPx - effectiveMenuHeightPx - verticalGapPx)
            .coerceAtLeast(with(density) { 72.dp.roundToPx() })
        val maxBubbleHeightDp = with(density) { maxBubbleHeightPx.toDp() }

        val localLeftPx = (anchor.boundsInRoot.left - overlayOriginInRoot.x).roundToInt()
        val localRightPx = (anchor.boundsInRoot.right - overlayOriginInRoot.x).roundToInt()
        val localTopPx = (anchor.boundsInRoot.top - overlayOriginInRoot.y).roundToInt()

        val clampedBubbleHeightPx = if (bubbleHeightPx > 0) {
            bubbleHeightPx.coerceAtMost(maxBubbleHeightPx)
        } else {
            anchor.boundsInRoot.height.roundToInt().coerceAtMost(maxBubbleHeightPx)
        }

        val combinedHeightPx = clampedBubbleHeightPx + verticalGapPx + effectiveMenuHeightPx
        val desiredBubbleTopPx = localTopPx
        val resolvedBubbleTopPx = when {
            desiredBubbleTopPx + combinedHeightPx <= bottomSafePx -> desiredBubbleTopPx.coerceAtLeast(topSafePx)
            else -> (bottomSafePx - combinedHeightPx).coerceAtLeast(topSafePx)
        }
        val resolvedMenuTopPx = (resolvedBubbleTopPx + clampedBubbleHeightPx + verticalGapPx)
            .coerceAtMost((bottomSafePx - effectiveMenuHeightPx).coerceAtLeast(topSafePx))

        val effectiveBubbleWidthPx = if (bubbleWidthPx > 0) {
            bubbleWidthPx
        } else {
            anchor.boundsInRoot.width.roundToInt()
        }
        val resolvedBubbleLeftPx = if (anchor.isOutgoing) {
            (localRightPx - effectiveBubbleWidthPx)
                .coerceIn(horizontalMarginPx, (containerWidthPx - effectiveBubbleWidthPx - horizontalMarginPx).coerceAtLeast(horizontalMarginPx))
        } else {
            localLeftPx
                .coerceIn(horizontalMarginPx, (containerWidthPx - effectiveBubbleWidthPx - horizontalMarginPx).coerceAtLeast(horizontalMarginPx))
        }

        val resolvedMenuWidthPx = if (menuWidthPx > 0) menuWidthPx else with(density) { 232.dp.roundToPx() }
        val resolvedMenuLeftPx = if (anchor.isOutgoing) {
            (resolvedBubbleLeftPx + effectiveBubbleWidthPx - resolvedMenuWidthPx)
                .coerceIn(horizontalMarginPx, (containerWidthPx - resolvedMenuWidthPx - horizontalMarginPx).coerceAtLeast(horizontalMarginPx))
        } else {
            resolvedBubbleLeftPx
                .coerceIn(horizontalMarginPx, (containerWidthPx - resolvedMenuWidthPx - horizontalMarginPx).coerceAtLeast(horizontalMarginPx))
        }

        val bubbleScale = 0.96f + 0.04f * cardProgress.value
        val menuScale = 0.90f + 0.10f * cardProgress.value

        Box(
            modifier = Modifier
                .graphicsLayer {
                    translationX = resolvedBubbleLeftPx.toFloat()
                    translationY = resolvedBubbleTopPx.toFloat()
                    scaleX = bubbleScale
                    scaleY = bubbleScale
                    alpha = backdropProgress.value
                }
                .onSizeChanged { sz ->
                    bubbleWidthPx = sz.width
                    bubbleHeightPx = sz.height
                }
                .heightIn(max = maxBubbleHeightDp)
                .verticalScroll(rememberScrollState())
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
        ) {
            focusedBubble()
        }

        Surface(
            color = menuColor,
            shape = RoundedCornerShape(24.dp),
            shadowElevation = 10.dp,
            tonalElevation = if (isDark) 4.dp else 0.dp,
            modifier = Modifier
                .graphicsLayer {
                    translationX = resolvedMenuLeftPx.toFloat()
                    translationY = resolvedMenuTopPx.toFloat()
                    transformOrigin = TransformOrigin(
                        pivotFractionX = if (anchor.isOutgoing) 0.9f else 0.1f,
                        pivotFractionY = 0f
                    )
                    scaleX = menuScale
                    scaleY = menuScale
                    alpha = cardProgress.value
                }
                .width(232.dp)
                .onSizeChanged { sz ->
                    menuWidthPx = sz.width
                    menuHeightPx = sz.height
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
                .testTag("message_hold_menu_card")
        ) {
            Column(modifier = Modifier.padding(vertical = 8.dp)) {
                if (canForward) {
                    MessageHoldMenuItem(
                        icon = Icons.AutoMirrored.Filled.Forward,
                        label = "Forward",
                        testTag = "hold_menu_forward",
                        onClick = onForward
                    )
                }
                if (canCopy) {
                    MessageHoldMenuItem(
                        icon = Icons.Filled.ContentCopy,
                        label = "Copy",
                        testTag = "hold_menu_copy",
                        onClick = onCopy
                    )
                }
                MessageHoldMenuItem(
                    icon = Icons.Filled.DeleteOutline,
                    label = "Delete",
                    testTag = "hold_menu_delete",
                    onClick = onDelete
                )
                if (canSelectMore) {
                    MessageHoldMenuItem(
                        icon = Icons.Filled.Checklist,
                        label = "Select more",
                        testTag = "hold_menu_select_more",
                        onClick = onSelectMore
                    )
                }
            }
        }
    }
}

@Composable
private fun MessageHoldMenuItem(
    icon: ImageVector,
    label: String,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun MessageSelectionBadge(
    selected: Boolean,
    modifier: Modifier = Modifier
) {
    val bgColor = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
    }
    Box(
        modifier = modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(bgColor)
            .border(width = 1.8.dp, color = borderColor, shape = CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = "Selected",
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

@Composable
fun MessageSelectionTopBar(
    selectedCount: Int,
    canCopy: Boolean,
    canForward: Boolean,
    onClose: () -> Unit,
    onCopy: () -> Unit,
    onForward: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 2.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 6.dp)
                .testTag("message_selection_top_bar"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onClose,
                modifier = Modifier.testTag("selection_close_button")
            ) {
                Icon(Icons.Filled.Close, contentDescription = "Exit selection")
            }
            Text(
                text = "$selectedCount selected",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            if (canCopy) {
                IconButton(
                    onClick = onCopy,
                    modifier = Modifier.testTag("selection_copy_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.ContentCopy,
                        contentDescription = "Copy selected",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            if (canForward) {
                IconButton(
                    onClick = onForward,
                    modifier = Modifier.testTag("selection_forward_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Forward,
                        contentDescription = "Forward selected",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            IconButton(
                onClick = onDelete,
                enabled = selectedCount > 0,
                modifier = Modifier.testTag("selection_delete_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = "Delete selected",
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ForwardDestinationSheet(
    threads: List<UnifiedThreadItem>,
    messageCount: Int,
    onSelectDestination: (UnifiedThreadItem) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }

    val filteredSpaces = remember(threads, query) {
        val q = query.trim().lowercase()
        threads.filter { it.isSpace && (q.isEmpty() || it.displayName.lowercase().contains(q)) }
    }
    val filteredChats = remember(threads, query) {
        val q = query.trim().lowercase()
        threads.filter {
            !it.isSpace && (
                q.isEmpty() ||
                    it.displayName.lowercase().contains(q) ||
                    it.peerAddress.lowercase().contains(q)
                )
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .heightIn(max = 560.dp)
                .testTag("forward_destination_sheet")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Forward to",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (messageCount == 1) "1 message" else "$messageCount messages",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("forward_sheet_close_button")
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Close")
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search chats or Spaces") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(50),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .testTag("forward_search_input")
            )

            CompositionLocalProvider(LocalOverscrollFactory provides null) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)
                ) {
                    if (filteredSpaces.isEmpty() && filteredChats.isEmpty()) {
                        item(key = "forward_empty") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 36.dp, horizontal = 24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (query.isBlank()) "No chats or Spaces yet" else "No matching chats or Spaces",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (filteredSpaces.isNotEmpty()) {
                        item(key = "forward_spaces_header") {
                            Text(
                                text = "Spaces",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                            )
                        }
                        itemsIndexed(
                            items = filteredSpaces,
                            key = { _, item -> "sp_${item.spaceId ?: item.peerAddress}" }
                        ) { idx, thread ->
                            ForwardTargetRow(
                                thread = thread,
                                testTag = "forward_space_target_$idx",
                                onClick = { onSelectDestination(thread) }
                            )
                        }
                    }

                    if (filteredChats.isNotEmpty()) {
                        item(key = "forward_chats_header") {
                            Text(
                                text = "Chats",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                            )
                        }
                        itemsIndexed(
                            items = filteredChats,
                            key = { _, item -> "ch_${item.channel.name}_${item.peerAddress}" }
                        ) { idx, thread ->
                            ForwardTargetRow(
                                thread = thread,
                                testTag = "forward_chat_target_$idx",
                                onClick = { onSelectDestination(thread) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ForwardTargetRow(
    thread: UnifiedThreadItem,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (thread.isSpace) {
            SpaceAvatar(
                name = thread.displayName,
                tintIndex = thread.avatarTintIndex,
                avatarLocalUri = thread.photoUri,
                size = 42.dp
            )
        } else {
            RecipientAvatar(
                name = thread.displayName.ifBlank { thread.peerAddress },
                photoUri = thread.photoUri,
                size = 42.dp
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = thread.displayName.ifBlank { thread.peerAddress },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = when {
                    thread.isSpace -> "${thread.memberCount} participants"
                    thread.channel == CallChannel.VOIP -> "${thread.peerAddress} · SMSIP"
                    else -> "${thread.peerAddress} · SMS"
                },
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

fun buildCopiedMessagesText(bodies: List<String>): String {
    return bodies
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString(separator = "\n\n")
}
