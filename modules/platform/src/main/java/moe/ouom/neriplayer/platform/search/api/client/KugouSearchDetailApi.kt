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
 * File: moe.ouom.neriplayer.platform.search.api.client/KugouSearchDetailApi
 * Created: 2026/12/15
 */

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.platform.search.api.PlatformSearchDetailApi
import moe.ouom.neriplayer.platform.search.api.PlatformSearchProvider
import moe.ouom.neriplayer.platform.search.api.PlatformSearchResult
import moe.ouom.neriplayer.platform.search.api.PlatformSearchType
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * 酷狗搜索结果详情。
 *
 * 搜索结果的「歌单」分类给的是**专辑 id**，歌手给的是 singerid，
 * 三个端点都能用 mobilecdn 的 v3 接口匿名取到（实测歌手歌曲 1905 首可翻页、
 * 歌手专辑 49 张可翻页、专辑 11 首）。
 *
 * 歌曲端点只给 `filename`（"歌手 - 歌名"），没有独立的 songname/singername 字段，
 * 所以名称要从 filename 拆。
 */
class KugouSearchDetailApi(
    private val client: OkHttpClient
) : PlatformSearchDetailApi {

    override val provider: PlatformSearchProvider = PlatformSearchProvider.KUGOU

    override val supportsArtistAlbums: Boolean = true

    override val supportsAlbumTracks: Boolean = true

    override suspend fun collectionTracks(
        rawId: String,
        title: String
    ): List<PlatformSearchResult>? = withContext(Dispatchers.IO) {
        if (rawId.isBlank()) return@withContext null
        requestSongs("album/song", "albumid", rawId, page = 1, pageSize = PAGE_SIZE)
    }

    /** 酷狗搜索结果里的「歌单」本来就是专辑，专辑 id 和取曲目方式一致 */
    override suspend fun albumTracks(
        rawId: String,
        title: String
    ): List<PlatformSearchResult>? = collectionTracks(rawId, title)

    override suspend fun artistTracks(
        rawId: String,
        artistName: String,
        page: Int
    ): List<PlatformSearchResult>? = withContext(Dispatchers.IO) {
        if (rawId.isBlank()) return@withContext null
        requestSongs(
            "singer/song",
            "singerid",
            rawId,
            page = page.coerceAtLeast(1),
            pageSize = ARTIST_PAGE_SIZE
        )
    }

    override suspend fun artistAlbums(
        rawId: String,
        artistName: String,
        page: Int
    ): List<PlatformSearchResult>? = withContext(Dispatchers.IO) {
        if (rawId.isBlank()) return@withContext null
        val root = requestApi(
            path = "singer/album",
            params = listOf(
                "singerid" to rawId,
                "page" to page.coerceAtLeast(1).toString(),
                "pagesize" to ARTIST_ALBUM_PAGE_SIZE.toString()
            )
        ) ?: return@withContext null
        val info = root.optJSONObject("data")?.optJSONArray("info") ?: return@withContext null
        buildList {
            for (index in 0 until info.length()) {
                val item = info.optJSONObject(index) ?: continue
                val albumId = item.optString("albumid").trim()
                val name = item.optString("albumname").trim()
                if (albumId.isEmpty() || name.isEmpty()) continue
                add(
                    PlatformSearchResult(
                        type = PlatformSearchType.PLAYLIST,
                        id = albumId,
                        name = name,
                        subtitle = item.optString("singername").trim().ifBlank { artistName },
                        coverUrl = item.optString("imgurl")
                            .replace("{size}", "400")
                            .trim()
                            .takeIf { it.isNotBlank() }
                            ?.replaceFirst("http://", "https://"),
                        extraCount = item.optInt("songcount", 0).toLong(),
                        webUrl = "https://www.kugou.com/yy/album/$albumId/",
                        extras = item.optString("publishtime").trim()
                            .takeIf { it.isNotEmpty() }
                            ?.let { mapOf("publicTime" to it) }
                            .orEmpty(),
                        provider = provider
                    )
                )
            }
        }
    }

    private fun requestSongs(
        path: String,
        idKey: String,
        id: String,
        page: Int,
        pageSize: Int
    ): List<PlatformSearchResult>? {
        val root = requestApi(
            path = path,
            params = listOf(
                idKey to id,
                "page" to page.toString(),
                "pagesize" to pageSize.toString()
            )
        ) ?: return null
        val info = root.optJSONObject("data")?.optJSONArray("info") ?: return null
        return buildList {
            for (index in 0 until info.length()) {
                val item = info.optJSONObject(index) ?: continue
                val (artist, name) = splitFileName(item.optString("filename").trim())
                if (name.isEmpty()) continue
                val hash = item.optString("hash").trim()
                val audioId = item.optString("audio_id").trim()
                val coverUrl = kugouSongCoverUrl(item)
                add(
                    PlatformSearchResult(
                        type = PlatformSearchType.SONG,
                        id = audioId.ifBlank { hash.ifBlank { name } },
                        name = name,
                        subtitle = artist.ifBlank { item.optString("singername").trim() },
                        album = item.optString("album_name").trim(),
                        durationMs = item.optInt("duration") * 1000L,
                        coverUrl = coverUrl,
                        extras = buildMap {
                            if (hash.isNotBlank()) put("hash", hash)
                            item.optString("320hash").takeIf { it.isNotBlank() }?.let { put("320hash", it) }
                            item.optString("sqhash").takeIf { it.isNotBlank() }?.let { put("sqhash", it) }
                            item.optString("album_id").takeIf { it.isNotBlank() }?.let { put("album_id", it) }
                            item.optString("album_audio_id").takeIf { it.isNotBlank() }
                                ?.let { put("album_audio_id", it) }
                        },
                        provider = provider
                    )
                )
            }
        }
    }

    /** 酷狗 filename 形如「歌手 - 歌名」；没有分隔符时整段当歌名 */
    private fun splitFileName(fileName: String): Pair<String, String> {
        if (fileName.isEmpty()) return "" to ""
        val separator = fileName.indexOf(" - ")
        if (separator <= 0) return "" to fileName
        return fileName.substring(0, separator).trim() to fileName.substring(separator + 3).trim()
    }

    /**
     * mobilecdn.kugou.com 会间歇性在建连后直接 reset（实测同一请求时好时坏），
     * mobilecdnbj.kugou.com 稳定返回同一份数据，所以两个域名依次兜底。
     */
    private fun requestApi(path: String, params: List<Pair<String, String>>): JSONObject? {
        for (host in API_HOSTS) {
            val url = "http://$host/api/v3/$path".toHttpUrl().newBuilder()
                .apply { params.forEach { (key, value) -> addQueryParameter(key, value) } }
                .build()
            val root = requestJson(url.toString()) ?: continue
            if (root.optInt("status", 0) == 1) return root
        }
        return null
    }

    private fun requestJson(url: String): JSONObject? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Referer", "https://www.kugou.com/")
            .build()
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
        val API_HOSTS = listOf("mobilecdnbj.kugou.com", "mobilecdn.kugou.com")
        const val PAGE_SIZE = 100
        const val ARTIST_PAGE_SIZE = 50
        const val ARTIST_ALBUM_PAGE_SIZE = 30
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    }
}
