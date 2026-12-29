package moe.ouom.neriplayer.ui.share

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.core.content.FileProvider
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.data.local.media.displayArtist
import moe.ouom.neriplayer.data.local.media.displayName
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.settings.appearance.ShareCardStyle
import moe.ouom.neriplayer.ui.feedback.startActivityOrShowUnavailable

internal const val SongShareCardCacheDirName = "song_share_cards"
internal const val SongShareCardCacheMaxFiles = 8
internal const val SongShareCardCacheMinAgeMs = 5 * 60 * 1000L

/**
 * 生成歌曲分享卡片并以纯图片 Intent 调起系统分享。
 * 返回值为 [Result]，由调用方决定失败提示的展示方式（Toast 或 Snackbar）。
 */
internal suspend fun shareSongShareCard(
    context: Context,
    song: SongItem,
    coverUrl: String?,
    shareUrl: String?
): Result<Unit> {
    return try {
        val file = createSongShareCardFile(
            context = context.applicationContext,
            song = song,
            coverUrl = coverUrl,
            shareUrl = shareUrl
        )
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val sendIntent = buildImageShareIntent(
            context = context,
            uri = uri,
            fileName = file.name,
            title = song.displayName()
        )
        context.startActivityOrShowUnavailable(Intent.createChooser(sendIntent, null))
        Result.success(Unit)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        Result.failure(error)
    }
}

/** 渲染并落盘歌曲分享卡片，返回可直接用于 FileProvider 的 PNG 文件。 */
internal suspend fun createSongShareCardFile(
    context: Context,
    song: SongItem,
    coverUrl: String?,
    shareUrl: String?,
    style: ShareCardStyle? = null
): File = withContext(Dispatchers.IO) {
    val appContext = context.applicationContext
    val cardStyle = style ?: currentShareCardStyle()
    val content = buildSongShareCardContent(appContext, song, shareUrl, cardStyle)
    var coverBitmap: Bitmap? = null
    var appIconBitmap: Bitmap? = null
    try {
        coverBitmap = loadShareCardCoverBitmap(appContext, coverUrl)
        appIconBitmap = loadShareCardAppIconBitmap(appContext)
        val bitmap = drawSongShareCard(
            content = content,
            coverBitmap = coverBitmap,
            appIconBitmap = appIconBitmap,
            style = cardStyle
        )
        try {
            saveSongShareCard(appContext, bitmap, song)
        } finally {
            recycleBitmap(bitmap)
        }
    } finally {
        recycleBitmap(coverBitmap)
        recycleBitmap(appIconBitmap)
    }
}

internal fun buildSongShareCardContent(
    context: Context,
    song: SongItem,
    shareUrl: String?,
    style: ShareCardStyle = ShareCardStyle.COVER
): SongShareCardContent {
    val meta = listOfNotNull(
        song.album.trim().takeIf { it.isNotEmpty() },
        formatSongShareDuration(song.durationMs).takeIf { it.isNotEmpty() }
    ).joinToString(" · ")
    return SongShareCardContent(
        title = song.displayName().ifBlank { song.name },
        artist = song.displayArtist().ifBlank { song.artist },
        meta = meta,
        brand = context.getString(CoreCommonR.string.app_name),
        shareUrl = shareUrl?.trim()?.takeIf { it.isNotEmpty() },
        scanHint = context.getString(shareCardTheme(style).scanHintRes)
    )
}

internal fun formatSongShareDuration(durationMs: Long): String {
    if (durationMs <= 0L) return ""
    val totalSeconds = durationMs / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

internal fun songShareCardFilesToDelete(
    files: List<File>,
    nowMs: Long,
    maxFiles: Int = SongShareCardCacheMaxFiles,
    minAgeMs: Long = SongShareCardCacheMinAgeMs
): List<File> {
    require(maxFiles >= 0) { "Maximum cached song cards must not be negative" }
    require(minAgeMs >= 0L) { "Minimum cached song card age must not be negative" }
    return files
        .sortedByDescending { it.lastModified() }
        .drop(maxFiles)
        .filter { file -> nowMs - file.lastModified() >= minAgeMs }
}

private fun saveSongShareCard(
    context: Context,
    bitmap: Bitmap,
    song: SongItem
): File {
    val dir = File(context.cacheDir, SongShareCardCacheDirName).apply {
        if (!exists()) mkdirs()
    }
    val safeId = song.id.toString()
        .map { ch -> if (ch.isLetterOrDigit() || ch == '-' || ch == '_') ch else '_' }
        .joinToString("")
        .take(48)
        .ifBlank { "song" }
    val file = File(dir, "neriplayer-song-$safeId-${System.currentTimeMillis()}.png")
    file.outputStream().use { output ->
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
    }
    songShareCardFilesToDelete(
        files = dir.listFiles()?.toList().orEmpty(),
        nowMs = System.currentTimeMillis()
    ).forEach { it.delete() }
    return file
}
