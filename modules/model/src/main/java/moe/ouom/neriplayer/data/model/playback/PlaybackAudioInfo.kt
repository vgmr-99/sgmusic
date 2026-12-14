package moe.ouom.neriplayer.data.model.playback

import java.util.Locale

enum class PlaybackAudioSource {
    LOCAL,
    NETEASE,
    BILIBILI,
    YOUTUBE_MUSIC,
    SUBSONIC,
    LX,
    /** QQ/酷狗/酷我账号直连（登录 cookie 取流），失败回退 LX */
    ACCOUNT_DIRECT
}

data class PlaybackQualityOption(
    val key: String,
    val label: String,
    /** 档位补充说明，如文件大小「9.98MB」；无数据时留空。 */
    val detail: String? = null
)

data class PlaybackAudioInfo(
    val source: PlaybackAudioSource,
    val isNeteaseLocalFallback: Boolean = false,
    val qualityKey: String? = null,
    val qualityLabel: String? = null,
    val qualityOptions: List<PlaybackQualityOption> = emptyList(),
    val codecLabel: String? = null,
    val mimeType: String? = null,
    val bitrateKbps: Int? = null,
    val sampleRateHz: Int? = null,
    val bitDepth: Int? = null,
    val channelCount: Int? = null
) {
    val specLabel: String?
        get() = buildPlaybackSpecLabel(
            sampleRateHz = sampleRateHz,
            bitDepth = bitDepth,
            bitrateKbps = bitrateKbps
        )
}

fun buildPlaybackSpecLabel(
    sampleRateHz: Int?,
    bitDepth: Int?,
    bitrateKbps: Int?
): String? {
    val parts = mutableListOf<String>()
    sampleRateHz?.takeIf { it > 0 }?.let { parts += formatPlaybackSampleRate(it) }
    bitDepth?.takeIf { it > 0 }?.let { parts += "$it bit" }
    bitrateKbps?.takeIf { it > 0 }?.let { parts += "$it kbps" }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(separator = " | ")
}

fun formatPlaybackSampleRate(sampleRateHz: Int): String {
    if (sampleRateHz <= 0) return "0 Hz"
    if (sampleRateHz < 1000) return "$sampleRateHz Hz"
    val sampleRateKhz = sampleRateHz / 1000.0
    return if (sampleRateHz % 1000 == 0) {
        String.format(Locale.US, "%.0f kHz", sampleRateKhz)
    } else {
        String.format(Locale.US, "%.1f kHz", sampleRateKhz)
    }
}

fun deriveCodecLabel(mimeType: String?): String? {
    val normalizedMimeType = mimeType
        ?.substringBefore(';')
        ?.trim()
        ?.lowercase(Locale.US)
        ?.takeIf { it.isNotBlank() }
        ?: return null

    return when (normalizedMimeType) {
        "audio/flac" -> "FLAC"
        "audio/ac3" -> "AC-3"
        "audio/eac3",
        "audio/e-ac-3" -> "E-AC-3"
        "audio/eac3-joc" -> "E-AC-3 JOC"
        "audio/true-hd" -> "TRUEHD"
        "audio/vnd.dts" -> "DTS"
        "audio/vnd.dts.hd" -> "DTS-HD"
        "audio/vorbis" -> "VORBIS"
        "audio/mp4",
        "audio/m4a",
        "audio/aac" -> "AAC"
        "audio/mpeg",
        "audio/mp3" -> "MP3"
        "audio/webm" -> "OPUS"
        "application/vnd.apple.mpegurl",
        "application/x-mpegurl",
        "audio/mpegurl" -> "HLS"
        else -> normalizedMimeType.substringAfter('/', missingDelimiterValue = normalizedMimeType)
            .ifBlank { normalizedMimeType }
            .uppercase(Locale.US)
    }
}

fun estimateBitrateKbps(
    contentLength: Long?,
    durationMs: Long?
): Int? {
    if (contentLength == null || contentLength <= 0L) return null
    if (durationMs == null || durationMs <= 0L) return null
    return ((contentLength * 8L) / durationMs)
        .toInt()
        .takeIf { it > 0 }
}

data class PreferredQualityKeys(
    val netease: String = "exhigh",
    val youtube: String = "very_high",
    val bili: String = "high",
    val lx: String = "320k"
)

fun PreferredQualityKeys.forSource(source: PlaybackAudioSource): String? {
    return when (source) {
        PlaybackAudioSource.NETEASE -> netease
        PlaybackAudioSource.YOUTUBE_MUSIC -> youtube
        PlaybackAudioSource.BILIBILI -> bili
        PlaybackAudioSource.LX -> lx
        // 账号直连的音质由各平台接口决定，复用 LX 偏好做上限参考
        PlaybackAudioSource.ACCOUNT_DIRECT -> lx
        PlaybackAudioSource.LOCAL, PlaybackAudioSource.SUBSONIC -> null
    }
}
