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
 * File: moe.ouom.neriplayer.platform.account/AccountDirectSourceResolver
 * Created: 2026/12/14
 */

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.common.logging.NPLogger
import moe.ouom.neriplayer.platform.auth.GenericCookieAuthRepository
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * 账号直连音源解析：平台有登录 cookie 时优先走官方取流接口，
 * 不经过 LX 音源脚本。失败返回 null，由播放链回退到 LX。
 *
 * 统一策略（与 QQ 音乐一致）：只有该平台**已登录**才允许走账号直连，
 * 未登录一律只走 LX 第三方源。已登录且有第三方源时由播放链发起竞速。
 * 四个平台（QQ / 酷狗 / 酷我 / 汽水）都遵循这一条，避免未登录时
 * 出现「账号直连」的来源标记。
 */
class AccountDirectSourceResolver(
    private val client: OkHttpClient,
    private val qqCookieRepo: GenericCookieAuthRepository?,
    private val kugouCookieRepo: GenericCookieAuthRepository?,
    private val kuwoCookieRepo: GenericCookieAuthRepository?,
    private val qishuiCookieRepo: GenericCookieAuthRepository? = null
) {
    data class Resolved(
        val url: String,
        val mimeType: String,
        val qualityKey: String,
        val bitrateKbps: Int?
    )

    /**
     * 按 channelId 分发；无登录态或无实现返回 null。
     *
     * 统一门禁：四个平台都必须先确认已登录（存在有效凭证），未登录时
     * 一律返回 null，让播放链只走 LX 第三方源。避免汽水的匿名 seo_track
     * 在未登录时抢赢竞速、显示「账号直连」标记。
     */
    suspend fun resolve(channelId: String?, audioId: String?, name: String): Resolved? =
        resolve(channelId, audioId, name, hasLogin(channelId))

    /** 供单测显式指定登录态，覆盖「未登录门禁」与「已登录解析」两条路径。 */
    internal suspend fun resolve(
        channelId: String?,
        audioId: String?,
        name: String,
        loggedIn: Boolean
    ): Resolved? {
        if (audioId.isNullOrBlank()) return null
        if (!loggedIn) {
            NPLogger.d("NERI-AccountDirect", "no login for channel=$channelId, use LX only")
            return null
        }
        return when (channelId?.trim()?.lowercase()) {
            "qq", "tx", "qqmusic", "tencent" -> resolveQQ(audioId, name)
            "kugou", "kg" -> resolveKugou(audioId, name)
            "kuwo", "kw" -> resolveKuwo(audioId, name)
            "qishui", "qs" -> resolveQishui(audioId, name)
            else -> null
        }
    }

    /**
     * 该平台是否已登录（存在有效凭证）。与设置页账号卡片、账号歌单使用同一个
     * [GenericCookieAuthRepository.hasSavedCookies] 判定，保证「显示已登录」与
     * 「允许账号直连」一致。未实现账号直连的平台（网易云/咪咕等）返回 false。
     */
    fun hasLogin(channelId: String?): Boolean {
        val repo = when (channelId?.trim()?.lowercase()) {
            "qq", "tx", "qqmusic", "tencent" -> qqCookieRepo
            "kugou", "kg" -> kugouCookieRepo
            "kuwo", "kw" -> kuwoCookieRepo
            "qishui", "qs" -> qishuiCookieRepo
            else -> null
        } ?: return false
        return runCatching { repo.hasSavedCookies }.getOrDefault(false)
    }

    // ---------- 汽水音乐 ----------

    /**
     * 汽水直链：`luna/h5/seo_track` 免签名、免登录，`track_player.video_model`
     * 里带 `video_list[].main_url`（higher 档 m4a，约 129kbps）。返回的
     * `item_id` / 曲目 id 即 audioId，先主链后备用链依次尝试。
     */
    private suspend fun resolveQishui(trackId: String, name: String): Resolved? {
        val url = "https://api.qishui.com/luna/h5/seo_track".toHttpUrl().newBuilder()
            .addQueryParameter("track_id", trackId)
            .addQueryParameter("device_platform", "web")
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", QISHUI_WEB_UA)
            .header("Accept", "*/*")
            .get()
            .build()
        return withContext(Dispatchers.IO) {
            runCatching {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val root = response.body.string().takeIf { it.isNotBlank() }
                        ?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return@use null
                    val modelRaw = root.optJSONObject("track_player")
                        ?.optString("video_model").orEmpty()
                    val model = runCatching { JSONObject(modelRaw) }.getOrNull() ?: return@use null
                    val list = model.optJSONArray("video_list") ?: return@use null
                    // 只取明文变体：带 spade_a / PlayAuth 的变体是加密流，需专用解密，
                    // 直接交给播放器会解码失败；多档并存时取码率最高的一档。
                    val candidate = (0 until list.length())
                        .mapNotNull { list.optJSONObject(it) }
                        .filter { variant ->
                            val main = variant.optString("main_url").trim()
                            val backup = variant.optString("backup_url").trim()
                            (main.isNotBlank() || backup.isNotBlank()) &&
                                variant.optString("spade_a").isBlank() &&
                                variant.optString("PlayAuth").isBlank() &&
                                variant.optString("play_auth").isBlank()
                        }
                        .maxByOrNull {
                            it.optJSONObject("video_meta")?.optLong("bitrate", 0L) ?: 0L
                        } ?: return@use null
                    val playUrl = candidate.optString("main_url").trim()
                        .ifEmpty { candidate.optString("backup_url").trim() }
                    if (playUrl.isEmpty()) return@use null
                    val meta = candidate.optJSONObject("video_meta")
                    val vtype = meta?.optString("vtype").orEmpty().lowercase()
                    val quality = meta?.optString("quality").orEmpty().trim().ifEmpty { "standard" }
                    val bitrate = meta?.optLong("bitrate", 0L) ?: 0L
                    NPLogger.d(
                        "NERI-AccountDirect",
                        "qishui direct ok: song=$name track=$trackId quality=$quality"
                    )
                    Resolved(
                        url = playUrl,
                        mimeType = if (vtype in setOf("m4a", "mp4", "aac")) "audio/mp4" else "audio/mpeg",
                        qualityKey = quality,
                        bitrateKbps = if (bitrate > 0L) (bitrate / 1000L).toInt() else null
                    )
                }
            }.onFailure {
                NPLogger.w("NERI-AccountDirect", "qishui direct failed: ${it.message}")
            }.getOrNull()
        }
    }

    // ---------- QQ 音乐 ----------

    /** 音质降级序：Hi-Res(实验) -> 无损 -> 320 -> 128 */
    private val QQ_QUALITIES = listOf(
        QQQuality("RS02", ".flac", "hires", "audio/flac", null),
        QQQuality("F000", ".flac", "flac", "audio/flac", null),
        QQQuality("M800", ".mp3", "320k", "audio/mpeg", 320),
        QQQuality("M500", ".mp3", "128k", "audio/mpeg", 128)
    )

    private data class QQQuality(
        val prefix: String,
        val suffix: String,
        val key: String,
        val mimeType: String,
        val bitrateKbps: Int?
    )

    private suspend fun resolveQQ(songmid: String, name: String): Resolved? {
        val cookies = qqCookieRepo?.getCookiesOnce().orEmpty()
        return resolveQQ(songmid, name, cookies)
    }

    /**
     * QQ 直链解析（cookie 显式传入，便于单测）。
     *
     * 两个实测结论决定了这里的请求方式：
     * 1. `musicu.fcg` 必须用 GET + `data=<JSON>` 才稳定（POST 会返回 500001），
     *    因此走和发现页一致的 query 形式；
     * 2. 一次请求塞多个 filename 时，服务端只会给第一档填 `purl`，其余档位是空的；
     *    而对付费曲目，第一档（Hi-Res）单独请求也会返回一个非空但实际 404 的
     *    `purl`。所以必须逐档单独请求，并用 Range GET 探活，跳过不可播的档位
     *    （非会员/无权益时不会再把坏地址当成成功结果丢给播放器）。
     */
    internal suspend fun resolveQQ(
        songmid: String,
        name: String,
        cookies: Map<String, String>
    ): Resolved? {
        val uin = cookies.entries.firstOrNull { it.key.equals("uin", true) }?.value ?: return null
        val hasKey = cookies.entries.any { (key, value) ->
            value.isNotBlank() && (
                key.equals("qqmusic_key", true) || key.equals("qm_keyst", true) ||
                    key.equals("qm_keystore", true) || key.equals("musickey", true)
                )
        }
        if (!hasKey) {
            NPLogger.d("NERI-AccountDirect", "qq: no music key cookie, skip")
            return null
        }
        val cookieString = cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }

        return withContext(Dispatchers.IO) {
            for (quality in QQ_QUALITIES) {
                val url = requestQQPlayUrl(songmid, quality, uin, cookieString)
                if (url == null) {
                    NPLogger.d("NERI-AccountDirect", "qq: ${quality.key} unavailable for song=$name")
                    continue
                }
                if (!isPlayableAudioUrl(url, cookieString)) {
                    NPLogger.w(
                        "NERI-AccountDirect",
                        "qq: ${quality.key} purl not playable, try lower quality: song=$name"
                    )
                    continue
                }
                NPLogger.d(
                    "NERI-AccountDirect",
                    "qq direct ok: song=$name quality=${quality.key}"
                )
                return@withContext Resolved(
                    url = url,
                    mimeType = quality.mimeType,
                    qualityKey = quality.key,
                    bitrateKbps = quality.bitrateKbps
                )
            }
            null
        }
    }

    /** 单档请求 QQ vkey，返回拼好域名的播放地址；没有 purl 或请求失败返回 null。 */
    private fun requestQQPlayUrl(
        songmid: String,
        quality: QQQuality,
        uin: String,
        cookieString: String
    ): String? {
        val filename = quality.prefix + songmid + quality.suffix
        val payload = JSONObject().apply {
            put("comm", JSONObject().put("uin", uin).put("format", "json").put("ct", 24).put("cv", 0))
            put("req_1", JSONObject().apply {
                put("module", "vkey.GetVkeyServer")
                put("method", "CgiGetVkey")
                put("param", JSONObject().apply {
                    put("guid", GUID)
                    put("songmid", org.json.JSONArray().put(songmid))
                    put("songtype", org.json.JSONArray().put(0))
                    put("uin", uin)
                    put("loginflag", 1)
                    put("platform", "20")
                    put("filename", org.json.JSONArray().put(filename))
                })
            })
        }.toString()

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
            .header("User-Agent", QQ_WEB_UA)
            .header("Accept", "application/json, text/plain, */*")
            .header("Cookie", cookieString)
            .get()
            .build()

        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val root = response.body.string().takeIf { it.isNotBlank() }
                    ?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return@use null
                val data = root.optJSONObject("req_1")?.optJSONObject("data") ?: return@use null
                val info = data.optJSONArray("midurlinfo")?.optJSONObject(0) ?: return@use null
                val purl = info.optString("purl").trim()
                if (purl.isEmpty()) return@use null
                val host = data.optJSONArray("sip")?.optString(0).orEmpty()
                if (purl.startsWith("http")) {
                    purl
                } else if (host.isNotEmpty()) {
                    host.trimEnd('/') + "/" + purl.trimStart('/')
                } else {
                    purl
                }
            }
        }.onFailure {
            NPLogger.w("NERI-AccountDirect", "qq vkey request failed: ${it.message}")
        }.getOrNull()
    }

    /** 用 1KB Range GET 探活：只有 200/206 才算真能拉到音频。 */
    private fun isPlayableAudioUrl(url: String, cookieString: String): Boolean {
        val request = try {
            Request.Builder()
                .url(url)
                .header("Referer", "https://y.qq.com/")
                .header("User-Agent", QQ_WEB_UA)
                .header("Range", "bytes=0-1023")
                .header("Accept", "*/*")
                .header("Accept-Encoding", "identity")
                .header("Cookie", cookieString)
                .get()
                .build()
        } catch (_: IllegalArgumentException) {
            return false
        }
        return try {
            client.newCall(request).execute().use { response ->
                response.code == 200 || response.code == 206
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NPLogger.w("NERI-AccountDirect", "qq url probe failed: ${e.message}")
            false
        }
    }

    private companion object {
        /** 网页版固定 guid 形状；服务端只用于会话标识 */
        const val GUID = "1F70E520B2EAA7D25E11760783C53CA9"

        /** QQ 音乐网页接口 UA */
        const val QQ_WEB_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

        /** 酷狗 web 接口的公开签名盐 */
        const val KUGOU_SIGN_SALT = "NVPh5oo715z2DIWA5Q9nJ6LFh5ALdNdM"

        /** 汽水 h5 接口的浏览器 UA */
        const val QISHUI_WEB_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120 Safari/537.36"
    }

    // ---------- 酷狗 ----------

    /**
     * 酷狗直链：web 的 play/songinfo 接口，签名 = md5(盐 + 按 key 排序的查询串 + 盐)。
     * 登录 cookie（token）决定能否取到高音质 hash（trans_param.music_pack_link / hash_high）。
     */
    private suspend fun resolveKugou(hash: String, name: String): Resolved? {
        val cookies = kugouCookieRepo?.getCookiesOnce().orEmpty()
        val token = cookies.entries.firstOrNull { it.key.equals("token", true) }?.value.orEmpty()
        val mid = cookies.entries.firstOrNull {
            it.key.equals("kg_mid", true) || it.key.equals("mid", true)
        }?.value.orEmpty().ifBlank { GUID }
        val cookieString = cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
        if (token.isBlank()) {
            NPLogger.d("NERI-AccountDirect", "kugou: no token cookie, skip")
            return null
        }

        return withContext(Dispatchers.IO) {
            // 先取基础音质并读取高音质包链接，再按 hash_high 追加一轮（有权益时才有）
            val first = kugouPlaySonginfo(hash, mid, token, cookieString, name) ?: return@withContext null
            val highHash = first.third
            val packUrl = first.second
            // music_pack_link 是无损直链（有权益才返回）
            if (packUrl.isNotBlank()) {
                return@withContext Resolved(
                    url = packUrl,
                    mimeType = "audio/flac",
                    qualityKey = "flac",
                    bitrateKbps = null
                )
            }
            if (highHash.isNotBlank() && highHash != hash) {
                kugouPlaySonginfo(highHash, mid, token, cookieString, name)?.let {
                    val mime = if (it.first.contains(".flac", true)) "audio/flac" else "audio/mpeg"
                    val qKey = if (it.first.contains(".flac", true)) "flac" else "high"
                    return@withContext Resolved(
                        url = it.first,
                        mimeType = mime,
                        qualityKey = qKey,
                        bitrateKbps = null
                    )
                }
            }
            Resolved(
                url = first.first,
                mimeType = if (first.first.contains(".flac", true)) "audio/flac" else "audio/mpeg",
                qualityKey = "standard",
                bitrateKbps = null
            )
        }
    }

    /**
     * 调酷狗 play/songinfo，返回 (play_url, music_pack_link, hash_high)；失败返回 null。
     */
    private fun kugouPlaySonginfo(
        hash: String,
        mid: String,
        token: String,
        cookieString: String,
        name: String
    ): Triple<String, String, String>? {
        val clienttime = (System.currentTimeMillis() / 1000).toString()
        val params = linkedMapOf(
            "appid" to "1014",
            "clienttime" to clienttime,
            "clientver" to "1000",
            "dfid" to "-",
            "hash" to hash,
            "mid" to mid,
            "qrc" to "0",
            "srcappid" to "2919",
            "token" to token,
            "uuid" to mid
        )
        val query = params.entries.joinToString("&") { "${it.key}=${it.value}" }
        val signature = md5Hex(KUGOU_SIGN_SALT + query + KUGOU_SIGN_SALT)
        val url = ("https://wwwapi.kugou.com/play/songinfo").toHttpUrl().newBuilder()
            .apply { params.forEach { (k, v) -> addQueryParameter(k, v) } }
            .addQueryParameter("signature", signature)
            .build()

        val request = Request.Builder()
            .url(url)
            .header("Referer", "https://www.kugou.com/")
            .header("Cookie", cookieString)
            .get()
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val root = response.body.string().takeIf { it.isNotBlank() }
                    ?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return@use null
                val data = root.optJSONObject("data") ?: return@use null
                val playUrl = data.optString("play_url").trim()
                if (playUrl.isEmpty()) return@use null
                val trans = data.optJSONObject("trans_param")
                val packUrl = trans?.optString("music_pack_link")?.trim().orEmpty()
                val highHash = trans?.optString("hash_high")?.trim().orEmpty()
                NPLogger.d("NERI-AccountDirect", "kugou direct ok: song=$name hash=$hash")
                Triple(playUrl, packUrl, highHash)
            }
        }.onFailure {
            NPLogger.w("NERI-AccountDirect", "kugou direct failed: ${it.message}")
        }.getOrNull()
    }

    // ---------- 酷我 ----------

    /**
     * 酷我直链：web 的 playUrl 接口（无独立签名，靠登录 cookie 提升音质）。
     */
    private suspend fun resolveKuwo(rid: String, name: String): Resolved? {
        val cookies = kuwoCookieRepo?.getCookiesOnce().orEmpty()
        val loggedIn = cookies.entries.any { (key, value) ->
            value.isNotBlank() && value != "0" && (
                key.equals("userid", true) || key.equals("uid", true) ||
                    key.equals("kuwo_id", true) || key.equals("token", true) ||
                    key.equals("sid", true)
                )
        }
        if (!loggedIn) {
            NPLogger.d("NERI-AccountDirect", "kuwo: no login cookie, skip")
            return null
        }
        val cookieString = cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
        val reqId = System.currentTimeMillis().toString()
        val url = "https://www.kuwo.cn/api/v1/www/music/playUrl".toHttpUrl().newBuilder()
            .addQueryParameter("mid", rid)
            .addQueryParameter("type", "music")
            .addQueryParameter("httpsStatus", "1")
            .addQueryParameter("reqId", reqId)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Referer", "https://www.kuwo.cn/")
            .header("Cookie", cookieString)
            .get()
            .build()
        return withContext(Dispatchers.IO) {
            runCatching {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val root = response.body.string().takeIf { it.isNotBlank() }
                        ?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return@use null
                    val url2 = root.optJSONObject("data")?.optString("url")?.trim().orEmpty()
                    if (url2.isEmpty()) return@use null
                    NPLogger.d("NERI-AccountDirect", "kuwo direct ok: song=$name rid=$rid")
                    Resolved(
                        url = url2,
                        mimeType = if (url2.contains(".flac", true)) "audio/flac" else "audio/mpeg",
                        qualityKey = "standard",
                        bitrateKbps = null
                    )
                }
            }.onFailure {
                NPLogger.w("NERI-AccountDirect", "kuwo direct failed: ${it.message}")
            }.getOrNull()
        }
    }

    private fun md5Hex(text: String): String =
        java.security.MessageDigest.getInstance("MD5")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(java.util.Locale.US, it.toInt() and 0xFF) }
}
