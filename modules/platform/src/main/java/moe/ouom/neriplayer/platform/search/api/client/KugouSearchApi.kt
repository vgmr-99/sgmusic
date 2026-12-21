package moe.ouom.neriplayer.platform.search.api.client

/*
 * NeriPlayer - A unified Android player for streaming music and videos from multiple online platforms.
 * Copyright (C) 2025-2025 NeriPlayer developers
 * https://github.com/cwuom/NeriPlayer
 *
 * This software is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 3 of the License, or
 * (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <https://www.gnu.org/licenses/>.
 *
 * File: moe.ouom.neriplayer.platform.search.api.client/KugouSearchApi
 * Created: 2026/11/12
 */

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.platform.search.api.PlatformSearchApi
import moe.ouom.neriplayer.platform.search.api.PlatformSearchProvider
import moe.ouom.neriplayer.platform.search.api.PlatformSearchResult
import moe.ouom.neriplayer.platform.search.api.PlatformSearchType
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * 酷狗音乐搜索。
 *
 * 三个分类各有主备两个匿名端点，字段已经分别适配：
 * - 歌曲：songsearch.kugou.com/song_search_v2 → mobilecdn.kugou.com/api/v3/search/song
 * - 歌单（专辑）：albumsearch.kugou.com/album_search → mobilecdn.kugou.com/api/v3/search/album
 * - 歌手：mobiles.kugou.com/api/v3/search/singer → mobilecdn.kugou.com/api/v3/search/singer
 *
 * 主端点会间歇性返回空列表（服务端风控/失效），而其它分类正常，
 * 用户看到的就是"只有歌单、搜不出歌曲"这类半残状态，所以每个分类都在主端点空结果时降级。
 * mobilecdn 的 HTTPS 证书与域名不匹配，只能走 HTTP（应用已允许明文流量）。
 */
class KugouSearchApi(
    private val client: OkHttpClient
) : PlatformSearchApi {

    override val provider: PlatformSearchProvider = PlatformSearchProvider.KUGOU

    override val supportedTypes: Set<PlatformSearchType> = setOf(
        PlatformSearchType.SONG,
        PlatformSearchType.PLAYLIST,
        PlatformSearchType.ARTIST
    )

    override suspend fun search(
        keyword: String,
        type: PlatformSearchType,
        page: Int
    ): List<PlatformSearchResult> = withContext(Dispatchers.IO) {
        if (keyword.isBlank()) return@withContext emptyList()
        val safePage = page.coerceAtLeast(1)
        when (type) {
            PlatformSearchType.SONG -> searchSongs(keyword, safePage)
            PlatformSearchType.PLAYLIST -> searchAlbums(keyword, safePage)
            PlatformSearchType.ARTIST -> searchArtists(keyword, safePage)
        }
    }

    private fun searchSongs(keyword: String, page: Int): List<PlatformSearchResult> {
        val url = "https://songsearch.kugou.com/song_search_v2".toHttpUrl().newBuilder()
            .addQueryParameter("keyword", keyword)
            .addQueryParameter("page", page.toString())
            .addQueryParameter("pagesize", PAGE_SIZE.toString())
            .addQueryParameter("platform", "WebFilter")
            .build()
        val primary = parseSongSearchV2(requestJson(url.toString())?.optJSONObject("data")?.optJSONArray("lists"))
        if (primary.isNotEmpty()) return primary
        return searchSongsFallback(keyword, page)
    }

    /** 备用端点：酷狗客户端 v3 搜索，实测匿名可用（HTTPS 证书异常，只能用 HTTP）。 */
    private fun searchSongsFallback(keyword: String, page: Int): List<PlatformSearchResult> {
        val root = requestJson(mobileCdnUrl("song", keyword, page)) ?: return emptyList()
        val info = root.optJSONObject("data")?.optJSONArray("info") ?: return emptyList()
        return buildList {
            for (index in 0 until info.length()) {
                val song = info.optJSONObject(index) ?: continue
                val name = song.optString("songname").trim()
                if (name.isEmpty()) continue
                val hash = song.optString("hash").trim()
                val coverUrl = kugouSongCoverUrl(song)
                add(
                    PlatformSearchResult(
                        type = PlatformSearchType.SONG,
                        id = song.optString("audio_id").takeIf { it.isNotBlank() }
                            ?: hash.ifBlank { name },
                        name = name,
                        subtitle = song.optString("singername").trim(),
                        album = song.optString("album_name").trim(),
                        durationMs = song.optInt("duration") * 1000L,
                        coverUrl = coverUrl,
                        extras = buildMap {
                            if (hash.isNotBlank()) put("hash", hash)
                            song.optString("320hash").takeIf { it.isNotBlank() }?.let { put("320hash", it) }
                            song.optString("sqhash").takeIf { it.isNotBlank() }?.let { put("sqhash", it) }
                            song.optString("album_id").takeIf { it.isNotBlank() }?.let { put("album_id", it) }
                            song.optString("album_audio_id").takeIf { it.isNotBlank() }
                                ?.let { put("album_audio_id", it) }
                        },
                        provider = provider
                    )
                )
            }
        }
    }

    private fun parseSongSearchV2(lists: JSONArray?): List<PlatformSearchResult> {
        if (lists == null) return emptyList()
        return buildList {
            for (index in 0 until lists.length()) {
                val song = lists.optJSONObject(index) ?: continue
                val name = song.optString("SongName").trim()
                if (name.isEmpty()) continue
                add(
                    PlatformSearchResult(
                        type = PlatformSearchType.SONG,
                        id = song.optString("Audioid").ifBlank { song.optString("Hash") }.ifBlank { name },
                        name = name,
                        subtitle = song.optString("SingerName").trim(),
                        album = song.optString("AlbumName").trim(),
                        durationMs = song.optInt("Duration") * 1000L,
                        coverUrl = normalizeKugouCoverUrl(song.optString("Image")),
                        provider = provider
                    )
                )
            }
        }
    }

    private fun searchAlbums(keyword: String, page: Int): List<PlatformSearchResult> {
        val url = "https://albumsearch.kugou.com/album_search".toHttpUrl().newBuilder()
            .addQueryParameter("keyword", keyword)
            .addQueryParameter("page", page.toString())
            .addQueryParameter("pagesize", PAGE_SIZE.toString())
            .addQueryParameter("platform", "WebFilter")
            .build()
        val primary = parseAlbums(
            lists = requestJson(url.toString())?.optJSONObject("data")?.optJSONArray("lists"),
            primary = true
        )
        if (primary.isNotEmpty()) return primary
        val fallbackRoot = requestJson(mobileCdnUrl("album", keyword, page)) ?: return emptyList()
        return parseAlbums(
            lists = fallbackRoot.optJSONObject("data")?.optJSONArray("info"),
            primary = false
        )
    }

    /**
     * 主端点用 `singer` / `img`，v3 备用端点用 `singername` / 带 `{size}` 占位符的 `imgurl`，
     * 这里按来源分别取值，避免备用端点把占位符原样带到封面上。
     */
    private fun parseAlbums(lists: JSONArray?, primary: Boolean): List<PlatformSearchResult> {
        if (lists == null) return emptyList()
        return buildList {
            for (index in 0 until lists.length()) {
                val album = lists.optJSONObject(index) ?: continue
                val albumId = album.optString("albumid").trim()
                val name = album.optString("albumname").trim()
                if (name.isEmpty()) continue
                val subtitle = if (primary) {
                    album.optString("singer")
                } else {
                    album.optString("singername")
                }.trim()
                val cover = if (primary) {
                    normalizeKugouCoverUrl(album.optString("img"))
                } else {
                    normalizeKugouCoverUrl(album.optString("imgurl"), size = 240)
                }
                add(
                    PlatformSearchResult(
                        type = PlatformSearchType.PLAYLIST,
                        id = albumId.ifBlank { name },
                        name = name,
                        subtitle = subtitle,
                        durationMs = 0L,
                        coverUrl = cover,
                        extraCount = album.optInt("songcount", 0).toLong(),
                        webUrl = albumId.takeIf { it.isNotBlank() }
                            ?.let { "https://www.kugou.com/yy/album/$it/" },
                        provider = provider
                    )
                )
            }
        }
    }

    private fun searchArtists(keyword: String, page: Int): List<PlatformSearchResult> {
        val url = "https://mobiles.kugou.com/api/v3/search/singer".toHttpUrl().newBuilder()
            .addQueryParameter("keyword", keyword)
            .addQueryParameter("page", page.toString())
            .addQueryParameter("pagesize", PAGE_SIZE.toString())
            .addQueryParameter("format", "json")
            .build()
        val primary = parseArtists(requestJson(url.toString())?.optJSONArray("data"))
        if (primary.isNotEmpty()) return primary
        return parseArtists(requestJson(mobileCdnUrl("singer", keyword, page))?.optJSONArray("data"))
    }

    private fun parseArtists(list: JSONArray?): List<PlatformSearchResult> {
        if (list == null) return emptyList()
        return buildList {
            for (index in 0 until list.length()) {
                val artist = list.optJSONObject(index) ?: continue
                val name = artist.optString("singername").trim()
                if (name.isEmpty()) continue
                val singerId = artist.optString("singerid").trim()
                add(
                    PlatformSearchResult(
                        type = PlatformSearchType.ARTIST,
                        id = singerId.ifBlank { name },
                        name = name,
                        webUrl = singerId.takeIf { it.isNotBlank() }
                            ?.let { "https://www.kugou.com/yy/singer/$it/" },
                        provider = provider
                    )
                )
            }
        }
    }

    private fun mobileCdnUrl(kind: String, keyword: String, page: Int): String =
        "http://mobilecdn.kugou.com/api/v3/search/$kind".toHttpUrl().newBuilder()
            .addQueryParameter("keyword", keyword)
            .addQueryParameter("page", page.toString())
            .addQueryParameter("pagesize", PAGE_SIZE.toString())
            .addQueryParameter("showtype", "0")
            .build()
            .toString()

    /**
     * 单次请求：网络异常/非 2xx/空响应体都收敛成 null，
     * 避免一次抖动把整次搜索变成错误态（异常会一路抛到 ViewModel）。
     */
    private fun requestJson(url: String): JSONObject? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Referer", "https://www.kugou.com/")
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                response.body.string().takeIf { it.isNotBlank() }?.let { runCatching { JSONObject(it) }.getOrNull() }
            }
        }.getOrNull()
    }

    private companion object {
        const val PAGE_SIZE = 20
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    }
}

/**
 * 酷狗封面地址归一化。
 *
 * 酷狗多个接口（v2 搜索的 `Image`、专辑搜索的 `img`/`imgurl`、mobilecdn 的
 * `union_cover`）都给的是带 `{size}` 占位符的模板 URL，原样交给图片加载器会拼出
 * 带字面 `{size}` 的无效地址（国内直连主搜索接口时搜索列表无封面的根因）；
 * 同时统一把 http:// 升级为 https://。
 */
internal fun normalizeKugouCoverUrl(raw: String?, size: Int = 500): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    return trimmed
        .replace("{size}", size.toString())
        .replaceFirst("http://", "https://")
}

/**
 * 酷狗搜索结果封面地址。
 * trans_param.union_cover 是带 {size} 占位的真实封面模板（实测 500 尺寸返回 200），
 * 旧的 imge.kugou.com/500/500/{hash}.jpg 已 404（搜索列表无封面的根因）。
 */
internal fun kugouSongCoverUrl(song: org.json.JSONObject): String? {
    val template = song.optJSONObject("trans_param")
        ?.optString("union_cover", "")?.trim().orEmpty()
    if (template.isNotBlank()) {
        return normalizeKugouCoverUrl(template, size = 500)
    }
    return song.optString("hash").trim().takeIf { it.isNotBlank() }
        ?.let { "https://imge.kugou.com/500/500/$it.jpg" }
}
