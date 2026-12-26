package moe.ouom.neriplayer.core.player.download.source

import moe.ouom.neriplayer.core.download.host.DownloadHosts
import moe.ouom.neriplayer.data.identity.identity

import moe.ouom.neriplayer.core.player.download.AudioDownloadManager
import moe.ouom.neriplayer.core.player.download.transfer.AudioDownloadTransferPolicy
import androidx.core.net.toUri
import kotlinx.coroutines.withTimeoutOrNull
import moe.ouom.neriplayer.platform.bilibili.playback.resolver.resolveBiliSong
import moe.ouom.neriplayer.data.model.youtube.playback.YouTubePlayableAudio
import moe.ouom.neriplayer.data.model.youtube.playback.YouTubePlayableStreamType
import moe.ouom.neriplayer.common.logging.NPLogger
import moe.ouom.neriplayer.platform.lxsource.LxPlatform
import moe.ouom.neriplayer.platform.lxsource.LxQuality
import moe.ouom.neriplayer.platform.lxsource.LxResult
import moe.ouom.neriplayer.platform.lxsource.lxQualityForDownloadLevel
import moe.ouom.neriplayer.platform.netease.api.playback.parser.NeteasePlaybackResponseParser
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.platform.subsonic.api.SubsonicException
import moe.ouom.neriplayer.data.model.bilibili.playback.BiliAudioStreamInfo
import moe.ouom.neriplayer.platform.youtube.api.transport.extractYouTubeMusicVideoId
import moe.ouom.neriplayer.platform.youtube.api.transport.isYouTubeWebRemixDirectMissingPoToken
import java.io.IOException
import java.net.URLConnection
import kotlin.time.Duration.Companion.milliseconds

internal class DownloadSourceUnavailableException(
    message: String,
    val previewOnly: Boolean = false
) : IOException(message)

/** 将临时失败交给持久下载队列，保留工作文件和已有恢复预算 */
internal class RetryableDownloadFailureException(
    message: String,
    val networkUnavailable: Boolean,
    cause: Throwable? = null,
    val errorCode: String? = null,
    val retryAfterMs: Long? = null
) : IOException(message, cause)

/**
 * 统一处理各平台来源解析
 *
 * 解析阶段不持有下载 permit，也不修改 staging 文件，避免慢来源把传输槽位长期占住
 */
internal object AudioDownloadSourceResolver {
    private const val TAG = "NERI-Downloader"

    internal fun isBiliSource(song: SongItem): Boolean = song.identity().album == "bilibili"

    /**
     * 这首歌的 id 在网易云是否有效。
     *
     * 只有网易云歌曲（channelId 为空或映射到 WY）才允许在 LX 失败后退回官方直连；
     * 免登录搜索平台（QQ/酷狗/酷我/咪咕/汽水）的本地 id 是按平台 id 哈希出来的伪 id，
     * 送给网易云必然拿不到音源，所以不能回退。
     */
    internal fun isNeteaseSong(song: SongItem): Boolean {
        val channel = song.channelId?.trim()?.lowercase() ?: return true
        val lxPlatform = LxPlatform.forChannelId(channel) ?: return true
        return lxPlatform == LxPlatform.WY
    }

    /** 按实际命中档位推断兜底 MIME，避免请求无损却降级到有损时落盘成 .flac。 */
    internal fun downloadFallbackMimeForResolvedQuality(resolvedQuality: LxQuality?): String =
        when (resolvedQuality) {
            LxQuality.FLAC, LxQuality.FLAC24, LxQuality.HIRES,
            LxQuality.ATMOS, LxQuality.MASTER -> "audio/flac"
            else -> "audio/mpeg"
        }

    /** 下载音质偏好 -> LX 音质档位；仓库内部还会按脚本声明的档位继续向下兼容。 */
    internal fun lxQualityFor(preferredQuality: String): LxQuality =
        lxQualityForDownloadLevel(preferredQuality)

    /**
     * 用 LX 自定义源解析下载地址。
     *
     * 与播放链路同一个仓库、同一套 musicInfo 定位逻辑；脚本要求的请求头一并带出，
     * 缺 Referer/UA 的音源会直接 403。
     */
    internal suspend fun resolveLx(
        song: SongItem,
        preferredQuality: String
    ): AudioDownloadManager.ResolvedDownloadSource? {
        val repository = runCatching { DownloadHosts.sources.lxSourceRepository }.getOrNull() ?: run {
            NPLogger.w(TAG, "LX 音源仓库不可用，无法解析: song=${song.name}, channel=${song.channelId}")
            return null
        }
        val platform = LxPlatform.forChannelId(song.channelId) ?: LxPlatform.WY
        val quality = lxQualityFor(preferredQuality)
        return try {
            when (val result = repository.resolveMusicUrlForSong(song, platform, quality)) {
                is LxResult.Ok -> {
                    val url = result.value.url
                    if (url.isBlank()) {
                        NPLogger.w(TAG, "LX 返回空地址: song=${song.name}, platform=${platform.code}")
                        null
                    } else {
                        val resolvedCode = result.value.resolvedQuality
                        val resolvedQuality = resolvedCode?.let { code ->
                            LxQuality.entries.firstOrNull { it.code == code }
                        }
                        // 按实际命中档位推断 mime，不能按请求档位猜：
                        // 请求无损却降级到 128k 时，若仍写 .flac 会让用户误以为下到了无损。
                        val fallbackMime = downloadFallbackMimeForResolvedQuality(resolvedQuality)
                        // 只认能映射出扩展名的 mime：URL 猜出来的类型如果映射不出扩展名，
                        // 落盘会变成没有后缀的文件，这里退回按实际档位推断。
                        val mimeType = guessMimeFromUrl(url)
                            ?.takeIf { mimeToExt(it) != null }
                            ?: fallbackMime
                        if (resolvedCode != null && resolvedCode != quality.code) {
                            NPLogger.w(
                                TAG,
                                "LX 下载音质降级: song=${song.name}, platform=${platform.code}, " +
                                    "requested=${quality.code}, resolved=$resolvedCode"
                            )
                        }
                        NPLogger.w(
                            TAG,
                            "LX 下载音源命中: song=${song.name}, platform=${platform.code}, " +
                                "requested=${quality.code}, resolved=${resolvedCode ?: quality.code}, " +
                                "headers=${result.value.headers.keys}"
                        )
                        AudioDownloadManager.ResolvedDownloadSource(
                            url = url,
                            mimeType = mimeType,
                            fileExtensionHint = extFromUrl(url) ?: mimeToExt(mimeType),
                            durationMs = song.durationMs.takeIf { it > 0L },
                            resolvedQuality = resolvedCode,
                            headers = result.value.headers
                        )
                    }
                }

                is LxResult.Err -> {
                    NPLogger.w(
                        TAG,
                        "LX 下载音源未命中: song=${song.name}, platform=${platform.code}, " +
                            "code=${result.code}, message=${result.message}"
                    )
                    null
                }
            }
        } catch (error: Exception) {
            if (error is java.util.concurrent.CancellationException) throw error
            NPLogger.w(TAG, "LX 下载音源解析异常: song=${song.name}, ${error.javaClass.simpleName} - ${error.message}")
            null
        }
    }

    internal suspend fun resolveServer(song: SongItem): AudioDownloadManager.ResolvedDownloadSource {
        val repository = DownloadHosts.sources.subsonicRepository ?: throw SubsonicException.accountUnavailable()
        val source = repository.download(song)
        return AudioDownloadManager.ResolvedDownloadSource(
            url = source.url,
            mimeType = source.mimeType,
            fileExtensionHint = source.fileExtensionHint,
            contentLength = source.contentLength,
            durationMs = source.durationMs
        )
    }

    internal sealed interface NeteaseDownloadLookup {
        data class Resolved(
            val source: AudioDownloadManager.ResolvedDownloadSource
        ) : NeteaseDownloadLookup

        data object ExplicitlyUnavailable : NeteaseDownloadLookup
        data object PreviewOnly : NeteaseDownloadLookup
        data object Missing : NeteaseDownloadLookup
    }

    internal suspend fun resolveNetease(
        songId: Long,
        preferredQuality: String
    ): AudioDownloadManager.ResolvedDownloadSource? = resolveNeteaseWithLookups(
        songId = songId,
        preferredQuality = preferredQuality,
        eapiLookup = { id, level ->
            parseNeteaseDownloadLookup(
                DownloadHosts.sources.neteaseClient.getSongDownloadUrl(id, level = level),
                expectedSongId = id
            )
        },
        weapiLookup = { id, bitrate ->
            parseNeteaseDownloadLookup(
                DownloadHosts.sources.neteaseClient.getSongUrl(id, bitrate = bitrate),
                expectedSongId = id
            )
        }
    )

    internal suspend fun resolveNeteaseWithLookups(
        songId: Long,
        preferredQuality: String,
        eapiLookup: suspend (Long, String) -> NeteaseDownloadLookup,
        weapiLookup: (Long, Int) -> NeteaseDownloadLookup
    ): AudioDownloadManager.ResolvedDownloadSource? {
        val refusals = HashSet<NeteaseDownloadLookup>()
        for (level in downloadQualityFallbacks(preferredQuality)) {
            val primary = eapiLookup(songId, level)
            if (primary is NeteaseDownloadLookup.Resolved) {
                logNeteaseQualityFallback(songId, preferredQuality, level)
                return primary.source
            }
            val fallback = weapiLookup(songId, bitrateForQuality(level))
            if (fallback is NeteaseDownloadLookup.Resolved) {
                logNeteaseQualityFallback(songId, preferredQuality, level)
                return fallback.source
            }
            refusals += primary
            refusals += fallback
        }
        throwIfNeteaseSourceRefused(songId, refusals)
        return null
    }

    private fun throwIfNeteaseSourceRefused(songId: Long, refusals: Set<NeteaseDownloadLookup>) {
        val previewOnly = NeteaseDownloadLookup.PreviewOnly in refusals
        if (previewOnly || NeteaseDownloadLookup.ExplicitlyUnavailable in refusals) {
            throw DownloadSourceUnavailableException(
                "netease download source is explicitly unavailable: " +
                    "songId=$songId, previewOnly=$previewOnly",
                previewOnly = previewOnly
            )
        }
    }

    private fun logNeteaseQualityFallback(songId: Long, preferred: String, resolved: String) {
        if (!preferred.equals(resolved, ignoreCase = true)) {
            NPLogger.w(TAG, "网易云下载音质降级: songId=$songId, preferred=$preferred, resolved=$resolved")
        }
    }

    private fun downloadQualityFallbacks(preferredQuality: String): List<String> {
        val preferred = preferredQuality.lowercase()
        val levels = listOf("lossless", "exhigh", "standard")
        if (preferred == "higher") return listOf(preferred, "standard")
        val position = levels.indexOf(preferred)
        return if (position >= 0) levels.drop(position) else
            (listOf(preferred, "lossless") + levels.drop(1)).distinct()
    }

    private fun bitrateForQuality(level: String): Int = when (level.lowercase()) {
        "standard" -> 128000
        "higher" -> 192000
        "exhigh" -> 320000
        "lossless", "hires", "jyeffect", "sky", "jymaster" -> 1411200
        else -> 320000
    }

    internal fun parseNeteaseDownloadLookup(
        rawResponse: String,
        expectedSongId: Long? = null
    ): NeteaseDownloadLookup {
        return when (
            val parsed = NeteasePlaybackResponseParser.parsePlayback(
                rawResponse = rawResponse,
                originalDurationMs = 0L
            )
        ) {
            is NeteasePlaybackResponseParser.PlaybackResult.Success -> {
                if (expectedSongId != null && parsed.songId != expectedSongId) {
                    return NeteaseDownloadLookup.Missing
                }
                if (parsed.notice == NeteasePlaybackResponseParser.Notice.PREVIEW_CLIP) {
                    return NeteaseDownloadLookup.PreviewOnly
                }
                val finalUrl = ensureHttps(parsed.url)
                NeteaseDownloadLookup.Resolved(
                    AudioDownloadManager.ResolvedDownloadSource(
                        url = finalUrl,
                        mimeType = guessMimeFromUrl(finalUrl),
                        fileExtensionHint = parsed.type
                            ?.lowercase()
                            ?.takeIf(String::isNotBlank)
                            ?: extFromUrl(finalUrl),
                        contentLength = parsed.contentLength,
                        durationMs = parsed.durationMs,
                        contentMd5 = parsed.contentMd5
                    )
                )
            }

            is NeteasePlaybackResponseParser.PlaybackResult.Failure -> {
                if (parsed.reason == NeteasePlaybackResponseParser.FailureReason.NO_PERMISSION) {
                    NeteaseDownloadLookup.ExplicitlyUnavailable
                } else {
                    NeteaseDownloadLookup.Missing
                }
            }

            NeteasePlaybackResponseParser.PlaybackResult.RequiresLogin ->
                NeteaseDownloadLookup.Missing
        }
    }

    internal suspend fun resolveYouTubeMusic(
        song: SongItem,
        preferredQuality: String,
        forceRefresh: Boolean = false,
        avoidDirect: Boolean = false
    ): AudioDownloadManager.ResolvedDownloadSource? {
        val videoId = extractYouTubeMusicVideoId(song.mediaUri) ?: return null
        var directPlayableAudio: YouTubePlayableAudio? = null
        var fallbackPlayableAudio: YouTubePlayableAudio? = null
        val attempts = AudioDownloadTransferPolicy
            .resolveYouTubeDownloadResolveAttempts(forceRefresh)
            .let { list -> if (avoidDirect) list.filterNot { it.requireDirect } else list }
        for (attempt in attempts) {
            val candidate = resolveYouTubeMusicDownloadAudio(
                videoId = videoId,
                attempt = attempt,
                preferredQuality = preferredQuality,
                avoidDirect = avoidDirect
            ) ?: continue
            if (candidate.streamType == YouTubePlayableStreamType.DIRECT) {
                if (avoidDirect) {
                    NPLogger.w(
                        TAG,
                        "直链下载曾 403，改走 HLS：跳过直链候选 " +
                            "videoId=$videoId, mode=${attempt.logLabel}"
                    )
                    continue
                }
                if (isYouTubeWebRemixDirectMissingPoToken(candidate.url)) {
                    NPLogger.w(
                        TAG,
                        "YouTube Music 直链缺少 pot，继续降级: " +
                            "videoId=$videoId, mode=${attempt.logLabel}"
                    )
                    continue
                }
                directPlayableAudio = candidate
                break
            }
            if (!attempt.requireDirect && fallbackPlayableAudio == null) {
                fallbackPlayableAudio = candidate
                break
            }
            NPLogger.w(
                TAG,
                "YouTube Music 来源不是直链，继续降级: " +
                    "videoId=$videoId, mode=${attempt.logLabel}, type=${candidate.streamType}"
            )
        }
        val playableAudio = directPlayableAudio ?: fallbackPlayableAudio ?: return null
        if (directPlayableAudio == null && playableAudio.streamType == YouTubePlayableStreamType.HLS) {
            NPLogger.w(TAG, "YouTube Music 未拿到直链，回退 HLS: videoId=$videoId")
        }
        if (playableAudio.streamType == YouTubePlayableStreamType.HLS) {
            return AudioDownloadManager.ResolvedDownloadSource(
                url = playableAudio.url,
                mimeType = "audio/aac",
                fileExtensionHint = "aac",
                streamType = YouTubePlayableStreamType.HLS,
                contentLength = playableAudio.contentLength
            )
        }
        return AudioDownloadManager.ResolvedDownloadSource(
            url = playableAudio.url,
            mimeType = playableAudio.mimeType ?: guessMimeFromUrl(playableAudio.url),
            fileExtensionHint = extFromUrl(playableAudio.url),
            contentLength = playableAudio.contentLength,
            durationMs = playableAudio.durationMs
        )
    }

    private suspend fun resolveYouTubeMusicDownloadAudio(
        videoId: String,
        attempt: AudioDownloadManager.YouTubeDownloadResolveAttempt,
        preferredQuality: String,
        avoidDirect: Boolean
    ): YouTubePlayableAudio? {
        val startedAtMs = System.currentTimeMillis()
        return try {
            val playableAudio = withTimeoutOrNull(attempt.timeoutMs.milliseconds) {
                val repository = if (attempt.shareInFlight) {
                    DownloadHosts.sources.youtubeMusicPlaybackRepository
                } else {
                    DownloadHosts.sources.youtubeMusicDownloadPlaybackRepository
                }
                repository.getBestPlayableAudio(
                    videoId = videoId,
                    preferredQualityOverride = preferredQuality,
                    forceRefresh = attempt.forceRefresh,
                    requireDirect = attempt.requireDirect,
                    preferM4a = true,
                    shareInFlight = attempt.shareInFlight,
                    avoidDirect = avoidDirect
                )
            }
            val elapsedMs = System.currentTimeMillis() - startedAtMs
            if (playableAudio == null) {
                NPLogger.w(
                    TAG,
                    "YouTube Music 解析超时或未命中: videoId=$videoId, " +
                        "mode=${attempt.logLabel}, elapsedMs=$elapsedMs"
                )
            } else {
                NPLogger.d(
                    TAG,
                    "YouTube Music 解析命中: videoId=$videoId, " +
                        "mode=${attempt.logLabel}, type=${playableAudio.streamType}, " +
                        "elapsedMs=$elapsedMs"
                )
            }
            playableAudio
        } catch (error: Exception) {
            if (error is java.util.concurrent.CancellationException) {
                throw error
            }
            NPLogger.w(
                TAG,
                "YouTube Music 解析失败，切换下一策略: videoId=$videoId, " +
                    "mode=${attempt.logLabel}, ${error.javaClass.simpleName} - ${error.message}"
            )
            null
        }
    }

    /** 兼容 facade 的来源解析入口，实际逻辑仍留在 resolver 内 */
    internal suspend fun resolveYouTubeMusicDownloadAudioForManager(
        videoId: String,
        attempt: AudioDownloadManager.YouTubeDownloadResolveAttempt,
        preferredQuality: String,
        avoidDirect: Boolean
    ): YouTubePlayableAudio? = resolveYouTubeMusicDownloadAudio(
        videoId = videoId,
        attempt = attempt,
        preferredQuality = preferredQuality,
        avoidDirect = avoidDirect
    )

    internal suspend fun resolveBili(
        song: SongItem,
        preferredQuality: String
    ): AudioDownloadManager.ResolvedDownloadSource? {
        if (!isBiliSource(song)) {
            return null
        }
        val resolved = resolveBiliSong(song, DownloadHosts.sources.biliClient) ?: return null
        val chosen: BiliAudioStreamInfo? = DownloadHosts.sources.biliPlaybackRepository
            .getBestPlayableAudio(
                bvid = resolved.videoInfo.bvid,
                cid = resolved.cid,
                preferredKeyOverride = preferredQuality
            )
        val url = chosen?.url ?: return null
        return AudioDownloadManager.ResolvedDownloadSource(
            url = url,
            mimeType = chosen.mimeType,
            fileExtensionHint = mimeToExt(chosen.mimeType),
            durationMs = resolved.pageInfo?.durationSec?.takeIf { it > 0 }?.times(1_000L)
        )
    }

    internal fun ensureHttps(url: String): String {
        return if (url.startsWith("http://")) {
            url.replaceFirst("http://", "https://")
        } else {
            url
        }
    }

    internal fun mimeToExt(mime: String): String? = when (mime.lowercase()) {
        "audio/flac", "audio/x-flac" -> "flac"
        "audio/ac3" -> "ac3"
        "audio/eac3", "audio/e-ac-3", "audio/eac3-joc" -> "eac3"
        "audio/true-hd" -> "thd"
        "audio/vnd.dts" -> "dts"
        "audio/vnd.dts.hd" -> "dtshd"
        "audio/mp4", "audio/m4a", "audio/aac" -> "m4a"
        "video/mp4" -> "mp4"
        "audio/webm" -> "webm"
        "audio/ogg", "audio/vorbis" -> "ogg"
        "audio/mpeg" -> "mp3"
        "audio/wav", "audio/x-wav" -> "wav"
        "audio/aiff", "audio/x-aiff" -> "aiff"
        else -> null
    }

    internal fun guessMimeFromUrl(url: String): String? {
        return runCatching {
            URLConnection.guessContentTypeFromName(url.toUri().lastPathSegment)
        }.getOrNull()
    }

    internal fun extFromUrl(url: String): String? {
        val path = url.toUri().lastPathSegment ?: return null
        val dot = path.lastIndexOf('.')
        if (dot <= 0 || dot == path.length - 1) {
            return null
        }
        return path.substring(dot + 1).lowercase().take(6)
    }
}
