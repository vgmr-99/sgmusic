package moe.ouom.neriplayer.ui.screen.nowplaying.video

import moe.ouom.neriplayer.data.model.settings.appearance.VideoStageSource
import java.util.Locale

/** 视频舞台的实际画面平台（设置里的 Auto/Off 在解析层展开）。 */
internal enum class VideoStagePlatform { YouTube, Bilibili }

/** 一次 MV 匹配结果：只保存官方嵌入所需的视频 ID 与展示信息。 */
internal data class VideoStageMatch(
    val platform: VideoStagePlatform,
    val videoId: String,
    val title: String,
    val author: String,
    val durationMs: Long,
    val score: Int,
    /** 原生平台歌曲直达（无需搜索打分）。 */
    val direct: Boolean = false
)

/** 搜索候选的统一形状，YouTube/B站结果先映射到这里再打分。 */
internal data class VideoStageCandidate(
    val platform: VideoStagePlatform,
    val videoId: String,
    val title: String,
    val author: String,
    val durationMs: Long
)

internal const val VIDEO_STAGE_MIN_SCORE = 55

private val BVID_PATTERN = Regex("""BV[0-9A-Za-z]{10}""")
private val YOUTUBE_ID_PATTERN = Regex("""[0-9A-Za-z_-]{11}""")
private val BRACKET_SEGMENT = Regex("""[（(\[【].*?[）)\]】]""")
private val FEAT_SEGMENT = Regex("""(?i)\b(feat|ft|featuring)\.?\s+.*$""")
private val NON_WORD = Regex("""[^\p{L}\p{N}]+""")

/** 清洗歌名用于搜索与比对：去掉括号备注、feat 尾巴与多余空白。 */
internal fun cleanVideoStageTitle(raw: String): String = raw
    .replace(BRACKET_SEGMENT, " ")
    .replace(FEAT_SEGMENT, " ")
    .replace(Regex("""\s+"""), " ")
    .trim()

/** MV 搜索词：歌手 + 歌名 + MV，歌手缺失时只用歌名。 */
internal fun buildVideoStageQuery(title: String, artist: String): String {
    val cleanTitle = cleanVideoStageTitle(title)
    val cleanArtist = artist.substringBefore('/').substringBefore('、').trim()
    return listOf(cleanArtist, cleanTitle, "MV")
        .filter { it.isNotBlank() }
        .joinToString(" ")
}

private fun normalizeForMatch(raw: String): String =
    cleanVideoStageTitle(raw).lowercase(Locale.ROOT).replace(NON_WORD, "")

private val PENALTY_KEYWORDS = listOf(
    "翻唱", "cover", "karaoke", "伴奏", "instrumental", "remix", "混音版",
    "live", "现场版", "演唱会", "sped up", "slowed", "nightcore", "钢琴版", "吉他版"
)
private val BONUS_KEYWORDS = listOf("official", "官方", "mv", "music video", "完整版", "高清")

/**
 * 候选打分（满分约 105）：歌名命中权重最高，其次歌手、时长接近与官方/MV 字样；
 * 翻唱/Live/伴奏等与原曲名不一致的版本扣分。低于 [VIDEO_STAGE_MIN_SCORE] 不采用，
 * 宁可回退封面也不放错视频。
 */
internal fun scoreVideoStageCandidate(
    songTitle: String,
    songArtist: String,
    songDurationMs: Long,
    candidate: VideoStageCandidate
): Int {
    val titleKey = normalizeForMatch(songTitle)
    if (titleKey.isBlank() || candidate.videoId.isBlank()) return 0
    val candidateTitleKey = normalizeForMatch(candidate.title)
    var score = 0
    score += when {
        candidateTitleKey == titleKey -> 55
        candidateTitleKey.contains(titleKey) -> 48
        titleKey.contains(candidateTitleKey) && candidateTitleKey.length >= 2 -> 30
        else -> 0
    }
    if (score == 0) return 0

    val artistKey = normalizeForMatch(songArtist.substringBefore('/').substringBefore('、'))
    if (artistKey.isNotBlank()) {
        val authorKey = normalizeForMatch(candidate.author)
        score += when {
            authorKey.contains(artistKey) || artistKey.contains(authorKey) && authorKey.isNotBlank() -> 25
            candidateTitleKey.contains(artistKey) -> 20
            else -> 0
        }
    }
    if (songDurationMs > 0 && candidate.durationMs > 0) {
        val diffMs = kotlin.math.abs(songDurationMs - candidate.durationMs)
        score += when {
            diffMs <= 5_000 -> 20
            diffMs <= 15_000 -> 12
            diffMs <= 30_000 -> 5
            diffMs > 90_000 -> -25
            else -> -8
        }
    }
    if (candidate.durationMs in 1 until 60_000) score -= 30

    val rawLower = candidate.title.lowercase(Locale.ROOT)
    val songLower = songTitle.lowercase(Locale.ROOT)
    if (BONUS_KEYWORDS.any { it in rawLower }) score += 8
    PENALTY_KEYWORDS.forEach { keyword ->
        if (keyword in rawLower && keyword !in songLower) score -= 18
    }
    return score
}

internal fun pickBestVideoStageMatch(
    songTitle: String,
    songArtist: String,
    songDurationMs: Long,
    candidates: List<VideoStageCandidate>
): VideoStageMatch? = candidates
    .map { candidate ->
        VideoStageMatch(
            platform = candidate.platform,
            videoId = candidate.videoId,
            title = candidate.title,
            author = candidate.author,
            durationMs = candidate.durationMs,
            score = scoreVideoStageCandidate(songTitle, songArtist, songDurationMs, candidate)
        )
    }
    .filter { it.score >= VIDEO_STAGE_MIN_SCORE }
    .maxWithOrNull(compareBy<VideoStageMatch> { it.score }.thenBy { it.platform == VideoStagePlatform.Bilibili })

/** 从任意字段里提取 B站 BV 号（album 形如 Bilibili|cid|BV...、mediaUri 链接等）。 */
internal fun extractBilibiliBvid(vararg fields: String?): String? =
    fields.firstNotNullOfOrNull { field ->
        field?.let { BVID_PATTERN.find(it)?.value }
    }

/** 校验 YouTube videoId 形状，避免把任意字符串拼进嵌入页。 */
internal fun validYouTubeVideoId(raw: String?): String? =
    raw?.trim()?.takeIf { YOUTUBE_ID_PATTERN.matches(it) }

/** 设置来源展开为要尝试的平台顺序；Off 返回空。 */
internal fun videoStagePlatformsFor(source: VideoStageSource): List<VideoStagePlatform> = when (source) {
    VideoStageSource.Auto -> listOf(VideoStagePlatform.Bilibili, VideoStagePlatform.YouTube)
    VideoStageSource.YouTube -> listOf(VideoStagePlatform.YouTube)
    VideoStageSource.Bilibili -> listOf(VideoStagePlatform.Bilibili)
    VideoStageSource.Off -> emptyList()
}

/**
 * B站官方嵌入播放器地址（player.bilibili.com）：静音、关弹幕、按 t 起播。
 * B站嵌入无公开 JS 控制 API，暂停/大漂移靠带 t 与 autoplay 参数重载校时。
 */
internal fun bilibiliEmbedUrl(bvid: String, startSeconds: Long, autoplay: Boolean): String {
    val t = startSeconds.coerceAtLeast(0)
    return "https://player.bilibili.com/player.html?bvid=$bvid&page=1&high_quality=1" +
        "&autoplay=${if (autoplay) 1 else 0}&muted=1&danmaku=0&t=$t"
}

/** 同步判定：漂移超过阈值才校时，避免频繁 seek 造成卡顿。 */
internal fun shouldResyncVideoStage(
    mainPositionMs: Long,
    videoPositionMs: Long,
    thresholdMs: Long = 1_500
): Boolean = kotlin.math.abs(mainPositionMs - videoPositionMs) > thresholdMs
