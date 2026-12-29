package moe.ouom.neriplayer.platform.scrobble

/**
 * Scrobble 规则（批次 C3），对齐 Last.fm 官方口径：
 * - 曲目时长 > 30 秒才计；
 * - 实际收听达到时长一半或 4 分钟（取小者）才提交；
 * - Now Playing 在开始播放时发送，不计入历史。
 * ListenBrainz 沿用同一阈值，避免两边记录不一致。
 */
object ScrobblePolicy {
    const val MIN_TRACK_DURATION_MS: Long = 30_000L
    const val MAX_REQUIRED_LISTEN_MS: Long = 4 * 60_000L

    fun isEligible(durationMs: Long, artist: String, title: String): Boolean =
        durationMs > MIN_TRACK_DURATION_MS && artist.isNotBlank() && title.isNotBlank()

    fun requiredListenMs(durationMs: Long): Long =
        minOf(durationMs / 2, MAX_REQUIRED_LISTEN_MS)

    fun shouldScrobble(durationMs: Long, listenedMs: Long, artist: String, title: String): Boolean =
        isEligible(durationMs, artist, title) && listenedMs >= requiredListenMs(durationMs)
}

data class ScrobbleTrack(
    val artist: String,
    val title: String,
    val album: String = "",
    val durationMs: Long = 0L,
    /** 开始播放的 Unix 秒（Last.fm timestamp / ListenBrainz listened_at） */
    val startedAtEpochSec: Long
)

data class ScrobbleCredentials(
    val lastFmApiKey: String = "",
    val lastFmApiSecret: String = "",
    val lastFmSessionKey: String = "",
    val listenBrainzToken: String = ""
) {
    val lastFmReady: Boolean
        get() = lastFmApiKey.isNotBlank() && lastFmApiSecret.isNotBlank() &&
            lastFmSessionKey.isNotBlank()
    val listenBrainzReady: Boolean
        get() = listenBrainzToken.isNotBlank()
    val anyReady: Boolean get() = lastFmReady || listenBrainzReady
}
