package moe.ouom.neriplayer.ui.screen.nowplaying

import android.animation.ValueAnimator
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.ui.animation.isNewAmbientFrameSlot
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 播放页的封面流动背景。
 *
 * 用当前封面生成一张 1/16 视口大小的低清帧（本身即带模糊感），提高饱和度并把色相夹到
 * 代表色相附近，再以三层不同周期、方向相反的图层缓慢漂移；上面压一层主题色蒙层保证
 * 前景文字对比。关闭流动时停在首帧（相位 0）。
 */

/** 低清帧相对视口的缩小倍率：像素量约为视口的 1/256 */
internal const val FlowingFrameDownsample = 16

/** 相位推进节奏：背景漂移很慢，30fps 足够 */
internal const val FlowingBackgroundFrameIntervalNanos = 1_000_000_000L / 30L

/** 饱和度增益：灰封面也能出色 */
internal const val FlowingFrameSaturationGain = 1.9f

/** 色相锚定容差（度）：偏离代表色相超过该值的像素夹回容差内 */
internal const val FlowingFrameHueToleranceDegrees = 30f

/** 低于该饱和度的像素视为无彩，不做色相锚定 */
private const val FlowingFrameHueAnchorMinSaturation = 0.08f

/** 单层漂移参数 */
internal data class FlowingBackgroundLayer(
    val periodSeconds: Float,
    val direction: Float,
    val phase: Float,
    val amplitudeX: Float,
    val amplitudeY: Float,
    val scale: Float,
    val alpha: Float
)

/**
 * 三层漂移：周期两两互质、方向相反，叠加后看不出循环。
 * 每层放大倍率都留出足够余量（(scale - 1) / 2 ≥ 振幅），漂移时不会露边。
 */
internal val FlowingBackgroundLayers = listOf(
    FlowingBackgroundLayer(
        periodSeconds = 23f, direction = 1f, phase = 0f,
        amplitudeX = 0.10f, amplitudeY = 0.07f, scale = 1.32f, alpha = 1f
    ),
    FlowingBackgroundLayer(
        periodSeconds = 31f, direction = -1f, phase = 1.7f,
        amplitudeX = 0.14f, amplitudeY = 0.10f, scale = 1.48f, alpha = 0.55f
    ),
    FlowingBackgroundLayer(
        periodSeconds = 41f, direction = 1f, phase = 3.1f,
        amplitudeX = 0.08f, amplitudeY = 0.12f, scale = 1.64f, alpha = 0.45f
    )
)

internal fun resolveFlowingFrameSize(viewportWidth: Int, viewportHeight: Int): IntSize =
    IntSize(
        (viewportWidth / FlowingFrameDownsample).coerceAtLeast(1),
        (viewportHeight / FlowingFrameDownsample).coerceAtLeast(1)
    )

/** 从 [fromDegrees] 转到 [toDegrees] 的最短有向角差，范围 (-180, 180] */
internal fun shortestHueDelta(fromDegrees: Float, toDegrees: Float): Float {
    val raw = (toDegrees - fromDegrees) % 360f
    return when {
        raw > 180f -> raw - 360f
        raw <= -180f -> raw + 360f
        else -> raw
    }
}

/** 取封面平均色的色相作为锚点；没有平均色时用 0 */
internal fun resolveFlowingAnchorHue(coverAverageColor: Int?): Float {
    if (coverAverageColor == null) return 0f
    val hsl = FloatArray(3)
    rgbToHsl(
        red = (coverAverageColor shr 16) and 0xFF,
        green = (coverAverageColor shr 8) and 0xFF,
        blue = coverAverageColor and 0xFF,
        out = hsl
    )
    return hsl[0]
}

private fun rgbToHsl(red: Int, green: Int, blue: Int, out: FloatArray) {
    val r = red / 255f
    val g = green / 255f
    val b = blue / 255f
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val delta = max - min
    val lightness = (max + min) / 2f
    var hue = 0f
    var saturation = 0f
    if (delta > 0f) {
        saturation = if (lightness < 0.5f) delta / (max + min) else delta / (2f - max - min)
        hue = when (max) {
            r -> (g - b) / delta + (if (g < b) 6f else 0f)
            g -> (b - r) / delta + 2f
            else -> (r - g) / delta + 4f
        } * 60f
    }
    out[0] = hue
    out[1] = saturation
    out[2] = lightness
}

private fun hslToRgb(hue: Float, saturation: Float, lightness: Float, out: IntArray) {
    if (saturation <= 0f) {
        val gray = (lightness * 255f + 0.5f).toInt().coerceIn(0, 255)
        out[0] = gray
        out[1] = gray
        out[2] = gray
        return
    }
    val q = if (lightness < 0.5f) {
        lightness * (1f + saturation)
    } else {
        lightness + saturation - lightness * saturation
    }
    val p = 2f * lightness - q
    val normalizedHue = ((hue % 360f) + 360f) % 360f / 360f
    out[0] = (hueChannel(p, q, normalizedHue + 1f / 3f) * 255f + 0.5f).toInt().coerceIn(0, 255)
    out[1] = (hueChannel(p, q, normalizedHue) * 255f + 0.5f).toInt().coerceIn(0, 255)
    out[2] = (hueChannel(p, q, normalizedHue - 1f / 3f) * 255f + 0.5f).toInt().coerceIn(0, 255)
}

private fun hueChannel(p: Float, q: Float, tInput: Float): Float {
    var t = tInput
    if (t < 0f) t += 1f
    if (t > 1f) t -= 1f
    return when {
        t < 1f / 6f -> p + (q - p) * 6f * t
        t < 0.5f -> q
        t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
        else -> p
    }
}

/**
 * 中心裁切 + 面积平均，把封面缩到 [frameWidth] × [frameHeight] 的低清帧。
 * 返回 ARGB 数组；读取失败返回 null。
 */
internal fun downsampleCoverToFrame(
    source: ImageBitmap,
    frameWidth: Int,
    frameHeight: Int
): IntArray? {
    val sourceWidth = source.width
    val sourceHeight = source.height
    if (sourceWidth <= 0 || sourceHeight <= 0 || frameWidth <= 0 || frameHeight <= 0) return null
    val pixels = IntArray(sourceWidth * sourceHeight)
    val readOk = runCatching {
        source.readPixels(
            buffer = pixels,
            startX = 0,
            startY = 0,
            width = sourceWidth,
            height = sourceHeight,
            bufferOffset = 0,
            stride = sourceWidth
        )
    }.isSuccess
    if (!readOk) return null

    // 按目标宽高比中心裁切源图
    val targetAspect = frameWidth.toFloat() / frameHeight
    val sourceAspect = sourceWidth.toFloat() / sourceHeight
    val cropWidth: Float
    val cropHeight: Float
    if (sourceAspect > targetAspect) {
        cropHeight = sourceHeight.toFloat()
        cropWidth = sourceHeight * targetAspect
    } else {
        cropWidth = sourceWidth.toFloat()
        cropHeight = sourceWidth / targetAspect
    }
    val cropLeft = (sourceWidth - cropWidth) / 2f
    val cropTop = (sourceHeight - cropHeight) / 2f

    val out = IntArray(frameWidth * frameHeight)
    for (fy in 0 until frameHeight) {
        val sy0 = (cropTop + fy * cropHeight / frameHeight).toInt().coerceIn(0, sourceHeight - 1)
        val sy1 = (cropTop + (fy + 1) * cropHeight / frameHeight).toInt()
            .coerceIn(sy0 + 1, sourceHeight)
        for (fx in 0 until frameWidth) {
            val sx0 = (cropLeft + fx * cropWidth / frameWidth).toInt().coerceIn(0, sourceWidth - 1)
            val sx1 = (cropLeft + (fx + 1) * cropWidth / frameWidth).toInt()
                .coerceIn(sx0 + 1, sourceWidth)
            var red = 0L
            var green = 0L
            var blue = 0L
            var count = 0L
            for (sy in sy0 until sy1) {
                val rowBase = sy * sourceWidth
                for (sx in sx0 until sx1) {
                    val color = pixels[rowBase + sx]
                    val alpha = (color ushr 24) and 0xFF
                    if (alpha <= 24) continue
                    red += (color shr 16) and 0xFF
                    green += (color shr 8) and 0xFF
                    blue += color and 0xFF
                    count += 1
                }
            }
            out[fy * frameWidth + fx] = if (count == 0L) {
                0
            } else {
                (0xFF shl 24) or
                    ((red / count).toInt() shl 16) or
                    ((green / count).toInt() shl 8) or
                    (blue / count).toInt()
            }
        }
    }
    return out
}

/**
 * 逐像素调整：提高饱和度，并把色相夹到 [anchorHueDegrees] ± [hueToleranceDegrees] 内，
 * 保留原有明暗与彩度差异。就地修改并返回同一数组。
 */
internal fun adjustFlowingFramePixels(
    pixels: IntArray,
    anchorHueDegrees: Float,
    saturationGain: Float = FlowingFrameSaturationGain,
    hueToleranceDegrees: Float = FlowingFrameHueToleranceDegrees
): IntArray {
    val hsl = FloatArray(3)
    val rgb = IntArray(3)
    val gain = saturationGain.coerceAtLeast(0f)
    val tolerance = hueToleranceDegrees.coerceIn(0f, 180f)
    for (index in pixels.indices) {
        val pixel = pixels[index]
        val alpha = (pixel ushr 24) and 0xFF
        if (alpha == 0) continue
        rgbToHsl(
            red = (pixel shr 16) and 0xFF,
            green = (pixel shr 8) and 0xFF,
            blue = pixel and 0xFF,
            out = hsl
        )
        val saturated = (hsl[1] * gain).coerceIn(0f, 1f)
        hsl[1] = saturated
        if (saturated >= FlowingFrameHueAnchorMinSaturation) {
            val delta = shortestHueDelta(anchorHueDegrees, hsl[0])
            val clamped = delta.coerceIn(-tolerance, tolerance)
            if (clamped != delta) {
                hsl[0] = (anchorHueDegrees + clamped + 360f) % 360f
            }
        }
        hslToRgb(hsl[0], hsl[1], hsl[2], rgb)
        pixels[index] = (alpha shl 24) or (rgb[0] shl 16) or (rgb[1] shl 8) or rgb[2]
    }
    return pixels
}

/** 生成低清背景帧；失败返回 null（画面保持原底色） */
internal fun renderFlowingFrame(
    source: ImageBitmap,
    frameWidth: Int,
    frameHeight: Int,
    anchorHueDegrees: Float,
    saturationGain: Float = FlowingFrameSaturationGain
): ImageBitmap? {
    val pixels = downsampleCoverToFrame(source, frameWidth, frameHeight) ?: return null
    adjustFlowingFramePixels(pixels, anchorHueDegrees, saturationGain)
    return runCatching {
        Bitmap.createBitmap(pixels, frameWidth, frameHeight, Bitmap.Config.ARGB_8888).asImageBitmap()
    }.getOrNull()
}

/** 某层在 [phaseSeconds] 时刻的绘制矩形：中心沿椭圆轨迹漂移，尺寸固定为视口 × scale */
internal fun resolveFlowingLayerRect(
    layer: FlowingBackgroundLayer,
    phaseSeconds: Float,
    width: Float,
    height: Float
): Rect {
    val angle = phaseSeconds / layer.periodSeconds * 2f * PI.toFloat() * layer.direction + layer.phase
    val drawWidth = width * layer.scale
    val drawHeight = height * layer.scale
    val centerX = width / 2f + sin(angle) * layer.amplitudeX * width
    val centerY = height / 2f + cos(angle) * layer.amplitudeY * height
    return Rect(
        left = centerX - drawWidth / 2f,
        top = centerY - drawHeight / 2f,
        right = centerX + drawWidth / 2f,
        bottom = centerY + drawHeight / 2f
    )
}

@Composable
internal fun NowPlayingFlowingBackground(
    artwork: ImageBitmap?,
    coverAverageColor: Int?,
    scrimColor: Color,
    scrimTopAlpha: Float,
    scrimCenterAlpha: Float,
    scrimBottomAlpha: Float,
    flowEnabled: Boolean,
    modifier: Modifier = Modifier
) {
    val anchorHue = remember(coverAverageColor) { resolveFlowingAnchorHue(coverAverageColor) }
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val viewportWidth = constraints.maxWidth.coerceAtLeast(1)
        val viewportHeight = constraints.maxHeight.coerceAtLeast(1)
        val frameSize = remember(viewportWidth, viewportHeight) {
            resolveFlowingFrameSize(viewportWidth, viewportHeight)
        }
        val frame by produceState<ImageBitmap?>(
            initialValue = null,
            artwork,
            frameSize,
            anchorHue
        ) {
            val source = artwork
            if (source == null) {
                value = null
                return@produceState
            }
            val rendered = withContext(Dispatchers.Default) {
                renderFlowingFrame(source, frameSize.width, frameSize.height, anchorHue)
            }
            // 渲染失败或中途取消时保留上一帧，避免闪回底色
            if (rendered != null) value = rendered
        }

        val phaseState = remember { mutableFloatStateOf(0f) }
        LaunchedEffect(flowEnabled) {
            // 系统关动画/减动效时不跑无限帧循环：既省电，也让界面能真正 idle
            if (!flowEnabled || !ValueAnimator.areAnimatorsEnabled()) {
                phaseState.floatValue = 0f
                return@LaunchedEffect
            }
            var originNanos = 0L
            var lastSlotNanos = 0L
            while (currentCoroutineContext().isActive) {
                withFrameNanos { frameNanos ->
                    if (originNanos == 0L) originNanos = frameNanos
                    if (isNewAmbientFrameSlot(
                            lastSlotNanos,
                            frameNanos,
                            FlowingBackgroundFrameIntervalNanos
                        )
                    ) {
                        lastSlotNanos = frameNanos
                        phaseState.floatValue = (frameNanos - originNanos) / 1_000_000_000f
                    }
                }
            }
        }

        val currentFrame = frame
        if (currentFrame != null) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val phase = phaseState.floatValue
                FlowingBackgroundLayers.forEach { layer ->
                    val rect = resolveFlowingLayerRect(layer, phase, size.width, size.height)
                    drawImage(
                        image = currentFrame,
                        dstOffset = IntOffset(rect.left.roundToInt(), rect.top.roundToInt()),
                        dstSize = IntSize(
                            rect.width.roundToInt().coerceAtLeast(1),
                            rect.height.roundToInt().coerceAtLeast(1)
                        ),
                        alpha = layer.alpha,
                        filterQuality = FilterQuality.Low
                    )
                }
            }
            // 主题色蒙层：上中下三段浓度，保证标题、歌词与控制条的对比度
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to scrimColor.copy(alpha = scrimTopAlpha),
                            0.45f to scrimColor.copy(alpha = scrimCenterAlpha),
                            1f to scrimColor.copy(alpha = scrimBottomAlpha)
                        )
                    )
            )
        }
    }
}
