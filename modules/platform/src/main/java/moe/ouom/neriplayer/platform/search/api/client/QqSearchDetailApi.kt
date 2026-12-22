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
 * File: moe.ouom.neriplayer.platform.search.api.client/QqSearchDetailApi
 * Created: 2026/12/15
 */

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.platform.search.api.PlatformSearchDetailApi
import moe.ouom.neriplayer.platform.search.api.PlatformSearchProvider
import moe.ouom.neriplayer.platform.search.api.PlatformSearchResult
import moe.ouom.neriplayer.platform.search.api.PlatformSearchType
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

/**
 * QQ 音乐搜索结果详情。
 *
 * - 歌单：`fcg_ucc_getcdinfo_byids_cp.fcg`（匿名可用，响应是 JSONP，需要剥壳）
 * - 专辑曲目：`musicu.fcg` 的 `music.musichallAlbum.AlbumSongList`（免签，匿名可用）
 * - 歌手歌曲 / 歌手专辑：QQ 的歌手接口（v8 `fcg_v8_singer_track_cgi`、`musichallSinger.*`）
 *   实测已 404 或要登录，改用签名聚合搜索按歌手名取歌曲（search_type=0）和专辑（search_type=2），
 *   再按 singer mid / 歌手名过滤，保证只留该歌手的作品。
 *   注意：这是「搜索结果里的热门 / 相关作品」，不是官方歌手页的全量列表。
 */
class QqSearchDetailApi(
    private val client: OkHttpClient
) : PlatformSearchDetailApi {

    override val provider: PlatformSearchProvider = PlatformSearchProvider.QQ

    override val supportsArtistAlbums: Boolean = true

    override val supportsAlbumTracks: Boolean = true

    override suspend fun collectionTracks(
        rawId: String,
        title: String
    ): List<PlatformSearchResult>? = withContext(Dispatchers.IO) {
        if (rawId.isBlank()) return@withContext null
        val url = "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg".toHttpUrl().newBuilder()
            .addQueryParameter("type", "1")
            .addQueryParameter("json", "1")
            .addQueryParameter("utf8", "1")
            .addQueryParameter("onlysong", "0")
            .addQueryParameter("new_format", "1")
            .addQueryParameter("disstid", rawId)
            .addQueryParameter("loginUin", "0")
            .addQueryParameter("hostUin", "0")
            .addQueryParameter("format", "json")
            .addQueryParameter("inCharset", "utf8")
            .addQueryParameter("outCharset", "utf-8")
            .addQueryParameter("notice", "0")
            .addQueryParameter("platform", "yqq.json")
            .addQueryParameter("needNewCode", "0")
            .build()
        val body = requestText(url.toString()) ?: return@withContext null
        val root = parseJsonpObject(body) ?: return@withContext null
        if (root.optInt("code", -1) != 0) return@withContext null
        val cd = root.optJSONArray("cdlist")?.optJSONObject(0) ?: return@withContext null
        val list = cd.optJSONArray("songlist") ?: return@withContext null
        parseSongs(list)
    }

    override suspend fun albumTracks(
        rawId: String,
        title: String
    ): List<PlatformSearchResult>? = withContext(Dispatchers.IO) {
        if (rawId.isBlank()) return@withContext null
        val songs = JSONArray()
        var begin = 0
        var total = Int.MAX_VALUE
        var lastFirstMid = ""
        while (begin < total && begin < ALBUM_MAX_TRACKS) {
            val data = requestAlbumSongPage(rawId, begin, ALBUM_PAGE_SIZE) ?: break
            total = data.optInt("totalNum", 0)
            val list = data.optJSONArray("songList") ?: break
            if (list.length() == 0) break
            // 服务端若忽略 begin，再取也只是同一页
            val firstMid = list.optJSONObject(0)?.optJSONObject("songInfo")?.optString("mid").orEmpty()
            if (firstMid.isNotEmpty() && firstMid == lastFirstMid) break
            lastFirstMid = firstMid
            for (index in 0 until list.length()) {
                val item = list.optJSONObject(index) ?: continue
                songs.put(item.optJSONObject("songInfo") ?: item)
            }
            begin += list.length()
        }
        if (songs.length() == 0) return@withContext null
        parseSongs(songs)
    }

    override suspend fun artistTracks(
        rawId: String,
        artistName: String,
        page: Int
    ): List<PlatformSearchResult>? = withContext(Dispatchers.IO) {
        if (artistName.isBlank()) return@withContext null
        val body = desktopSearch(artistName, page, SEARCH_TYPE_SONG) ?: return@withContext null
        val list = body.optJSONObject("song")?.optJSONArray("list") ?: return@withContext null
        parseSongs(filterBySinger(list, rawId, artistName))
    }

    override suspend fun artistAlbums(
        rawId: String,
        artistName: String,
        page: Int
    ): List<PlatformSearchResult>? = withContext(Dispatchers.IO) {
        if (artistName.isBlank()) return@withContext null
        val body = desktopSearch(artistName, page, SEARCH_TYPE_ALBUM) ?: return@withContext null
        val list = body.optJSONArray("album")
            ?: body.optJSONObject("album")?.optJSONArray("list")
            ?: return@withContext null
        parseAlbums(list, rawId, artistName)
    }

    /** 只保留该歌手参与演唱的歌曲；mid 对不上时按歌手名兜底 */
    private fun filterBySinger(list: JSONArray, rawId: String, artistName: String): JSONArray {
        val kept = JSONArray()
        for (index in 0 until list.length()) {
            val item = list.optJSONObject(index) ?: continue
            val singers = item.optJSONArray("singer")
            var matched = false
            for (singerIndex in 0 until (singers?.length() ?: 0)) {
                val singer = singers?.optJSONObject(singerIndex) ?: continue
                val mid = singer.optString("mid").trim()
                val name = singer.optString("name").trim()
                if (rawId.isNotBlank() && mid.equals(rawId, ignoreCase = true)) {
                    matched = true
                    break
                }
                if (name.isNotBlank() && name.equals(artistName, ignoreCase = true)) {
                    matched = true
                    break
                }
            }
            if (matched) kept.put(item)
        }
        return kept
    }

    /** 只保留该歌手的专辑；mid 对不上时按歌手名兜底 */
    private fun parseAlbums(
        list: JSONArray,
        rawId: String,
        artistName: String
    ): List<PlatformSearchResult> = buildList {
        for (index in 0 until list.length()) {
            val item = list.optJSONObject(index) ?: continue
            val mid = item.optString("albumMID").trim()
            val name = item.optString("albumName").trim()
            if (mid.isEmpty() || name.isEmpty()) continue
            val singerMid = item.optString("singerMID").trim()
            val singerName = item.optString("singerName").trim()
            val matched = (rawId.isNotBlank() && singerMid.equals(rawId, ignoreCase = true)) ||
                (singerName.isNotBlank() && singerName.equals(artistName, ignoreCase = true))
            if (!matched) continue
            add(
                PlatformSearchResult(
                    type = PlatformSearchType.PLAYLIST,
                    id = mid,
                    name = name,
                    subtitle = singerName.ifBlank { artistName },
                    coverUrl = "https://y.qq.com/music/photo_new/T002R800x800M000$mid.jpg",
                    webUrl = "https://y.qq.com/n/ryqq/albumDetail/$mid",
                    extras = item.optString("publicTime").trim()
                        .takeIf { it.isNotEmpty() }
                        ?.let { mapOf("publicTime" to it) }
                        .orEmpty(),
                    provider = provider
                )
            )
        }
    }

    private fun parseSongs(list: JSONArray): List<PlatformSearchResult> = buildList {
        for (index in 0 until list.length()) {
            val song = list.optJSONObject(index) ?: continue
            val mid = song.optString("mid").ifBlank { song.optString("songmid") }.trim()
            val name = song.optString("name").ifBlank { song.optString("songname") }.trim()
            if (mid.isEmpty() || name.isEmpty()) continue
            val singers = song.optJSONArray("singer")
            val artistNames = buildList {
                for (singerIndex in 0 until (singers?.length() ?: 0)) {
                    singers?.optJSONObject(singerIndex)?.optString("name")?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { add(it) }
                }
            }
            val album = song.optJSONObject("album")
            val albumMid = album?.optString("mid").orEmpty().trim()
            add(
                PlatformSearchResult(
                    type = PlatformSearchType.SONG,
                    id = mid,
                    name = name,
                    subtitle = artistNames.joinToString("/"),
                    album = album?.optString("name").orEmpty()
                        .ifBlank { song.optString("albumname") }
                        .trim(),
                    durationMs = song.optInt("interval") * 1000L,
                    coverUrl = albumMid.takeIf { it.isNotEmpty() }
                        ?.let { "https://y.qq.com/music/photo_new/T002R800x800M000$it.jpg" },
                    webUrl = "https://y.qq.com/n/ryqq/songDetail/$mid",
                    provider = provider
                )
            )
        }
    }

    /** PC 客户端聚合搜索（带 zzc 签名），返回 `data.body` */
    private fun desktopSearch(keyword: String, page: Int, searchType: Int): JSONObject? {
        val payload = desktopSearchBody(keyword, page, searchType)
        val url = "https://u.y.qq.com/cgi-bin/musics.fcg?sign=${qqZzcSign(payload)}".toHttpUrl()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_USER_AGENT)
            .header("Content-Type", "application/json")
            .header("Referer", "https://y.qq.com/")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val root = runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                response.body.string().takeIf { it.isNotBlank() }?.let { runCatching { JSONObject(it) }.getOrNull() }
            }
        }.getOrNull() ?: return null
        val service = root.optJSONObject("music.search.SearchCgiService") ?: return null
        if (service.optInt("code", -1) != 0) return null
        return service.optJSONObject("data")?.optJSONObject("body")
    }

    /** 专辑曲目分页（免签 musicu.fcg，GET + data 查询参数），返回 `data` */
    private fun requestAlbumSongPage(albumMid: String, begin: Int, num: Int): JSONObject? {
        val payload = JSONObject()
            .put(
                ALBUM_SONG_MODULE,
                JSONObject()
                    .put("module", ALBUM_SONG_MODULE)
                    .put("method", "GetAlbumSongList")
                    .put(
                        "param",
                        JSONObject()
                            .put("albumMid", albumMid)
                            .put("begin", begin)
                            .put("num", num)
                    )
            )
            .put(
                "comm",
                JSONObject()
                    .put("ct", "19")
                    .put("cv", "1859")
                    .put("uin", "0")
                    .put("format", "json")
            )
            .toString()
        // 实测该接口 POST 会返回 code=500001，必须走 GET + data 查询参数
        val url = "https://u.y.qq.com/cgi-bin/musicu.fcg".toHttpUrl().newBuilder()
            .addQueryParameter("format", "json")
            .addQueryParameter("inCharset", "utf-8")
            .addQueryParameter("outCharset", "utf-8")
            .addQueryParameter("notice", "0")
            .addQueryParameter("platform", "yqq.json")
            .addQueryParameter("needNewCode", "0")
            .addQueryParameter("data", payload)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_USER_AGENT)
            .header("Referer", "https://y.qq.com/")
            .get()
            .build()
        val root = runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                response.body.string().takeIf { it.isNotBlank() }?.let { runCatching { JSONObject(it) }.getOrNull() }
            }
        }.getOrNull() ?: return null
        val node = root.optJSONObject(ALBUM_SONG_MODULE) ?: return null
        if (node.optInt("code", -1) != 0) return null
        return node.optJSONObject("data")
    }

    /** 与搜索接口同一套 PC 客户端聚合搜索请求体（签名针对整段字符串计算） */
    private fun desktopSearchBody(keyword: String, page: Int, searchType: Int): String {
        val searchId = buildString {
            repeat(32) { append(HEX[Random.nextInt(HEX.length)]) }
            repeat(5) { append(('0'.code + Random.nextInt(10)).toChar()) }
        }
        val param = JSONObject()
            .put("grp", 1)
            .put("num_per_page", PAGE_SIZE)
            .put("page_num", page.coerceAtLeast(1))
            .put("query", keyword)
            .put("remoteplace", "txt.newclient.top")
            .put("search_type", searchType)
            .put("searchid", searchId)
        val service = JSONObject()
            .put("module", "music.search.SearchCgiService")
            .put("method", "DoSearchForQQMusicDesktop")
            .put("param", param)
        val comm = JSONObject()
            .put("_channelid", "0")
            .put("_os_version", "6.2.9200-2")
            .put("ct", "19")
            .put("cv", "2151")
            .put("guid", "1F70E520B2EAA7D25E11760783C53CA9")
            .put("patch", "118")
            .put("tmeAppID", "qqmusic")
            .put("tmeLoginType", 0)
            .put("uin", "0")
            .put("wid", "7223299733393904640")
        return JSONObject().put("comm", comm).put("music.search.SearchCgiService", service).toString()
    }

    private fun requestText(url: String): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", WEB_USER_AGENT)
            .header("Referer", "https://y.qq.com/")
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                response.body.string().takeIf { it.isNotBlank() }
            }
        }.getOrNull()
    }

    /** 响应可能是 `jsonCallback({...})` 形式的 JSONP，取最外层大括号之间的内容再解析 */
    private fun parseJsonpObject(raw: String): JSONObject? {
        val trimmed = raw.trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching { JSONObject(trimmed.substring(start, end + 1)) }.getOrNull()
    }

    private companion object {
        const val PAGE_SIZE = 50
        const val SEARCH_TYPE_SONG = 0
        const val SEARCH_TYPE_ALBUM = 2
        const val ALBUM_SONG_MODULE = "music.musichallAlbum.AlbumSongList"
        const val ALBUM_PAGE_SIZE = 100
        const val ALBUM_MAX_TRACKS = 500
        const val HEX = "0123456789ABCDEF"
        const val WEB_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
        const val DESKTOP_USER_AGENT = "QQMusic 14090508(android 12)"
        val JSON_MEDIA_TYPE = "application/json".toMediaType()
    }
}
