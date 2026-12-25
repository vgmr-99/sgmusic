package moe.ouom.neriplayer.ui.component.motion

import android.animation.ValueAnimator
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import moe.ouom.neriplayer.ui.theme.NeriMotion
import kotlin.math.cos
import kotlin.math.sin

/**
 * 磁带缓冲加载：等待超过约 400ms 才淡入，避免快请求闪一下；
 * 双卷轴以不同转速转动（供带轮快、收带轮慢）。系统关动画时静态呈现。
 * 尺寸槽位始终保留，出现/消失不引起布局跳动。
 */
@Composable
internal fun CassetteLoadingIndicator(
    modifier: Modifier = Modifier,
    delayMs: Long = CASSETTE_LOADING_DELAY_MS
) {
    var visible by remember { mutableStateOf(delayMs <= 0L) }
    LaunchedEffect(delayMs) {
        if (!visible) {
            delay(delayMs)
            visible = true
        }
    }
    val animationsEnabled = ValueAnimator.areAnimatorsEnabled()
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = if (animationsEnabled) {
            tween(durationMillis = NeriMotion.DurationNormal, easing = NeriMotion.SmoothInOut)
        } else {
            snap()
        },
        label = "cassetteLoadingAlpha"
    )
    var elapsedMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(visible, animationsEnabled) {
        if (!visible || !animationsEnabled) return@LaunchedEffect
        var startNs = 0L
        while (isActive) {
            withFrameNanos { frameNs ->
                if (startNs == 0L) startNs = frameNs
                elapsedMs = (frameNs - startNs) / 1_000_000L
            }
        }
    }
    val shellColor = MaterialTheme.colorScheme.primaryContainer
    val rimColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
    val tapeColor = MaterialTheme.colorScheme.onSurface
    val accentColor = MaterialTheme.colorScheme.primary
    Box(
        modifier = modifier
            .size(width = 110.dp, height = 72.dp)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(0f, 0f..0f)
            }
    ) {
        Canvas(
            modifier = Modifier
                .size(width = 110.dp, height = 72.dp)
                .graphicsLayer {
                    this.alpha = alpha
                    // Gentle bounded bob while loading; stops with the frame loop.
                    translationY = if (animationsEnabled) {
                        kotlin.math.sin(elapsedMs / 280f) * 4.dp.toPx()
                    } else {
                        0f
                    }
                }
        ) {
            val corner = CornerRadius(12.dp.toPx())
            drawRoundRect(color = shellColor, cornerRadius = corner)
            drawRoundRect(color = rimColor, cornerRadius = corner, style = Stroke(2.5.dp.toPx()))
            // 磁带窗
            val windowTop = size.height * 0.22f
            val windowHeight = size.height * 0.42f
            drawRoundRect(
                color = tapeColor.copy(alpha = 0.45f),
                topLeft = Offset(size.width * 0.14f, windowTop),
                size = Size(size.width * 0.72f, windowHeight),
                cornerRadius = CornerRadius(windowHeight / 2f)
            )
            val reelY = windowTop + windowHeight / 2f
            val reelRadius = windowHeight * 0.36f
            drawCassetteReel(
                center = Offset(size.width * 0.32f, reelY),
                radius = reelRadius,
                angleDeg = cassetteReelAngleDeg(elapsedMs, takeUp = false),
                color = tapeColor,
                accent = accentColor
            )
            drawCassetteReel(
                center = Offset(size.width * 0.68f, reelY),
                radius = reelRadius,
                angleDeg = cassetteReelAngleDeg(elapsedMs, takeUp = true),
                color = tapeColor,
                accent = accentColor
            )
            // 下沿梯形口与两颗螺丝
            drawLine(
                color = rimColor,
                start = Offset(size.width * 0.24f, size.height * 0.86f),
                end = Offset(size.width * 0.76f, size.height * 0.86f),
                strokeWidth = 3.5.dp.toPx(),
                cap = StrokeCap.Round
            )
            listOf(0.08f to 0.14f, 0.92f to 0.14f, 0.08f to 0.86f, 0.92f to 0.86f).forEach { (fx, fy) ->
                drawCircle(
                    color = rimColor,
                    radius = 2.6.dp.toPx(),
                    center = Offset(size.width * fx, size.height * fy)
                )
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCassetteReel(
    center: Offset,
    radius: Float,
    angleDeg: Float,
    color: Color,
    accent: Color
) {
    drawCircle(color = color, radius = radius, center = center, style = Stroke(3.5.dp.toPx()))
    drawCircle(color = accent, radius = radius * 0.3f, center = center)
    repeat(3) { spoke ->
        val angle = Math.toRadians((angleDeg + spoke * 120f).toDouble())
        drawLine(
            color = color,
            start = center,
            end = Offset(
                center.x + cos(angle).toFloat() * radius,
                center.y + sin(angle).toFloat() * radius
            ),
            strokeWidth = 3.5.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}
