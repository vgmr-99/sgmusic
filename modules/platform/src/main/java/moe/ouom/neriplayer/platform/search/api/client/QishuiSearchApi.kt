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
 * along with this software.
 *
 * If not, see <https://www.gnu.org/licenses/>.
 *
 * File: moe.ouom.neriplayer.platform.search.api.client/QishuiSearchApi
 * Created: 2026/11/12
 */

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.platform.search.api.PlatformSearchApi
import moe.ouom.neriplayer.platform.search.api.PlatformSearchProvider
import moe.ouom.neriplayer.platform.search.api.PlatformSearchResult
import moe.ouom.neriplayer.platform.search.api.PlatformSearchType
import moe.ouom.neriplayer.platform.search.api.client.mint.decodeHtmlEntities
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * 汽水音乐搜索。
 *
 * 2026-12 实测现状：
 * - 官方歌曲搜索 `api.qishui.com/luna/search/track`（App 参数）与
 *   `api.qishui.com/luna/pc/search/track`（PC 参数）都改成了「必须带客户端原生签名
 *   x-helios / x-medusa」：未签名请求统一返回 HTTP 200 + 空 body，看起来像成功，
 *   实际一条结果都没有。老版本公共参数已无法恢复歌曲搜索。
 * - 歌单 / 歌手 PC 搜索 `api.qishui.com/luna/pc/search/{playlist,artist}` 仍免签名可用，
 *   返回 `result_groups[0].data[].entity.playlist|artist`。
 * - 歌曲搜索改用火山引擎搜索聚合的公开 `search_source=qishui` 入口
 *   （`api-vehicle.volcengine.com/v2/search/type?search_type=music`）：免签名、
 *   免登录，返回的 `item_id` 与汽水曲目 id 完全一致（可直接用于 `h5/seo_track` 取流），
 *   但该入口不接受 offset，永远只返回第一页——因此歌曲分类只提供第 1 页。
 * - 公开聚合不可用/为空时，回退到官方 PC 综合搜索 `api.qishui.com/luna/pc/search/all`
 *   （简版 web 参数免签名，`result_groups[id=tracks]` 里有 3~6 首官方排序曲目；
 *   注意带 `app_name=luna_pc/device_platform=windows` 的完整 App 参数会返回
 *   `empty_search:1`，不能用）。
 *
 * 洛雪（lx-music-mobile / desktop）没有内置汽水平台，无法参考其实现。
 */
class QishuiSearchApi(
    private val client: OkHttpClient
) : PlatformSearchApi {

    override val provider: PlatformSearchProvider = PlatformSearchProvider.QISHUI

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
        when (type) {
            PlatformSearchType.SONG -> searchSongs(keyword, page)
            PlatformSearchType.PLAYLIST -> searchSonglist(keyword, page, "playlist")
            PlatformSearchType.ARTIST -> searchSonglist(keyword, page, "artist")
        }
    }

    /** 歌曲：公开搜索聚合接口，只有第一页；为空时回退官方 PC 综合搜索。 */
    private fun searchSongs(keyword: String, page: Int): List<PlatformSearchResult> {
        if (page > 1) return emptyList()
        val url = PUBLIC_SEARCH_URL.toHttpUrl().newBuilder()
            .addQueryParameter("keyword", keyword)
            .addQueryParameter("search_type", "music")
            .addQueryParameter("search_source", "qishui")
            .addQueryParameter("limit", SONG_SEARCH_LIMIT.toString())
            .addQueryParameter("real_offset", "0")
            .build()
        val root = requestJson(url, PUBLIC_SEARCH_UA)
        val list = root?.optJSONObject("data")?.optJSONArray("list")
        val aggregated = buildList {
            if (list != null) {
                for (index in 0 until list.length()) {
                    parsePublicSong(list.optJSONObject(index))?.let { add(it) }
                }
            }
        }
        if (aggregated.isNotEmpty()) return aggregated
        return searchPcAllTracks(keyword)
    }

    /**
     * 官方 PC 综合搜索的曲目分组（`result_groups[].id == "tracks"`）。
     * 该接口对未登录请求只给官方排序的前几首，没有翻页，作为歌曲搜索的兜底。
     */
    private fun searchPcAllTracks(keyword: String): List<PlatformSearchResult> {
        val url = "$PC_API_HOST/luna/pc/search/all".toHttpUrl().newBuilder()
            .addQueryParameter("aid", "386088")
            .addQueryParameter("device_platform", "web")
            .addQueryParameter("channel", "pc_web")
            .addQueryParameter("cursor", "0")
            .addQueryParameter("count", PAGE_SIZE.toString())
            .addQueryParameter("q", keyword)
            .addQueryParameter("search_method", "input")
            .addQueryParameter("search_id", "")
            .build()
        val groups = requestJson(url, LUNA_PC_UA)?.optJSONArray("result_groups") ?: return emptyList()
        val trackGroup = (0 until groups.length())
            .mapNotNull { groups.optJSONObject(it) }
            .firstOrNull { it.optString("id") == "tracks" }
            ?: return emptyList()
        val data = trackGroup.optJSONArray("data") ?: return emptyList()
        return buildList {
            for (index in 0 until data.length()) {
                val track = data.optJSONObject(index)?.optJSONObject("entity")?.optJSONObject("track")
                    ?: continue
                parsePcTrack(track)?.let { add(it) }
            }
        }
    }

    /** 官方 PC 搜索曲目实体 -> 统一搜索结果。 */
    private fun parsePcTrack(track: JSONObject): PlatformSearchResult? {
        val id = track.optString("id").trim()
        val name = decodeHtmlEntities(track.optString("name").trim())
        if (id.isEmpty() || name.isEmpty()) return null
        val artists = track.optJSONArray("artists")
        val artistNames = buildList {
            if (artists != null) {
                for (index in 0 until artists.length()) {
                    artists.optJSONObject(index)?.optString("name").orEmpty().trim()
                        .takeIf { it.isNotEmpty() }
                        ?.let { add(decodeHtmlEntities(it)) }
                }
            }
        }
        val album = track.optJSONObject("album")
        return PlatformSearchResult(
            type = PlatformSearchType.SONG,
            id = id,
            name = name,
            subtitle = artistNames.joinToString("/"),
            album = decodeHtmlEntities(album?.optString("name").orEmpty().trim()),
            durationMs = track.optLong("duration", 0L),
            coverUrl = coverUrl(album?.optJSONObject("url_cover")),
            webUrl = "https://www.qishui.com/track/$id",
            provider = provider
        )
    }

    /** 歌单 / 歌手：PC 搜索接口（免签名）。 */
    private fun searchSonglist(keyword: String, page: Int, kind: String): List<PlatformSearchResult> {
        val url = "$PC_API_HOST/luna/pc/search/$kind".toHttpUrl().newBuilder()
            .addQueryParameter("aid", "386088")
            .addQueryParameter("device_platform", "web")
            .addQueryParameter("channel", "pc_web")
            .addQueryParameter("cursor", ((page.coerceAtLeast(1) - 1) * PAGE_SIZE).toString())
            .addQueryParameter("count", PAGE_SIZE.toString())
            .addQueryParameter("q", keyword)
            .addQueryParameter("search_method", "input")
            .build()
        val root = requestJson(url, LUNA_PC_UA) ?: return emptyList()
        val data = root.optJSONArray("result_groups")?.optJSONObject(0)?.optJSONArray("data")
            ?: return emptyList()
        return buildList {
            for (index in 0 until data.length()) {
                parse(data.optJSONObject(index))?.let { add(it) }
            }
        }
    }

    /** 公开搜索聚合条目 -> 统一搜索结果。 */
    private fun parsePublicSong(item: JSONObject?): PlatformSearchResult? {
        if (item == null) return null
        val mediaType = item.optString("media_type").trim()
        if (mediaType.isNotEmpty() && !mediaType.equals("music", ignoreCase = true)) return null
        val id = item.optString("item_id").trim().ifEmpty { item.optString("id").trim() }
        val name = decodeHtmlEntities(item.optString("title").trim())
        if (id.isEmpty() || name.isEmpty()) return null
        val author = item.optJSONObject("author_info")
        val artist = author?.optString("name")?.trim().orEmpty()
            .ifEmpty { author?.optString("nickname")?.trim().orEmpty() }
            .ifEmpty { item.optString("author_name").trim() }
        // duration 单位是秒（实测 129 / 179），统一换算成毫秒
        val durationSec = item.optLong("duration", 0L)
        val album = item.optString("collection_name").trim().ifEmpty { item.optString("album_name").trim() }
        return PlatformSearchResult(
            type = PlatformSearchType.SONG,
            id = id,
            name = name,
            subtitle = artist,
            album = decodeHtmlEntities(album),
            durationMs = if (durationSec > 0L) durationSec * 1000L else 0L,
            coverUrl = normalizeImageUrl(item.optString("cover_url")),
            webUrl = "https://www.qishui.com/track/$id",
            provider = provider
        )
    }

    private fun parse(item: JSONObject?): PlatformSearchResult? {
        val entity = item?.optJSONObject("entity") ?: return null
        val playlist = entity.optJSONObject("playlist")
        if (playlist != null) {
            val title = decodeHtmlEntities(playlist.optString("title").trim())
            if (title.isEmpty()) return null
            val id = playlist.optString("id").trim()
            if (id.isEmpty()) return null
            return PlatformSearchResult(
                type = PlatformSearchType.PLAYLIST,
                id = id,
                name = title,
                subtitle = decodeHtmlEntities(
                    playlist.optJSONObject("owner")?.optString("nickname").orEmpty().trim()
                ),
                coverUrl = coverUrl(playlist.optJSONObject("url_cover")),
                extraCount = playlist.optLong("count_tracks"),
                webUrl = "https://www.qishui.com/playlist/$id",
                provider = provider
            )
        }
        val artist = entity.optJSONObject("artist")
        if (artist != null) {
            val name = decodeHtmlEntities(artist.optString("name").trim())
            if (name.isEmpty()) return null
            val id = artist.optString("id").trim()
            if (id.isEmpty()) return null
            return PlatformSearchResult(
                type = PlatformSearchType.ARTIST,
                id = id,
                name = name,
                coverUrl = coverUrl(artist.optJSONObject("url_avatar")),
                extraCount = artist.optLong("count_tracks"),
                webUrl = "https://www.qishui.com/artist/$id",
                provider = provider
            )
        }
        return null
    }

    /** 抖音系图片模板：{urls[0]}{uri}~{template_prefix}-image.image */
    private fun coverUrl(cover: JSONObject?): String? {
        if (cover == null) return null
        val uri = cover.optString("uri").trim().trimStart('/')
        val prefix = cover.optString("template_prefix").trim()
        val host = cover.optJSONArray("urls")?.optString(0)?.trim().orEmpty()
        if (uri.isEmpty()) return null
        if (host.isEmpty()) {
            // 只有 uri 没有 urls 时（部分 PC 搜索结果），luna 图床拼出来会 400/403；
            // 走抖音 aweme 免签名直链，与 MeloX 的做法一致。
            val hasExt = Regex("""\.(jpe?g|png|webp|heic)$""", RegexOption.IGNORE_CASE).containsMatchIn(uri)
            return "https://p3.douyinpic.com/aweme/720x720/$uri" + if (hasExt) "" else ".jpeg"
        }
        val template = if (prefix.isEmpty()) "" else "~$prefix"
        return "$host$uri$template-image.image"
    }

    /** 公开搜索返回的图片地址可能是 `https:/xxx`（缺斜杠），这里补齐。 */
    private fun normalizeImageUrl(raw: String?): String? {
        val url = raw?.trim().orEmpty()
        if (url.isEmpty()) return null
        return when {
            url.startsWith("https:/") && !url.startsWith("https://") ->
                "https://" + url.removePrefix("https:/")
            url.startsWith("http:/") && !url.startsWith("http://") ->
                "http://" + url.removePrefix("http:/")
            else -> url
        }
    }

    private fun requestJson(url: okhttp3.HttpUrl, userAgent: String): JSONObject? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept", "application/json, text/plain, */*")
            .build()
        // 网络异常/非 2xx/空响应体统一收敛成 null：接口被封锁时返回空体，
        // 不兜住异常的话整次搜索会变成错误态，而不是"没有结果"。
        val text = try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                response.body.string().takeIf { it.isNotBlank() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        return text?.let { runCatching { JSONObject(it) }.getOrNull() }
    }

    private companion object {
        const val PAGE_SIZE = 20
        const val SONG_SEARCH_LIMIT = 30
        const val PUBLIC_SEARCH_URL = "https://api-vehicle.volcengine.com/v2/search/type"
        const val PC_API_HOST = "https://api.qishui.com"
        const val PUBLIC_SEARCH_UA = "Mozilla/5.0"
        const val LUNA_PC_UA = "LunaPC/3.0.0(290101097)"
    }
}
