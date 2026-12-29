package moe.ouom.neriplayer.ui.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.LinearGradient
import android.graphics.Paint
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.core.graphics.withClip
import coil.Coil
import coil.request.SuccessResult
import kotlin.math.roundToInt
import moe.ouom.neriplayer.util.media.offlineCachedImageRequest
import android.graphics.Color as AndroidColor

/**
 * 分享卡片共用的位图与绘制工具：封面加载、应用图标、圆角裁剪、模糊与取色。
 * 歌词卡片与歌曲卡片都基于这些基础操作输出 1080 宽级别的 PNG。
 */

internal suspend fun loadShareCardCoverBitmap(
    context: Context,
    coverUrl: String?
): Bitmap? {
    if (coverUrl.isNullOrBlank()) return null
    return runCatching {
        val request = offlineCachedImageRequest(
            context = context,
            data = coverUrl,
            sizePx = 512,
            allowHardware = false
        )
        val result = Coil.imageLoader(context).execute(request)
        (result as? SuccessResult)?.drawable?.let { drawable ->
            copyDrawableToOwnedBitmap(
                drawable = drawable,
                width = 512,
                height = 512,
                config = Bitmap.Config.ARGB_8888
            )
        }
    }.getOrNull()
}

// Coil may return a cache-owned bitmap, so the share card must keep its own copy
internal fun copyDrawableToOwnedBitmap(
    drawable: Drawable,
    width: Int,
    height: Int,
    config: Bitmap.Config
): Bitmap {
    val bitmap = createBitmap(width, height, config)
    val originalBounds = Rect(drawable.bounds)
    return try {
        drawable.setBounds(0, 0, width, height)
        drawable.draw(Canvas(bitmap))
        bitmap
    } catch (error: Throwable) {
        bitmap.recycle()
        throw error
    } finally {
        drawable.bounds = originalBounds
    }
}

internal fun loadShareCardAppIconBitmap(context: Context): Bitmap? {
    return runCatching {
        copyDrawableToOwnedBitmap(
            drawable = context.packageManager.getApplicationIcon(context.applicationInfo),
            width = 128,
            height = 128,
            config = Bitmap.Config.ARGB_8888
        )
    }.getOrNull()
}

internal fun drawRoundedBitmap(
    canvas: Canvas,
    bitmap: Bitmap,
    rect: RectF,
    cornerRadius: Float,
    alpha: Int = 255
) {
    val path = Path().apply {
        addRoundRect(rect, cornerRadius, cornerRadius, Path.Direction.CW)
    }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.alpha = alpha.coerceIn(0, 255)
    }
    canvas.withClip(path) {
        drawBitmap(bitmap, null, rect, paint)
    }
}

internal fun drawShareAppIcon(
    canvas: Canvas,
    bitmap: Bitmap,
    rect: RectF,
    cornerRadius: Float,
    ringColor: Int
) {
    drawRoundedBitmap(
        canvas = canvas,
        bitmap = bitmap,
        rect = rect,
        cornerRadius = cornerRadius,
        alpha = 255
    )
    val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        color = ringColor
    }
    canvas.drawRoundRect(rect, cornerRadius, cornerRadius, ringPaint)
}

internal fun drawCover(
    canvas: Canvas,
    coverBitmap: Bitmap?,
    left: Float,
    top: Float,
    size: Float,
    fallbackText: String,
    cornerRadius: Float = 28f
) {
    val rect = RectF(left, top, left + size, top + size)
    if (coverBitmap != null) {
        val path = Path().apply {
            addRoundRect(rect, cornerRadius, cornerRadius, Path.Direction.CW)
        }
        canvas.withClip(path) {
            drawBitmap(coverBitmap, null, rect, Paint(Paint.ANTI_ALIAS_FLAG))
        }
        return
    }

    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            left,
            top,
            left + size,
            top + size,
            AndroidColor.rgb(229, 88, 112),
            AndroidColor.rgb(90, 138, 168),
            Shader.TileMode.CLAMP
        )
    }
    canvas.drawRoundRect(rect, cornerRadius, cornerRadius, paint)
    val letter = fallbackText.trim().firstOrNull()?.toString().orEmpty()
    if (letter.isNotBlank()) {
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
            textSize = (size * 0.17f).coerceAtLeast(30f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val baseline = rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(letter, rect.centerX(), baseline, textPaint)
    }
}

internal fun Bitmap.averageColor(): Int {
    val stepX = (width / 48).coerceAtLeast(1)
    val stepY = (height / 48).coerceAtLeast(1)
    var red = 0L
    var green = 0L
    var blue = 0L
    var count = 0L
    var y = 0
    while (y < height) {
        var x = 0
        while (x < width) {
            val color = this[x, y]
            val alpha = AndroidColor.alpha(color)
            if (alpha > 24) {
                red += AndroidColor.red(color)
                green += AndroidColor.green(color)
                blue += AndroidColor.blue(color)
                count += 1
            }
            x += stepX
        }
        y += stepY
    }
    if (count == 0L) return AndroidColor.rgb(156, 148, 80)
    return AndroidColor.rgb(
        (red / count).toInt(),
        (green / count).toInt(),
        (blue / count).toInt()
    )
}

internal fun blendColor(
    from: Int,
    to: Int,
    ratio: Float
): Int {
    val safeRatio = ratio.coerceIn(0f, 1f)
    val inverse = 1f - safeRatio
    return AndroidColor.rgb(
        (AndroidColor.red(from) * inverse + AndroidColor.red(to) * safeRatio).roundToInt(),
        (AndroidColor.green(from) * inverse + AndroidColor.green(to) * safeRatio).roundToInt(),
        (AndroidColor.blue(from) * inverse + AndroidColor.blue(to) * safeRatio).roundToInt()
    )
}

internal fun Bitmap.boxBlur(
    radius: Int,
    iterations: Int
): Bitmap {
    val working = copy(Bitmap.Config.ARGB_8888, true)
    repeat(iterations.coerceAtLeast(1)) {
        working.boxBlurOnce(radius.coerceAtLeast(1))
    }
    return working
}

internal fun Bitmap.boxBlurOnce(radius: Int) {
    val bitmapWidth = width
    val bitmapHeight = height
    val pixels = IntArray(bitmapWidth * bitmapHeight)
    val temp = IntArray(bitmapWidth * bitmapHeight)
    getPixels(pixels, 0, bitmapWidth, 0, 0, bitmapWidth, bitmapHeight)
    boxBlurPass(pixels, temp, bitmapWidth, bitmapHeight, radius, horizontal = true)
    boxBlurPass(temp, pixels, bitmapWidth, bitmapHeight, radius, horizontal = false)
    setPixels(pixels, 0, bitmapWidth, 0, 0, bitmapWidth, bitmapHeight)
}

private fun boxBlurPass(
    source: IntArray,
    target: IntArray,
    bitmapWidth: Int,
    bitmapHeight: Int,
    radius: Int,
    horizontal: Boolean
) {
    for (y in 0 until bitmapHeight) {
        for (x in 0 until bitmapWidth) {
            var alpha = 0
            var red = 0
            var green = 0
            var blue = 0
            var count = 0
            for (offset in -radius..radius) {
                val sampleIndex = if (horizontal) {
                    y * bitmapWidth + (x + offset).coerceIn(0, bitmapWidth - 1)
                } else {
                    (y + offset).coerceIn(0, bitmapHeight - 1) * bitmapWidth + x
                }
                val color = source[sampleIndex]
                alpha += AndroidColor.alpha(color)
                red += AndroidColor.red(color)
                green += AndroidColor.green(color)
                blue += AndroidColor.blue(color)
                count += 1
            }
            target[y * bitmapWidth + x] = AndroidColor.argb(
                alpha / count,
                red / count,
                green / count,
                blue / count
            )
        }
    }
}

internal fun drawSingleLine(
    canvas: Canvas,
    text: String,
    x: Float,
    baseline: Float,
    maxWidth: Float,
    paint: TextPaint
) {
    val ellipsized = TextUtils.ellipsize(
        text,
        paint,
        maxWidth,
        TextUtils.TruncateAt.END
    ).toString()
    canvas.drawText(ellipsized, x, baseline, paint)
}

internal fun recycleBitmap(bitmap: Bitmap?) {
    if (bitmap != null && !bitmap.isRecycled) {
        bitmap.recycle()
    }
}
