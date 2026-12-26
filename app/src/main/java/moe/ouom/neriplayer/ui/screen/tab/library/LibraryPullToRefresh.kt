package moe.ouom.neriplayer.ui.screen.tab.library

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.ui.component.motion.rememberNeriSpring
import moe.ouom.neriplayer.ui.theme.NeriMotion

private const val VINYL_DRAG_SWEEP_DEG = 360f
private const val VINYL_REFRESH_CYCLE_MS = 1400
private val VinylContainerSize = 56.dp
private val VinylDiscSize = 40.dp
private val VinylLabelSize = 16.dp
private val VinylSpindleSize = 4.dp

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

/** 拖拽跟手线性映射：distanceFraction 直接转角度，不引入任何插值延迟。 */
internal fun vinylRotationForPull(distanceFraction: Float): Float =
    distanceFraction.coerceIn(0f, 1f) * VINYL_DRAG_SWEEP_DEG

/** 松手归位目标：落到最近的整圈位置，视觉上等价于 0° 且不会回弹过头。 */
internal fun vinylSettledRotation(currentRotation: Float): Float =
    (currentRotation / VINYL_DRAG_SWEEP_DEG).let { kotlin.math.round(it) * VINYL_DRAG_SWEEP_DEG }

/**
 * Pull-to-refresh for remote library pages, replacing the old toolbar refresh button.
 * [enabled] only gates the gesture, so toggling it never remounts the list underneath.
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
    val motionEnabled = NeriMotion.motionEnabled()
    var pointerDown by remember { mutableStateOf(false) }

    LaunchedEffect(state, gate) {
        snapshotFlow { state.distanceFraction > 0f && !latestRefreshing }.collect { gate?.pulling = it }
    }
    DisposableEffect(gate) {
        onDispose { gate?.pulling = false }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(motionEnabled) {
                if (!motionEnabled) return@pointerInput
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitPointerEvent(PointerEventPass.Initial)
                        if (down.changes.none { it.pressed }) continue
                        pointerDown = true
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.changes.all { !it.pressed }) break
                        }
                        pointerDown = false
                    }
                }
            }
            .pullToRefresh(
                isRefreshing = refreshing,
                state = state,
                enabled = enabled,
                onRefresh = onRefresh
            )
    ) {
        content()
        LibraryVinylRefreshIndicator(
            state = state,
            isRefreshing = refreshing,
            pointerDown = pointerDown,
            motionEnabled = motionEnabled
        )
    }
}

/** 黑胶下拉指示：拖拽期零延迟跟手，松手用 navigationTravel() 400ms 临界阻尼归位。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryVinylRefreshIndicator(
    state: androidx.compose.material3.pulltorefresh.PullToRefreshState,
    isRefreshing: Boolean,
    pointerDown: Boolean,
    motionEnabled: Boolean
) {
    // Mochi 可打断弹簧：拖动期 snapTo 跟手，松手继承当前转动速度归位
    val rotation = rememberNeriSpring(0f)

    LaunchedEffect(state, pointerDown, isRefreshing, motionEnabled) {
        if (!motionEnabled) {
            rotation.snapTo(0f)
            return@LaunchedEffect
        }
        snapshotFlow { state.distanceFraction }.collect { fraction ->
            if (pointerDown && !isRefreshing) {
                rotation.snapTo(vinylRotationForPull(fraction))
            }
        }
    }

    LaunchedEffect(pointerDown, isRefreshing, motionEnabled) {
        if (!motionEnabled || pointerDown || isRefreshing) return@LaunchedEffect
        val target = vinylSettledRotation(rotation.value)
        if (target != rotation.value) {
            rotation.animateTo(target, NeriMotion.navigationTravel())
        }
        rotation.snapTo(0f)
    }

    LaunchedEffect(isRefreshing, motionEnabled) {
        if (!motionEnabled || !isRefreshing) return@LaunchedEffect
        while (true) {
            rotation.animateTo(
                targetValue = rotation.value + VINYL_DRAG_SWEEP_DEG,
                animationSpec = tween(durationMillis = VINYL_REFRESH_CYCLE_MS, easing = LinearEasing)
            )
        }
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Box(
            modifier = Modifier
                .padding(top = 12.dp)
                .size(VinylContainerSize)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(VinylDiscSize)
                    .graphicsLayer {
                        rotationZ = rotation.value
                        alpha = if (isRefreshing) 1f else (state.distanceFraction * 4f).coerceIn(0f, 1f)
                    }
                    .clip(CircleShape)
                    .background(Color(0xFF18181B)),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val grooveStroke = Stroke(width = 1.dp.toPx())
                    listOf(0.34f, 0.41f, 0.48f).forEach { ratio ->
                        drawCircle(
                            color = Color.White.copy(alpha = 0.10f),
                            radius = size.minDimension * ratio,
                            center = center,
                            style = grooveStroke
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(VinylLabelSize)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(VinylSpindleSize)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    )
                }
            }
        }
    }
}
