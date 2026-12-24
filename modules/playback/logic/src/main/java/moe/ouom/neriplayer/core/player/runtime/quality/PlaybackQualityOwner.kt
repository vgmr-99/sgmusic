package moe.ouom.neriplayer.core.player.runtime.quality

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import moe.ouom.neriplayer.data.model.playback.PlaybackAudioSource
import moe.ouom.neriplayer.data.model.playback.PreferredQualityKeys
import moe.ouom.neriplayer.data.model.playback.forSource

interface PlaybackQualityPort {
    fun currentAudioSource(): PlaybackAudioSource?
    suspend fun persistPreferredQuality(source: PlaybackAudioSource, key: String)
    suspend fun refreshCurrentSong(source: PlaybackAudioSource, reason: String)
}

class PlaybackQualityOwner(
    private var scope: CoroutineScope,
    private val port: PlaybackQualityPort
) {
    private val mutablePreferredKeys = MutableStateFlow(PreferredQualityKeys())
    val preferredKeys: StateFlow<PreferredQualityKeys> = mutablePreferredKeys
    private val refreshJobs = mutableMapOf<PlaybackAudioSource, Job>()

    val neteasePreferredQuality: String get() = mutablePreferredKeys.value.netease
    val youtubePreferredQuality: String get() = mutablePreferredKeys.value.youtube
    val biliPreferredQuality: String get() = mutablePreferredKeys.value.bili
    val lxPreferredQuality: String get() = mutablePreferredKeys.value.lx

    fun rebindScope(scope: CoroutineScope) {
        refreshJobs.values.forEach { it.cancel() }
        refreshJobs.clear()
        this.scope = scope
    }

    fun setPreferredQuality(source: PlaybackAudioSource, key: String) {
        val current = mutablePreferredKeys.value
        mutablePreferredKeys.value = when (source) {
            PlaybackAudioSource.NETEASE -> current.copy(netease = key)
            PlaybackAudioSource.YOUTUBE_MUSIC -> current.copy(youtube = key)
            PlaybackAudioSource.BILIBILI -> current.copy(bili = key)
            PlaybackAudioSource.LX -> current.copy(lx = key)
            // 账号直连与 LX 共享偏好槽位（音质档位语义一致）
            PlaybackAudioSource.ACCOUNT_DIRECT -> current.copy(lx = key)
            PlaybackAudioSource.LOCAL, PlaybackAudioSource.SUBSONIC -> current
        }
    }

    fun changeCurrentPlaybackQuality(optionKey: String) {
        val key = optionKey.trim().lowercase()
        if (key.isBlank()) return
        val source = port.currentAudioSource() ?: return
        if (source == PlaybackAudioSource.LOCAL || source == PlaybackAudioSource.SUBSONIC) return
        if (key == mutablePreferredKeys.value.forSource(source)) return
        // 立即更新内存态：否则弹窗回退选中项永远显示默认值（LX 默认 320k），
        // 且重复点同一档会被上面的守卫直接吞掉，看着像"点了没反应"。
        setPreferredQuality(source, key)
        // 关键：选档后必须自己触发一次当前歌曲重解析。
        // 不能指望设置仓库 Flow 回收器：它在比较 previousQuality 时读到的
        // 已经是 setPreferredQuality 提前改写后的新值，previous == q，
        // 刷新被静默吞掉，当前这首就一直停在旧档位（"换音质切不过去"）。
        refreshJobs.remove(source)?.cancel()
        refreshJobs[source] = scope.launch {
            port.persistPreferredQuality(source, key)
            port.refreshCurrentSong(source, "quality_changed:$key")
        }
    }

    fun scheduleRefresh(source: PlaybackAudioSource, reason: String) {
        if (source == PlaybackAudioSource.LOCAL || source == PlaybackAudioSource.SUBSONIC) return
        refreshJobs.remove(source)?.cancel()
        refreshJobs[source] = scope.launch { port.refreshCurrentSong(source, reason) }
    }
}
