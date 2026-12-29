package moe.ouom.neriplayer.ui.screen.nowplaying

import androidx.compose.ui.graphics.ImageBitmap
import java.util.WeakHashMap

/**
 * 沉浸背景取色结果。颜色均为 0xAARRGGBB，Alpha 恒为 0xFF。
 */
internal data class ImmersiveBackdropPalette(
    val topColor: Int,
    val bottomColor: Int,
    val averageColor: Int
)

/**
 * 沉浸背景渲染数据：低分辨率预模糊封面 + 上下边缘色彩。
 */
internal data class ImmersiveBackdrop(
    val palette: ImmersiveBackdropPalette,
    val blurredPixels: IntArray,
    val width: Int,
    val height: Int
)

// 预模糊只用于柔化细节，半径过大整张封面会退化成单一平均色，和柔和渐变失去区别
private const val DEFAULT_BACKDROP_MAX_DIMENSION = 128
private const val DEFAULT_BACKDROP_BLUR_RADIUS = 3
private const val DEFAULT_BACKDROP_BLUR_PASSES = 2
private const val TOP_EDGE_RATIO = 0.12f
private const val BOTTOM_EDGE_RATIO = 0.16f
private const val TRIMMED_MEAN_LOW_PERCENT = 20
private const val TRIMMED_MEAN_HIGH_PERCENT = 80
private const val OPAQUE_ALPHA = -0x1000000

private val immersiveBackdropCache = WeakHashMap<ImageBitmap, ImmersiveBackdrop>()

/**
 * 从封面生成沉浸背景数据，结果按位图引用弱缓存。
 */
internal fun ImageBitmap.toImmersiveBackdrop(): ImmersiveBackdrop? {
    synchronized(immersiveBackdropCache) {
        immersiveBackdropCache[this]?.let { return it }
    }
    val width = width
    val height = height
    if (width <= 0 || height <= 0) return null
    val pixels = IntArray(width * height)
    val read = runCatching {
        readPixels(
            buffer = pixels,
            startX = 0,
            startY = 0,
            width = width,
            height = height,
            bufferOffset = 0,
            stride = width
        )
        true
    }.getOrDefault(false)
    if (!read) return null
    val backdrop = buildImmersiveBackdrop(pixels, width, height) ?: return null
    synchronized(immersiveBackdropCache) {
        immersiveBackdropCache[this] = backdrop
    }
    return backdrop
}

/**
 * 纯算法入口：降采样到 128px 内，取上下边缘 trimmed mean 色彩，再做三遍 box blur。
 */
internal fun buildImmersiveBackdrop(
    sourcePixels: IntArray,
    sourceWidth: Int,
    sourceHeight: Int,
    maxDimension: Int = DEFAULT_BACKDROP_MAX_DIMENSION,
    blurRadius: Int = DEFAULT_BACKDROP_BLUR_RADIUS,
    blurPasses: Int = DEFAULT_BACKDROP_BLUR_PASSES
): ImmersiveBackdrop? {
    if (sourceWidth <= 0 || sourceHeight <= 0 || sourcePixels.size < sourceWidth * sourceHeight) return null
    val scale = maxDimension.toFloat() / maxOf(sourceWidth, sourceHeight).coerceAtLeast(1)
    val sampled = if (scale < 1f) {
        val targetWidth = (sourceWidth * scale).roundUpAtLeastOne()
        val targetHeight = (sourceHeight * scale).roundUpAtLeastOne()
        sampleArgbArea(sourcePixels, sourceWidth, sourceHeight, targetWidth, targetHeight)
            .let { it.pixels to (it.width to it.height) }
    } else {
        sourcePixels.copyOf(sourceWidth * sourceHeight) to (sourceWidth to sourceHeight)
    }
    val (smallPixels, size) = sampled
    val smallWidth = size.first
    val smallHeight = size.second
    val topColor = trimmedMeanEdgeColor(
        smallPixels, smallWidth, smallHeight, topEdge = true, edgeRatio = TOP_EDGE_RATIO
    )
    val bottomColor = trimmedMeanEdgeColor(
        smallPixels, smallWidth, smallHeight, topEdge = false, edgeRatio = BOTTOM_EDGE_RATIO
    )
    val averageColor = averageVisibleArgbColor(smallPixels, sampleStep = 1) ?: topColor
    val blurred = boxBlurArgb(smallPixels, smallWidth, smallHeight, blurRadius, blurPasses)
    return ImmersiveBackdrop(
        palette = ImmersiveBackdropPalette(topColor, bottomColor, averageColor),
        blurredPixels = blurred,
        width = smallWidth,
        height = smallHeight
    )
}

private fun Float.roundUpAtLeastOne(): Int = kotlin.math.ceil(this).toInt().coerceAtLeast(1)

private data class SampledArgb(val pixels: IntArray, val width: Int, val height: Int)

/** 区域平均降采样，避免邻近取样在点阵封面上产生锯齿色块。 */
private fun sampleArgbArea(
    source: IntArray,
    sourceWidth: Int,
    sourceHeight: Int,
    targetWidth: Int,
    targetHeight: Int
): SampledArgb {
    val result = IntArray(targetWidth * targetHeight)
    val scaleX = sourceWidth.toFloat() / targetWidth
    val scaleY = sourceHeight.toFloat() / targetHeight
    var y = 0
    while (y < targetHeight) {
        val sy0 = (y * scaleY).toInt().coerceIn(0, sourceHeight - 1)
        val sy1 = ((y + 1) * scaleY).toInt().coerceIn(sy0 + 1, sourceHeight)
        var x = 0
        while (x < targetWidth) {
            val sx0 = (x * scaleX).toInt().coerceIn(0, sourceWidth - 1)
            val sx1 = ((x + 1) * scaleX).toInt().coerceIn(sx0 + 1, sourceWidth)
            var red = 0L
            var green = 0L
            var blue = 0L
            var alpha = 0L
            var count = 0L
            var sy = sy0
            while (sy < sy1) {
                val row = sy * sourceWidth
                var sx = sx0
                while (sx < sx1) {
                    val color = source[row + sx]
                    val a = (color ushr 24) and 0xFF
                    if (a > 24) {
                        red += (color shr 16) and 0xFF
                        green += (color shr 8) and 0xFF
                        blue += color and 0xFF
                        alpha += a
                        count += 1
                    }
                    sx += 1
                }
                sy += 1
            }
            result[y * targetWidth + x] = if (count == 0L) {
                OPAQUE_ALPHA
            } else {
                OPAQUE_ALPHA or
                    (((red + count / 2) / count).toInt() shl 16) or
                    (((green + count / 2) / count).toInt() shl 8) or
                    ((blue + count / 2) / count).toInt()
            }
            x += 1
        }
        y += 1
    }
    return SampledArgb(result, targetWidth, targetHeight)
}

/** 可见像素的全局平均色。 */
internal fun averageVisibleArgbColor(
    pixels: IntArray,
    sampleStep: Int = 1
): Int? {
    val step = sampleStep.coerceAtLeast(1)
    var red = 0L
    var green = 0L
    var blue = 0L
    var count = 0L
    var index = 0
    while (index < pixels.size) {
        val color = pixels[index]
        if (((color ushr 24) and 0xFF) > 24) {
            red += (color shr 16) and 0xFF
            green += (color shr 8) and 0xFF
            blue += color and 0xFF
            count += 1
        }
        index += step
    }
    if (count == 0L) return null
    return OPAQUE_ALPHA or
        (((red + count / 2) / count).toInt() shl 16) or
        (((green + count / 2) / count).toInt() shl 8) or
        ((blue + count / 2) / count).toInt()
}

/**
 * 边缘条带 trimmed mean 取色：按亮度排序剔除最暗与最亮各 20%，
 * 保留色相并避开水印、黑边与高光对背景色的干扰。
 */
internal fun trimmedMeanEdgeColor(
    pixels: IntArray,
    width: Int,
    height: Int,
    topEdge: Boolean,
    edgeRatio: Float = if (topEdge) TOP_EDGE_RATIO else BOTTOM_EDGE_RATIO
): Int {
    val bandHeight = (height * edgeRatio).toInt().coerceIn(1, height)
    val startY = if (topEdge) 0 else height - bandHeight
    val endY = startY + bandHeight
    val candidates = ArrayList<Long>(bandHeight * width)
    var y = startY
    while (y < endY) {
        val row = y * width
        var x = 0
        while (x < width) {
            val color = pixels[row + x]
            if (((color ushr 24) and 0xFF) > 24) {
                val red = (color shr 16) and 0xFF
                val green = (color shr 8) and 0xFF
                val blue = color and 0xFF
                val luma = (red * 299 + green * 587 + blue * 114) / 1000
                candidates.add((luma.toLong() shl 32) or (color.toLong() and 0xFFFFFFFFL))
            }
            x += 1
        }
        y += 1
    }
    if (candidates.isEmpty()) return OPAQUE_ALPHA
    val sorted = candidates.toLongArray()
    sorted.sort()
    val low = (sorted.size * TRIMMED_MEAN_LOW_PERCENT) / 100
    val high = ((sorted.size * TRIMMED_MEAN_HIGH_PERCENT) / 100).coerceAtLeast(low + 1)
    var red = 0L
    var green = 0L
    var blue = 0L
    var count = 0L
    var i = low
    while (i < high && i < sorted.size) {
        val color = sorted[i].toInt()
        red += (color shr 16) and 0xFF
        green += (color shr 8) and 0xFF
        blue += color and 0xFF
        count += 1
        i += 1
    }
    if (count == 0L) return OPAQUE_ALPHA
    return OPAQUE_ALPHA or
        (((red + count / 2) / count).toInt() shl 16) or
        (((green + count / 2) / count).toInt() shl 8) or
        ((blue + count / 2) / count).toInt()
}

/** 可分离滑动窗口 box blur，重复多遍逼近高斯模糊，不依赖 RenderEffect。 */
internal fun boxBlurArgb(
    source: IntArray,
    width: Int,
    height: Int,
    radius: Int = DEFAULT_BACKDROP_BLUR_RADIUS,
    passes: Int = DEFAULT_BACKDROP_BLUR_PASSES
): IntArray {
    if (width <= 0 || height <= 0 || source.size < width * height) return IntArray(0)
    val safeRadius = radius.coerceAtLeast(1)
    val window = safeRadius * 2 + 1
    var current = source.copyOf(width * height)
    var scratch = IntArray(current.size)
    repeat(passes.coerceAtLeast(1)) {
        blurHorizontal(current, scratch, width, height, safeRadius, window)
        blurVertical(scratch, current, width, height, safeRadius, window)
    }
    return current
}

private fun blurHorizontal(
    source: IntArray,
    target: IntArray,
    width: Int,
    height: Int,
    radius: Int,
    window: Int
) {
    var y = 0
    while (y < height) {
        val row = y * width
        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        var i = -radius
        while (i <= radius) {
            val color = source[row + i.coerceIn(0, width - 1)]
            sumR += (color shr 16) and 0xFF
            sumG += (color shr 8) and 0xFF
            sumB += color and 0xFF
            i += 1
        }
        var x = 0
        while (x < width) {
            target[row + x] = packedOpaque(sumR, sumG, sumB, window)
            val removed = source[row + (x - radius).coerceIn(0, width - 1)]
            val added = source[row + (x + radius + 1).coerceIn(0, width - 1)]
            sumR += ((added shr 16) and 0xFF) - ((removed shr 16) and 0xFF)
            sumG += ((added shr 8) and 0xFF) - ((removed shr 8) and 0xFF)
            sumB += (added and 0xFF) - (removed and 0xFF)
            x += 1
        }
        y += 1
    }
}

private fun blurVertical(
    source: IntArray,
    target: IntArray,
    width: Int,
    height: Int,
    radius: Int,
    window: Int
) {
    var x = 0
    while (x < width) {
        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        var i = -radius
        while (i <= radius) {
            val color = source[i.coerceIn(0, height - 1) * width + x]
            sumR += (color shr 16) and 0xFF
            sumG += (color shr 8) and 0xFF
            sumB += color and 0xFF
            i += 1
        }
        var y = 0
        while (y < height) {
            target[y * width + x] = packedOpaque(sumR, sumG, sumB, window)
            val removed = source[(y - radius).coerceIn(0, height - 1) * width + x]
            val added = source[(y + radius + 1).coerceIn(0, height - 1) * width + x]
            sumR += ((added shr 16) and 0xFF) - ((removed shr 16) and 0xFF)
            sumG += ((added shr 8) and 0xFF) - ((removed shr 8) and 0xFF)
            sumB += (added and 0xFF) - (removed and 0xFF)
            y += 1
        }
        x += 1
    }
}

private fun packedOpaque(red: Long, green: Long, blue: Long, divisor: Int): Int =
    OPAQUE_ALPHA or
        (((red + divisor / 2) / divisor).toInt() shl 16) or
        (((green + divisor / 2) / divisor).toInt() shl 8) or
        ((blue + divisor / 2) / divisor).toInt()
