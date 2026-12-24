package moe.ouom.neriplayer.ui.viewmodel

/*
 * 播放页「切换平台」：用当前歌曲的歌名+歌手到目标平台搜索，挑出最匹配的一条，
 * 再交给 PlayerManager 原地替换当前队列项并保持播放进度。
 */

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.common.logging.NPLogger
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.platform.netease.mapping.parseNeteaseSearchSongs
import moe.ouom.neriplayer.platform.search.api.PlatformSearchType
import moe.ouom.neriplayer.ui.screen.tab.explore.toSongItem
import moe.ouom.neriplayer.ui.viewmodel.tab.SearchSource
import org.json.JSONObject

private const val TAG = "NowPlayingPlatformSwitch"
private const val SWITCH_SEARCH_LIMIT = 20
private const val DURATION_MATCH_TOLERANCE_MS = 5_000L

/** 播放页可切换的目标平台（顺序即展示顺序）。 */
internal val NOW_PLAYING_SWITCH_PLATFORMS: List<SearchSource> = listOf(
    SearchSource.NETEASE,
    SearchSource.QQ_MUSIC,
    SearchSource.KUGOU,
    SearchSource.KUWO,
    SearchSource.QISHUI
)

/** 当前歌曲所属平台；本地歌曲 / B站 / YouTube 等非目标平台返回 null。 */
internal fun platformSwitchSourceForSong(song: SongItem?): SearchSource? {
    val channel = song?.channelId?.trim()?.lowercase().orEmpty()
    return when (channel) {
        "netease", "wy", "cloud", "cloudmusic", "neteasecloudmusic" -> SearchSource.NETEASE
        "qq", "tx", "qqmusic", "tencent" -> SearchSource.QQ_MUSIC
        "kugou", "kg" -> SearchSource.KUGOU
        "kuwo", "kw" -> SearchSource.KUWO
        "qishui", "qs" -> SearchSource.QISHUI
        else -> null
    }
}

/** 搜索关键词：原始歌名 + 首位歌手（跳过已被用户改名后的展示名）。 */
internal fun buildPlatformSwitchKeyword(song: SongItem): String {
    val name = (song.originalName ?: song.name).trim()
    val artistRaw = song.originalArtist ?: song.artist
    val primaryArtist = artistRaw
        .split('/', '、', ',', '，', '&', ';', '；')
        .map(String::trim)
        .firstOrNull(String::isNotEmpty)
        .orEmpty()
    return if (primaryArtist.isNotEmpty()) "$name $primaryArtist" else name
}

private val BRACKETED_SUFFIX_REGEX = Regex("""[\(（\[【{].*?[\)）\]】}]""")
private val PUNCTUATION_REGEX = Regex("""[\s\p{Punct}，。！？、；：""''《》【】（）·…—\-]+""")
private val ARTIST_SPLIT_REGEX = Regex("""[/、,，&;；]|\s+(?:feat\.?|ft\.?|x)\s+""", RegexOption.IGNORE_CASE)

/** 匹配用归一化：小写、去括号补充说明（Live/伴奏等）、去空白与标点。 */
internal fun normalizePlatformMatchText(raw: String): String {
    return raw
        .lowercase()
        .replace(BRACKETED_SUFFIX_REGEX, "")
        .replace(PUNCTUATION_REGEX, "")
}

private fun artistTokens(artist: String): List<String> {
    return artist
        .split(ARTIST_SPLIT_REGEX)
        .map(::normalizePlatformMatchText)
        .filter(String::isNotEmpty)
        .distinct()
}

/**
 * 从搜索结果里挑出最匹配原曲的一条。
 *
 * 规则：标题必须精确相等或互相包含；若两边都有歌手信息则必须有交集
 * （避免切到同名翻唱/伴奏）；一侧缺少歌手信息时视为可接受；时长相近加分。
 */
internal fun pickBestPlatformSwitchMatch(
    original: SongItem,
    candidates: List<SongItem>
): SongItem? {
    if (original.name.isBlank() || candidates.isEmpty()) return null
    val originalTitle = normalizePlatformMatchText(original.originalName ?: original.name)
    if (originalTitle.isEmpty()) return null
    val originalArtists = artistTokens(original.originalArtist ?: original.artist)

    data class Scored(
        val song: SongItem,
        val score: Int
    )

    val scored = candidates.mapNotNull { candidate ->
        val candidateTitle = normalizePlatformMatchText(candidate.name)
        if (candidateTitle.isEmpty()) return@mapNotNull null
        val titleExact = candidateTitle == originalTitle
        val titleContains = originalTitle.length >= 2 &&
            (candidateTitle.contains(originalTitle) || originalTitle.contains(candidateTitle))
        if (!titleExact && !titleContains) return@mapNotNull null

        val candidateArtists = artistTokens(candidate.artist)
        val artistMatched = if (originalArtists.isEmpty() || candidateArtists.isEmpty()) {
            true
        } else {
            originalArtists.any { origin ->
                candidateArtists.any { candidateArtist ->
                    candidateArtist == origin ||
                        candidateArtist.contains(origin) ||
                        origin.contains(candidateArtist)
                }
            }
        }
        if (!artistMatched) return@mapNotNull null
        val hasArtistInfo = originalArtists.isNotEmpty() && candidateArtists.isNotEmpty()
        val durationBonus = if (
            original.durationMs > 0L &&
            candidate.durationMs > 0L &&
            kotlin.math.abs(original.durationMs - candidate.durationMs) <= DURATION_MATCH_TOLERANCE_MS
        ) 10 else 0
        val score = (if (titleExact) 100 else 50) +
            (if (hasArtistInfo) 50 else 0) +
            durationBonus
        Scored(candidate, score)
    }
    return scored.maxByOrNull { it.score }?.song
}

/** 在目标平台搜索当前歌曲，返回匹配到的可播放 SongItem；无匹配返回 null。 */
internal suspend fun searchSongOnPlatformForSwitch(
    original: SongItem,
    target: SearchSource
): SongItem? {
    val keyword = buildPlatformSwitchKeyword(original)
    if (keyword.isBlank()) return null
    NPLogger.d(TAG, "switch search: target=$target keyword=$keyword")
    val candidates = when (target) {
        SearchSource.NETEASE -> searchNeteaseSongsForSwitch(keyword)
        SearchSource.QQ_MUSIC -> AppContainer.qqPlatformSearchApi
            .search(keyword, PlatformSearchType.SONG, 1)
            .map { it.toSongItem() }
        SearchSource.KUGOU -> AppContainer.kugouSearchApi
            .search(keyword, PlatformSearchType.SONG, 1)
            .map { it.toSongItem() }
        SearchSource.KUWO -> AppContainer.kuwoSearchApi
            .search(keyword, PlatformSearchType.SONG, 1)
            .map { it.toSongItem() }
        SearchSource.QISHUI -> AppContainer.qishuiSearchApi
            .search(keyword, PlatformSearchType.SONG, 1)
            .map { it.toSongItem() }
        else -> emptyList()
    }
    val matched = pickBestPlatformSwitchMatch(original, candidates)
    NPLogger.d(
        TAG,
        "switch search done: target=$target keyword=$keyword candidates=${candidates.size} matched=${matched?.name}/${matched?.artist}"
    )
    return matched
}

/** 网易云搜索：登录优先 WEAPI，未登录或 WEAPI 不可用时退回免登录 eapi。 */
private suspend fun searchNeteaseSongsForSwitch(keyword: String): List<SongItem> {
    val client = AppContainer.neteaseClient
    if (client.hasLogin()) {
        val weapi = runCatching {
            withContext(Dispatchers.IO) {
                client.searchSongsCancellable(
                    keyword = keyword,
                    limit = SWITCH_SEARCH_LIMIT,
                    offset = 0,
                    type = 1,
                    usePersistedCookies = true
                )
            }
        }.getOrNull()
        if (weapi != null && isUsableNeteaseSwitchResponse(weapi)) {
            return parseNeteaseSongsSafely(weapi)
        }
    }
    val eapi = withContext(Dispatchers.IO) {
        client.searchSongsEapiCancellable(
            keyword = keyword,
            limit = SWITCH_SEARCH_LIMIT,
            offset = 0,
            type = 1
        )
    }
    if (isUsableNeteaseSwitchResponse(eapi)) return parseNeteaseSongsSafely(eapi)
    // 风控偶发返回空壳，补一次重试（与探索页的网易云搜索保持一致）
    val retry = withContext(Dispatchers.IO) {
        client.searchSongsEapiCancellable(
            keyword = keyword,
            limit = SWITCH_SEARCH_LIMIT,
            offset = 0,
            type = 1
        )
    }
    return parseNeteaseSongsSafely(retry)
}

private fun isUsableNeteaseSwitchResponse(raw: String): Boolean {
    val root = runCatching { JSONObject(raw) }.getOrNull() ?: return false
    if (root.optInt("code", -1) != 200) return false
    return root.optJSONObject("result") != null
}

private fun parseNeteaseSongsSafely(raw: String): List<SongItem> {
    return runCatching { parseNeteaseSearchSongs(raw) }.getOrDefault(emptyList())
}
