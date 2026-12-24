package moe.ouom.neriplayer.core.player.audio.output

import moe.ouom.neriplayer.core.player.runtime.quality.PlaybackQualityPort

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.core.player.host.settingsRepo
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.data.model.playback.PlaybackAudioSource
import moe.ouom.neriplayer.data.model.SongItem

internal object PlayerManagerPlaybackQualityPort : PlaybackQualityPort {
    override fun currentAudioSource(): PlaybackAudioSource? =
        PlayerManager.currentPlaybackAudioInfoFlow.value?.source

    override suspend fun persistPreferredQuality(source: PlaybackAudioSource, key: String) {
        if (source == PlaybackAudioSource.LOCAL || source == PlaybackAudioSource.SUBSONIC) return
        val writer = writerFor(source) ?: return
        // LX 与账号直连在解析时读的是 PlayerManager.lxSourceQuality 字段，
        // 该字段平时靠设置 Flow 回收器异步刷新；先同步回写，既保证紧接着的
        // 重解析读到新档位，也让回收器比较时不会误判成一次新变更而重复刷新。
        if (source == PlaybackAudioSource.LX || source == PlaybackAudioSource.ACCOUNT_DIRECT) {
            PlayerManager.lxSourceQuality = key
        }
        writer(key)
    }

    private fun writerFor(source: PlaybackAudioSource): (suspend (String) -> Unit)? {
        val repository = settingsRepo
        val writers: Map<PlaybackAudioSource, suspend (String) -> Unit> = mapOf(
            PlaybackAudioSource.NETEASE to repository::setAudioQuality,
            PlaybackAudioSource.BILIBILI to repository::setBiliAudioQuality,
            PlaybackAudioSource.YOUTUBE_MUSIC to repository::setYouTubeAudioQuality,
            // LX 自定义源也要能持久化音质偏好，否则播放页点音质会因缺 key 崩溃
            PlaybackAudioSource.LX to repository::setLxSourceQuality,
            // 账号直连与 LX 共享音质偏好槽位（与 PreferredQualityKeys.forSource 一致）
            PlaybackAudioSource.ACCOUNT_DIRECT to repository::setLxSourceQuality
        )
        // 不再用 getValue：任何尚未接入的新音源都应安全地忽略，而不是抛
        // NoSuchElementException 把切换音质变成闪退。
        return writers[source]
    }

    override suspend fun refreshCurrentSong(source: PlaybackAudioSource, reason: String) {
        withContext(Dispatchers.Main) {
            val manager = PlayerManager
            if (currentRefreshSongIfSource(source) == null) return@withContext
            val positionMs = manager.player.currentPosition.coerceAtLeast(0L)
            manager.refreshCurrentSongUrl(
                resumePositionMs = positionMs,
                allowFallback = true,
                reason = reason,
                bypassCooldown = true,
                fallbackSeekPositionMs = positionMs,
                // USB 重配置保留的恢复意图不能让音质刷新提前恢复播放
                resumePlaybackAfterRefresh = manager.player.playWhenReady || manager.player.isPlaying,
                resumedPlaybackCommandSource = manager.activePlaybackCommandSource
            )
        }
    }

    private fun currentRefreshSongIfSource(source: PlaybackAudioSource): SongItem? {
        val active = currentAudioSource() ?: return null
        // LX 与账号直连共享同一音质偏好槽位，任一边改音质都要刷新当前这首
        val sameSlot = active == source ||
            (source == PlaybackAudioSource.LX && active == PlaybackAudioSource.ACCOUNT_DIRECT) ||
            (source == PlaybackAudioSource.ACCOUNT_DIRECT && active == PlaybackAudioSource.LX)
        return if (sameSlot) currentRemoteSong() else null
    }

    private fun currentRemoteSong(): SongItem? {
        val song = PlayerManager.currentSongFlow.value ?: return null
        return remoteSongOrNull(song)
    }

    private fun remoteSongOrNull(song: SongItem): SongItem? =
        if (PlayerManager.isLocalSong(song)) null else song
}
