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
 * File: moe.ouom.neriplayer.platform.search.api.client/KuwoSearchApi
 * Created: 2026/11/13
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
import org.json.JSONObject

/**
 * 酷我音乐搜索。
 *
 * search.kuwo.cn/r.s 是明文的，游客可用，返回的是单引号 JS 字面量而不是标准 JSON
 * （org.json 的 JSONTokener 同时接受单引号和双引号，所以能直接解析）。
 *
 * 三类搜索走同一个端点，靠 `ft` 区分，返回体里的列表字段不同：
 * - 歌曲：`ft=music` → `abslist[]`（DC_TARGETID / NAME / ARTIST / ALBUM / DURATION）
 * - 歌单（专辑）：`ft=album` → `albumlist[]`（albumid / name / artist / img / musiccnt）
 * - 歌手：`ft=artist` → `abslist[]`（ARTISTID / ARTIST / hts_PICPATH / SONGNUM）
 */
class KuwoSearchApi(
    private val client: OkHttpClient
) : PlatformSearchApi {

    override val provider: PlatformSearchProvider = PlatformSearchProvider.KUWO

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
            PlatformSearchType.SONG -> parseSongs(requestRoot(keyword, FT_MUSIC, safePage))
            PlatformSearchType.PLAYLIST -> parseAlbums(requestRoot(keyword, FT_ALBUM, safePage))
            PlatformSearchType.ARTIST -> parseArtists(requestRoot(keyword, FT_ARTIST, safePage))
        }
    }

    /** 拉一次搜索响应；瞬时失败（连接重置 / 非 2xx / 空响应体）再补一次，避免一次抖动就空结果 */
    private fun requestRoot(keyword: String, ft: String, page: Int): JSONObject? {
        val url = "http://search.kuwo.cn/r.s".toHttpUrl().newBuilder()
            .addQueryParameter("all", keyword)
            .addQueryParameter("ft", ft)
            .addQueryParameter("itemset", "web_2013")
            .addQueryParameter("client", "kt")
            .addQueryParameter("pn", ((page - 1) * PAGE_SIZE).toString())
            .addQueryParameter("rn", PAGE_SIZE.toString())
            .addQueryParameter("rformat", "json")
            .addQueryParameter("encoding", "utf8")
            .build()
            .toString()
        val raw = requestText(url) ?: requestText(url) ?: return null
        return runCatching { JSONObject(toJsonLiteral(raw)) }.getOrNull()
    }

    private fun parseSongs(root: JSONObject?): List<PlatformSearchResult> {
        val list = root?.optJSONArray("abslist") ?: return emptyList()
        return buildList {
            for (index in 0 until list.length()) {
                val item = list.optJSONObject(index) ?: continue
                val rid = item.optString("DC_TARGETID", "").trim()
                val name = item.optString("NAME", "").cleanKuwoText()
                if (rid.isEmpty() || name.isEmpty()) continue
                add(
                    PlatformSearchResult(
                        type = PlatformSearchType.SONG,
                        id = rid,
                        name = name,
                        subtitle = item.optString("ARTIST", "").cleanKuwoText(),
                        album = item.optString("ALBUM", "").cleanKuwoText(),
                        durationMs = item.optString("DURATION", "0").toLongOrNull()?.times(1000L) ?: 0L,
                        provider = provider,
                        extras = mapOf("rid" to rid)
                    )
                )
            }
        }
    }

    /** 歌单分类用专辑顶替：酷我匿名接口只开放专辑搜索 */
    private fun parseAlbums(root: JSONObject?): List<PlatformSearchResult> {
        val list = root?.optJSONArray("albumlist") ?: return emptyList()
        return buildList {
            for (index in 0 until list.length()) {
                val item = list.optJSONObject(index) ?: continue
                val albumId = item.optString("albumid", "")
                    .ifBlank { item.optString("DC_TARGETID", "") }
                    .trim()
                val name = item.optString("name", "")
                    .ifBlank { item.optString("title", "") }
                    .cleanKuwoText()
                if (albumId.isEmpty() || name.isEmpty()) continue
                add(
                    PlatformSearchResult(
                        type = PlatformSearchType.PLAYLIST,
                        id = albumId,
                        name = name,
                        subtitle = item.optString("artist", "").cleanKuwoText(),
                        coverUrl = item.optString("hts_img", "")
                            .ifBlank { item.optString("img", "") }
                            .trim()
                            .takeIf { it.isNotBlank() }
                            ?.replaceFirst("http://", "https://"),
                        extraCount = item.optString("musiccnt", "0").toLongOrNull() ?: 0L,
                        webUrl = "https://www.kuwo.cn/album_detail/$albumId",
                        provider = provider
                    )
                )
            }
        }
    }

    private fun parseArtists(root: JSONObject?): List<PlatformSearchResult> {
        val list = root?.optJSONArray("abslist") ?: return emptyList()
        val basePicPath = root.optString("BASEPICPATH", "").trim()
        return buildList {
            for (index in 0 until list.length()) {
                val item = list.optJSONObject(index) ?: continue
                val artistId = item.optString("ARTISTID", "")
                    .ifBlank { item.optString("DC_TARGETID", "") }
                    .trim()
                val name = item.optString("ARTIST", "").cleanKuwoText()
                if (artistId.isEmpty() || name.isEmpty()) continue
                add(
                    PlatformSearchResult(
                        type = PlatformSearchType.ARTIST,
                        id = artistId,
                        name = name,
                        coverUrl = item.optString("hts_PICPATH", "")
                            .ifBlank {
                                val picPath = item.optString("PICPATH", "").trim()
                                if (picPath.isEmpty()) "" else basePicPath + picPath
                            }
                            .trim()
                            .takeIf { it.isNotBlank() }
                            ?.replaceFirst("http://", "https://"),
                        extraCount = item.optString("SONGNUM", "0").toLongOrNull() ?: 0L,
                        webUrl = "https://m.kuwo.cn/newh5app/singers/$artistId?id=$artistId",
                        provider = provider
                    )
                )
            }
        }
    }

    /**
     * 把单引号 JS 字面量转成标准 JSON。
     *
     * 酷我的 r.s 返回形如 {'key':'value',...}；绝大多数响应以 `{` 开头且 org.json
     * 能直接吃单引号，这种情况原样返回。只有响应不以 `{` 开头时才做引号替换。
     */
    private fun toJsonLiteral(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("{")) return trimmed
        return buildString(trimmed.length) {
            var index = 0
            while (index < trimmed.length) {
                val ch = trimmed[index]
                when (ch) {
                    '\'' -> append('"')
                    '\\' -> {
                        val next = trimmed.getOrNull(index + 1)
                        if (next == '\'') {
                            append('\'')
                            index++
                        } else {
                            append(ch)
                        }
                    }
                    else -> append(ch)
                }
                index++
            }
        }
    }

    /** 酷我返回体里带 HTML 实体（&nbsp; 等），直接显示会出现"Six&nbsp;Degrees"这种脏字面。 */
    private fun String.cleanKuwoText(): String = replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .trim()

    private fun requestText(url: String): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json, text/plain, */*")
            .header("Referer", "https://www.kuwo.cn/")
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                response.body.string().takeIf { it.isNotBlank() }
            }
        }.getOrNull()
    }

    private companion object {
        const val PAGE_SIZE = 20
        const val FT_MUSIC = "music"
        const val FT_ALBUM = "album"
        const val FT_ARTIST = "artist"
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    }
}
