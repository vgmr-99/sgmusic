package moe.ouom.neriplayer.core.player.playback

import moe.ouom.neriplayer.common.logging.NPLogger
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.core.player.policy.audio.resolveSilenceSkipEnabled
import moe.ouom.neriplayer.core.player.policy.audio.shouldApplySilenceSkipChange

/**
 * 静音跳过的运行时状态。PlayerManager 本体已接近行数上限, 状态放在这里;
 * 设置值由生命周期层写入, 实际开关在主线程的进度 tick 里应用,
 * 这样切歌、直播与一起听状态变化都能被同一条路径重新评估。
 */
internal object SilenceSkipRuntimeState {
    @Volatile
    var enabled: Boolean = false

    @Volatile
    var applied: Boolean? = null
}

internal fun PlayerManager.applySilenceSkipIfNeeded(durationMs: Long) {
    val desired = resolveSilenceSkipEnabled(
        settingEnabled = SilenceSkipRuntimeState.enabled,
        isLive = player.isCurrentMediaItemLive,
        durationMs = maxOf(durationMs, _currentSongFlow.value?.durationMs ?: 0L),
        listenTogetherActive = isListenTogetherActive()
    )
    if (!shouldApplySilenceSkipChange(SilenceSkipRuntimeState.applied, desired)) return
    runCatching { player.skipSilenceEnabled = desired }
        .onSuccess {
            SilenceSkipRuntimeState.applied = desired
            NPLogger.d("NERI-PlayerManager", "silence skip applied: enabled=$desired")
        }
        .onFailure { error ->
            NPLogger.w("NERI-PlayerManager", "silence skip apply failed: enabled=$desired", error)
        }
}
