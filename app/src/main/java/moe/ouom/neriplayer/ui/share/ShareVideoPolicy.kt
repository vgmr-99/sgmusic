package moe.ouom.neriplayer.ui.share

/**
 * 分享视频参数策略（批次 C4）：封面+歌词动画 MP4。
 * 音频片段只取用户本地文件（不下载在线流、不碰 DRM/会员内容），
 * 且只在源文件是 MediaMuxer 可直接封装的 AAC 时复制音轨，否则生成无声视频。
 */
object ShareVideoPolicy {
    const val WIDTH: Int = 720
    const val HEIGHT: Int = 1280
    const val FRAME_RATE: Int = 30
    const val DURATION_MS: Long = 10_000L
    const val BIT_RATE: Int = 2_500_000

    /** 音频片段起点：取歌曲三分之一处（通常已进副歌），短歌从头。 */
    fun clipStartMs(durationMs: Long): Long {
        if (durationMs <= DURATION_MS) return 0L
        return (durationMs / 3).coerceAtMost(durationMs - DURATION_MS)
    }

    fun frameCount(): Int = (DURATION_MS * FRAME_RATE / 1000).toInt()

    /** 只有 AAC 音轨能被 MediaMuxer 直接封装进 MP4。 */
    fun canMuxAudioMime(mime: String?): Boolean =
        mime.equals("audio/mp4a-latm", ignoreCase = true)

    /** 歌词行截断到适合竖屏一行的长度。 */
    fun displayLyricLine(raw: String?): String {
        val line = raw?.trim().orEmpty()
        return if (line.length <= 42) line else line.take(41) + "…"
    }
}
