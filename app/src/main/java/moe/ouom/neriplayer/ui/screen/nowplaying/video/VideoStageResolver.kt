package moe.ouom.neriplayer.ui.screen.nowplaying.video

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import moe.ouom.neriplayer.common.logging.NPLogger
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.settings.appearance.VideoStageSource
import moe.ouom.neriplayer.data.model.youtube.music.YouTubeMusicSearchFilter
import moe.ouom.neriplayer.platform.youtube.api.transport.extractYouTubeMusicVideoId

private const val TAG = "VideoStageResolver"
private const val SEARCH_LIMIT = 10
private const val CACHE_LIMIT = 64

/**
 * 视频舞台 MV 解析：原生 YouTube/B站歌曲直接用其视频 ID；
 * 其余按设置来源搜索（Auto 双源并行、取匹配度高者）。
 * 只用项目已有的平台搜索接口，不抓取播放地址，画面走官方嵌入播放器。
 * 结果按歌曲+来源做会话内缓存（含未命中），切歌回来不重复联网。
 */
internal object VideoStageResolver {

    private val cache = object : LinkedHashMap<String, VideoStageMatch?>(CACHE_LIMIT, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, VideoStageMatch?>): Boolean =
            size > CACHE_LIMIT
    }

    suspend fun resolve(song: SongItem, source: VideoStageSource): VideoStageMatch? {
        val platforms = videoStagePlatformsFor(source)
        if (platforms.isEmpty()) return null
        val title = song.customName?.takeIf { it.isNotBlank() } ?: song.name
        val artist = song.customArtist?.takeIf { it.isNotBlank() } ?: song.artist
        val cacheKey = listOf(source.storageValue, title, artist, song.durationMs.toString())
            .joinToString("|")
        synchronized(cache) {
            if (cache.containsKey(cacheKey)) return cache[cacheKey]
        }
        val match = runCatching { resolveUncached(song, title, artist, platforms) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrElse {
                NPLogger.w(TAG, "resolve failed: ${it.message}")
                null
            }
        synchronized(cache) { cache[cacheKey] = match }
        return match
    }

    private suspend fun resolveUncached(
        song: SongItem,
        title: String,
        artist: String,
        platforms: List<VideoStagePlatform>
    ): VideoStageMatch? {
        directMatch(song, title, artist, platforms)?.let { return it }
        val query = buildVideoStageQuery(title, artist)
        if (query.isBlank()) return null
        val candidates = coroutineScope {
            platforms.map { platform ->
                async {
                    runCatching { searchPlatform(platform, query) }
                        .onFailure { if (it is CancellationException) throw it }
                        .getOrElse {
                            NPLogger.w(TAG, "search $platform failed: ${it.message}")
                            emptyList()
                        }
                }
            }.flatMap { it.await() }
        }
        return pickBestVideoStageMatch(title, artist, song.durationMs, candidates)
    }

    /** 原生平台歌曲：YouTube 用 mediaUri 里的 videoId，B站用 album/mediaUri 里的 BV 号。 */
    private fun directMatch(
        song: SongItem,
        title: String,
        artist: String,
        platforms: List<VideoStagePlatform>
    ): VideoStageMatch? {
        if (VideoStagePlatform.YouTube in platforms) {
            validYouTubeVideoId(extractYouTubeMusicVideoId(song.mediaUri))?.let { videoId ->
                return VideoStageMatch(
                    platform = VideoStagePlatform.YouTube,
                    videoId = videoId,
                    title = title,
                    author = artist,
                    durationMs = song.durationMs,
                    score = 100,
                    direct = true
                )
            }
        }
        if (VideoStagePlatform.Bilibili in platforms) {
            extractBilibiliBvid(song.album, song.mediaUri, song.audioId)?.let { bvid ->
                return VideoStageMatch(
                    platform = VideoStagePlatform.Bilibili,
                    videoId = bvid,
                    title = title,
                    author = artist,
                    durationMs = song.durationMs,
                    score = 100,
                    direct = true
                )
            }
        }
        return null
    }

    private suspend fun searchPlatform(
        platform: VideoStagePlatform,
        query: String
    ): List<VideoStageCandidate> = when (platform) {
        VideoStagePlatform.YouTube -> AppContainer.youtubeMusicClient
            .search(query, limit = SEARCH_LIMIT, filter = YouTubeMusicSearchFilter.Video)
            .mapNotNull { result ->
                validYouTubeVideoId(result.videoId)?.let { videoId ->
                    VideoStageCandidate(
                        platform = platform,
                        videoId = videoId,
                        title = result.title,
                        author = result.artist.ifBlank { result.subtitle },
                        durationMs = result.durationMs
                    )
                }
            }

        VideoStagePlatform.Bilibili -> AppContainer.biliClient
            .searchMusicVideos(query)
            .items
            .take(SEARCH_LIMIT)
            .mapNotNull { item ->
                extractBilibiliBvid(item.bvid)?.let { bvid ->
                    VideoStageCandidate(
                        platform = platform,
                        videoId = bvid,
                        title = item.titlePlain,
                        author = item.author,
                        durationMs = item.durationSec * 1_000L
                    )
                }
            }
    }
}
