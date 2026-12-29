package moe.ouom.neriplayer.ui.share

import android.graphics.Color as AndroidColor
import kotlinx.coroutines.flow.first
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.data.model.settings.appearance.ShareCardStyle

/**
 * 分享卡片主题：把配色、圆角、分隔线与引导文案集中到一处，
 * 歌曲、歌词与听歌总结三类卡片都按同一套主题绘制。
 */
internal data class ShareCardTheme(
    val style: ShareCardStyle,
    val songCornerRadius: Float,
    val lyricCornerRadius: Float,
    val wrappedCornerRadius: Float,
    val artworkCornerRadius: Float,
    val titleColor: Int,
    val bodyColor: Int,
    val mutedColor: Int,
    val brandColor: Int,
    val dividerColor: Int,
    val qrSurfaceColor: Int,
    val qrOutlineColor: Int,
    val qrCornerRadius: Float,
    val iconCornerRadius: Float,
    val iconRingColor: Int,
    val bottomBarOverlay: Int,
    val scanHintRes: Int
)

internal fun shareCardTheme(style: ShareCardStyle): ShareCardTheme = when (style) {
    ShareCardStyle.COVER -> ShareCardTheme(
        style = style,
        songCornerRadius = 64f,
        lyricCornerRadius = 76f,
        wrappedCornerRadius = 64f,
        artworkCornerRadius = 44f,
        titleColor = AndroidColor.WHITE,
        bodyColor = AndroidColor.argb(222, 255, 255, 255),
        mutedColor = AndroidColor.argb(152, 255, 255, 255),
        brandColor = AndroidColor.argb(210, 255, 255, 255),
        dividerColor = AndroidColor.argb(38, 255, 255, 255),
        qrSurfaceColor = AndroidColor.WHITE,
        qrOutlineColor = AndroidColor.argb(0, 255, 255, 255),
        qrCornerRadius = 22f,
        iconCornerRadius = 16f,
        iconRingColor = AndroidColor.argb(72, 255, 255, 255),
        bottomBarOverlay = AndroidColor.argb(70, 255, 255, 255),
        scanHintRes = CoreCommonR.string.song_share_scan_hint
    )

    ShareCardStyle.MIDNIGHT -> ShareCardTheme(
        style = style,
        songCornerRadius = 28f,
        lyricCornerRadius = 36f,
        wrappedCornerRadius = 32f,
        artworkCornerRadius = 30f,
        titleColor = AndroidColor.WHITE,
        bodyColor = AndroidColor.argb(212, 255, 255, 255),
        mutedColor = AndroidColor.argb(148, 255, 255, 255),
        brandColor = AndroidColor.argb(178, 255, 255, 255),
        dividerColor = AndroidColor.argb(46, 255, 255, 255),
        qrSurfaceColor = AndroidColor.rgb(248, 248, 250),
        qrOutlineColor = AndroidColor.argb(40, 255, 255, 255),
        qrCornerRadius = 12f,
        iconCornerRadius = 14f,
        iconRingColor = AndroidColor.argb(80, 255, 255, 255),
        bottomBarOverlay = AndroidColor.argb(168, 4, 6, 10),
        scanHintRes = CoreCommonR.string.song_share_scan_hint_midnight
    )

    ShareCardStyle.PAPER -> ShareCardTheme(
        style = style,
        songCornerRadius = 40f,
        lyricCornerRadius = 48f,
        wrappedCornerRadius = 40f,
        artworkCornerRadius = 30f,
        titleColor = AndroidColor.rgb(32, 27, 22),
        bodyColor = AndroidColor.rgb(74, 63, 53),
        mutedColor = AndroidColor.rgb(122, 108, 94),
        brandColor = AndroidColor.rgb(104, 91, 79),
        dividerColor = AndroidColor.argb(40, 46, 37, 29),
        qrSurfaceColor = AndroidColor.WHITE,
        qrOutlineColor = AndroidColor.argb(52, 46, 37, 29),
        qrCornerRadius = 14f,
        iconCornerRadius = 16f,
        iconRingColor = AndroidColor.argb(48, 46, 37, 29),
        bottomBarOverlay = AndroidColor.argb(226, 247, 242, 233),
        scanHintRes = CoreCommonR.string.song_share_scan_hint_paper
    )

    ShareCardStyle.SUNSET -> ShareCardTheme(
        style = style,
        songCornerRadius = 88f,
        lyricCornerRadius = 92f,
        wrappedCornerRadius = 88f,
        artworkCornerRadius = 54f,
        titleColor = AndroidColor.rgb(255, 250, 244),
        bodyColor = AndroidColor.argb(228, 255, 244, 234),
        mutedColor = AndroidColor.argb(168, 255, 232, 214),
        brandColor = AndroidColor.argb(214, 255, 240, 226),
        dividerColor = AndroidColor.argb(56, 255, 236, 216),
        qrSurfaceColor = AndroidColor.rgb(255, 251, 245),
        qrOutlineColor = AndroidColor.argb(48, 255, 236, 216),
        qrCornerRadius = 28f,
        iconCornerRadius = 18f,
        iconRingColor = AndroidColor.argb(84, 255, 240, 224),
        bottomBarOverlay = AndroidColor.argb(96, 76, 26, 28),
        scanHintRes = CoreCommonR.string.song_share_scan_hint_sunset
    )
}

internal fun shareCardFallbackColors(style: ShareCardStyle, seedColor: Int): IntArray = when (style) {
    ShareCardStyle.COVER -> intArrayOf(
        blendColor(seedColor, AndroidColor.WHITE, 0.22f),
        seedColor,
        blendColor(seedColor, AndroidColor.BLACK, 0.42f)
    )
    ShareCardStyle.MIDNIGHT -> intArrayOf(
        blendColor(seedColor, AndroidColor.rgb(20, 24, 34), 0.74f),
        blendColor(seedColor, AndroidColor.rgb(10, 12, 18), 0.88f),
        AndroidColor.rgb(4, 5, 8)
    )
    ShareCardStyle.PAPER -> intArrayOf(
        blendColor(seedColor, AndroidColor.rgb(250, 246, 238), 0.86f),
        blendColor(seedColor, AndroidColor.rgb(246, 240, 230), 0.9f),
        blendColor(seedColor, AndroidColor.rgb(238, 230, 217), 0.9f)
    )
    ShareCardStyle.SUNSET -> intArrayOf(
        blendColor(seedColor, AndroidColor.rgb(255, 170, 100), 0.45f),
        blendColor(seedColor, AndroidColor.rgb(190, 72, 52), 0.55f),
        blendColor(seedColor, AndroidColor.rgb(54, 18, 34), 0.72f)
    )
}

internal fun shareCardOverlayColors(style: ShareCardStyle): IntArray = when (style) {
    ShareCardStyle.COVER -> intArrayOf(
        AndroidColor.argb(58, 0, 0, 0),
        AndroidColor.argb(40, 0, 0, 0),
        AndroidColor.argb(150, 0, 0, 0),
        AndroidColor.argb(196, 0, 0, 0)
    )
    ShareCardStyle.MIDNIGHT -> intArrayOf(
        AndroidColor.argb(202, 10, 12, 18),
        AndroidColor.argb(218, 8, 10, 15),
        AndroidColor.argb(232, 6, 7, 11),
        AndroidColor.argb(242, 4, 5, 8)
    )
    ShareCardStyle.PAPER -> intArrayOf(
        AndroidColor.argb(204, 250, 246, 239),
        AndroidColor.argb(212, 248, 243, 235),
        AndroidColor.argb(224, 244, 238, 228),
        AndroidColor.argb(236, 238, 231, 219)
    )
    ShareCardStyle.SUNSET -> intArrayOf(
        AndroidColor.argb(44, 255, 198, 128),
        AndroidColor.argb(74, 255, 136, 78),
        AndroidColor.argb(140, 214, 74, 52),
        AndroidColor.argb(204, 58, 16, 40)
    )
}

/**
 * 读取用户选择的分享卡片样式；尚未初始化或读取失败时回退到默认封面氛围。
 */
internal suspend fun currentShareCardStyle(): ShareCardStyle {
    if (!AppContainer.isInitialized()) return ShareCardStyle.COVER
    return runCatching {
        AppContainer.settingsRepo.shareCardStyleFlow.first()
    }.getOrDefault(ShareCardStyle.COVER)
}
