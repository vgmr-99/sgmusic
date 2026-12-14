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
 * File: moe.ouom.neriplayer.platform.search.api.client/QQPlatformSearchApi
 * Created: 2026/11/12
 */

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.platform.search.api.PlatformSearchApi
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
import java.security.MessageDigest
import java.util.Locale
import kotlin.random.Random

/**
 * QQ 音乐搜索（歌曲 / 歌单 / 歌手）。
 *
 * - 歌曲：沿用 soso 的两个匿名 CGI（`client_search_cp` / `search_for_qq_cp`），
 *   主端点被风控时自动切换备用路径，避开间歇性空结果。
 * - 歌单 / 歌手：soso 的旧端点只返回歌曲，改用 PC 客户端的 `musics.fcg` 聚合搜索，
 *   按 search_type 取 songlist / singer，匿名可用，请求需带 zzc 签名。
 */
class QQPlatformSearchApi(
    private val client: OkHttpClient
) : PlatformSearchApi {

    override val provider: PlatformSearchProvider = PlatformSearchProvider.QQ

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
            PlatformSearchType.PLAYLIST -> searchByDesktop(keyword, safePage, SEARCH_TYPE_PLAYLIST, "songlist")
            PlatformSearchType.ARTIST -> searchByDesktop(keyword, safePage, SEARCH_TYPE_ARTIST, "singer")
        }
    }

    // ---------- 歌曲：签名接口为主，旧 soso 端点兜底 ----------

    private fun searchSongs(keyword: String, page: Int): List<PlatformSearchResult> {
        // 主：签名聚合接口（旧 soso 端点已被风控/下线，只剩兜底价值）
        searchByDesktop(keyword, page, SEARCH_TYPE_SONG, "song")
            .takeIf { it.isNotEmpty() }
            ?.let { return it }
        for (path in SEARCH_PATHS) {
            val root = fetchJsonWithRetry(path, keyword, page) ?: continue
            val list = root.optJSONObject("data")?.optJSONObject("song")?.optJSONArray("list")
                ?: continue
            val results = parseSongs(list)
            if (results.isNotEmpty()) return results
        }
        return emptyList()
    }

    /** 兼容新旧两套字段名：新签名接口用 mid/name/album{}，旧 soso 端点用 songmid/songname/albumname */
    private fun parseSongs(list: JSONArray): List<PlatformSearchResult> = buildList {
        for (index in 0 until list.length()) {
            val song = list.optJSONObject(index) ?: continue
            val name = song.optString("name").ifBlank { song.optString("songname") }.trim()
            val mid = song.optString("mid").ifBlank { song.optString("songmid") }.trim()
            if (name.isEmpty() || mid.isEmpty()) continue
            val singers = song.optJSONArray("singer")
            val artistNames = buildList {
                for (i in 0 until (singers?.length() ?: 0)) {
                    singers?.optJSONObject(i)?.optString("name")?.trim()?.takeIf { it.isNotEmpty() }
                        ?.let { add(it) }
                }
            }
            val albumObj = song.optJSONObject("album")
            val albumName = albumObj?.optString("name").orEmpty()
                .ifBlank { song.optString("albumname") }.trim()
            val albumMid = albumObj?.optString("mid").orEmpty()
                .ifBlank { song.optString("albummid") }.trim()
            add(
                PlatformSearchResult(
                    type = PlatformSearchType.SONG,
                    id = mid,
                    name = name,
                    subtitle = artistNames.joinToString("/"),
                    album = albumName,
                    durationMs = song.optInt("interval") * 1000L,
                    coverUrl = albumMid.takeIf { it.isNotEmpty() }
                        ?.let { "https://y.qq.com/music/photo_new/T002R800x800M000$it.jpg" },
                    webUrl = "https://y.qq.com/n/ryqq/songDetail/$mid",
                    provider = provider
                )
            )
        }
    }

    /**
     * 端点被风控时可能直接返回非 2xx / 空响应体，这类瞬时失败补一次重试；
     * 「返回了合法 JSON 但列表为空」不重试，直接交给下一个备用 CGI。
     */
    private fun fetchJsonWithRetry(path: String, keyword: String, page: Int): JSONObject? =
        fetchJson(path, keyword, page) ?: fetchJson(path, keyword, page)

    private fun fetchJson(path: String, keyword: String, page: Int): JSONObject? {
        val url = "https://c.y.qq.com/soso/fcgi-bin/$path".toHttpUrl().newBuilder()
            .addQueryParameter("format", "json")
            .addQueryParameter("n", PAGE_SIZE.toString())
            .addQueryParameter("p", page.coerceAtLeast(1).toString())
            .addQueryParameter("w", keyword)
            .addQueryParameter("cr", "1")
            .addQueryParameter("g_tk", "5381")
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Referer", "https://y.qq.com/")
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                response.body.string().takeIf { it.isNotBlank() }?.let { runCatching { JSONObject(it) }.getOrNull() }
            }
        }.getOrNull()
    }

    // ---------- 歌单 / 歌手：PC 客户端聚合搜索（带签名） ----------

    private fun searchByDesktop(
        keyword: String,
        page: Int,
        searchType: Int,
        listKey: String
    ): List<PlatformSearchResult> {
        val payload = desktopSearchBody(keyword, page, searchType).toString()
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
        }.getOrNull() ?: return emptyList()
        val service = root.optJSONObject("music.search.SearchCgiService") ?: return emptyList()
        if (service.optInt("code", -1) != 0) return emptyList()
        val body = service.optJSONObject("data")?.optJSONObject("body") ?: return emptyList()
        // 歌单/歌手的 body.listKey 直接是数组；歌曲的 body.song 是 {list:[...]} 再包一层
        val list = body.optJSONArray(listKey)
            ?: body.optJSONObject(listKey)?.optJSONArray("list")
            ?: return emptyList()
        return when (searchType) {
            SEARCH_TYPE_SONG -> parseSongs(list)
            SEARCH_TYPE_PLAYLIST -> parsePlaylists(list)
            SEARCH_TYPE_ARTIST -> parseArtists(list)
            else -> emptyList()
        }
    }

    private fun parsePlaylists(list: JSONArray): List<PlatformSearchResult> = buildList {
        for (index in 0 until list.length()) {
            val item = list.optJSONObject(index) ?: continue
            val id = item.optString("dissid").trim()
            val name = item.optString("dissname").trim()
            if (id.isEmpty() || name.isEmpty()) continue
            val cover = item.optString("imgurl").trim().takeIf { it.isNotEmpty() }
                ?.replace("http://", "https://")
            val owner = item.optJSONObject("creator")?.optString("name")?.trim().orEmpty()
            // 实测 musics.fcg 的歌单条目只给 song_count（20 条全部带），没有 songnum；
            // 旧字段保留作兜底，避免接口改回去时曲目数变 0
            val count = item.optInt("song_count", item.optInt("songnum", 0)).toLong()
            add(
                PlatformSearchResult(
                    type = PlatformSearchType.PLAYLIST,
                    id = id,
                    name = name,
                    subtitle = owner,
                    coverUrl = cover,
                    extraCount = count,
                    webUrl = "https://y.qq.com/n/ryqq/playlist/$id",
                    provider = provider
                )
            )
        }
    }

    private fun parseArtists(list: JSONArray): List<PlatformSearchResult> = buildList {
        for (index in 0 until list.length()) {
            val item = list.optJSONObject(index) ?: continue
            val mid = item.optString("singerMID").trim()
            val name = item.optString("singerName").trim()
            if (name.isEmpty()) continue
            val cover = item.optString("singerPic").trim().takeIf { it.isNotEmpty() }
                ?.replace("http://", "https://")
            val songCount = item.optInt("songNum", 0)
            val albumCount = item.optInt("albumNum", 0)
            val subtitle = buildString {
                if (songCount > 0) append("${songCount} 首歌曲")
                if (albumCount > 0) {
                    if (isNotEmpty()) append(" · ")
                    append("${albumCount} 张专辑")
                }
            }
            add(
                PlatformSearchResult(
                    type = PlatformSearchType.ARTIST,
                    id = mid.ifEmpty { name },
                    name = name,
                    subtitle = subtitle,
                    coverUrl = cover,
                    webUrl = mid.takeIf { it.isNotEmpty() }
                        ?.let { "https://y.qq.com/n/ryqq/singer/$it" },
                    provider = provider
                )
            )
        }
    }

    private fun desktopSearchBody(keyword: String, page: Int, searchType: Int): JSONObject {
        val searchId = buildString {
            repeat(32) { append(HEX[Random.nextInt(HEX.length)]) }
            repeat(5) { append(('0'.code + Random.nextInt(10)).toChar()) }
        }
        val param = JSONObject()
            .put("grp", 1)
            .put("num_per_page", PAGE_SIZE)
            .put("page_num", page)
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
        return JSONObject().put("comm", comm).put("music.search.SearchCgiService", service)
    }

    companion object {
        private const val PAGE_SIZE = 20
        private const val SEARCH_TYPE_SONG = 0
        private const val SEARCH_TYPE_PLAYLIST = 3
        private const val SEARCH_TYPE_ARTIST = 1
        private const val HEX = "0123456789ABCDEF"

        // 主端点失效时按序降级；两个路径同域不同 CGI，风控策略独立。
        val SEARCH_PATHS = listOf("client_search_cp", "search_for_qq_cp")
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
        private const val DESKTOP_USER_AGENT = "QQMusic 14090508(android 12)"
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()
    }
}

/** 生成 QQ 音乐 musics.fcg 所需的 zzc 签名。 */
internal fun qqZzcSign(payload: String): String {
    val hash = MessageDigest.getInstance("SHA-1")
        .digest(payload.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(Locale.US, it.toInt() and 0xFF) }
    val pick = { indexes: IntArray ->
        buildString { for (i in indexes) if (i < hash.length) append(hash[i]) }
    }
    val part1 = pick(intArrayOf(23, 14, 6, 36, 16, 40, 7, 19))
    val part2 = pick(intArrayOf(16, 1, 32, 12, 19, 27, 8, 5))
    val scramble = intArrayOf(
        89, 39, 179, 150, 218, 82, 58, 252, 177, 52,
        186, 123, 120, 64, 242, 133, 143, 161, 121, 179
    )
    val bytes = ByteArray(scramble.size) { i ->
        (scramble[i] xor hash.substring(i * 2, i * 2 + 2).toInt(16)).toByte()
    }
    val b64 = base64NoPadding(bytes).filter { it != '/' && it != '+' && it != '=' }
    return ("zzc$part1$b64$part2").lowercase(Locale.US)
}

/** 手写 Base64，避免依赖 android.util.Base64（纯 JVM 单测环境不可用）。 */
private fun base64NoPadding(bytes: ByteArray): String {
    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    val out = StringBuilder()
    var i = 0
    while (i < bytes.size) {
        val b0 = bytes[i].toInt() and 0xFF
        val b1 = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xFF else -1
        val b2 = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xFF else -1
        out.append(alphabet[b0 shr 2])
        out.append(alphabet[((b0 and 0x3) shl 4) or if (b1 >= 0) (b1 shr 4) else 0])
        if (b1 >= 0) {
            out.append(alphabet[((b1 and 0xF) shl 2) or if (b2 >= 0) (b2 shr 6) else 0])
        }
        if (b2 >= 0) {
            out.append(alphabet[b2 and 0x3F])
        }
        i += 3
    }
    return out.toString()
}
