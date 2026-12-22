package moe.ouom.neriplayer.platform.account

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
 * File: moe.ouom.neriplayer.platform.account/AccountPlaylistApi
 * Created: 2026/12/14
 */

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.common.logging.NPLogger
import moe.ouom.neriplayer.platform.auth.GenericCookieAuthRepository
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * 登录账号的个人歌单：QQ 音乐（fcg_user_diss）与酷狗（/v7/get_all_list）。
 * 无登录态返回 null。
 */
class AccountPlaylistApi(
    private val client: OkHttpClient,
    private val qqCookieRepo: GenericCookieAuthRepository?,
    private val kugouCookieRepo: GenericCookieAuthRepository? = null,
    private val qishuiCookieRepo: GenericCookieAuthRepository? = null
) {
    private val qishuiCarClient: QishuiCarClient? by lazy {
        qishuiCookieRepo?.let { repo ->
            QishuiCarClient(client) { repo.getCookiesOnce() }
        }
    }
    private val kugouAccountClient: KugouAccountClient? by lazy {
        kugouCookieRepo?.let { repo ->
            KugouAccountClient(client, { repo.getCookiesOnce() }) { updated ->
                repo.mergeCookies(updated)
            }
        }
    }

    /** 酷狗最近一次请求失败的可读原因（20017/20028 等区分提示）；成功时为 null。 */
    val kugouLastErrorHint: String?
        get() = kugouAccountClient?.lastErrorHint
    data class AccountPlaylist(
        val id: String,
        val name: String,
        val coverUrl: String,
        val trackCount: Int
    )

    data class AccountSong(
        val audioId: String,
        val name: String,
        val artist: String,
        val album: String,
        val durationMs: Long,
        val coverUrl: String?
    )

    /**
     * 个人资料分类：把"我喜欢/收藏歌单/收藏专辑/收藏歌手"统一成一种卡片模型，
     * 供 UI 聚合页直接渲染。id 带前缀区分类型，避免与真实歌单 id 冲突。
     */
    enum class ProfileKind { FAVORITE_SONGS, COLLECTED_PLAYLIST, COLLECTED_ALBUM, FOLLOWED_ARTIST }

    data class AccountProfileItem(
        val kind: ProfileKind,
        val id: String,
        val name: String,
        val subtitle: String = "",
        val coverUrl: String = ""
    ) {
        /** 供歌单详情/歌手详情路由使用的稳定 key */
        val routeKey: String get() = "profile:${kind.name}:$id"
    }

    /** 当前账号创建的歌单列表；无登录态或失败返回 null */
    suspend fun qqUserPlaylists(): List<AccountPlaylist>? {
        val repo = qqCookieRepo ?: return null
        val cookies = repo.getCookiesOnce()
        val uin = qqUin(cookies) ?: return null
        val cookieString = cookieHeader(cookies)
        // 修复：旧的 fcg_user_diss 端点已下线（实测 404），改用社区验证可用的 fcg_user_created_diss
        val url = "https://c.y.qq.com/rsc/fcgi-bin/fcg_user_created_diss".toHttpUrl().newBuilder()
            .addQueryParameter("hostuin", uin)
            .addQueryParameter("sin", "0")
            .addQueryParameter("size", "100")
            .addQueryParameter("format", "json")
            .addQueryParameter("inCharset", "utf8")
            .addQueryParameter("outCharset", "utf-8")
            .build()
        return withContext(Dispatchers.IO) {
            fetchList(url, cookieString)?.let { parseCreatedPlaylists(it, uin) }
        }
    }

    /**
     * QQ 个人资料聚合：我喜欢歌曲（reqtype=1）、收藏歌单（reqtype=3）、
     * 收藏专辑（reqtype=2）、收藏歌手（reqtype=6）。
     * 统一走 fcg_get_profile_order_asset，靠 Cookie 识别登录态。
     */
    suspend fun qqProfileItems(): List<AccountProfileItem>? {
        val repo = qqCookieRepo ?: return null
        val cookies = repo.getCookiesOnce()
        val uin = qqUin(cookies) ?: return null
        val cookieString = cookieHeader(cookies)
        return withContext(Dispatchers.IO) {
            val items = mutableListOf<AccountProfileItem>()
            // 我喜欢的歌曲：读取总数，>0 才展示入口
            val favoriteRoot = fetchList(profileOrderUrl(uin, "1", 0, 1), cookieString)
            val favoriteCount = favoriteRoot?.optJSONObject("data")?.optInt("totalsong", 0) ?: 0
            if (favoriteCount > 0) {
                val cover = favoriteRoot?.optJSONObject("data")
                    ?.optJSONArray("songlist")?.optJSONObject(0)
                    ?.optJSONObject("data")?.optString("albummid").orEmpty()
                    .let { mid -> if (mid.isNotBlank()) qqAlbumCover(mid) else "" }
                items += AccountProfileItem(
                    kind = ProfileKind.FAVORITE_SONGS,
                    id = "favorite",
                    name = "我喜欢的歌曲",
                    subtitle = "$favoriteCount 首",
                    coverUrl = cover
                )
            }
            // 收藏歌单 reqtype=3 / 收藏专辑 reqtype=2 / 收藏歌手 reqtype=6
            parseProfilePlaylists(fetchList(profileOrderUrl(uin, "3", 0, 50), cookieString), items)
            parseProfileAlbums(fetchList(profileOrderUrl(uin, "2", 0, 50), cookieString), items)
            parseProfileArtists(fetchList(profileOrderUrl(uin, "6", 0, 50), cookieString), items)
            items
        }
    }

    /** 我喜欢的歌曲列表（分页 song_begin/song_num 由 reqtype=1 接口的 sin/ein 控制） */
    suspend fun qqFavoriteSongs(page: Int = 1, pageSize: Int = 50): List<AccountSong>? {
        val repo = qqCookieRepo ?: return null
        val cookies = repo.getCookiesOnce()
        val uin = qqUin(cookies) ?: return null
        val offset = (page - 1) * pageSize
        return withContext(Dispatchers.IO) {
            fetchList(profileOrderUrl(uin, "1", offset, pageSize), cookieString = cookieHeader(cookies))
                ?.let { parseProfileSongs(it) }
        }
    }

    /**
     * 详情页统一入口：识别 "favorite" 虚拟 id 走我喜欢分页接口，其余走普通歌单。
     * 收藏歌手/专辑暂用其代表歌单解析，失败返回 null 让页面显示错误态。
     */
    suspend fun accountTracks(channel: String, playlistId: String): List<AccountSong>? {
        if (channel.equals("qq", true)) {
            if (playlistId.startsWith("album:")) {
                return qqAlbumTracks(playlistId.removePrefix("album:"))
            }
            if (isQqFavoritePlaylistId(playlistId)) {
                // 我喜欢可能上千首，分页拉全（每页 100，上限 20 页兜底）
                val first = qqFavoriteSongs(page = 1, pageSize = 100) ?: return null
                val all = first.toMutableList()
                var page = 2
                while (first.size == 100 && page <= 20) {
                    val next = qqFavoriteSongs(page = page, pageSize = 100).orEmpty()
                    if (next.isEmpty()) break
                    all += next
                    if (next.size < 100) break
                    page++
                }
                return all
            }
            return qqPlaylistTracks(playlistId)
        }
        if (channel.equals("qishui", true) || channel.equals("qs", true)) {
            return qishuiPlaylistTracks(playlistId)
        }
        return kugouPlaylistTracks(playlistId)
    }

    /** 汽水音乐账号歌单（车机开放平台 /me/playlist/）；无登录态或失败返回 null。 */
    suspend fun qishuiUserPlaylists(): List<AccountPlaylist>? =
        qishuiCarClient?.playlists()?.map { row ->
            AccountPlaylist(
                id = row.id,
                name = row.name,
                coverUrl = row.coverUrl,
                trackCount = row.trackCount
            )
        }

    /**
     * 汽水音乐个人资料聚合：「我喜欢的音乐」（type=1 特殊歌单）作为收藏入口，
     * 其余歌单（创建 + 收藏）统一展示。无登录态或失败返回 null。
     */
    suspend fun qishuiProfileItems(): List<AccountProfileItem>? {
        val rows = qishuiCarClient?.playlists() ?: return null
        return buildList {
            rows.filter { it.type == 1 }.forEach { row ->
                add(
                    AccountProfileItem(
                        kind = ProfileKind.FAVORITE_SONGS,
                        id = "favorite",
                        name = "我喜欢的歌曲",
                        subtitle = "${row.trackCount} 首",
                        coverUrl = row.coverUrl
                    )
                )
            }
            rows.filter { it.type != 1 }.forEach { row ->
                add(
                    AccountProfileItem(
                        kind = ProfileKind.COLLECTED_PLAYLIST,
                        id = row.id,
                        name = row.name,
                        subtitle = "${row.trackCount} 首",
                        coverUrl = row.coverUrl
                    )
                )
            }
        }
    }

    /** 汽水音乐歌单曲目（含 favorite 虚拟 id）；失败返回 null。 */
    suspend fun qishuiPlaylistTracks(playlistId: String): List<AccountSong>? =
        qishuiCarClient?.playlistTracks(playlistId)

    /** 汽水音乐账号资料（昵称/头像）；用于设置页卡片展示。 */
    suspend fun qishuiProfile(): QishuiProfile? =
        qishuiCarClient?.profile()?.let { QishuiProfile(it.id, it.nickname, it.avatarUrl) }

    data class QishuiProfile(
        val id: String,
        val nickname: String,
        val avatarUrl: String?
    )

    /** 拉取歌单内的歌曲；失败返回 null。dir:<dirid> 为自建目录型歌单，走 DissInfo 按 dirid 读。 */
    suspend fun qqPlaylistTracks(playlistId: String): List<AccountSong>? {
        val repo = qqCookieRepo ?: return null
        val cookies = repo.getCookiesOnce()
        val uin = qqUin(cookies) ?: return null
        val cookieString = cookieHeader(cookies)
        qqDirId(playlistId)?.let { dirId ->
            return withContext(Dispatchers.IO) { qqDirPlaylistTracks(dirId, uin, cookieString) }
        }
        val url = "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg".toHttpUrl().newBuilder()
            .addQueryParameter("type", "1")
            .addQueryParameter("json", "1")
            .addQueryParameter("utf8", "1")
            .addQueryParameter("onlysong", "0")
            .addQueryParameter("new_format", "1")
            .addQueryParameter("disstid", playlistId)
            .addQueryParameter("loginUin", uin)
            .addQueryParameter("hostUin", "0")
            .addQueryParameter("format", "json")
            .addQueryParameter("inCharset", "utf8")
            .addQueryParameter("outCharset", "utf-8")
            .addQueryParameter("notice", "0")
            .addQueryParameter("platform", "yqq.json")
            .addQueryParameter("needNewCode", "0")
            .build()
        return withContext(Dispatchers.IO) {
            val root = fetchList(url, cookieString) ?: return@withContext null
            if (root.optInt("code", -1) != 0) {
                NPLogger.w(
                    "NERI-AccountPlaylist",
                    "qq playlist tracks failed: code=${root.optInt("code", -1)}"
                )
                return@withContext null
            }
            parseQqPlaylistTracks(root)
        }
    }

    /** 自建目录型歌单（dirid，如 QZone背景音乐 205）曲目：DissInfo 按 dirid 读，分页拉全。 */
    private fun qqDirPlaylistTracks(
        dirId: Long,
        uin: String,
        cookieString: String
    ): List<AccountSong>? {
        val songs = mutableListOf<AccountSong>()
        var begin = 0
        while (begin < QQ_DIR_MAX_TRACKS) {
            val payload = JSONObject()
                .put(
                    "comm",
                    JSONObject().put("cv", 1602).put("ct", 20).put("uin", uin).put("format", "json")
                )
                .put(
                    "req_1",
                    JSONObject()
                        .put("module", "music.srfDissInfo.DissInfo")
                        .put("method", "CgiGetDiss")
                        .put(
                            "param",
                            JSONObject()
                                .put("disstid", 0)
                                .put("dirid", dirId)
                                .put("tag", 1)
                                .put("userinfo", 1)
                                .put("orderlist", 1)
                                .put("song_begin", begin)
                                .put("song_num", QQ_PAGE_SIZE)
                                .put("onlysonglist", 0)
                        )
                )
                .toString()
            val root = postMusicu(payload, cookieString)
                ?: return if (songs.isEmpty()) null else songs
            val node = root.optJSONObject("req_1")
                ?: return if (songs.isEmpty()) null else songs
            if (node.optInt("code", -1) != 0) {
                NPLogger.w(
                    "NERI-AccountPlaylist",
                    "qq dir playlist tracks failed: code=${node.optInt("code", -1)}"
                )
                return if (songs.isEmpty()) null else songs
            }
            val data = node.optJSONObject("data")
                ?: return if (songs.isEmpty()) null else songs
            val list = data.optJSONArray("songlist")
                ?: return if (songs.isEmpty()) null else songs
            val page = parseQqSongs(list)
            if (page.isEmpty()) break
            songs += page
            begin += list.length()
            val total = data.optInt("total_song_num", data.optInt("total", 0))
            if (list.length() < QQ_PAGE_SIZE || (total > 0 && begin >= total)) break
        }
        return songs
    }

    /** 收藏专辑曲目（musicu AlbumSongList，免签）；失败返回 null。 */
    suspend fun qqAlbumTracks(albumMid: String): List<AccountSong>? {
        if (albumMid.isBlank()) return null
        val cookieString = qqCookieRepo?.let { cookieHeader(it.getCookiesOnce()) }.orEmpty()
        return withContext(Dispatchers.IO) {
            val songs = mutableListOf<AccountSong>()
            var begin = 0
            var total = Int.MAX_VALUE
            while (begin < total && begin < QQ_ALBUM_MAX_TRACKS) {
                val payload = JSONObject()
                    .put(
                        QQ_ALBUM_MODULE,
                        JSONObject()
                            .put("module", QQ_ALBUM_MODULE)
                            .put("method", "GetAlbumSongList")
                            .put(
                                "param",
                                JSONObject()
                                    .put("albumMid", albumMid)
                                    .put("begin", begin)
                                    .put("num", QQ_ALBUM_PAGE_SIZE)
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
                val root = postMusicu(payload, cookieString) ?: break
                val node = root.optJSONObject(QQ_ALBUM_MODULE) ?: break
                if (node.optInt("code", -1) != 0) {
                    NPLogger.w(
                        "NERI-AccountPlaylist",
                        "qq album tracks failed: code=${node.optInt("code", -1)}"
                    )
                    break
                }
                val data = node.optJSONObject("data") ?: break
                total = data.optInt("totalNum", 0)
                val list = data.optJSONArray("songList") ?: break
                if (list.length() == 0) break
                songs += parseQqSongs(list)
                begin += list.length()
            }
            if (songs.isEmpty()) null else songs
        }
    }

    private fun postMusicu(payload: String, cookieString: String): JSONObject? {
        // 实测 POST JSON 会被 musicu.fcg 拒绝（500001），统一走 GET + data 查询参数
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
            .header("Referer", "https://y.qq.com/")
            .header("User-Agent", QQ_MUSICU_UA)
            .header("Accept", "application/json, text/plain, */*")
            .apply { if (cookieString.isNotBlank()) header("Cookie", cookieString) }
            .get()
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                response.body.string().takeIf { it.isNotBlank() }?.let { parseJsonOrJsonp(it) }
            }
        }.onFailure {
            NPLogger.w("NERI-AccountPlaylist", "musicu fetch failed: ${it.message}")
        }.getOrNull()
    }

    internal fun isQqFavoritePlaylistId(playlistId: String): Boolean =
        playlistId == "favorite" || playlistId.endsWith(":favorite") || playlistId == "dir:201"

    internal fun qqDirId(playlistId: String): Long? =
        if (playlistId.startsWith("dir:")) {
            playlistId.removePrefix("dir:").toLongOrNull()?.takeIf { it > 0 }
        } else {
            null
        }

    /** getcdinfo 响应解析：歌曲在 cdlist[0].songlist，不在 data.songlist。 */
    internal fun parseQqPlaylistTracks(root: JSONObject?): List<AccountSong> {
        if (root == null || root.optInt("code", -1) != 0) return emptyList()
        val list = root.optJSONArray("cdlist")?.optJSONObject(0)?.optJSONArray("songlist")
            ?: return emptyList()
        return parseQqSongs(list)
    }

    /** QQ 歌曲数组解析，兼容新格式（mid/name/album.mid）与旧格式（songmid/songname/albummid）。 */
    internal fun parseQqSongs(list: JSONArray): List<AccountSong> = buildList {
        for (index in 0 until list.length()) {
            val item = list.optJSONObject(index) ?: continue
            val song = item.optJSONObject("songInfo") ?: item.optJSONObject("data") ?: item
            val mid = song.optString("songmid").ifBlank { song.optString("mid") }.trim()
            val name = song.optString("songname").ifBlank { song.optString("name") }.trim()
            if (mid.isEmpty() || name.isEmpty()) continue
            val singers = song.optJSONArray("singer")
            val artist = buildList {
                for (i in 0 until (singers?.length() ?: 0)) {
                    singers?.optJSONObject(i)?.optString("name")?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { add(it) }
                }
            }.joinToString("/")
            val album = song.optJSONObject("album")
            val albumMid = song.optString("albummid")
                .ifBlank { album?.optString("mid").orEmpty() }
                .trim()
            add(
                AccountSong(
                    audioId = mid,
                    name = name,
                    artist = artist,
                    album = song.optString("albumname")
                        .ifBlank { album?.optString("name").orEmpty() }
                        .trim(),
                    durationMs = song.optInt("interval") * 1000L,
                    coverUrl = albumMid.takeIf { it.isNotEmpty() }
                        ?.let { "https://y.qq.com/music/photo_new/T002R800x800M000$it.jpg" }
                )
            )
        }
    }

    /** 酷狗歌单内歌曲；自建/「我喜欢」走 v4/get_list_all_file，收藏歌单走 pubsongs 接口。 */
    suspend fun kugouPlaylistTracks(playlistId: String): List<AccountSong>? =
        kugouAccountClient?.playlistTracks(playlistId)?.map { row ->
            AccountSong(
                audioId = row.hash,
                name = row.name,
                artist = row.artist,
                album = row.album,
                durationMs = row.durationMs,
                coverUrl = row.coverUrl
            )
        }

    /**
     * 酷狗个人资料聚合：type=2 一次拿到自建 + 收藏 + 我喜欢（is_def=2）。
     * 「我喜欢」映射为 FAVORITE_SONGS，其余按歌单卡片展示（保留真实 listid 以便打开详情）。
     */
    suspend fun kugouProfileItems(): List<AccountProfileItem>? {
        val rows = kugouAccountClient?.playlists() ?: return null
        return buildList {
            rows.firstOrNull { it.isFavorite }?.let { favorite ->
                add(
                    AccountProfileItem(
                        kind = ProfileKind.FAVORITE_SONGS,
                        id = favorite.id,
                        name = "我喜欢的歌曲",
                        subtitle = "${favorite.trackCount} 首",
                        coverUrl = favorite.coverUrl
                    )
                )
            }
            rows.filterNot { it.isFavorite }.forEach { row ->
                add(
                    AccountProfileItem(
                        kind = ProfileKind.COLLECTED_PLAYLIST,
                        id = row.id,
                        name = row.name,
                        subtitle = "${row.trackCount} 首",
                        coverUrl = row.coverUrl
                    )
                )
            }
        }
    }

    /** 酷狗用户歌单（/v7/get_all_list type=2，自建 + 收藏 + 我喜欢）。失败返回 null。 */
    suspend fun kugouUserPlaylists(): List<AccountPlaylist>? =
        kugouAccountClient?.playlists()?.map { row ->
            AccountPlaylist(
                id = row.id,
                name = row.name,
                coverUrl = row.coverUrl,
                trackCount = row.trackCount
            )
        }

    /** 酷狗账号资料（昵称/头像）；用于设置页卡片展示。 */
    suspend fun kugouProfile(): KugouProfile? =
        kugouAccountClient?.profile()?.let { KugouProfile(it.id, it.nickname, it.avatarUrl) }

    data class KugouProfile(
        val id: String,
        val nickname: String,
        val avatarUrl: String?
    )

    // ---------- QQ 公共工具 ----------

    private fun qqUin(cookies: Map<String, String>): String? = cookies.entries
        .firstOrNull { it.key.equals("uin", true) && it.value.isNotBlank() }
        ?.value?.trim()?.removePrefix("o")?.takeIf { it.isNotBlank() }

    private fun cookieHeader(cookies: Map<String, String>): String =
        cookies.entries.filter { it.value.isNotBlank() }
            .joinToString("; ") { "${it.key}=${it.value}" }

    /** fcg_get_profile_order_asset 统一参数构造；reqtype: 1歌曲 2专辑 3歌单 6歌手 */
    private fun profileOrderUrl(uin: String, reqtype: String, sin: Int, size: Int): okhttp3.HttpUrl {
        val ein = sin + size - 1
        return "https://c.y.qq.com/fav/fcgi-bin/fcg_get_profile_order_asset.fcg".toHttpUrl().newBuilder()
            .addQueryParameter("format", "json")
            .addQueryParameter("inCharset", "utf8")
            .addQueryParameter("outCharset", "utf-8")
            .addQueryParameter("platform", "yqq.json")
            .addQueryParameter("needNewCode", "0")
            .addQueryParameter("loginUin", uin)
            .addQueryParameter("hostUin", "0")
            .addQueryParameter("notice", "0")
            .addQueryParameter("g_tk", "5381")
            .addQueryParameter("ct", "20")
            .addQueryParameter("cid", "205360956")
            .addQueryParameter("userid", uin)
            .addQueryParameter("reqtype", reqtype)
            .addQueryParameter("sin", sin.toString())
            .addQueryParameter("ein", ein.toString())
            .build()
    }

    private fun qqAlbumCover(albumMid: String): String =
        "https://y.qq.com/music/photo_new/T002R300x300M000$albumMid.jpg"

    internal fun parseCreatedPlaylists(root: JSONObject?, uin: String): List<AccountPlaylist> {
        val data = root?.optJSONObject("data") ?: return emptyList()
        val list = data.optJSONArray("disslist") ?: data.optJSONArray("list") ?: return emptyList()
        return buildList {
            for (i in 0 until list.length()) {
                val item = list.optJSONObject(i) ?: continue
                val dissId = item.optLong("dissid", 0L)
                val tid = item.optLong("tid", 0L)
                val dirId = item.optLong("dirid", 0L)
                // 优先 dissid，其次 tid，最后用 dirid 构造目录型歌单 id
                val id = when {
                    dissId > 0 -> dissId.toString()
                    tid > 0 -> tid.toString()
                    dirId > 0 -> "dir:$dirId"
                    else -> continue
                }
                val name = item.optString("diss_name", item.optString("dissname"))
                    .ifBlank { item.optString("title") }.trim()
                if (name.isBlank()) continue
                val cover = item.optString("diss_cover", item.optString("cover"))
                    .ifBlank { item.optString("imgurl") }
                    .replace("http://", "https://")
                val count = listOf("song_cnt", "songnum", "song_count", "songnum")
                    .map { item.optInt(it, 0) }.firstOrNull { it > 0 } ?: 0
                add(AccountPlaylist(id = id, name = name, coverUrl = cover, trackCount = count))
            }
        }
    }

    private fun profileData(root: JSONObject?): JSONObject? =
        root?.takeIf { it.optInt("code", -1) == 0 }?.optJSONObject("data")

    internal fun parseProfileSongs(root: JSONObject?): List<AccountSong> {
        val data = profileData(root) ?: return emptyList()
        val list = data.optJSONArray("songlist") ?: return emptyList()
        return buildList {
            for (i in 0 until list.length()) {
                val wrapper = list.optJSONObject(i) ?: continue
                val song = wrapper.optJSONObject("data") ?: wrapper
                val mid = song.optString("songmid").trim()
                val name = song.optString("songname").ifBlank { song.optString("name") }.trim()
                if (mid.isBlank() || name.isBlank()) continue
                val singers = song.optJSONArray("singer")
                val artist = buildList {
                    for (s in 0 until (singers?.length() ?: 0)) {
                        singers?.optJSONObject(s)?.optString("name")?.trim()?.takeIf { it.isNotBlank() }
                            ?.let { add(it) }
                    }
                }.joinToString("/")
                val albumMid = song.optString("albummid").trim()
                add(
                    AccountSong(
                        audioId = mid,
                        name = name,
                        artist = artist,
                        album = song.optString("albumname").trim(),
                        durationMs = song.optInt("interval") * 1000L,
                        coverUrl = albumMid.takeIf { it.isNotBlank() }?.let { qqAlbumCover(it) }
                    )
                )
            }
        }
    }

    internal fun parseProfilePlaylists(root: JSONObject?, out: MutableList<AccountProfileItem>) {
        val data = profileData(root) ?: return
        val list = data.optJSONArray("cdlist") ?: data.optJSONArray("disslist") ?: return
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val id = item.optString("dissid", item.optString("tid")).trim()
            val name = item.optString("dissname", item.optString("title")).trim()
            if (id.isBlank() || name.isBlank()) continue
            out += AccountProfileItem(
                kind = ProfileKind.COLLECTED_PLAYLIST,
                id = id,
                name = name,
                subtitle = "${item.optInt("songnum", item.optInt("song_count", 0))} 首",
                coverUrl = item.optString("logo", item.optString("cover")).replace("http://", "https://")
            )
        }
    }

    internal fun parseProfileAlbums(root: JSONObject?, out: MutableList<AccountProfileItem>) {
        val data = profileData(root) ?: return
        val list = data.optJSONArray("albumlist") ?: data.optJSONArray("cdlist") ?: return
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val mid = item.optString("albummid", item.optString("mid")).trim()
            val name = item.optString("albumname", item.optString("name")).trim()
            if (mid.isBlank() || name.isBlank()) continue
            out += AccountProfileItem(
                kind = ProfileKind.COLLECTED_ALBUM,
                id = mid,
                name = name,
                subtitle = item.optString("singer", item.optString("artist")),
                coverUrl = qqAlbumCover(mid)
            )
        }
    }

    internal fun parseProfileArtists(root: JSONObject?, out: MutableList<AccountProfileItem>) {
        val data = profileData(root) ?: return
        val list = data.optJSONArray("singerlist") ?: data.optJSONArray("list") ?: return
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val mid = item.optString("singermid", item.optString("mid")).trim()
            val name = item.optString("singername", item.optString("name")).trim()
            if (mid.isBlank() || name.isBlank()) continue
            out += AccountProfileItem(
                kind = ProfileKind.FOLLOWED_ARTIST,
                id = mid,
                name = name,
                coverUrl = "https://y.qq.com/music/photo_new/T002R300x300M000$mid.jpg"
            )
        }
    }

    private fun fetchList(url: okhttp3.HttpUrl, cookieString: String): JSONObject? {
        val request = Request.Builder()
            .url(url)
            .header("Referer", "https://y.qq.com/")
            .header("Cookie", cookieString)
            .get()
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                response.body.string().takeIf { it.isNotBlank() }
                    ?.let { parseJsonOrJsonp(it) }
            }
        }.onFailure {
            NPLogger.w("NERI-AccountPlaylist", "fetch failed: ${it.message}")
        }.getOrNull()
    }

    /** QQ 部分接口返回 JSONP（callback({...})），剥壳后再解析；纯 JSON 直接解析。 */
    internal fun parseJsonOrJsonp(text: String): JSONObject? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        val json = if (trimmed.startsWith("{")) {
            trimmed
        } else {
            val start = trimmed.indexOf('{')
            val end = trimmed.lastIndexOf('}')
            if (start < 0 || end <= start) return null
            trimmed.substring(start, end + 1)
        }
        return runCatching { JSONObject(json) }.getOrNull()
    }

    private fun parsePlaylists(root: JSONObject): List<AccountPlaylist> {
        val list = root.optJSONObject("data")?.optJSONArray("disslist") ?: return emptyList()
        return buildList {
            for (index in 0 until list.length()) {
                val item = list.optJSONObject(index) ?: continue
                val id = item.optString("dissid").trim()
                val name = item.optString("dissname").trim()
                if (id.isEmpty() || name.isEmpty()) continue
                add(
                    AccountPlaylist(
                        id = id,
                        name = name,
                        coverUrl = item.optString("imgurl").trim().replace("http://", "https://"),
                        trackCount = item.optInt("song_count", item.optInt("songnum", 0))
                    )
                )
            }
        }
    }

    companion object {
        private const val QQ_PAGE_SIZE = 300
        private const val QQ_DIR_MAX_TRACKS = 2000
        private const val QQ_ALBUM_MODULE = "music.musichallAlbum.AlbumSongList"
        private const val QQ_ALBUM_PAGE_SIZE = 100
        private const val QQ_ALBUM_MAX_TRACKS = 500
        private const val QQ_MUSICU_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

        /** 酷狗 android 签名：保留旧入口，委托到协议实现。 */
        internal fun kugouAndroidSignature(params: Map<String, String>, body: String): String =
            moe.ouom.neriplayer.platform.auth.KugouProtocol.androidSignature(params, body)
    }
}
