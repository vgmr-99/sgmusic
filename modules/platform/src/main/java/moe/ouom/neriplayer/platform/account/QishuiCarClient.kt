package moe.ouom.neriplayer.platform.account

/*
 * Timbre - A unified Android player for streaming music and videos from multiple online platforms.
 * Copyright (C) 2025-2025 Timbre developers
 *
 * This software is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * File: moe.ouom.neriplayer.platform.account/QishuiCarClient
 * Created: 2026/12/21
 */

import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.common.logging.NPLogger
import moe.ouom.neriplayer.platform.auth.GenericCookieAuthRepository
import moe.ouom.neriplayer.platform.auth.QishuiCarProtocol
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

internal data class QishuiCarProfile(
    val id: String,
    val nickname: String,
    val avatarUrl: String?
)

internal data class QishuiCarPlaylist(
    val id: String,
    val name: String,
    val coverUrl: String,
    val trackCount: Int,
    val ownerId: String,
    val type: Int
)

/** 车机开放平台返回结构的解析（纯函数，供单测直接校验字段映射）。 */
internal object QishuiCarParsing {
    private val IMAGE_EXTENSION = Regex("""\.(jpe?g|png|webp|heic)$""", RegexOption.IGNORE_CASE)

    fun imageUrl(value: Any?): String? = when (value) {
        is String -> normalizeHttp(value)
        is JSONArray -> imageUrl(value.opt(0))
        is JSONObject -> imageUrl(value.opt("url")) ?: run {
            val urls = value.opt("urls")
            val base = when (urls) {
                is JSONArray -> urls.optString(0)
                is String -> urls
                else -> ""
            }
            val uri = value.optString("uri").trim()
            when {
                base.startsWith("http") && base.contains("/aweme/") -> normalizeHttp(base)
                uri.isNotBlank() -> awemeImageUrl(uri)
                base.startsWith("http") -> normalizeHttp(base)
                else -> null
            }
        }
        else -> null
    }

    private fun awemeImageUrl(uri: String): String {
        val clean = uri.trim().trimStart('/')
        val hasExtension = IMAGE_EXTENSION.containsMatchIn(clean)
        return "https://p3.douyinpic.com/aweme/720x720/$clean" + if (hasExtension) "" else ".jpeg"
    }

    private fun normalizeHttp(raw: String): String? {
        val value = raw.trim()
        return when {
            value.startsWith("https://") -> value
            value.startsWith("http://") -> "https://" + value.removePrefix("http://")
            else -> null
        }
    }

    private fun unwrapData(root: JSONObject): JSONObject {
        val inner = root.optJSONObject("data") ?: return root
        return inner.optJSONObject("data") ?: inner
    }

    fun parseProfile(root: JSONObject): QishuiCarProfile? {
        val data = unwrapData(root)
        val user = data.optJSONObject("my_info") ?: data
        val nickname = user.optString("nickname").trim()
        if (nickname.isBlank()) return null
        val id = user.opt("id")?.toString().orEmpty().ifeqBlank {
            user.optString("uid").ifBlank { user.optString("open_id") }
        }
        return QishuiCarProfile(id = id, nickname = nickname, avatarUrl = avatarUrl(user))
    }

    private fun avatarUrl(user: JSONObject): String? {
        fun pick(value: Any?): String? = when (value) {
            is JSONObject -> {
                val urls = value.optJSONArray("urls") ?: return null
                (0 until urls.length()).mapNotNull { urls.optString(it) }
                    .firstOrNull { it.startsWith("https://") }
            }
            is String -> value.takeIf { it.startsWith("https://") }
            else -> null
        }
        return listOf("medium_avatar_url", "avatar_url", "thumb_avatar_url", "avatar")
            .map { user.opt(it) }
            .firstNotNullOfOrNull(::pick)
    }

    fun parsePlaylists(root: JSONObject): List<QishuiCarPlaylist> {
        val rows = root.optJSONArray("playlists")
            ?: root.optJSONArray("playlist_list")
            ?: return emptyList()
        return buildList {
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: continue
                parsePlaylist(row)?.let(::add)
            }
        }
    }

    private fun parsePlaylist(row: JSONObject): QishuiCarPlaylist? {
        val playlistObj = row.optJSONObject("playlist") ?: row
        val base = playlistObj.optJSONObject("base_info") ?: playlistObj
        val id = base.optString("id").trim().ifBlank { playlistObj.optString("id").trim() }
        val name = base.optString("title").trim()
            .ifBlank { base.optString("name").trim() }
            .ifBlank { playlistObj.optString("title").trim() }
        if (id.isBlank() || name.isBlank()) return null
        val display = playlistObj.optJSONObject("display_info")
        val cover = (imageUrl(display?.opt("url_cover"))
            ?: imageUrl(display?.opt("cover_url"))
            ?: imageUrl(playlistObj.opt("cover_url"))
            ?: imageUrl(base.opt("url_cover"))).orEmpty()
        val count = playlistObj.optJSONObject("resource_cnt")?.optInt("track_cnt", -1)?.takeIf { it >= 0 }
            ?: playlistObj.optInt("count_tracks", -1).takeIf { it >= 0 }
            ?: playlistObj.optInt("track_count", -1).takeIf { it >= 0 }
            ?: base.optInt("count_tracks", -1).takeIf { it >= 0 }
            ?: 0
        val owner = base.optString("owner_id").trim()
            .ifBlank { playlistObj.optString("owner_id").trim() }
            .ifBlank { base.optString("creator_id").trim() }
        val type = base.optInt("type", playlistObj.optInt("type", 0))
        return QishuiCarPlaylist(
            id = id,
            name = name,
            coverUrl = cover,
            trackCount = count,
            ownerId = owner,
            type = type
        )
    }

    fun parseTracks(root: JSONObject): List<AccountPlaylistApi.AccountSong> {
        val rows = root.optJSONArray("media_entities")
            ?: root.optJSONArray("media_list")
            ?: root.optJSONArray("tracks")
            ?: return emptyList()
        return buildList {
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: continue
                parseTrack(row)?.let(::add)
            }
        }
    }

    private fun parseTrack(resource: JSONObject): AccountPlaylistApi.AccountSong? {
        val track = unwrapTrack(resource)
        val base = track.optJSONObject("base_info") ?: track
        val id = base.optString("id").trim().ifBlank { track.optString("id").trim() }
        val name = base.optString("name").trim()
            .ifBlank { track.optString("name").trim() }
            .ifBlank { track.optString("trackName").trim() }
        if (id.isBlank() || name.isBlank()) return null
        val related = track.optJSONObject("related_info")
        val albumLink = related?.optJSONObject("album_link")
        val display = track.optJSONObject("display_info")
        val albumObj = track.optJSONObject("album")
        val cover = imageUrl(display?.opt("cover_url"))
            ?: imageUrl(display?.opt("cover"))
            ?: imageUrl(albumObj?.opt("url_cover"))
            ?: imageUrl(track.opt("cover_url"))
        val artistLinks = related?.optJSONArray("artist_links") ?: track.optJSONArray("artists")
        val artist = buildList {
            if (artistLinks != null) {
                for (i in 0 until artistLinks.length()) {
                    val artistObj = artistLinks.optJSONObject(i) ?: continue
                    val artistName = artistObj.optString("name").trim()
                        .ifBlank { artistObj.optString("simple_display_name").trim() }
                        .ifBlank { artistObj.optJSONObject("user_info")?.optString("nickname")?.trim().orEmpty() }
                    if (artistName.isNotEmpty()) add(artistName)
                }
            }
        }.joinToString("/")
        val albumName = albumLink?.optString("name")?.trim().orEmpty()
            .ifBlank { albumObj?.optString("name")?.trim().orEmpty() }
        val durationMs = base.optLong("duration_ms", 0L)
            .takeIf { it > 0L }
            ?: track.optLong("duration_ms", 0L).takeIf { it > 0L }
            ?: (base.optLong("duration", 0L) * 1000L).takeIf { it > 0L }
            ?: 0L
        return AccountPlaylistApi.AccountSong(
            audioId = id,
            name = name,
            artist = artist,
            album = albumName,
            durationMs = durationMs,
            coverUrl = cover
        )
    }

    private fun unwrapTrack(resource: JSONObject): JSONObject {
        val entity = resource.optJSONObject("track_entity")
            ?: resource.optJSONObject("entity")
            ?: resource
        entity.optJSONObject("track_wrapper")?.optJSONObject("track")?.let { return it }
        entity.optJSONObject("track")?.let { return it }
        return entity
    }

    private inline fun String.ifeqBlank(fallback: () -> String): String =
        if (isBlank()) fallback() else this
}

/**
 * 汽水音乐账号接口客户端（登录后）：账号资料、个人歌单与歌单曲目。
 * 全部走车机开放平台 `open.douyin.com/api/luna/v1/platform`：
 * - 账号类（me/info、me/playlist）使用登录时换到的 ticket + guard 证书签名；
 * - 公开读（playlist/detail）使用匿名 client_token + 登录用户 id。
 * 任何一步失败返回 null，由 UI 显示登录凭证可能已过期。
 */
internal class QishuiCarClient(
    private val client: OkHttpClient,
    private val cookieProvider: () -> Map<String, String>
) {
    @Volatile private var clientToken: String? = null
    private val tokenLock = Any()

    private val playlistOwners = ConcurrentHashMap<String, String>()
    @Volatile private var ownersOpenId: String? = null
    @Volatile private var likedPlaylistId: String? = null

    private fun cookies(): Map<String, String> = cookieProvider()

    private fun credential(): QishuiCarProtocol.Credential? {
        val cookies = cookies()
        val credential = QishuiCarProtocol.credentialFromCookies(cookies) ?: return null
        if (ownersOpenId != credential.openId) {
            synchronized(playlistOwners) {
                if (ownersOpenId != credential.openId) {
                    playlistOwners.clear()
                    likedPlaylistId = null
                    ownersOpenId = credential.openId
                }
            }
        }
        return credential
    }

    fun hasCredential(): Boolean = QishuiCarProtocol.credentialFromCookies(cookies()) != null

    suspend fun profile(): QishuiCarProfile? {
        val credential = credential() ?: return null
        return withContext(Dispatchers.IO) {
            val body = postPlatform("/me/info/", JSONObject(), useGuard = true, credential = credential)
            body?.let { QishuiCarParsing.parseProfile(it) }
        }
    }

    suspend fun playlists(): List<QishuiCarPlaylist>? {
        val credential = credential() ?: return null
        return withContext(Dispatchers.IO) { fetchPlaylists(credential) }
    }

    suspend fun playlistTracks(playlistId: String): List<AccountPlaylistApi.AccountSong>? {
        val credential = credential() ?: return null
        return withContext(Dispatchers.IO) {
            var targetId = playlistId
            if (targetId == "favorite" || targetId == "liked") {
                if (playlistOwners.isEmpty()) fetchPlaylists(credential)
                targetId = likedPlaylistId ?: return@withContext null
            }
            var ownerId = playlistOwners[targetId].orEmpty()
            if (ownerId.isBlank()) {
                if (playlistOwners.isEmpty()) fetchPlaylists(credential)
                ownerId = playlistOwners[targetId].orEmpty()
            }
            fetchTracks(credential, targetId, ownerId)
        }
    }

    private fun fetchPlaylists(credential: QishuiCarProtocol.Credential): List<QishuiCarPlaylist>? {
        val collected = mutableListOf<QishuiCarPlaylist>()
        var cursor = ""
        var guard = 0
        while (guard++ < 20) {
            val body = postPlatform(
                "/me/playlist/",
                JSONObject()
                    .put("count", 100)
                    .put("cursor", cursor)
                    .put("item_types", JSONArray().put("playlist")),
                useGuard = true,
                credential = credential
            ) ?: return if (collected.isEmpty()) null else collected.distinctBy { it.id }
            val page = QishuiCarParsing.parsePlaylists(body)
            page.forEach { row ->
                playlistOwners[row.id] = row.ownerId
                if (row.type == 1) likedPlaylistId = row.id
            }
            collected += page
            val next = body.optString("next_cursor").trim()
            if (!body.optBool("has_more") || next.isBlank() || next == cursor) break
            cursor = next
        }
        return collected.distinctBy { it.id }
    }

    private fun fetchTracks(
        credential: QishuiCarProtocol.Credential,
        playlistId: String,
        ownerId: String
    ): List<AccountPlaylistApi.AccountSong>? {
        val songs = mutableListOf<AccountPlaylistApi.AccountSong>()
        var cursor = ""
        var guard = 0
        var first = true
        while (guard++ < 20) {
            val body = postPlatform(
                "/playlist/detail/",
                JSONObject()
                    .put("playlist_id", playlistId)
                    .put("owner_id", ownerId)
                    .put("count", 100)
                    .put("cursor", cursor)
                    .put("type", 1),
                useGuard = false,
                credential = credential
            )
            if (body == null) {
                if (first) return null
                break
            }
            first = false
            songs += QishuiCarParsing.parseTracks(body)
            val next = body.optString("next_cursor").trim()
            if (!body.optBool("has_more") || next.isBlank() || next == cursor) break
            cursor = next
        }
        return songs.distinctBy { it.audioId }
    }

    private fun postPlatform(
        path: String,
        body: JSONObject,
        useGuard: Boolean,
        credential: QishuiCarProtocol.Credential
    ): JSONObject? {
        var attempt = 0
        while (true) {
            try {
                return requestPlatform(path, body, useGuard, credential)
            } catch (expired: TokenExpired) {
                if (useGuard || attempt >= 1) {
                    NPLogger.w(TAG, "qishui client token rejected: path=$path")
                    return null
                }
                clientToken = null
                attempt++
            } catch (error: Exception) {
                NPLogger.w(TAG, "qishui request failed: path=$path err=${error.message}")
                return null
            }
        }
    }

    private fun requestPlatform(
        path: String,
        body: JSONObject,
        useGuard: Boolean,
        credential: QishuiCarProtocol.Credential
    ): JSONObject? {
        val url = (QishuiCarProtocol.OPEN_DOUYIN_HOST + QishuiCarProtocol.PREFIX + path)
            .toHttpUrl().newBuilder()
            .apply {
                QishuiCarProtocol.platformParams(credential.deviceId)
                    .forEach { (k, v) -> addQueryParameter(k, v) }
            }
            .build()
        val commonParams = JSONObject()
        val userId = QishuiCarProtocol.accountUserId(cookies())
        if (userId.isNotBlank()) commonParams.put("user_id", userId)
        val payload = JSONObject().put("common_params", commonParams)
        body.keys().forEach { key -> payload.put(key, body.get(key)) }

        val builder = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", QishuiCarProtocol.OPEN_SDK_UA)
            .header("Content-Type", "application/json; charset=utf-8")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
        if (useGuard) {
            QishuiCarProtocol.guardHeaders(credential, path).forEach { (k, v) -> builder.header(k, v) }
        } else {
            val token = clientToken(credential) ?: throw IOException("client token unavailable")
            builder.header("access-token", token)
        }
        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code}")
            }
            val text = response.body.string()
            if (text.isBlank()) throw IOException("empty response")
            val json = runCatching { JSONObject(text) }.getOrElse { throw IOException("invalid json") }
            val errNo = json.optInt("err_no", json.optInt("error_code", 0))
            val inner = json.optJSONObject("data")
            val innerErr = inner?.optInt("error_code", 0) ?: 0
            val code = if (errNo != 0) errNo else innerErr
            if (code != 0) {
                if (!useGuard && code == 28001008) throw TokenExpired()
                NPLogger.w(TAG, "qishui api error: path=$path code=$code")
                return null
            }
            return inner ?: json
        }
    }

    private fun clientToken(credential: QishuiCarProtocol.Credential): String? {
        clientToken?.let { return it }
        synchronized(tokenLock) {
            clientToken?.let { return it }
            val url = (QishuiCarProtocol.OPEN_QISHUI_HOST + QishuiCarProtocol.PREFIX + "/client/token/get/")
                .toHttpUrl().newBuilder()
                .apply {
                    QishuiCarProtocol.platformParams(credential.deviceId)
                        .forEach { (k, v) -> addQueryParameter(k, v) }
                }
                .addQueryParameter("trigger_type", "cold_start")
                .build()
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", QishuiCarProtocol.OPEN_SDK_UA)
                .get()
                .build()
            return runCatching {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return null
                    val json = JSONObject(response.body.string())
                    val token = json.optString("client_token").trim()
                        .ifBlank { json.optJSONObject("data")?.optString("client_token").orEmpty().trim() }
                    if (token.isBlank()) null else token.also { clientToken = it }
                }
            }.getOrNull()
        }
    }

    private fun JSONObject.optBool(name: String): Boolean {
        val value = opt(name) ?: return false
        return when (value) {
            is Boolean -> value
            is Number -> value.toInt() != 0
            is String -> value.equals("true", true) || value == "1"
            else -> false
        }
    }

    private class TokenExpired : Exception()

    private companion object {
        const val TAG = "NERI-QishuiCar"
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
