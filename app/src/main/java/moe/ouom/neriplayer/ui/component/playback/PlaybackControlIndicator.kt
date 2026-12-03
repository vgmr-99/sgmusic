package moe.ouom.neriplayer.ui.component.playback

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds
import moe.ouom.neriplayer.ui.theme.NeriMotion

private const val PLAYBACK_WAITING_VISUAL_DELAY_MS = 1_000L

internal enum class PlaybackControlVisualState {
    PLAY,
    PAUSE,
    RESTORE_VOLUME,
    WAITING
}

@Composable
internal fun PlaybackControlIndicator(
    isPlaying: Boolean,
    isPlaybackWaiting: Boolean,
    playContentDescription: String,
    pauseContentDescription: String,
    waitingContentDescription: String,
    modifier: Modifier = Modifier,
    isAudioRouteMuted: Boolean = false,
    restoreVolumeContentDescription: String = playContentDescription,
    color: Color = LocalContentColor.current,
    progressIndicatorSize: Dp = 24.dp,
    progressStrokeWidth: Dp = 2.5.dp,
    // 图标风格：默认 OUTLINED 保持所有现有调用点行为不变
    iconStyle: NowPlayingIconStyle = NowPlayingIconStyle.OUTLINED
) {
    val delayedPlaybackWaiting = rememberDelayedPlaybackWaiting(isPlaybackWaiting)
    val visualState = resolvePlaybackControlVisualState(
        isPlaying = isPlaying,
        isPlaybackWaiting = delayedPlaybackWaiting,
        isAudioRouteMuted = isAudioRouteMuted
    )
    val resolvedContentDescription = resolvePlaybackControlContentDescription(
        isPlaying = isPlaying,
        isPlaybackWaiting = delayedPlaybackWaiting,
        playContentDescription = playContentDescription,
        pauseContentDescription = pauseContentDescription,
        waitingContentDescription = waitingContentDescription,
        isAudioRouteMuted = isAudioRouteMuted,
        restoreVolumeContentDescription = restoreVolumeContentDescription
    )

    AnimatedContent(
        targetState = visualState,
        modifier = modifier,
        label = "playback_control_indicator",
        transitionSpec = {
            // 图标 pop：进入用带弹性的 iconPop，退出利落收场，接全局动效规范
            (scaleIn(NeriMotion.iconPop(), initialScale = 0.6f) + fadeIn(NeriMotion.snappy())) togetherWith
                (scaleOut(NeriMotion.snappy(), targetScale = 0.8f) + fadeOut(NeriMotion.snappy()))
        }
    ) { state ->
        when (state) {
            PlaybackControlVisualState.PLAY -> Icon(
                imageVector = resolvePlayIcon(iconStyle),
                contentDescription = resolvedContentDescription,
                tint = color
            )

            PlaybackControlVisualState.PAUSE -> Icon(
                imageVector = resolvePauseIcon(iconStyle),
                contentDescription = resolvedContentDescription,
                tint = color
            )

            PlaybackControlVisualState.RESTORE_VOLUME -> Icon(
                imageVector = Icons.AutoMirrored.Outlined.VolumeUp,
                contentDescription = resolvedContentDescription,
                tint = color
            )

            PlaybackControlVisualState.WAITING -> CircularProgressIndicator(
                modifier = Modifier
                    .size(progressIndicatorSize)
                    .semantics {
                        contentDescription = resolvedContentDescription
                        stateDescription = waitingContentDescription
                    },
                color = color,
                strokeWidth = progressStrokeWidth
            )
        }
    }
}

internal fun resolvePlaybackControlVisualState(
    isPlaying: Boolean,
    isPlaybackWaiting: Boolean,
    isAudioRouteMuted: Boolean
): PlaybackControlVisualState {
    return when {
        isAudioRouteMuted -> PlaybackControlVisualState.RESTORE_VOLUME
        isPlaybackWaiting -> PlaybackControlVisualState.WAITING
        isPlaying -> PlaybackControlVisualState.PAUSE
        else -> PlaybackControlVisualState.PLAY
    }
}

@Composable
internal fun rememberDelayedPlaybackWaiting(
    isPlaybackWaiting: Boolean,
    delayMillis: Long = PLAYBACK_WAITING_VISUAL_DELAY_MS
): Boolean {
    var showWaiting by remember { mutableStateOf(false) }

    LaunchedEffect(isPlaybackWaiting, delayMillis) {
        if (!isPlaybackWaiting) {
            showWaiting = false
            return@LaunchedEffect
        }

        // 短缓冲先别闪等待圈，超过 1 秒再显示会更稳
        showWaiting = false
        delay(delayMillis.milliseconds)
        showWaiting = true
    }

    return showWaiting
}

internal fun resolvePlaybackControlContentDescription(
    isPlaying: Boolean,
    isPlaybackWaiting: Boolean,
    playContentDescription: String,
    pauseContentDescription: String,
    waitingContentDescription: String,
    isAudioRouteMuted: Boolean = false,
    restoreVolumeContentDescription: String = playContentDescription
): String {
    return when {
        isAudioRouteMuted -> restoreVolumeContentDescription
        isPlaybackWaiting -> waitingContentDescription
        isPlaying -> pauseContentDescription
        else -> playContentDescription
    }
}

internal fun resolvePlaybackWaiting(
    playbackRequested: Boolean,
    isPlaying: Boolean,
    usbPlaybackPreparing: Boolean
): Boolean {
    return playbackRequested && (!isPlaying || usbPlaybackPreparing)
}

/** 按图标风格解析播放键图标；OUTLINED 与改动前完全一致。 */
internal fun resolvePlayIcon(style: NowPlayingIconStyle): ImageVector =
    if (style == NowPlayingIconStyle.FILLED) Icons.Filled.PlayArrow else Icons.Outlined.PlayArrow

/** 按图标风格解析暂停键图标；OUTLINED 与改动前完全一致。 */
internal fun resolvePauseIcon(style: NowPlayingIconStyle): ImageVector =
    if (style == NowPlayingIconStyle.FILLED) Icons.Filled.Pause else Icons.Outlined.Pause
