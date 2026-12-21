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
import okhttp3.MediaType.Companion.toMediaType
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
            if (playlistId == "favorite" || playlistId.endsWith(":favorite")) {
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

    /** 拉取歌单内的歌曲；失败返回 null */
    suspend fun qqPlaylistTracks(playlistId: String): List<AccountSong>? {
        val repo = qqCookieRepo ?: return null
        val cookies = repo.getCookiesOnce()
        val uin = cookies.entries.firstOrNull { it.key.equals("uin", true) }?.value ?: return null
        val cookieString = cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
        val url = "https://i.y.qq.com/qzone-music/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg".toHttpUrl().newBuilder()
            .addQueryParameter("type", "1")
            .addQueryParameter("json", "1")
            .addQueryParameter("utf8", "1")
            .addQueryParameter("onlysong", "0")
            .addQueryParameter("disstid", playlistId)
            .addQueryParameter("format", "json")
            .addQueryParameter("g_tk", "5381")
            .addQueryParameter("loginUin", uin)
            .addQueryParameter("hostUin", uin)
            .build()
        return withContext(Dispatchers.IO) {
            val root = fetchList(url, cookieString) ?: return@withContext null
            val list = root.optJSONObject("data")?.optJSONArray("songlist") ?: return@withContext null
            buildList {
                for (index in 0 until list.length()) {
                    val song = list.optJSONObject(index) ?: continue
                    val mid = song.optString("songmid").trim()
                    val name = song.optString("songname").trim()
                    if (mid.isEmpty() || name.isEmpty()) continue
                    val singers = song.optJSONArray("singer")
                    val artist = buildList {
                        for (i in 0 until (singers?.length() ?: 0)) {
                            singers?.optJSONObject(i)?.optString("name")?.trim()?.takeIf { it.isNotEmpty() }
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
                            coverUrl = albumMid.takeIf { it.isNotEmpty() }
                                ?.let { "https://y.qq.com/music/photo_new/T002R800x800M000$it.jpg" }
                        )
                    )
                }
            }
        }
    }

    /** 酷狗歌单内歌曲（/v3/get_list_info，android 签名）。失败返回 null。 */
    suspend fun kugouPlaylistTracks(playlistId: String): List<AccountSong>? {
        val repo = kugouCookieRepo ?: return null
        val cookies = repo.getCookiesOnce()
        val token = cookies.entries.firstOrNull { it.key.equals("token", true) }?.value.orEmpty()
        val userid = cookies.entries.firstOrNull { it.key.equals("userid", true) }?.value.orEmpty()
        return withContext(Dispatchers.IO) {
            runCatching {
                val dataArray = org.json.JSONArray().apply {
                    put(org.json.JSONObject().put("global_collection_id", playlistId))
                }
                val body = org.json.JSONObject().apply {
                    put("data", dataArray)
                    put("userid", userid.toLongOrNull() ?: 0L)
                    put("token", token)
                }
                val bodyText = body.toString()
                val clientTime = (System.currentTimeMillis() / 1000L).toString()
                val urlParams = linkedMapOf(
                    "dfid" to "-", "mid" to "undefined", "uuid" to "-",
                    "appid" to "1005", "clientver" to "20489", "clienttime" to clientTime
                )
                urlParams["signature"] = kugouAndroidSignature(urlParams, bodyText)
                val url = "https://gateway.kugou.com/v3/get_list_info".toHttpUrl().newBuilder().apply {
                    urlParams.forEach { (k, v) -> addQueryParameter(k, v) }
                }.build()
                val request = okhttp3.Request.Builder()
                    .url(url)
                    .header("User-Agent", "Android15-1070-11083-46-0-DiscoveryDRADProtocol-wifi")
                    .header("Content-Type", "application/json")
                    .header("x-router", "pubsongs.kugou.com")
                    .header("dfid", "-")
                    .header("clienttime", clientTime)
                    .header("mid", "undefined")
                    .post(okhttp3.RequestBody.create("application/json".toMediaType(), bodyText))
                    .build()
                val result: List<AccountSong>? = client.newCall(request).execute().use { response ->
                    val text = response.body.string()
                    if (!response.isSuccessful) null
                    else {
                        val root = org.json.JSONObject(text)
                        val data = root.optJSONObject("data")
                        val info = data?.optJSONObject("info")
                        val list = info?.optJSONArray("list")
                            ?: data?.optJSONArray("list")
                            ?: root.optJSONArray("list")
                        if (list == null) null
                        else buildList<AccountSong> {
                            for (i in 0 until list.length()) {
                                val song = list.optJSONObject(i) ?: continue
                                val hash = song.optString("hash", song.optString("filehash")).trim()
                                val name = song.optString("songname", song.optString("name")).trim()
                                if (hash.isBlank() || name.isBlank()) continue
                                val singers = song.optJSONArray("singer")
                                val artist = buildList {
                                    for (s in 0 until (singers?.length() ?: 0)) {
                                        singers?.optJSONObject(s)?.optString("name")?.trim()?.takeIf { it.isNotEmpty() }
                                            ?.let { add(it) }
                                    }
                                }.joinToString("/")
                                add(
                                    AccountSong(
                                        audioId = hash,
                                        name = name,
                                        artist = artist,
                                        album = song.optString("albumname", song.optString("album")),
                                        durationMs = song.optLong("duration", 0L) * 1000L,
                                        coverUrl = song.optString("cover", song.optString("pic")).takeIf { it.isNotBlank() }
                                    )
                                )
                            }
                        }
                    }
                }
                result
            }.onFailure {
                NPLogger.w("NERI-AccountPlaylist", "kugou tracks failed: ${it.message}")
            }.getOrNull()
        }
    }

    /**
     * 酷狗个人资料聚合：收藏歌单（/v7/get_all_list type=1）、我喜欢（type=2 特殊目录）。
     * 酷狗把"我喜欢的歌曲"也作为一个特殊歌单返回，type=1 拉取收藏列表。
     */
    suspend fun kugouProfileItems(): List<AccountProfileItem>? {
        val repo = kugouCookieRepo ?: return null
        val cookies = repo.getCookiesOnce()
        val token = cookies.entries.firstOrNull { it.key.equals("token", true) }?.value.orEmpty()
        val userid = cookies.entries.firstOrNull { it.key.equals("userid", true) }?.value.orEmpty()
        if (token.isBlank() || userid.isBlank()) return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val collected = kugouListByType(userid, token, type = 1)
                buildList {
                    // 酷狗"我喜欢"通常是名为"我喜欢"的特殊歌单，从收藏列表里识别
                    val favorite = collected.firstOrNull { it.name.contains("喜欢") }
                    if (favorite != null) {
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
                    collected.filter { it != favorite }.forEach {
                        add(
                            AccountProfileItem(
                                kind = ProfileKind.COLLECTED_PLAYLIST,
                                id = it.id,
                                name = it.name,
                                subtitle = "${it.trackCount} 首",
                                coverUrl = it.coverUrl
                            )
                        )
                    }
                }
            }.onFailure {
                NPLogger.w("NERI-AccountPlaylist", "kugou profile failed: ${it.message}")
            }.getOrNull()
        }
    }

    /** 酷狗按 type 拉列表：type=1 收藏歌单、type=2 创建歌单 */
    private suspend fun kugouListByType(userid: String, token: String, type: Int): List<AccountPlaylist> {
        val body = JSONObject().apply {
            put("userid", userid.toLongOrNull() ?: 0L)
            put("token", token)
            put("total_ver", 979)
            put("type", type)
            put("page", 1)
            put("pagesize", 100)
        }
        val bodyText = body.toString()
        val clientTime = (System.currentTimeMillis() / 1000L).toString()
        val urlParams = linkedMapOf(
            "dfid" to "-", "mid" to "undefined", "uuid" to "-",
            "appid" to "1005", "clientver" to "20489", "clienttime" to clientTime,
            "plat" to "1", "userid" to userid, "token" to token
        )
        urlParams["signature"] = kugouAndroidSignature(urlParams, bodyText)
        val url = "https://gateway.kugou.com/v7/get_all_list".toHttpUrl().newBuilder().apply {
            urlParams.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Android15-1070-11083-46-0-DiscoveryDRADProtocol-wifi")
            .header("Content-Type", "application/json")
            .header("x-router", "cloudlist.service.kugou.com")
            .header("dfid", "-")
            .header("clienttime", clientTime)
            .header("mid", "undefined")
            .post(okhttp3.RequestBody.create("application/json".toMediaType(), bodyText))
            .build()
        return client.newCall(request).execute().use { response ->
            val text = response.body.string()
            if (!response.isSuccessful) return emptyList()
            val root = JSONObject(text)
            val data = root.optJSONObject("data") ?: return emptyList()
            val list = data.optJSONArray("lists") ?: data.optJSONArray("list") ?: return emptyList()
            buildList {
                for (i in 0 until list.length()) {
                    val item = list.optJSONObject(i) ?: continue
                    val id = item.optString("listid", item.optString("gid", item.optString("id"))).trim()
                    val name = item.optString("listname", item.optString("name")).trim()
                    if (id.isBlank() || name.isBlank()) continue
                    add(
                        AccountPlaylist(
                            id = id,
                            name = name,
                            coverUrl = item.optString("cover", item.optString("pic")).trim(),
                            trackCount = item.optInt("songcount", item.optInt("total", 0))
                        )
                    )
                }
            }
        }
    }

    /** 酷狗用户歌单（/v7/get_all_list，android 签名 + token/userid）。失败返回 null。 */
    suspend fun kugouUserPlaylists(): List<AccountPlaylist>? {
        val repo = kugouCookieRepo ?: return null
        val cookies = repo.getCookiesOnce()
        val token = cookies.entries.firstOrNull { it.key.equals("token", true) }?.value.orEmpty()
        val userid = cookies.entries.firstOrNull { it.key.equals("userid", true) }?.value.orEmpty()
        if (token.isBlank() || userid.isBlank()) return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val body = org.json.JSONObject().apply {
                    put("userid", userid.toLongOrNull() ?: 0L)
                    put("token", token)
                    put("total_ver", 979)
                    put("type", 2)
                    put("page", 1)
                    put("pagesize", 30)
                }
                val bodyText = body.toString()
                val clientTime = (System.currentTimeMillis() / 1000L).toString()
                val urlParams = linkedMapOf(
                    "dfid" to "-", "mid" to "undefined", "uuid" to "-",
                    "appid" to "1005", "clientver" to "20489", "clienttime" to clientTime,
                    "plat" to "1", "userid" to userid, "token" to token
                )
                urlParams["signature"] = kugouAndroidSignature(urlParams, bodyText)
                val url = "https://gateway.kugou.com/v7/get_all_list".toHttpUrl().newBuilder().apply {
                    urlParams.forEach { (k, v) -> addQueryParameter(k, v) }
                }.build()
                val request = okhttp3.Request.Builder()
                    .url(url)
                    .header("User-Agent", "Android15-1070-11083-46-0-DiscoveryDRADProtocol-wifi")
                    .header("Content-Type", "application/json")
                    .header("x-router", "cloudlist.service.kugou.com")
                    .header("dfid", "-")
                    .header("clienttime", clientTime)
                    .header("mid", "undefined")
                    .post(okhttp3.RequestBody.create("application/json".toMediaType(), bodyText))
                    .build()
                val result: List<AccountPlaylist>? = client.newCall(request).execute().use { response ->
                    val text = response.body.string()
                    if (!response.isSuccessful) null
                    else {
                        val root = org.json.JSONObject(text)
                        val data = root.optJSONObject("data")
                        val list = data?.optJSONArray("lists")
                            ?: data?.optJSONArray("list")
                            ?: data?.optJSONArray("data")
                        if (list == null) null
                        else buildList<AccountPlaylist> {
                            for (i in 0 until list.length()) {
                                val item = list.optJSONObject(i) ?: continue
                                val id = item.optString("listid", item.optString("gid", item.optString("id"))).trim()
                                val name = item.optString("listname", item.optString("name")).trim()
                                if (id.isBlank() || name.isBlank()) continue
                                add(
                                    AccountPlaylist(
                                        id = id,
                                        name = name,
                                        coverUrl = item.optString("cover", item.optString("pic")).trim(),
                                        trackCount = item.optInt("songcount", item.optInt("total", 0))
                                    )
                                )
                            }
                        }
                    }
                }
                result
            }.onFailure {
                NPLogger.w("NERI-AccountPlaylist", "kugou playlists failed: ${it.message}")
            }.getOrNull()
        }
    }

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
                    ?.let { runCatching { JSONObject(it) }.getOrNull() }
            }
        }.onFailure {
            NPLogger.w("NERI-AccountPlaylist", "fetch failed: ${it.message}")
        }.getOrNull()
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
        private const val KUGOU_ANDROID_SALT = "OIlwieks28dk2k092lksi2UIkp"

        /** 酷狗 android 签名：MD5(盐 + 排序 key=value 串 + body + 盐)。 */
        internal fun kugouAndroidSignature(params: Map<String, String>, body: String): String {
            val joined = params.entries.sortedBy { it.key }
                .joinToString("") { "${it.key}=${it.value}" }
            val digest = java.security.MessageDigest.getInstance("MD5")
                .digest((KUGOU_ANDROID_SALT + joined + body + KUGOU_ANDROID_SALT).toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(java.util.Locale.US, it.toInt() and 0xff) }
        }
    }
}
