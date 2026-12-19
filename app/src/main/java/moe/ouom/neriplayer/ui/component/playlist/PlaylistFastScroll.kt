package moe.ouom.neriplayer.ui.component.playlist

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import moe.ouom.neriplayer.ui.haptic.performHapticFeedback
import moe.ouom.neriplayer.ui.navigation.LocalMiniPlayerHeight
import moe.ouom.neriplayer.common.R as CoreCommonR
import kotlin.math.max
import kotlin.math.roundToInt

internal const val FAST_SCROLL_MIN_ITEMS = 16
private const val FAST_SCROLL_HIDE_DELAY_MS = 1500L

/** 列表项数量超过一屏且足够长时才启用快速滚动。 */
internal fun playlistFastScrollEnabled(totalItems: Int, visibleItems: Int): Boolean =
    totalItems > FAST_SCROLL_MIN_ITEMS && totalItems > visibleItems + 2

/** 手指在轨道上的 Y 坐标换算成 0..1 的滚动比例（以滑块中心跟随手指）。 */
internal fun playlistFastScrollFraction(pointerY: Float, thumbHeightPx: Float, travelPx: Float): Float {
    if (travelPx <= 0f) return 0f
    return ((pointerY - thumbHeightPx / 2f) / travelPx).coerceIn(0f, 1f)
}

/** 0..1 的滚动比例换算成目标列表项下标。 */
internal fun playlistFastScrollTargetIndex(fraction: Float, totalItems: Int): Int {
    if (totalItems <= 1) return 0
    return (fraction.coerceIn(0f, 1f) * (totalItems - 1)).roundToInt().coerceIn(0, totalItems - 1)
}

/** 当前位置的滚动比例（首项下标 + 项内偏移）。 */
internal fun playlistFastScrollFraction(
    firstVisibleItemIndex: Int,
    firstVisibleItemScrollOffset: Int,
    firstVisibleItemSizePx: Int,
    totalItems: Int
): Float {
    if (totalItems <= 1) return 0f
    val offsetFraction = if (firstVisibleItemSizePx > 0) {
        firstVisibleItemScrollOffset.toFloat() / firstVisibleItemSizePx.toFloat()
    } else {
        0f
    }
    return ((firstVisibleItemIndex + offsetFraction) / (totalItems - 1).toFloat()).coerceIn(0f, 1f)
}

private data class FastScrollGeometry(
    val totalItems: Int,
    val thumbHeightPx: Float,
    val travelPx: Float
)

/**
 * 长列表快速定位浮层：
 * A. 右侧可拖动快速滚动条，拖动时气泡显示「序号 / 总数 + 歌名」；
 * B. 滚动超过一屏后，底部浮出「回顶 / 到底」胶囊。
 *
 * 放在承载 LazyColumn 的 Box 内、铺满整个可见区域即可（不拦截非轨道区域的触摸）。
 */
@Composable
internal fun PlaylistFastScrollOverlay(
    listState: LazyListState,
    modifier: Modifier = Modifier,
    leadingItemCount: Int = 0,
    titleAt: (Int) -> String? = { null },
    showJumpCapsule: Boolean = true,
    trackBottomPadding: Dp = 16.dp + LocalMiniPlayerHeight.current,
    capsuleBottomPadding: Dp = 16.dp + LocalMiniPlayerHeight.current
) {
    val density = LocalDensity.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme

    val totalItems by remember(listState) {
        derivedStateOf { listState.layoutInfo.totalItemsCount }
    }
    val visibleItemCount by remember(listState) {
        derivedStateOf { listState.layoutInfo.visibleItemsInfo.size }
    }
    val canFastScroll by remember(listState) {
        derivedStateOf {
            playlistFastScrollEnabled(
                totalItems = listState.layoutInfo.totalItemsCount,
                visibleItems = listState.layoutInfo.visibleItemsInfo.size
            )
        }
    }
    val scrollFraction by remember(listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            val first = info.visibleItemsInfo.firstOrNull()
            playlistFastScrollFraction(
                firstVisibleItemIndex = listState.firstVisibleItemIndex,
                firstVisibleItemScrollOffset = listState.firstVisibleItemScrollOffset,
                firstVisibleItemSizePx = first?.size ?: 0,
                totalItems = info.totalItemsCount
            )
        }
    }
    val passedOneScreen by remember(listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            val first = info.visibleItemsInfo.firstOrNull() ?: return@derivedStateOf false
            val threshold = max(2, info.visibleItemsInfo.size - 1)
            first.index >= threshold || (first.index >= 1 && listState.firstVisibleItemScrollOffset > 0)
        }
    }

    if (!canFastScroll) return

    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var dragIndex by remember { mutableIntStateOf(0) }
    var interacting by remember { mutableStateOf(false) }
    var activityTick by remember { mutableIntStateOf(0) }
    var overlayHeightPx by remember { mutableIntStateOf(0) }
    var scrollJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (scrolling) activityTick++
        }
    }
    LaunchedEffect(activityTick, dragging) {
        if (dragging) {
            interacting = true
            return@LaunchedEffect
        }
        if (activityTick <= 0) return@LaunchedEffect
        interacting = true
        while (listState.isScrollInProgress) {
            delay(200)
        }
        delay(FAST_SCROLL_HIDE_DELAY_MS)
        if (!dragging) interacting = false
    }

    val trackAlpha by animateFloatAsState(
        targetValue = if (interacting || dragging) 1f else 0f,
        label = "fast_scroll_track_alpha"
    )
    val thumbAlpha by animateFloatAsState(
        targetValue = if (interacting || dragging) 1f else 0.5f,
        label = "fast_scroll_thumb_alpha"
    )

    val trackTopPadding = 8.dp
    val trackBottomPx = with(density) { trackBottomPadding.toPx() }
    val trackTopPx = with(density) { trackTopPadding.toPx() }
    val usableHeightPx = (overlayHeightPx - trackTopPx - trackBottomPx).coerceAtLeast(1f)
    val viewportFraction = (visibleItemCount.toFloat() / totalItems.coerceAtLeast(1))
        .coerceIn(0.06f, 0.6f)
    val thumbHeightPx = max(
        usableHeightPx * viewportFraction,
        with(density) { 36.dp.toPx() }
    ).coerceAtMost(usableHeightPx)
    val travelPx = (usableHeightPx - thumbHeightPx).coerceAtLeast(1f)
    val activeFraction = if (dragging) dragFraction else scrollFraction
    val thumbTopPx = travelPx * activeFraction
    val geometry by rememberUpdatedState(
        FastScrollGeometry(
            totalItems = listState.layoutInfo.totalItemsCount,
            thumbHeightPx = thumbHeightPx,
            travelPx = travelPx
        )
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { overlayHeightPx = it.height }
            .zIndex(2f)
    ) {
        // A. 右侧快速滚动条
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(32.dp)
                .padding(top = trackTopPadding, bottom = trackBottomPadding)
                .pointerInput(listState) {
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            val g = geometry
                            if (g.totalItems <= 1) return@detectVerticalDragGestures
                            context.performHapticFeedback()
                            dragging = true
                            activityTick++
                            val fraction = playlistFastScrollFraction(
                                pointerY = offset.y,
                                thumbHeightPx = g.thumbHeightPx,
                                travelPx = g.travelPx
                            )
                            dragFraction = fraction
                            val target = playlistFastScrollTargetIndex(fraction, g.totalItems)
                            dragIndex = target
                            scrollJob?.cancel()
                            scrollJob = scope.launch { listState.scrollToItem(target) }
                        },
                        onVerticalDrag = { change, _ ->
                            if (!dragging) return@detectVerticalDragGestures
                            val g = geometry
                            val fraction = playlistFastScrollFraction(
                                pointerY = change.position.y,
                                thumbHeightPx = g.thumbHeightPx,
                                travelPx = g.travelPx
                            )
                            dragFraction = fraction
                            val target = playlistFastScrollTargetIndex(fraction, g.totalItems)
                            if (target != dragIndex) {
                                dragIndex = target
                                scrollJob?.cancel()
                                scrollJob = scope.launch { listState.scrollToItem(target) }
                            }
                        },
                        onDragEnd = {
                            if (dragging) {
                                dragging = false
                                activityTick++
                            }
                        },
                        onDragCancel = {
                            if (dragging) {
                                dragging = false
                                activityTick++
                            }
                        }
                    )
                }
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .width(3.dp)
                    .alpha(trackAlpha)
                    .clip(RoundedCornerShape(2.dp))
                    .background(colors.onSurface.copy(alpha = 0.22f))
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(0, thumbTopPx.roundToInt()) }
                    .width(5.dp)
                    .height(with(density) { thumbHeightPx.toDp() })
                    .alpha(thumbAlpha)
                    .clip(CircleShape)
                    .background(colors.primary)
            )
        }

        // 拖动气泡：显示序号 / 总数 + 歌名
        if (dragging && totalItems > 0) {
            val songCount = (totalItems - leadingItemCount).coerceAtLeast(1)
            val songNumber = (dragIndex - leadingItemCount + 1).coerceIn(1, songCount)
            val title = titleAt(dragIndex)?.takeIf { it.isNotBlank() }
            val bubbleApproxHeightPx = with(density) { 58.dp.toPx() }
            val maxTopPx = (overlayHeightPx - trackBottomPx - bubbleApproxHeightPx)
                .coerceAtLeast(trackTopPx)
            val bubbleTopPx = (trackTopPx + thumbTopPx + thumbHeightPx / 2f - bubbleApproxHeightPx / 2f)
                .coerceIn(trackTopPx, maxTopPx)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = colors.surfaceContainerHigh,
                shadowElevation = 3.dp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(0, bubbleTopPx.roundToInt()) }
                    .padding(end = 42.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = stringResource(
                            CoreCommonR.string.playlist_fast_scroll_position,
                            songNumber,
                            songCount
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.primary,
                        maxLines = 1
                    )
                    if (title != null) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 160.dp)
                        )
                    }
                }
            }
        }

        // B. 回顶 / 到底悬浮胶囊
        if (showJumpCapsule) {
            AnimatedVisibility(
                visible = passedOneScreen && !dragging,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = capsuleBottomPadding)
            ) {
                Surface(
                    shape = CircleShape,
                    color = colors.surfaceContainerHigh,
                    shadowElevation = 2.dp
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        JumpChip(
                            label = stringResource(CoreCommonR.string.playlist_fast_scroll_top),
                            up = true,
                            onClick = {
                                context.performHapticFeedback()
                                scope.launch {
                                    scrollJob?.cancel()
                                    listState.animateScrollToItem(0)
                                }
                            }
                        )
                        Box(
                            modifier = Modifier
                                .width(0.5.dp)
                                .height(14.dp)
                                .background(colors.outlineVariant)
                        )
                        JumpChip(
                            label = stringResource(CoreCommonR.string.playlist_fast_scroll_bottom),
                            up = false,
                            onClick = {
                                context.performHapticFeedback()
                                scope.launch {
                                    scrollJob?.cancel()
                                    val last = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                                    listState.animateScrollToItem(last)
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun JumpChip(
    label: String,
    up: Boolean,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp)
    ) {
        Icon(
            imageVector = if (up) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
            contentDescription = null,
            tint = colors.primary,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = colors.primary,
            maxLines = 1
        )
    }
}
