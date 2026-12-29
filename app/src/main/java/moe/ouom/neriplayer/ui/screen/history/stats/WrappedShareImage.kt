package moe.ouom.neriplayer.ui.screen.history.stats

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.data.model.settings.appearance.ShareCardStyle
import moe.ouom.neriplayer.data.model.stats.TrackStat
import java.io.File
import moe.ouom.neriplayer.R as AppR
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.ui.share.ShareCardTheme
import moe.ouom.neriplayer.ui.share.currentShareCardStyle
import moe.ouom.neriplayer.ui.share.drawShareAppIcon
import moe.ouom.neriplayer.ui.share.loadShareCardAppIconBitmap
import moe.ouom.neriplayer.ui.share.recycleBitmap
import moe.ouom.neriplayer.ui.share.shareCardTheme

/**
 * 听歌总结分享卡片。
 *
 * 参照主流音乐 App 的"听歌收据"：把统计数字渲染成一张可分享的竖版图片。
 */
internal object WrappedShareImage {

    private const val CardWidth = 1080
    private const val CardHeight = 1620
    private const val Padding = 72f
    private const val CacheDirName = "wrapped_share_cards"

    /**
     * 生成分享卡片并写入缓存目录，返回文件路径。
     */
    suspend fun create(
        context: Context,
        periodLabel: String,
        summary: WrappedShareSummary,
        style: ShareCardStyle? = null
    ): File = withContext(Dispatchers.IO) {
        val cardStyle = style ?: currentShareCardStyle()
        val theme = shareCardTheme(cardStyle)
        var appIconBitmap: Bitmap? = null
        try {
            appIconBitmap = loadShareCardAppIconBitmap(context)
            val labels = WrappedShareLabels(
                brand = context.getString(CoreCommonR.string.app_name),
                title = context.getString(AppR.string.wrapped_share_card_title, periodLabel),
                playsUnit = context.getString(AppR.string.wrapped_share_plays_unit),
                listenLabel = context.getString(AppR.string.wrapped_share_listen_label),
                tracksUnit = context.getString(AppR.string.wrapped_share_tracks_unit),
                topTracks = context.getString(AppR.string.stats_top_tracks),
                topAlbums = context.getString(AppR.string.wrapped_story_album_label),
                topArtists = context.getString(AppR.string.wrapped_top_artists)
            )
            val bitmap = createBitmap(CardWidth, CardHeight)
            try {
                val canvas = Canvas(bitmap)
                val cardRect = RectF(0f, 0f, CardWidth.toFloat(), CardHeight.toFloat())
                val cardPath = Path().apply {
                    addRoundRect(cardRect, theme.wrappedCornerRadius, theme.wrappedCornerRadius, Path.Direction.CW)
                }
                canvas.clipPath(cardPath)

                drawBackground(canvas, cardRect, theme)
                drawHeader(canvas, labels, appIconBitmap, theme)
                drawSummary(canvas, summary, labels, theme)
                drawTopTracks(canvas, summary.topTracks, labels, theme)
                drawTopAlbums(canvas, summary.topAlbums, labels, theme)
                drawTopArtists(canvas, summary.topArtists, labels, theme)

                val file = writeCardFile(context, bitmap)
                bitmap.recycle()
                file
            } catch (error: Throwable) {
                if (!bitmap.isRecycled) bitmap.recycle()
                throw error
            }
        } finally {
            recycleBitmap(appIconBitmap)
        }
    }

    private fun drawBackground(canvas: Canvas, rect: RectF, theme: ShareCardTheme) {
        val colors = when (theme.style) {
            ShareCardStyle.COVER -> intArrayOf(
                AndroidColor.rgb(28, 24, 46),
                AndroidColor.rgb(72, 44, 110),
                AndroidColor.rgb(18, 16, 30)
            )
            ShareCardStyle.MIDNIGHT -> intArrayOf(
                AndroidColor.rgb(8, 10, 16),
                AndroidColor.rgb(24, 32, 50),
                AndroidColor.rgb(5, 6, 10)
            )
            ShareCardStyle.PAPER -> intArrayOf(
                AndroidColor.rgb(250, 246, 238),
                AndroidColor.rgb(246, 240, 230),
                AndroidColor.rgb(238, 230, 217)
            )
            ShareCardStyle.SUNSET -> intArrayOf(
                AndroidColor.rgb(84, 24, 42),
                AndroidColor.rgb(198, 92, 56),
                AndroidColor.rgb(54, 18, 32)
            )
        }
        val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                rect.left,
                rect.top,
                rect.right,
                rect.bottom,
                colors,
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(rect, backgroundPaint)

        val glowColor = when (theme.style) {
            ShareCardStyle.COVER -> AndroidColor.argb(90, 255, 255, 255)
            ShareCardStyle.MIDNIGHT -> AndroidColor.argb(30, 255, 255, 255)
            ShareCardStyle.PAPER -> AndroidColor.argb(80, 255, 255, 255)
            ShareCardStyle.SUNSET -> AndroidColor.argb(84, 255, 220, 160)
        }
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                rect.left,
                rect.top,
                rect.right,
                rect.top + rect.height() * 0.45f,
                intArrayOf(glowColor, AndroidColor.argb(0, 255, 255, 255)),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(rect, glowPaint)
    }

    private fun drawHeader(
        canvas: Canvas,
        labels: WrappedShareLabels,
        appIconBitmap: Bitmap?,
        theme: ShareCardTheme
    ) {
        val brandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.brandColor
            textSize = 40f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val iconSize = 56f
        val iconTop = 74f
        var textLeft = Padding
        if (appIconBitmap != null) {
            drawShareAppIcon(
                canvas = canvas,
                bitmap = appIconBitmap,
                rect = RectF(Padding, iconTop, Padding + iconSize, iconTop + iconSize),
                cornerRadius = theme.iconCornerRadius,
                ringColor = theme.iconRingColor
            )
            textLeft = Padding + iconSize + 16f
        }
        canvas.drawText(labels.brand, textLeft, iconTop + 40f, brandPaint)

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.titleColor
            textSize = 82f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(labels.title, Padding, 236f, titlePaint)
    }

    private fun drawSummary(
        canvas: Canvas,
        summary: WrappedShareSummary,
        labels: WrappedShareLabels,
        theme: ShareCardTheme
    ) {
        val valuePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.titleColor
            textSize = 68f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.mutedColor
            textSize = 34f
        }

        val columnWidth = (CardWidth - Padding * 2) / 3f
        canvas.drawText(summary.totalPlayCount.toString(), Padding, 360f, valuePaint)
        canvas.drawText(labels.playsUnit, Padding, 408f, labelPaint)

        canvas.drawText(summary.totalListenLabel, Padding + columnWidth, 360f, valuePaint)
        canvas.drawText(labels.listenLabel, Padding + columnWidth, 408f, labelPaint)

        canvas.drawText(summary.trackCount.toString(), Padding + columnWidth * 2, 360f, valuePaint)
        canvas.drawText(labels.tracksUnit, Padding + columnWidth * 2, 408f, labelPaint)
    }

    private fun drawTopTracks(
        canvas: Canvas,
        tracks: List<TrackStat>,
        labels: WrappedShareLabels,
        theme: ShareCardTheme
    ) {
        val sectionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.titleColor
            textSize = 46f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val itemPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.bodyColor
            textSize = 34f
        }
        val rankPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.mutedColor
            textSize = 34f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        canvas.drawText(labels.topTracks, Padding, 520f, sectionPaint)
        var y = 590f
        tracks.take(WrappedShareTopLimit).forEachIndexed { index, track ->
            canvas.drawText("${index + 1}", Padding, y, rankPaint)
            canvas.drawText(
                buildTrackLine(track),
                Padding + 60f,
                y,
                itemPaint
            )
            y += 56f
        }
    }

    private fun drawTopAlbums(
        canvas: Canvas,
        albums: List<WrappedAlbum>,
        labels: WrappedShareLabels,
        theme: ShareCardTheme
    ) {
        if (albums.isEmpty()) return
        val sectionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.titleColor
            textSize = 46f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val itemPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.bodyColor
            textSize = 32f
        }
        val rankPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.mutedColor
            textSize = 32f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        canvas.drawText(labels.topAlbums, Padding, 900f, sectionPaint)
        var y = 966f
        albums.take(3).forEachIndexed { index, album ->
            val artist = album.artist.trim().ifEmpty { UnknownArtistName }
            canvas.drawText("${index + 1}", Padding, y, rankPaint)
            canvas.drawText(
                "${album.name} - $artist",
                Padding + 60f,
                y,
                itemPaint
            )
            y += 50f
        }
    }

    private fun drawTopArtists(
        canvas: Canvas,
        artists: List<WrappedArtist>,
        labels: WrappedShareLabels,
        theme: ShareCardTheme
    ) {
        val sectionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.titleColor
            textSize = 46f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val itemPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.bodyColor
            textSize = 34f
        }

        val sectionTop = CardHeight - Padding - 320f
        canvas.drawText(labels.topArtists, Padding, sectionTop, sectionPaint)
        var y = sectionTop + 70f
        artists.take(WrappedShareTopLimit).forEachIndexed { index, artist ->
            canvas.drawText("${index + 1}. ${artist.name}", Padding, y, itemPaint)
            y += 50f
        }
    }

    private fun buildTrackLine(track: TrackStat): String {
        val artist = track.artist.trim().ifEmpty { UnknownArtistName }
        return "${track.name} - $artist"
    }

    private fun writeCardFile(context: Context, bitmap: Bitmap): File {
        val dir = File(context.cacheDir, CacheDirName).apply {
            if (!exists()) mkdirs()
        }
        val file = File(dir, "wrapped-${System.currentTimeMillis()}.png")
        file.outputStream().use { output ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 95, output)
        }
        wrappedShareCardFilesToDelete(
            files = dir.listFiles()?.toList().orEmpty(),
            nowMs = System.currentTimeMillis()
        ).forEach { it.delete() }
        return file
    }
}

private data class WrappedShareLabels(
    val brand: String,
    val title: String,
    val playsUnit: String,
    val listenLabel: String,
    val tracksUnit: String,
    val topTracks: String,
    val topAlbums: String,
    val topArtists: String
)

internal fun wrappedShareCardFilesToDelete(
    files: List<File>,
    nowMs: Long,
    maxFiles: Int = WrappedShareCardCacheMaxFiles,
    minAgeMs: Long = WrappedShareCardCacheMinAgeMs
): List<File> {
    require(maxFiles >= 0) { "Maximum cached wrapped cards must not be negative" }
    require(minAgeMs >= 0L) { "Minimum cached wrapped card age must not be negative" }
    return files
        .sortedByDescending { it.lastModified() }
        .drop(maxFiles)
        .filter { file -> nowMs - file.lastModified() >= minAgeMs }
}

internal const val WrappedShareCardCacheMaxFiles = 8
internal const val WrappedShareCardCacheMinAgeMs = 5 * 60 * 1000L

/** 分享卡片需要的数据快照。 */
internal data class WrappedShareSummary(
    val totalPlayCount: Long,
    val totalListenLabel: String,
    val trackCount: Long,
    val topTracks: List<TrackStat>,
    val topArtists: List<WrappedArtist>,
    val topAlbums: List<WrappedAlbum> = emptyList()
)

internal const val WrappedShareTopLimit = 5
