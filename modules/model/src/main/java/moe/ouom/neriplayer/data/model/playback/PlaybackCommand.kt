package moe.ouom.neriplayer.data.model.playback

import moe.ouom.neriplayer.data.model.SongItem

enum class PlaybackCommandSource {
    LOCAL,
    LOCAL_SAFETY,
    REMOTE_SYNC,
    /** 外部媒体控制（Android Auto / 蓝牙车机 MEDIA_BUTTON / 通知栏）。非本地手动操作，不触发仅针对 LOCAL 的 USB 切换、听歌房控权、大音量确认守卫，也不发跨端同步命令。 */
    MEDIA_SESSION
}

data class PlaybackCommand(
    val type: String,
    val source: PlaybackCommandSource,
    val timestampMs: Long = System.currentTimeMillis(),
    val queue: List<SongItem>? = null,
    val currentIndex: Int? = null,
    val positionMs: Long? = null,
    val shouldPlay: Boolean? = null,
    val repeatMode: Int? = null,
    val shuffleEnabled: Boolean? = null,
    val force: Boolean = false
)
