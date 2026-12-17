package moe.ouom.neriplayer.ui.screen.nowplaying

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.data.local.media.displayArtist
import moe.ouom.neriplayer.data.local.media.displayName
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.playback.queue.PlayerQueueDisplayItem
import moe.ouom.neriplayer.ui.haptic.HapticIconButton
import moe.ouom.neriplayer.ui.theme.NeriMotion
import moe.ouom.neriplayer.ui.util.rememberSongDisplayCoverUrl
import moe.ouom.neriplayer.util.media.offlineCachedImageRequest
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 3D 封面轮播：队列里的封面沿水平方向排开，中心加左右各 3 张同屏。
 * 位置、倾斜、缩放与透明度都由连续中心索引推导；可拖拽，松手后弹簧吸附到最近一张。
 * 点居中封面立即播放，点侧边封面把它滑到中心，点空白处或返回键收起。
 */

/** 中心左右各展示的封面数 */
internal const val CarouselVisiblePerSide = 3

/** 相邻封面的中心距 = 封面边长 × 该比例（略小于 1 让两侧前后交错） */
internal const val CarouselCoverSpacingRatio = 0.72f

/** 封面边长相对视口的比例：取两者较小值 */
internal const val CarouselCoverWidthFraction = 0.52f
internal const val CarouselCoverHeightFraction = 0.44f

/** 每偏离中心一格时的缩放/透明度衰减与旋转角 */
private const val CarouselScaleFalloffPerSlot = 0.12f
private const val CarouselMinScale = 0.7f
private const val CarouselAlphaFalloffPerSlot = 0.16f
private const val CarouselMinAlpha = 0.5f
private const val CarouselRotationYDegreesPerSlot = 10f
private const val CarouselMaxRotationY = 50f

/** 拖拽越界余量（格）：到两端后仍可拖出一点再弹回 */
private const val CarouselDragOverscrollSlots = 0.35f

/** 第 [index] 项相对视觉中心的格距：正数在右、负数在左 */
internal fun resolveCarouselSlotOffset(
    index: Int,
    centerPosition: Float,
    dragOffsetPx: Float,
    spacingPx: Float
): Float {
    if (spacingPx <= 0f) return 0f
    return (index - centerPosition) + dragOffsetPx / spacingPx
}

/** 松手后视觉中心对应的下标（连续位置换算后取整并夹到队列范围） */
internal fun resolveCarouselCenterSnapTarget(
    centerPosition: Float,
    dragOffsetPx: Float,
    spacingPx: Float,
    lastIndex: Int
): Int {
    if (lastIndex <= 0 || spacingPx <= 0f) return 0
    val visualCenter = centerPosition - dragOffsetPx / spacingPx
    return visualCenter.roundToInt().coerceIn(0, lastIndex)
}

internal fun resolveCarouselCoverScale(slotOffset: Float): Float =
    (1f - abs(slotOffset) * CarouselScaleFalloffPerSlot).coerceAtLeast(CarouselMinScale)

internal fun resolveCarouselCoverAlpha(slotOffset: Float): Float =
    (1f - abs(slotOffset) * CarouselAlphaFalloffPerSlot).coerceIn(CarouselMinAlpha, 1f)

internal fun resolveCarouselCoverRotationY(slotOffset: Float): Float =
    (-slotOffset * CarouselRotationYDegreesPerSlot).coerceIn(
        -CarouselMaxRotationY,
        CarouselMaxRotationY
    )

@Composable
internal fun NowPlayingCoverCarousel(
    items: List<PlayerQueueDisplayItem>,
    currentIndex: Int,
    offlineMode: Boolean,
    onPlay: (queueIndex: Int) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return
    val scope = rememberCoroutineScope()
    val lastIndex = items.lastIndex
    val centerIndex = remember { Animatable(currentIndex.coerceIn(0, lastIndex).toFloat()) }
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }
    val enter = remember { Animatable(0f) }
    var dismissing by remember { mutableStateOf(false) }

    fun dismiss() {
        if (dismissing) return
        dismissing = true
        scope.launch {
            enter.animateTo(0f, tween(200))
            onDismiss()
        }
    }

    BackHandler(enabled = true) { dismiss() }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(300)) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .testTag("nowPlayingCoverCarousel")
            .graphicsLayer {
                val progress = enter.value
                alpha = progress
                // 入场 1.15 → 1，退场 1 → 1.05
                val scale = 1.05f + 0.10f * progress
                scaleX = scale
                scaleY = scale
            }
            .background(Color(0xFF07080C).copy(alpha = 0.94f))
    ) {
        val density = LocalDensity.current
        val coverSize = minOf(
            maxWidth * CarouselCoverWidthFraction,
            maxHeight * CarouselCoverHeightFraction
        )
        val spacingPx = with(density) { (coverSize * CarouselCoverSpacingRatio).toPx() }
        val settleSpec = spring<Float>(
            dampingRatio = 0.85f,
            stiffness = NeriMotion.SmoothStiffness
        )

        fun settle() {
            if (spacingPx <= 0f) {
                dragOffsetPx = 0f
                return
            }
            val visualCenter = (centerIndex.value - dragOffsetPx / spacingPx)
                .coerceIn(0f, lastIndex.toFloat())
            val target = resolveCarouselCenterSnapTarget(
                centerPosition = centerIndex.value,
                dragOffsetPx = dragOffsetPx,
                spacingPx = spacingPx,
                lastIndex = lastIndex
            )
            scope.launch {
                // 先把连续位置落到当前视觉中心再起弹簧，避免松手瞬间跳位
                centerIndex.snapTo(visualCenter)
                dragOffsetPx = 0f
                centerIndex.animateTo(target.toFloat(), animationSpec = settleSpec)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) { detectTapGestures { dismiss() } }
                .pointerInput(lastIndex, spacingPx) {
                    detectHorizontalDragGestures(
                        onDragEnd = { settle() },
                        onDragCancel = { settle() },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val nextOffset = dragOffsetPx + dragAmount
                            val visualCenter = centerIndex.value - nextOffset / spacingPx
                            if (visualCenter in
                                -CarouselDragOverscrollSlots..(lastIndex + CarouselDragOverscrollSlots)
                            ) {
                                dragOffsetPx = nextOffset
                            }
                        }
                    )
                }
        ) {
            val centerPosition = centerIndex.value
            val visualCenter = if (spacingPx > 0f) {
                centerPosition - dragOffsetPx / spacingPx
            } else {
                centerPosition
            }
            val centeredIndex = visualCenter.roundToInt().coerceIn(0, lastIndex)
            val firstVisible = (centeredIndex - CarouselVisiblePerSide).coerceAtLeast(0)
            val lastVisible = (centeredIndex + CarouselVisiblePerSide).coerceAtMost(lastIndex)

            for (index in firstVisible..lastVisible) {
                val item = items[index]
                val slotOffset = resolveCarouselSlotOffset(
                    index = index,
                    centerPosition = centerPosition,
                    dragOffsetPx = dragOffsetPx,
                    spacingPx = spacingPx
                )
                val distance = abs(slotOffset)
                if (distance > CarouselVisiblePerSide + 0.75f) continue
                val scale = resolveCarouselCoverScale(slotOffset)
                val alpha = resolveCarouselCoverAlpha(slotOffset)
                val rotationY = resolveCarouselCoverRotationY(slotOffset)
                key(item.queueIndex, index) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            // 越靠中心层级越高
                            .zIndex(-distance)
                            .offset { IntOffset((slotOffset * spacingPx).roundToInt(), 0) }
                            .size(coverSize)
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                this.alpha = alpha
                                this.rotationY = rotationY
                                transformOrigin = TransformOrigin(0.5f, 0.5f)
                            }
                            .clip(RoundedCornerShape(18.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                if (index == centeredIndex) {
                                    onPlay(item.queueIndex)
                                    dismiss()
                                } else {
                                    scope.launch {
                                        dragOffsetPx = 0f
                                        centerIndex.animateTo(
                                            index.toFloat(),
                                            animationSpec = settleSpec
                                        )
                                    }
                                }
                            }
                    ) {
                        CarouselCoverArtwork(
                            song = item.song,
                            offlineMode = offlineMode,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }

            val centeredItem = items[centeredIndex]
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(start = 32.dp, end = 32.dp, bottom = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = centeredItem.song.displayName(),
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = centeredItem.song.displayArtist(),
                    color = Color.White.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(CoreCommonR.string.nowplaying_cover_carousel),
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 12.dp)
                )
                Spacer(Modifier.weight(1f))
                HapticIconButton(onClick = { dismiss() }) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(CoreCommonR.string.action_close),
                        tint = Color.White
                    )
                }
            }

            Text(
                text = stringResource(CoreCommonR.string.nowplaying_cover_carousel_hint),
                color = Color.White.copy(alpha = 0.55f),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(bottom = 4.dp)
            )
        }
    }
}

@Composable
private fun CarouselCoverArtwork(
    song: SongItem,
    offlineMode: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coverUrl = queueArtworkUrl(rememberSongDisplayCoverUrl(song))
    if (coverUrl != null) {
        AsyncImage(
            model = offlineCachedImageRequest(
                context = context,
                data = coverUrl,
                sizePx = 384,
                allowHardware = false,
                crossfade = true,
                offlineMode = offlineMode
            ),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    } else {
        Surface(modifier = modifier, color = Color(0xFF1C1F27)) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.MusicNote,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.6f),
                    modifier = Modifier.size(48.dp)
                )
            }
        }
    }
}
