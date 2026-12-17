package moe.ouom.neriplayer.ui.screen.nowplaying

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer

/**
 * 横屏播放页的 3D 视觉：
 * - 歌词栏绕竖轴倾斜（负角：靠封面一侧更近，右侧向远处收窄）；
 * - 封面四边羽化，边缘融入背景。
 */

/** 强度 1 时歌词栏的旋转角（度） */
internal const val WideLyricsPerspectiveRotationY = -45f

/** 强度 1 时的相机距离系数：相机距离 = 歌词栏宽度 × 系数 */
internal const val WideLyricsPerspectiveCameraFactor = 0.15f

/** 封面四边羽化的羽化带占边长比例 */
internal const val CoverEdgeFeatherRatio = 0.3f

private const val CoverEdgeFeatherSegments = 16

internal fun resolveWideLyricsPerspectiveRotationY(enabled: Boolean): Float =
    if (enabled) WideLyricsPerspectiveRotationY else 0f

internal fun resolveWideLyricsPerspectiveCameraFactor(enabled: Boolean): Float =
    if (enabled) WideLyricsPerspectiveCameraFactor else 1f

/** 歌词栏 3D 透视；关闭时原样返回 */
internal fun Modifier.wideLyricsPerspective(enabled: Boolean): Modifier {
    val rotationY = resolveWideLyricsPerspectiveRotationY(enabled)
    if (rotationY == 0f) return this
    val cameraFactor = resolveWideLyricsPerspectiveCameraFactor(enabled)
    return this
        .graphicsLayer {
            clip = true
            this.rotationY = rotationY
            cameraDistance = size.width * cameraFactor
        }
}

/** 平滑阶跃：0 处斜率为 0、1 处斜率为 0 */
internal fun smoothFeatherAlpha(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * x * (x * (x * 6f - 15f) + 10f)
}

/**
 * 双边羽化色标：0 与 1 两端全透明，羽化带内平滑过渡到不透明。
 * 用于 DstIn 蒙层，颜色只取 alpha，实色段用黑色即可。
 */
internal fun coverEdgeFeatherStops(
    ratio: Float,
    segments: Int = CoverEdgeFeatherSegments
): Array<Pair<Float, Color>> {
    val band = ratio.coerceIn(0f, 0.5f)
    if (band <= 0f) return arrayOf(0f to Color.Black, 1f to Color.Black)
    val safeSegments = segments.coerceAtLeast(2)
    val stops = ArrayList<Pair<Float, Color>>(safeSegments * 2 + 2)
    for (index in 0..safeSegments) {
        val t = index.toFloat() / safeSegments
        stops += (band * t) to Color.Black.copy(alpha = smoothFeatherAlpha(t))
    }
    for (index in 0..safeSegments) {
        val t = index.toFloat() / safeSegments
        stops += (1f - band + band * t) to Color.Black.copy(alpha = smoothFeatherAlpha(1f - t))
    }
    return stops.toTypedArray()
}

internal fun coverEdgeFeatherBrush(
    horizontal: Boolean,
    ratio: Float = CoverEdgeFeatherRatio
): Brush {
    val stops = coverEdgeFeatherStops(ratio)
    return if (horizontal) {
        Brush.horizontalGradient(colorStops = stops)
    } else {
        Brush.verticalGradient(colorStops = stops)
    }
}

/** 封面四边羽化：横纵两次 DstIn 叠加，四角衰减更强 */
internal fun Modifier.coverEdgeFeather(ratio: Float = CoverEdgeFeatherRatio): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithCache {
        val horizontal = coverEdgeFeatherBrush(horizontal = true, ratio = ratio)
        val vertical = coverEdgeFeatherBrush(horizontal = false, ratio = ratio)
        onDrawWithContent {
            drawContent()
            drawRect(brush = horizontal, size = size, blendMode = BlendMode.DstIn)
            drawRect(brush = vertical, size = size, blendMode = BlendMode.DstIn)
        }
    }
