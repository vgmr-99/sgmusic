package moe.ouom.neriplayer.core.player.crossmix

import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import moe.ouom.neriplayer.common.logging.NPLogger
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.core.player.policy.crossmix.CrossmixPolicy
import moe.ouom.neriplayer.data.model.SongItem

/** Crossmix 设置的运行时快照，由设置流收集后写入（见 lifecycle 接线）。 */
object CrossmixRuntimeState {
    @Volatile var enabled: Boolean = false
    @Volatile var overlapMs: Long = CrossmixPolicy.DEFAULT_OVERLAP_MS
}

/**
 * Crossmix DJ 过渡（批次 C2）：副播放器在当前曲尾部提前起下一首，
 * 等功率交叉增益真实重叠；主播放器正常切歌后 seek 对齐副播放器进度再交接。
 *
 * 可行性边界（盲改约束下选的最稳方案）：
 * - 只对顺序播放生效（随机/单曲循环不混），下一首地址必须已可得：
 *   本地文件、直链 streamUrl、或已预取到 URL 缓存的在线曲目；
 *   地址还没解析出来的不强行解析，避免尾部卡顿。
 * - 交接不是采样级无缝：主播放器加载下一首后 seek 到副播放器位置，
 *   可能有极短的双声/缓冲，靠缓存预热把间隙压到最小。
 * - 暂停、回拖、切歌都会取消重叠并恢复主播放器音量。
 */
internal object CrossmixController {

    private var secondaryPlayer: ExoPlayer? = null
    private var rampJob: Job? = null
    private var activeFromKey: String? = null
    private var activeToKey: String? = null
    private var baseVolume: Float = 1f
    private var handedOff: Boolean = false

    private fun songKey(song: SongItem?): String =
        song?.let { "${it.id}:${it.name}:${it.artist}" }.orEmpty()

    /** 由进度 tick 驱动；所有判断都走 [CrossmixPolicy] 纯逻辑。 */
    fun onProgressTick(positionMs: Long, durationMs: Long) {
        val pm = PlayerManager
        if (!pm.isPlayerInitializedForCrossmix()) return
        val currentKey = songKey(pm._currentSongFlow.value)

        if (activeFromKey != null) {
            when {
                // 已切到下一首：等主播放器 READY 后 seek 对齐并交接
                currentKey == activeToKey && !handedOff -> tryHandoff(positionMs)
                // 用户跳到了别的歌 / 回拖到重叠窗之前：取消
                currentKey != activeFromKey && currentKey != activeToKey -> cancel("song_changed")
                currentKey == activeFromKey &&
                    positionMs < durationMs - CrossmixPolicy.normalizeOverlapMs(
                        CrossmixRuntimeState.overlapMs
                    ) - 2_000L -> cancel("seek_back")
                !pm.player.isPlaying && !pm.player.playWhenReady -> cancel("paused")
            }
            return
        }

        val nextSong = resolveNextSong(pm) ?: return
        val shouldStart = CrossmixPolicy.shouldStartOverlap(
            enabled = CrossmixRuntimeState.enabled,
            positionMs = positionMs,
            durationMs = durationMs,
            overlapMs = CrossmixRuntimeState.overlapMs,
            hasNextTrack = true,
            shuffleEnabled = pm.player.shuffleModeEnabled,
            repeatOne = pm.repeatModeSetting == Player.REPEAT_MODE_ONE
        )
        if (!shouldStart) return
        val nextUrl = resolveNextUrl(pm, nextSong) ?: return
        startOverlap(pm, currentKey, songKey(nextSong), nextUrl, durationMs - positionMs)
    }

    private fun resolveNextSong(pm: PlayerManager): SongItem? {
        val nextIndex = when {
            pm.currentIndex + 1 in pm.currentPlaylist.indices -> pm.currentIndex + 1
            pm.repeatModeSetting == Player.REPEAT_MODE_ALL && pm.currentPlaylist.size > 1 -> 0
            else -> return null
        }
        return pm.currentPlaylist.getOrNull(nextIndex)
    }

    private fun resolveNextUrl(pm: PlayerManager, nextSong: SongItem): String? {
        nextSong.mediaUri?.takeIf { it.isNotBlank() }?.let { return it }
        nextSong.localFilePath?.takeIf { it.isNotBlank() }?.let { path ->
            return if (path.startsWith("/")) "file://$path" else path
        }
        nextSong.streamUrl?.takeIf { pm.isDirectStreamUrl(it) }?.let { return it }
        val cacheKey = runCatching { pm.computeCacheKey(nextSong) }.getOrNull() ?: return null
        return pm.genericUrlPrefetchCache
            .peek(cacheKey, SystemClock.elapsedRealtime())?.url
    }

    private fun startOverlap(
        pm: PlayerManager,
        fromKey: String,
        toKey: String,
        nextUrl: String,
        remainingMs: Long
    ) {
        runCatching {
            val secondary = secondaryPlayer ?: ExoPlayer.Builder(pm.application).build()
                .also { secondaryPlayer = it }
            baseVolume = pm.player.volume.coerceIn(0f, 1f)
            secondary.volume = 0f
            secondary.setMediaItem(MediaItem.fromUri(nextUrl))
            secondary.prepare()
            secondary.playWhenReady = true
            activeFromKey = fromKey
            activeToKey = toKey
            handedOff = false
            NPLogger.d("NERI-Crossmix", "overlap started remainingMs=$remainingMs")
            rampJob?.cancel()
            rampJob = pm.mainScope.launch {
                val totalMs = remainingMs.coerceAtLeast(500L)
                var elapsedMs = 0L
                while (isActive && elapsedMs < totalMs) {
                    delay(STEP_MS)
                    elapsedMs += STEP_MS
                    if (activeFromKey == null) return@launch
                    val progress = (elapsedMs.toFloat() / totalMs).coerceIn(0f, 1f)
                    pm.player.volume = baseVolume * CrossmixPolicy.outgoingGain(progress)
                    secondaryPlayer?.volume =
                        baseVolume * CrossmixPolicy.incomingGain(progress)
                }
            }
        }.onFailure { error ->
            NPLogger.w("NERI-Crossmix", "overlap start failed", error)
            cancel("start_failed")
        }
    }

    private fun tryHandoff(mainPositionMs: Long) {
        val pm = PlayerManager
        val secondary = secondaryPlayer ?: run { cancel("no_secondary"); return }
        if (pm.player.playbackState != Player.STATE_READY) return
        val secondaryPositionMs = runCatching { secondary.currentPosition }.getOrDefault(0L)
        if (secondaryPositionMs > 500L && mainPositionMs < secondaryPositionMs - 500L) {
            runCatching { pm.player.seekTo(secondaryPositionMs) }
        }
        handedOff = true
        NPLogger.d("NERI-Crossmix", "handoff at secondaryPositionMs=$secondaryPositionMs")
        cancel("handed_off")
    }

    fun cancel(reason: String) {
        if (activeFromKey == null && rampJob == null) return
        rampJob?.cancel()
        rampJob = null
        runCatching {
            secondaryPlayer?.stop()
            secondaryPlayer?.clearMediaItems()
        }
        runCatching { PlayerManager.player.volume = baseVolume }
        activeFromKey = null
        activeToKey = null
        handedOff = false
        NPLogger.d("NERI-Crossmix", "overlap cancelled: $reason")
    }

    private const val STEP_MS: Long = 100L
}

/** PlayerManager.player 是 lateinit，跨文件判断初始化状态。 */
internal fun PlayerManager.isPlayerInitializedForCrossmix(): Boolean =
    runCatching { player.playbackState; true }.getOrDefault(false)
