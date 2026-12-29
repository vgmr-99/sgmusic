package moe.ouom.neriplayer.ui.share

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.core.graphics.withClip
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlin.math.roundToInt
import moe.ouom.neriplayer.data.model.settings.appearance.ShareCardStyle
import android.graphics.Color as AndroidColor

internal const val SongShareCardWidthPx = 1080
internal const val SongShareCardHeightPx = 1440

/** 歌曲分享卡片的展示内容，字符串由调用方按当前语言解析后传入。 */
internal data class SongShareCardContent(
    val title: String,
    val artist: String,
    val meta: String,
    val brand: String,
    val shareUrl: String?,
    val scanHint: String
)

/**
 * 绘制歌曲分享卡片：模糊封面背景 + 居中大封面 + 歌名/艺人/专辑信息，
 * 有可分享链接时在底部附带二维码，方便对方扫码收听。
 */
internal fun drawSongShareCard(
    content: SongShareCardContent,
    coverBitmap: Bitmap?,
    appIconBitmap: Bitmap?,
    style: ShareCardStyle = ShareCardStyle.COVER
): Bitmap {
    val theme = shareCardTheme(style)
    val width = SongShareCardWidthPx
    val height = SongShareCardHeightPx
    val padding = 72f
    val coverSize = 680f
    val coverTop = 192f
    val coverLeft = (width - coverSize) / 2f
    val dividerTop = 1196f

    val bitmap = createBitmap(width, height)
    return try {
        val canvas = Canvas(bitmap)
        val cardRect = RectF(0f, 0f, width.toFloat(), height.toFloat())
        val cardPath = Path().apply {
            addRoundRect(cardRect, theme.songCornerRadius, theme.songCornerRadius, Path.Direction.CW)
        }
        canvas.withClip(cardPath) {
            drawSongCardBackground(this, cardRect, coverBitmap, theme)
            drawSongCardBrand(this, padding, appIconBitmap, content.brand, theme)
            drawSongCardArtwork(
                canvas = this,
                coverBitmap = coverBitmap,
                left = coverLeft,
                top = coverTop,
                size = coverSize,
                fallbackTitle = content.title,
                theme = theme
            )
            drawSongCardInfo(this, content, coverTop + coverSize, theme)
            drawSongCardFooter(this, content, dividerTop, padding, theme)
        }
        bitmap
    } catch (error: Throwable) {
        recycleBitmap(bitmap)
        throw error
    }
}

private fun drawSongCardBackground(
    canvas: Canvas,
    rect: RectF,
    coverBitmap: Bitmap?,
    theme: ShareCardTheme
) {
    val seedColor = coverBitmap?.averageColor() ?: AndroidColor.rgb(58, 92, 128)
    if (coverBitmap != null) {
        val blurred = buildBlurredSongBackdrop(
            coverBitmap = coverBitmap,
            targetWidth = rect.width().roundToInt(),
            targetHeight = rect.height().roundToInt()
        )
        try {
            val backdropPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                alpha = if (theme.style == ShareCardStyle.PAPER) 72 else 255
            }
            canvas.drawBitmap(blurred, null, rect, backdropPaint)
        } finally {
            recycleBitmap(blurred)
        }
    } else {
        canvas.drawRect(
            rect,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    rect.left,
                    rect.top,
                    rect.right,
                    rect.bottom,
                    shareCardFallbackColors(theme.style, seedColor),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
        )
    }

    canvas.drawRect(
        rect,
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                rect.left,
                rect.top,
                rect.right,
                rect.bottom,
                shareCardOverlayColors(theme.style),
                floatArrayOf(0f, 0.42f, 0.78f, 1f),
                Shader.TileMode.CLAMP
            )
        }
    )
}

private fun buildBlurredSongBackdrop(
    coverBitmap: Bitmap,
    targetWidth: Int,
    targetHeight: Int
): Bitmap {
    val smallWidth = (targetWidth / 8).coerceAtLeast(1)
    val smallHeight = (targetHeight / 8).coerceAtLeast(1)
    var small: Bitmap? = null
    var blurred: Bitmap? = null
    try {
        val smallBitmap = coverBitmap.scale(smallWidth, smallHeight)
        small = smallBitmap
        val blurredBitmap = smallBitmap.boxBlur(radius = 7, iterations = 3)
        blurred = blurredBitmap
        return blurredBitmap.scale(targetWidth, targetHeight)
    } finally {
        recycleBitmap(blurred)
        recycleBitmap(small)
    }
}

private fun drawSongCardBrand(
    canvas: Canvas,
    padding: Float,
    appIconBitmap: Bitmap?,
    brand: String,
    theme: ShareCardTheme
) {
    val brandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = theme.brandColor
        textSize = 40f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val iconSize = 60f
    val iconTop = 62f
    var textLeft = padding
    if (appIconBitmap != null) {
        drawShareAppIcon(
            canvas = canvas,
            bitmap = appIconBitmap,
            rect = RectF(padding, iconTop, padding + iconSize, iconTop + iconSize),
            cornerRadius = theme.iconCornerRadius,
            ringColor = theme.iconRingColor
        )
        textLeft = padding + iconSize + 18f
    }
    canvas.drawText(brand, textLeft, iconTop + 42f, brandPaint)
}

private fun drawSongCardArtwork(
    canvas: Canvas,
    coverBitmap: Bitmap?,
    left: Float,
    top: Float,
    size: Float,
    fallbackTitle: String,
    theme: ShareCardTheme
) {
    val rect = RectF(left, top, left + size, top + size)
    val shadowColor = if (theme.style == ShareCardStyle.PAPER) {
        AndroidColor.argb(58, 74, 54, 32)
    } else {
        AndroidColor.argb(110, 0, 0, 0)
    }
    val shadowLayerColor = if (theme.style == ShareCardStyle.PAPER) {
        AndroidColor.argb(58, 74, 54, 32)
    } else {
        AndroidColor.argb(130, 0, 0, 0)
    }
    val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = shadowColor
        setShadowLayer(46f, 0f, 22f, shadowLayerColor)
    }
    canvas.drawRoundRect(rect, theme.artworkCornerRadius, theme.artworkCornerRadius, shadowPaint)
    drawCover(
        canvas = canvas,
        coverBitmap = coverBitmap,
        left = left,
        top = top,
        size = size,
        fallbackText = fallbackTitle,
        cornerRadius = theme.artworkCornerRadius
    )
    val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = theme.dividerColor
    }
    canvas.drawRoundRect(rect, theme.artworkCornerRadius, theme.artworkCornerRadius, ringPaint)
}

private fun drawSongCardInfo(
    canvas: Canvas,
    content: SongShareCardContent,
    coverBottom: Float,
    theme: ShareCardTheme
) {
    val centerX = SongShareCardWidthPx / 2f
    val maxTextWidth = SongShareCardWidthPx - 2 * 96f

    val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = theme.titleColor
        textSize = 66f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    drawCenteredSingleLine(canvas, content.title, centerX, coverBottom + 124f, maxTextWidth, titlePaint)

    val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = theme.bodyColor
        textSize = 44f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    drawCenteredSingleLine(canvas, content.artist, centerX, coverBottom + 198f, maxTextWidth, artistPaint)

    if (content.meta.isNotBlank()) {
        val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.mutedColor
            textSize = 32f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
        }
        drawCenteredSingleLine(canvas, content.meta, centerX, coverBottom + 256f, maxTextWidth, metaPaint)
    }
}

private fun drawSongCardFooter(
    canvas: Canvas,
    content: SongShareCardContent,
    dividerTop: Float,
    padding: Float,
    theme: ShareCardTheme
) {
    val width = SongShareCardWidthPx.toFloat()
    val height = SongShareCardHeightPx.toFloat()
    canvas.drawRect(
        padding,
        dividerTop,
        width - padding,
        dividerTop + 2f,
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.dividerColor
        }
    )

    val shareUrl = content.shareUrl?.takeIf { it.isNotBlank() }
    if (shareUrl == null) {
        val brandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.titleColor
            textSize = 40f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(content.brand, width / 2f, height - 76f, brandPaint)
        return
    }

    val qrSize = 164f
    val qrLeft = padding
    val qrTop = dividerTop + 36f
    drawSongCardQrCode(canvas, shareUrl, qrLeft, qrTop, qrSize, theme)

    val textLeft = qrLeft + qrSize + 32f
    val textMaxWidth = width - padding - textLeft
    val brandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = theme.titleColor
        textSize = 42f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    drawSingleLine(canvas, content.brand, textLeft, qrTop + 56f, textMaxWidth, brandPaint)

    val hintPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = theme.bodyColor
        textSize = 34f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }
    drawSingleLine(canvas, content.scanHint, textLeft, qrTop + 106f, textMaxWidth, hintPaint)

    val urlPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = theme.mutedColor
        textSize = 25f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }
    drawSingleLine(canvas, shareUrl, textLeft, qrTop + 148f, textMaxWidth, urlPaint)
}

private fun drawSongCardQrCode(
    canvas: Canvas,
    url: String,
    left: Float,
    top: Float,
    size: Float,
    theme: ShareCardTheme
) {
    val cardRect = RectF(left, top, left + size, top + size)
    canvas.drawRoundRect(
        cardRect,
        theme.qrCornerRadius,
        theme.qrCornerRadius,
        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = theme.qrSurfaceColor }
    )
    if (AndroidColor.alpha(theme.qrOutlineColor) > 0) {
        canvas.drawRoundRect(
            cardRect,
            theme.qrCornerRadius,
            theme.qrCornerRadius,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 3f
                color = theme.qrOutlineColor
            }
        )
    }
    val qrBitmap = renderQrCodeBitmap(url, QrRenderSizePx) ?: return
    try {
        val inset = 14f
        val qrRect = RectF(left + inset, top + inset, left + size - inset, top + size - inset)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = false }
        canvas.drawBitmap(qrBitmap, null, qrRect, paint)
    } finally {
        recycleBitmap(qrBitmap)
    }
}

/** 渲染二维码位图；URL 为空或编码失败时返回 null，卡片会退化为无二维码样式。 */
internal fun renderQrCodeBitmap(
    url: String,
    sizePx: Int = 512
): Bitmap? {
    if (url.isBlank() || sizePx <= 0) return null
    return runCatching {
        val matrix = QRCodeWriter().encode(
            url,
            BarcodeFormat.QR_CODE,
            sizePx,
            sizePx,
            mapOf(
                EncodeHintType.MARGIN to 0,
                EncodeHintType.CHARACTER_SET to "UTF-8"
            )
        )
        val pixels = IntArray(sizePx * sizePx)
        for (y in 0 until sizePx) {
            val rowOffset = y * sizePx
            for (x in 0 until sizePx) {
                pixels[rowOffset + x] = if (matrix[x, y]) AndroidColor.BLACK else AndroidColor.WHITE
            }
        }
        Bitmap.createBitmap(pixels, sizePx, sizePx, Bitmap.Config.ARGB_8888)
    }.getOrNull()
}

private fun drawCenteredSingleLine(
    canvas: Canvas,
    text: String,
    centerX: Float,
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
    canvas.drawText(ellipsized, centerX, baseline, paint)
}

private const val QrRenderSizePx = 512
