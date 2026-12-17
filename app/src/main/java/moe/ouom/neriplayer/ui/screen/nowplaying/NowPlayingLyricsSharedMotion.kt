@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package moe.ouom.neriplayer.ui.screen.nowplaying

import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.geometry.Rect
import moe.ouom.neriplayer.ui.theme.NeriMotion

internal enum class NowPlayingLyricsSharedTransitionElement(
    val key: String
) {
    BACK("btn_back"),
    COVER("cover_image"),
    ARTIST("song_artist"),
    PROGRESS("progress_bar"),
    PREVIOUS("player_previous"),
    PLAY("play_button"),
    NEXT("player_next")
}

/**
 * 播放页 ↔ 歌词页的统一弹簧：封面飞行、共享元素、页面透明度共用同一条曲线，
 * 所有元素同时起、同时落。
 *
 * 曲线取项目动效令牌里的 Smooth 档（刚度 380 / 阻尼 0.88），接近临界阻尼，
 * 落位没有可见回弹。
 */
internal fun <T : Any> nowPlayingUnifiedSpring(visibilityThreshold: T? = null): FiniteAnimationSpec<T> =
    spring(
        dampingRatio = NeriMotion.SmoothDamping,
        stiffness = NeriMotion.SmoothStiffness,
        visibilityThreshold = visibilityThreshold
    )

/** 共享元素的包围盒动画也走统一弹簧 */
internal val NowPlayingUnifiedBoundsTransform = BoundsTransform { _, _ ->
    nowPlayingUnifiedSpring(Rect.VisibilityThreshold)
}

private val OrdinaryLyricsEnterTransition = fadeIn(animationSpec = nowPlayingUnifiedSpring())
private val OrdinaryLyricsExitTransition = fadeOut(animationSpec = nowPlayingUnifiedSpring())
private val OrdinaryLyricsSizeTransform = SizeTransform()

internal val LocalNowPlayingLyricsBoundsTransform = compositionLocalOf {
    NowPlayingUnifiedBoundsTransform
}
internal val LocalNowPlayingLyricsEnterTransition = compositionLocalOf {
    OrdinaryLyricsEnterTransition
}
internal val LocalNowPlayingLyricsExitTransition = compositionLocalOf {
    OrdinaryLyricsExitTransition
}

// 预览直接定位普通切页的 spring 时间线，松手后继续同一条曲线
private val PredictiveLyricsBoundsTransform = NowPlayingUnifiedBoundsTransform
private val PredictiveLyricsEnterTransition = OrdinaryLyricsEnterTransition
private val PredictiveLyricsExitTransition = OrdinaryLyricsExitTransition
private val PredictiveLyricsSizeTransform = OrdinaryLyricsSizeTransform

@Composable
internal fun NowPlayingLyricsSharedMotion(previewActive: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalNowPlayingLyricsBoundsTransform provides nowPlayingLyricsBoundsTransform(previewActive),
        LocalNowPlayingLyricsEnterTransition provides nowPlayingLyricsEnterTransition(previewActive),
        LocalNowPlayingLyricsExitTransition provides nowPlayingLyricsExitTransition(previewActive),
        content = content
    )
}

private fun nowPlayingLyricsBoundsTransform(previewActive: Boolean): BoundsTransform =
    if (previewActive) PredictiveLyricsBoundsTransform else NowPlayingUnifiedBoundsTransform

private fun nowPlayingLyricsEnterTransition(previewActive: Boolean): EnterTransition =
    if (previewActive) PredictiveLyricsEnterTransition else OrdinaryLyricsEnterTransition

private fun nowPlayingLyricsExitTransition(previewActive: Boolean): ExitTransition =
    if (previewActive) PredictiveLyricsExitTransition else OrdinaryLyricsExitTransition

internal fun nowPlayingLyricsSizeTransform(previewActive: Boolean): SizeTransform =
    if (previewActive) PredictiveLyricsSizeTransform else OrdinaryLyricsSizeTransform
