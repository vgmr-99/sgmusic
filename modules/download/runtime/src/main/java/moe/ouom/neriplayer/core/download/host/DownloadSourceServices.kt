package moe.ouom.neriplayer.core.download.host

import moe.ouom.neriplayer.platform.bilibili.api.client.BiliClient
import moe.ouom.neriplayer.platform.lxsource.LxSourceRepository
import moe.ouom.neriplayer.platform.netease.api.client.NeteaseClient
import moe.ouom.neriplayer.platform.bilibili.playback.BiliPlaybackRepository
import moe.ouom.neriplayer.platform.youtube.repository.YouTubeMusicPlaybackRepository
import moe.ouom.neriplayer.platform.subsonic.repository.SubsonicRepository

interface DownloadSourceServices {
    val subsonicRepository: SubsonicRepository? get() = null
    val neteaseClient: NeteaseClient
    val biliClient: BiliClient
    val biliPlaybackRepository: BiliPlaybackRepository
    val youtubeMusicPlaybackRepository: YouTubeMusicPlaybackRepository
    val youtubeMusicDownloadPlaybackRepository: YouTubeMusicPlaybackRepository

    /**
     * LX 自定义源仓库。
     *
     * 播放链路对非 YouTube 的歌曲一律先试 LX，下载必须对齐：
     * QQ/酷狗/酷我/咪咕/汽水这些免登录搜索平台没有直连取流通道，
     * 网易云无权限的歌曲也需要换源，否则下载永远停在「平台暂未提供音源」。
     */
    val lxSourceRepository: LxSourceRepository? get() = null
}
