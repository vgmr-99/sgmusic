package moe.ouom.neriplayer.ui

import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.core.player.audio.reactive.AudioReactive
import moe.ouom.neriplayer.data.model.settings.appearance.NeriMotionPreset
import moe.ouom.neriplayer.data.model.settings.appearance.UiStyle
import moe.ouom.neriplayer.data.settings.AutoSettingsSchema
import moe.ouom.neriplayer.data.settings.SettingsRepository
import moe.ouom.neriplayer.ui.animation.SharedCoverFlightState
import moe.ouom.neriplayer.ui.theme.NeriMotionStyle

internal data class AppStylePreferences(
    val uiStyle: UiStyle,
    val liquidGlassEnabled: Boolean,
    val predictiveBackPreviewEnabled: Boolean
)

internal data class NowPlayingBackgroundMode(val dynamic: Boolean, val audioReactive: Boolean)

internal fun resolveNowPlayingBackgroundMode(
    dynamicRequested: Boolean,
    coverBlurEnabled: Boolean,
    audioReactiveRequested: Boolean
): NowPlayingBackgroundMode {
    val dynamic = dynamicRequested && !coverBlurEnabled
    return NowPlayingBackgroundMode(dynamic, audioReactiveRequested && dynamic)
}

@Composable
internal fun rememberAppStylePreferences(
    repo: SettingsRepository,
    initialUiStyle: UiStyle
): AppStylePreferences {
    val uiStyle by repo.uiStyleFlow.collectAsStateWithLifecycle(initialValue = initialUiStyle)
    val liquidGlassEnabled by repo.liquidGlassEnabledFlow.collectAsStateWithLifecycle(initialValue = true)
    val predictiveBackPreviewEnabled by repo.predictiveBackPreviewEnabledFlow
        .collectAsStateWithLifecycle(
            initialValue = AutoSettingsSchema.motion.predictiveBackPreviewEnabled.defaultValue
        )
    val uiMotionEnabled by repo.uiMotionEnabledFlow.collectAsStateWithLifecycle(initialValue = true)
    val uiMotionSpeed by repo.uiMotionSpeedFlow.collectAsStateWithLifecycle(initialValue = 1f)
    val uiMotionPreset by repo.uiMotionPresetFlow
        .collectAsStateWithLifecycle(initialValue = NeriMotionPreset.Balanced)
    SideEffect {
        NeriMotionStyle.clean = uiStyle == UiStyle.Clean
        NeriMotionStyle.userMotionEnabled = uiMotionEnabled
        NeriMotionStyle.userMotionSpeed = uiMotionSpeed
        NeriMotionStyle.motionPreset = uiMotionPreset
    }
    return AppStylePreferences(
        uiStyle, liquidGlassEnabled, predictiveBackPreviewEnabled
    )
}

private const val BackdropRecedeScale = 0.06f
private val BackdropRecedeCorner = 28.dp

internal fun Modifier.drawNowPlayingUnderlay(
    flight: SharedCoverFlightState,
    playbackVisible: () -> Boolean,
    backProgress: () -> Float
): Modifier = drawWithContent {
    // 完整遮挡才省去下层绘制，任何露底或交接阶段都沿用原画面
    val completelyCovered = playbackVisible() &&
        backProgress() == 0f &&
        flight.dragOpenProgress == null &&
        !flight.linked &&
        flight.nowPlayingMorphProgressState?.value == 1f
    if (!completelyCovered) drawContent()
}

/** 手机播放页展开时让底层界面适当后退 */
internal fun Modifier.nowPlayingBackdropRecede(flight: SharedCoverFlightState): Modifier =
    graphicsLayer {
        val progress = flight.nowPlayingMorphProgress.coerceIn(0f, 1f)
        // fully open the page covers everything, so the scaffold can stay untransformed
        if (progress <= 0.001f || progress >= 0.999f) return@graphicsLayer
        val scale = 1f - BackdropRecedeScale * progress
        scaleX = scale
        scaleY = scale
        shape = RoundedCornerShape(BackdropRecedeCorner * progress)
        clip = true
    }

/** 床头样式窗口状态：常亮与锁屏显示都只在床头/床头磁贴样式且播放页打开时生效。 */
internal data class BedsideWindowState(val keepAwake: Boolean, val showWhenLocked: Boolean)

internal fun resolveBedsideWindowState(
    showNowPlaying: Boolean,
    lifecycleResumed: Boolean,
    bedsideStyle: Boolean,
    bedsideKeepAwake: Boolean,
    bedsideShowWhenLocked: Boolean
): BedsideWindowState = BedsideWindowState(
    // 常亮只在前台时加标记，退后台由系统接管
    keepAwake = showNowPlaying && lifecycleResumed && bedsideStyle && bedsideKeepAwake,
    // 锁屏显示不能要求 resumed：锁屏瞬间生命周期会暂停，要求 resumed 会把自己关掉
    showWhenLocked = showNowPlaying && bedsideStyle && bedsideShowWhenLocked
)

/** Window and player side effects that follow the Now Playing overlay visibility. */
@Composable
internal fun NowPlayingPresentationEffects(
    showNowPlaying: Boolean,
    lifecycleResumed: Boolean,
    audioReactiveEnabled: Boolean,
    keepScreenOn: Boolean,
    bedsideStyle: Boolean = false,
    bedsideKeepAwake: Boolean = false,
    bedsideShowWhenLocked: Boolean = false
) {
    DisposableEffect(showNowPlaying, audioReactiveEnabled, lifecycleResumed) {
        AudioReactive.enabled = showNowPlaying && audioReactiveEnabled && lifecycleResumed
        onDispose { AudioReactive.enabled = false }
    }

    DisposableEffect(showNowPlaying, lifecycleResumed) {
        PlayerManager.updateInteractiveNowPlayingVisible(showNowPlaying && lifecycleResumed)
        onDispose { PlayerManager.updateInteractiveNowPlayingVisible(false) }
    }

    val bedside = resolveBedsideWindowState(
        showNowPlaying, lifecycleResumed, bedsideStyle, bedsideKeepAwake, bedsideShowWhenLocked
    )
    NowPlayingKeepScreenOnEffect(showNowPlaying, lifecycleResumed, keepScreenOn || bedside.keepAwake)
    BedsideShowWhenLockedEffect(bedside.showWhenLocked)
}

/**
 * 床头锁屏显示：开启时 Activity 可在锁屏上显示并点亮屏幕，关闭/离开时恢复。
 * 只改当前 Activity 的窗口状态，不写 Manifest，默认关。
 */
@Composable
internal fun BedsideShowWhenLockedEffect(showWhenLocked: Boolean) {
    val activity = LocalActivity.current
    DisposableEffect(activity, showWhenLocked) {
        if (showWhenLocked && activity != null) {
            applyShowWhenLocked(activity, true)
            onDispose { applyShowWhenLocked(activity, false) }
        } else {
            onDispose { }
        }
    }
}

@Suppress("DEPRECATION")
private fun applyShowWhenLocked(activity: android.app.Activity, enabled: Boolean) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
        activity.setShowWhenLocked(enabled)
        activity.setTurnScreenOn(enabled)
    } else if (enabled) {
        activity.window?.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )
    } else {
        activity.window?.clearFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )
    }
}

@Composable
internal fun NowPlayingKeepScreenOnEffect(
    showNowPlaying: Boolean,
    lifecycleResumed: Boolean,
    keepScreenOn: Boolean
) {
    val activity = LocalActivity.current
    DisposableEffect(activity, showNowPlaying, keepScreenOn, lifecycleResumed) {
        val window = activity?.window
        val keepScreenOnFlag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        val shouldKeepScreenOn = showNowPlaying && keepScreenOn && lifecycleResumed
        val wasKeepScreenOn = window?.attributes?.flags?.and(keepScreenOnFlag) == keepScreenOnFlag
        if (shouldKeepScreenOn) {
            window?.addFlags(keepScreenOnFlag)
        }
        onDispose {
            if (shouldKeepScreenOn && !wasKeepScreenOn) {
                window?.clearFlags(keepScreenOnFlag)
            }
        }
    }
}
