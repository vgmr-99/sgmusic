package moe.ouom.neriplayer.ui.screen.tab.library

import android.animation.ValueAnimator
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import moe.ouom.neriplayer.ui.component.motion.vinylPullRotationDeg
import moe.ouom.neriplayer.ui.component.motion.vinylTonearmAngleDeg
import kotlin.math.cos
import kotlin.math.sin

/**
 * Set while a pull is in progress. The collapsing top bar sits outside the refresh gesture in
 * the nested-scroll chain, so it must step aside or it would swallow the upward drag that
 * pushes the indicator back and cancels the refresh.
 */
@Stable
internal class LibraryPullGate {
    var pulling by mutableStateOf(false)
}

internal val LocalLibraryPullGate = staticCompositionLocalOf<LibraryPullGate?> { null }

/**
 * Pull-to-refresh for remote library pages, replacing the old toolbar refresh button.
 * [enabled] only gates the gesture, so toggling it never remounts the list underneath.
 *
 * Indicator is a vinyl record: pulling swings the tonearm down and turns the
 * record, refreshing spins it, and a finished refresh lands a check mark
 * before the indicator retreats. System animations off = static record.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryPullToRefresh(
    refreshing: Boolean,
    enabled: Boolean,
    onRefresh: () -> Unit,
    content: @Composable () -> Unit
) {
    val state = rememberPullToRefreshState()
    val gate = LocalLibraryPullGate.current
    val latestRefreshing by rememberUpdatedState(refreshing)
    LaunchedEffect(state, gate) {
        snapshotFlow { state.distanceFraction > 0f && !latestRefreshing }.collect { gate?.pulling = it }
    }
    DisposableEffect(gate) {
        onDispose { gate?.pulling = false }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pullToRefresh(
                isRefreshing = refreshing,
                state = state,
                enabled = enabled,
                onRefresh = onRefresh
            )
    ) {
        content()
        VinylPullIndicator(
            distanceFraction = state.distanceFraction,
            refreshing = refreshing,
            modifier = Modifier.align(Alignment.TopCenter)
        )
    }
}

@Composable
private fun VinylPullIndicator(
    distanceFraction: Float,
    refreshing: Boolean,
    modifier: Modifier = Modifier
) {
    val animationsEnabled = ValueAnimator.areAnimatorsEnabled()
    // 成功对勾：刷新由 true 落回 false 后短暂呈现，再随指示器退场。
    var showCheck by remember { mutableStateOf(false) }
    val checkPop = remember { Animatable(1f) }
    var wasRefreshing by remember { mutableStateOf(refreshing) }
    LaunchedEffect(refreshing) {
        if (wasRefreshing && !refreshing && animationsEnabled) {
            showCheck = true
            checkPop.snapTo(0.4f)
            checkPop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 420f))
            delay(650L)
            showCheck = false
        }
        wasRefreshing = refreshing
    }
    // 刷新中唱片转动；只在 refreshing 期间跑帧，结束即停，测试可 idle。
    var spinDeg by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(refreshing, animationsEnabled) {
        if (!refreshing || !animationsEnabled) return@LaunchedEffect
        var lastNs = 0L
        while (isActive) {
            withFrameNanos { frameNs ->
                if (lastNs != 0L) {
                    spinDeg = (spinDeg + (frameNs - lastNs) / 1_000_000f * 0.55f) % 360f
                }
                lastNs = frameNs
            }
        }
    }
    val fraction = distanceFraction.coerceIn(0f, 1.25f)
    val visible = refreshing || showCheck || fraction > 0.01f
    if (!visible) return
    val containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val accent = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    Box(
        modifier = modifier
            .offset {
                val travel = if (refreshing || showCheck) 1f else fraction.coerceAtMost(1f)
                IntOffset(0, (-92).dp.roundToPx() + (112.dp * travel).roundToPx())
            }
            .size(84.dp)
            .graphicsLayer {
                alpha = if (refreshing || showCheck) 1f else (fraction * 1.6f).coerceIn(0f, 1f)
                // Record grows from 0.7x to 1.1x as the pull deepens.
                val grow = if (refreshing || showCheck) 1.1f else 0.7f + 0.4f * fraction.coerceAtMost(1f)
                scaleX = grow
                scaleY = grow
            }
            .shadow(8.dp, CircleShape)
            .background(containerColor, CircleShape)
            .testTag("vinylPullRefreshIndicator")
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(
                    if (refreshing) 0f else fraction.coerceIn(0f, 1f),
                    0f..1f
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .size(72.dp)
                .graphicsLayer {
                    if (showCheck) {
                        scaleX = checkPop.value
                        scaleY = checkPop.value
                    }
                }
        ) {
            val center = Offset(size.width * 0.46f, size.height * 0.54f)
            val radius = size.minDimension * 0.40f
            val rotation = vinylPullRotationDeg(fraction) + spinDeg
            drawCircle(color = Color(0xFF17171C), radius = radius, center = center)
            listOf(0.82f, 0.68f, 0.54f).forEach { scale ->
                drawCircle(
                    color = Color.White.copy(alpha = 0.34f),
                    radius = radius * scale,
                    center = center,
                    style = Stroke(1.8.dp.toPx())
                )
            }
            rotate(rotation, pivot = center) {
                drawCircle(color = accent, radius = radius * 0.42f, center = center)
                drawCircle(
                    color = Color.White.copy(alpha = 0.85f),
                    radius = radius * 0.14f,
                    center = Offset(center.x, center.y - radius * 0.20f)
                )
            }
            drawCircle(color = containerColor, radius = radius * 0.09f, center = center)
            val pivot = Offset(size.width * 0.86f, size.height * 0.14f)
            val armAngle = Math.toRadians(
                (118f - vinylTonearmAngleDeg(fraction, refreshing)).toDouble()
            )
            val armLength = size.minDimension * 0.58f
            val needle = Offset(
                pivot.x + cos(armAngle).toFloat() * armLength,
                pivot.y + sin(armAngle).toFloat() * armLength
            )
            drawLine(
                color = onSurface,
                start = pivot,
                end = needle,
                strokeWidth = 4.5.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(color = onSurface, radius = 5.dp.toPx(), center = pivot)
            drawCircle(color = accent, radius = 4.dp.toPx(), center = needle)
            if (showCheck) {
                val check = Path().apply {
                    moveTo(size.width * 0.30f, size.height * 0.54f)
                    lineTo(size.width * 0.44f, size.height * 0.68f)
                    lineTo(size.width * 0.72f, size.height * 0.34f)
                }
                drawPath(
                    path = check,
                    color = accent,
                    style = Stroke(
                        width = 7.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            }
        }
    }
}
