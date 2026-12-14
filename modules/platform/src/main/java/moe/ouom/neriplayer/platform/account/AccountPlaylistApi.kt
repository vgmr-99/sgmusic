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
 * 登录账号的个人歌单：QQ 音乐（fcg_user_diss + fcg_ucc_getcdinfo_byids_cp）。
 * 酷狗/酷我的用户歌单接口协议不同，后续接入；无登录态返回 null。
 */
class AccountPlaylistApi(
    private val client: OkHttpClient,
    private val qqCookieRepo: GenericCookieAuthRepository?
) {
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

    /** 当前账号的个人歌单列表（含"我喜欢"等系统歌单）；无登录态或失败返回 null */
    suspend fun qqUserPlaylists(): List<AccountPlaylist>? {
        val repo = qqCookieRepo ?: return null
        val cookies = repo.getCookiesOnce()
        val uin = cookies.entries.firstOrNull { it.key.equals("uin", true) }?.value ?: return null
        val cookieString = cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
        val url = "https://c.y.qq.com/rsc/fcgi-bin/fcg_user_diss".toHttpUrl().newBuilder()
            .addQueryParameter("size", "50")
            .addQueryParameter("pageno", "0")
            .addQueryParameter("hostUin", uin)
            .addQueryParameter("loginUin", uin)
            .addQueryParameter("format", "json")
            .addQueryParameter("inCharset", "utf-8")
            .addQueryParameter("outCharset", "utf-8")
            .addQueryParameter("g_tk", "5381")
            .build()
        return withContext(Dispatchers.IO) { fetchList(url, cookieString)?.let { parsePlaylists(it) } }
    }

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
}
