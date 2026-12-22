package moe.ouom.neriplayer.platform.auth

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
 * File: moe.ouom.neriplayer.platform.auth/QqQrLoginClient
 * Created: 2026/12/19
 *
 * QQ 音乐扫码登录协议（参考 guohuiyuan/music-lib, AGPL-3.0，仅参考协议、独立实现）：
 *   1) 预热 xlogin 页面拿 pt_login_sig
 *   2) ptqrshow 拿二维码图片与 qrsig
 *   3) ptqrlogin 轮询（ptqrtoken = hash33(qrsig)）
 *   4) 成功后跟随 check_sig / login_jump 重定向，拿到 p_skey 与 uin
 *   5) POST graph.qq.com/oauth2.0/authorize（g_tk = gtk33(p_skey)）拿 OAuth code
 *   6) POST u.y.qq.com/cgi-bin/musicu.fcg（QQConnectLogin.LoginServer / QQLogin）用 code 换
 *      qqmusic_key / qm_keyst / musicid
 * 微信扫码：qrconnect 拿 uuid，qrconnect/l/qrconnect 轮询拿 auth code。
 */

import java.io.IOException
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID
import moe.ouom.neriplayer.common.logging.NPLogger
import moe.ouom.neriplayer.network.proxy.DynamicProxySelector
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

class QqQrLoginClient {
    enum class LoginType { QQ, WECHAT }

    private data class Session(
        val type: LoginType,
        val qrContent: String,
        val expiresAtMs: Long,
        val qrsig: String,
        val loginSig: String,
        val uuid: String,
        val state: String
    )

    private data class HttpResult(
        val code: Int,
        val location: String?,
        val body: String
    )

    private val http = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .proxySelector(DynamicProxySelector)
        .build()

    /** 会话参数以 JSON 字符串保存在 UI 层（跨 Activity 重启），避免内存丢失。 */
    fun createSession(type: LoginType): PlatformQrSession? {
        return if (type == LoginType.WECHAT) createWechatSession() else createQqSession()
    }

    private fun createQqSession(): PlatformQrSession? {
        val cookies = LinkedHashMap<String, String>()
        // 1) 预热登录页
        val warmupUrl = QR_LOGIN_PAGE.toHttpUrl().newBuilder()
            .addQueryParameter("appid", QQ_APP_ID)
            .addQueryParameter("daid", "383")
            .addQueryParameter("style", "33")
            .addQueryParameter("login_text", "登录")
            .addQueryParameter("hide_title_bar", "1")
            .addQueryParameter("hide_border", "1")
            .addQueryParameter("target", "self")
            .addQueryParameter("s_url", OAUTH_JUMP)
            .addQueryParameter("pt_3rd_aid", OAUTH_CLIENT_ID)
            .addQueryParameter("theme", "2")
            .build()
        runCatching { call(warmupUrl.toString(), cookies, referer = QR_LOGIN_PAGE) }

        // 2) 取二维码
        val showUrl = QR_SHOW_URL.toHttpUrl().newBuilder().apply {
            addQueryParameter("appid", QQ_APP_ID)
            addQueryParameter("e", "2")
            addQueryParameter("l", "M")
            addQueryParameter("s", "3")
            addQueryParameter("d", "72")
            addQueryParameter("v", "4")
            addQueryParameter("t", String.format(Locale.US, "%.6f", System.nanoTime() / 1e9))
            addQueryParameter("daid", "383")
            addQueryParameter("pt_3rd_aid", OAUTH_CLIENT_ID)
            addQueryParameter("u1", OAUTH_JUMP)
        }.build().toString()
        // ptqrshow 返回的是 PNG 二进制，需同时拿到 qrsig（Set-Cookie）和图片字节。
        val imageBase64 = requestBytes(showUrl, cookies, referer = "https://xui.ptlogin2.qq.com/")
        val qrsig = cookies.entries.firstOrNull { it.key.equals("qrsig", true) }?.value.orEmpty().trim()
        if (qrsig.isBlank() || imageBase64.isBlank()) {
            NPLogger.w(TAG, "createSession: missing qrsig or image")
            return null
        }
        val state = Session(
            type = LoginType.QQ,
            qrContent = "data:image/png;base64,$imageBase64",
            expiresAtMs = System.currentTimeMillis() + 2 * 60_000L,
            qrsig = qrsig,
            loginSig = cookies.entries.firstOrNull { it.key.equals("pt_login_sig", true) }
                ?.value.orEmpty(),
            uuid = "",
            state = ""
        )
        return PlatformQrSession(
            key = encodeSession(state),
            qrContent = state.qrContent,
            expiresAtMs = state.expiresAtMs
        )
    }

    private fun createWechatSession(): PlatformQrSession? {
        val state = "music-lib-${System.currentTimeMillis()}"
        val url = OAUTH_WX_QR_CONNECT.toHttpUrl().newBuilder().apply {
            addQueryParameter("appid", WX_APP_ID)
            addQueryParameter("redirect_uri", WX_REDIRECT_URI)
            addQueryParameter("response_type", "code")
            addQueryParameter("scope", "snsapi_login")
            addQueryParameter("state", state)
            addQueryParameter("href", WX_QR_STYLE)
        }.build().toString()
        val body = runCatching { call(url, LinkedHashMap(), referer = "https://y.qq.com/").body }
            .getOrNull()
            ?: return null
        val uuid = Regex("""uuid=([A-Za-z0-9_-]+)""").find(body)?.groupValues?.get(1).orEmpty()
        if (uuid.isBlank()) {
            NPLogger.w(TAG, "createWechatSession: missing uuid")
            return null
        }
        val session = Session(
            type = LoginType.WECHAT,
            qrContent = "https://open.weixin.qq.com/connect/qrcode/$uuid",
            expiresAtMs = System.currentTimeMillis() + 5 * 60_000L,
            qrsig = "",
            loginSig = "",
            uuid = uuid,
            state = state
        )
        return PlatformQrSession(
            key = encodeSession(session),
            qrContent = session.qrContent,
            expiresAtMs = session.expiresAtMs
        )
    }

    /** 轮询扫码状态。应在 IO 协程调用。 */
    fun check(sessionJson: String): PlatformQrResult {
        val session = runCatching { decodeSession(sessionJson) }.getOrNull()
            ?: return PlatformQrResult(PlatformQrStatus.FAILED, "invalid session")
        return if (session.type == LoginType.WECHAT) checkWechat(session) else checkQq(session)
    }

    private fun checkQq(session: Session): PlatformQrResult {
        val url = QR_CHECK_URL.toHttpUrl().newBuilder().apply {
            addQueryParameter("u1", OAUTH_JUMP)
            addQueryParameter("ptqrtoken", hash33(session.qrsig).toString())
            addQueryParameter("ptredirect", "0")
            addQueryParameter("h", "1")
            addQueryParameter("t", "1")
            addQueryParameter("g", "1")
            addQueryParameter("from_ui", "1")
            addQueryParameter("ptlang", "2052")
            addQueryParameter("action", "0-0-${System.currentTimeMillis()}")
            addQueryParameter("js_ver", "26071711")
            addQueryParameter("js_type", "1")
            addQueryParameter("login_sig", session.loginSig)
            addQueryParameter("pt_uistyle", "40")
            addQueryParameter("aid", QQ_APP_ID)
            addQueryParameter("daid", "383")
            addQueryParameter("pt_3rd_aid", OAUTH_CLIENT_ID)
            addQueryParameter("pt_js_version", "c1987b96")
        }.build().toString()
        val cookies = LinkedHashMap<String, String>().apply {
            put("qrsig", session.qrsig)
            if (session.loginSig.isNotBlank()) put("pt_login_sig", session.loginSig)
        }
        val raw = runCatching { call(url, cookies, referer = "https://xui.ptlogin2.qq.com/").body }
            .getOrElse { return PlatformQrResult(PlatformQrStatus.FAILED, it.message.orEmpty()) }
        // 形如：ptuiCB('0','0','https://ptlogin2.qq.com/check_sig?...','0','登录成功！', '')
        val parts = Regex("'([^']*)'").findAll(raw).map { it.groupValues[1] }.toList()
        val code = parts.getOrNull(0).orEmpty()
        val status = when (code) {
            "0" -> PlatformQrStatus.SUCCESS
            "65" -> PlatformQrStatus.EXPIRED
            "66" -> PlatformQrStatus.WAITING
            "67" -> PlatformQrStatus.SCANNED
            else -> PlatformQrStatus.FAILED
        }
        if (status != PlatformQrStatus.SUCCESS) {
            return PlatformQrResult(status, parts.getOrNull(4).orEmpty())
        }
        val redirect = parts.getOrNull(2).orEmpty()
        if (redirect.isBlank()) {
            return PlatformQrResult(PlatformQrStatus.FAILED, "missing redirect url")
        }
        NPLogger.d(TAG, "checkQq: scanned & confirmed, finishing login")
        return runCatching { finishQqLogin(redirect, cookies) }.fold(
            onSuccess = { PlatformQrResult(PlatformQrStatus.SUCCESS, "登录成功", it) },
            onFailure = {
                NPLogger.w(TAG, "finishQqLogin failed: ${it.message}")
                PlatformQrResult(PlatformQrStatus.FAILED, it.message.orEmpty().ifBlank { "登录失败" })
            }
        )
    }

    private fun checkWechat(session: Session): PlatformQrResult {
        val url = WX_QR_CHECK.toHttpUrl().newBuilder()
            .addQueryParameter("uuid", session.uuid)
            .addQueryParameter("_", System.currentTimeMillis().toString())
            .build().toString()
        val raw = runCatching { call(url, LinkedHashMap(), referer = OAUTH_WX_QR_CONNECT).body }
            .getOrElse { return PlatformQrResult(PlatformQrStatus.FAILED, it.message.orEmpty()) }
        // 形如 wx_errorinfo(..., "408") / 405 携带 code=xxx
        val code = Regex("""\b(40[2-9]|405)\b""").find(raw)?.groupValues?.get(1).orEmpty()
        val status = when (code) {
            "405" -> PlatformQrStatus.SUCCESS
            "402" -> PlatformQrStatus.EXPIRED
            "404" -> PlatformQrStatus.SCANNED
            "408" -> PlatformQrStatus.WAITING
            else -> PlatformQrStatus.FAILED
        }
        if (status != PlatformQrStatus.SUCCESS) {
            return PlatformQrResult(status, raw.trim())
        }
        // 405 时从 window.wx_redirect_url 或 location 里取 code
        val authCode = Regex("""(?:code=)([0-9A-Za-z]+)""").find(raw)?.groupValues?.get(1).orEmpty()
        if (authCode.isBlank()) {
            return PlatformQrResult(PlatformQrStatus.FAILED, "wechat auth code missing")
        }
        return PlatformQrResult(PlatformQrStatus.SUCCESS, "登录成功", mapOf("wx_code" to authCode))
    }

    /**
     * 扫码确认后的完整收尾：
     * 跟随 check_sig → login_jump 重定向拿到 p_skey / uin；
     * POST authorize 换 OAuth code；
     * POST musicu QQLogin 用 code 换 qqmusic_key / qm_keyst。
     */
    private fun finishQqLogin(
        startUrl: String,
        initialCookies: LinkedHashMap<String, String>
    ): Map<String, String> {
        val cookies = LinkedHashMap(initialCookies)

        // 1) 跟随重定向（最多 10 跳，3xx + Location 才继续；200 即停）
        var current = startUrl
        var referer = "https://xui.ptlogin2.qq.com/"
        var hops = 0
        while (hops < 10) {
            val result = call(current, cookies, referer = referer)
            val location = result.location
            if (location.isNullOrBlank() || result.code !in 300..399) break
            referer = current
            current = resolveUrl(current, location)
            hops++
        }
        var pSkey = cookieValue(cookies, "p_skey")
        if (pSkey.isBlank()) pSkey = cookieValue(cookies, "skey")
        if (pSkey.isBlank()) throw IOException("QQ 登录缺少 p_skey")
        NPLogger.d(TAG, "finishQqLogin: redirect hops=$hops, got p_skey=yes")

        // 2) POST authorize 换取 OAuth code
        val redirectUri = "https://y.qq.com/portal/wx_redirect.html?login_type=1&surl=" +
            URLEncoder.encode("https://y.qq.com/", "UTF-8")
        val form = linkedMapOf(
            "response_type" to "code",
            "client_id" to OAUTH_CLIENT_ID,
            "redirect_uri" to redirectUri,
            "scope" to "get_user_info,get_app_friends",
            "state" to "state",
            "switch" to "",
            "from_ptlogin" to "1",
            "src" to "1",
            "update_auth" to "1",
            "openapi" to "1010_1030",
            "g_tk" to gtk33(pSkey).toString(),
            "auth_time" to System.currentTimeMillis().toString(),
            "ui" to UUID.randomUUID().toString()
        )
        val formBody = form.entries.joinToString("&") {
            URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value, "UTF-8")
        }
        var authResp = post(
            OAUTH_AUTHORIZE,
            cookies,
            referer = OAUTH_JUMP,
            origin = "https://graph.qq.com",
            body = formBody,
            mediaType = "application/x-www-form-urlencoded"
        )
        var authCode = extractCode(authResp.location)
        var authUrl = OAUTH_AUTHORIZE
        var authHops = 0
        while (authCode.isBlank() && authHops < 8) {
            val location = authResp.location
            if (location.isNullOrBlank() || authResp.code !in 300..399) break
            val nextUrl = resolveUrl(authUrl, location)
            authCode = extractCode(nextUrl)
            if (authCode.isNotBlank()) break
            authUrl = nextUrl
            authResp = call(authUrl, cookies, referer = OAUTH_JUMP)
            authCode = extractCode(authResp.location)
            authHops++
        }
        if (authCode.isBlank()) authCode = extractCodeFromBody(authResp.body)
        if (authCode.isBlank()) throw IOException("QQ 授权未返回 code")
        NPLogger.d(TAG, "finishQqLogin: got oauth code=yes")

        // 3) 用 OAuth code 换 QQ 音乐登录 cookie
        val payload = JSONObject().apply {
            put(
                "comm",
                JSONObject()
                    .put("g_tk", 5381)
                    .put("platform", "yqq")
                    .put("ct", 24)
                    .put("cv", 0)
            )
            put(
                "req",
                JSONObject()
                    .put("module", "QQConnectLogin.LoginServer")
                    .put("method", "QQLogin")
                    .put("param", JSONObject().put("code", authCode))
            )
        }.toString()
        val loginResp = post(
            MUSIC_LOGIN_API,
            cookies,
            referer = "https://y.qq.com/",
            body = payload,
            mediaType = "application/json"
        )
        if (loginResp.code !in 200..299) {
            throw IOException("QQ 音乐登录接口 HTTP ${loginResp.code}")
        }
        val root = runCatching { JSONObject(loginResp.body) }.getOrNull()
            ?: throw IOException("QQ 音乐登录响应解析失败")
        val req = root.optJSONObject("req")
        val rootCode = root.optInt("code", -1)
        val reqCode = req?.optInt("code", -1) ?: -1
        if (rootCode != 0 || reqCode != 0) {
            val message = req?.optString("message").orEmpty().ifBlank { req?.optString("msg").orEmpty() }
                .ifBlank { root.optString("message") }.ifBlank { root.optString("msg") }
            NPLogger.w(TAG, "QQLogin error: rootCode=$rootCode reqCode=$reqCode msg=$message")
            throw IOException(message.ifBlank { "QQ 音乐登录失败（$rootCode/$reqCode）" })
        }
        val data = req?.optJSONObject("data") ?: JSONObject()
        applyLoginData(data, cookies)
        NPLogger.d(TAG, "QQLogin data keys=${data.keys().asSequence().joinToString()}")

        // 4) 归一化并校验关键凭证
        val musicKey = cookieValue(cookies, "qqmusic_key")
            .ifBlank { cookieValue(cookies, "qm_keyst") }
            .ifBlank { cookieValue(cookies, "musickey") }
        if (musicKey.isBlank()) throw IOException("QQ 音乐登录未返回音乐密钥")
        val uin = normalizeUin(
            cookieValue(cookies, "musicid")
                .ifBlank { cookieValue(cookies, "uin") }
                .ifBlank { cookieValue(cookies, "ptui_loginuin") }
                .ifBlank { cookieValue(cookies, "superuin") }
        )
        if (uin.isBlank()) throw IOException("QQ 音乐登录未返回 uin")

        val normalized = LinkedHashMap<String, String>()
        normalized["uin"] = uin
        normalized["musicid"] = uin
        normalized["qqmusic_key"] = musicKey
        normalized["qm_keyst"] = musicKey
        listOf("skey", "p_skey", "openid", "unionid", "refresh_key", "refresh_token", "wxaccess_token")
            .forEach { key ->
                val value = cookieValue(cookies, key)
                if (value.isNotBlank()) normalized[key] = value
            }
        NPLogger.d(TAG, "finishQqLogin: normalized keys=${normalized.keys.joinToString()}")
        return normalized
    }

    /** 把 musicu 登录返回的 data 映射成 QQ 音乐 cookie。 */
    private fun applyLoginData(data: JSONObject, cookies: MutableMap<String, String>) {
        val musicId = firstString(data, "musicid", "musicId", "userid", "user_id", "uin")
        if (musicId.isNotBlank()) {
            setIfBlank(cookies, "musicid", musicId)
            setIfBlank(cookies, "uin", normalizeUin(musicId))
        }
        val musicKey = firstString(
            data, "musickey", "music_key", "qqmusic_key", "qm_keyst", "qm_keystore", "strMusicKey"
        )
        if (musicKey.isNotBlank()) {
            setIfBlank(cookies, "musickey", musicKey)
            setIfBlank(cookies, "qqmusic_key", musicKey)
            setIfBlank(cookies, "qm_keyst", musicKey)
        }
        firstString(data, "refresh_key", "refreshKey").takeIf { it.isNotBlank() }
            ?.let { setIfBlank(cookies, "refresh_key", it) }
        firstString(data, "refresh_token", "refreshToken").takeIf { it.isNotBlank() }
            ?.let { setIfBlank(cookies, "refresh_token", it) }
        firstString(data, "openid", "openId", "wxopenid", "strOpenid").takeIf { it.isNotBlank() }
            ?.let {
                setIfBlank(cookies, "openid", it)
                setIfBlank(cookies, "wxopenid", it)
            }
        firstString(data, "unionid", "unionId", "wxunionid", "strUnionid").takeIf { it.isNotBlank() }
            ?.let {
                setIfBlank(cookies, "unionid", it)
                setIfBlank(cookies, "wxunionid", it)
            }
        firstString(data, "access_token", "accessToken", "wxaccess_token").takeIf { it.isNotBlank() }
            ?.let { setIfBlank(cookies, "wxaccess_token", it) }
    }

    private fun setIfBlank(cookies: MutableMap<String, String>, key: String, value: String) {
        if (value.isBlank()) return
        val existing = cookies.entries.firstOrNull { it.key.equals(key, true) }?.value.orEmpty()
        if (existing.isBlank()) cookies[key] = value
    }

    private fun firstString(data: JSONObject, vararg keys: String): String {
        for (key in keys) {
            val raw = data.opt(key) ?: continue
            val value = when (raw) {
                is String -> raw.trim()
                is Number -> {
                    val longValue = raw.toLong()
                    if (longValue > 0) longValue.toString() else ""
                }
                else -> ""
            }
            if (value.isNotBlank()) return value
        }
        return ""
    }

    private fun cookieValue(cookies: Map<String, String>, name: String): String =
        cookies.entries.firstOrNull { it.key.equals(name, true) }?.value.orEmpty().trim()

    private fun normalizeUin(raw: String): String {
        val value = raw.trim()
        if (value.length > 1 && (value[0] == 'o' || value[0] == 'O') && value.substring(1).all { it.isDigit() }) {
            return value.substring(1)
        }
        return value
    }

    private fun extractCode(url: String?): String {
        if (url.isNullOrBlank()) return ""
        val parsed = runCatching { url.toHttpUrlOrNull() }.getOrNull()
        val fromUrl = parsed?.queryParameter("code").orEmpty()
        if (fromUrl.isNotBlank()) return fromUrl
        return Regex("""[?&]code=([^&#]+)""").find(url)?.groupValues?.get(1).orEmpty()
    }

    private fun extractCodeFromBody(body: String): String {
        if (body.isBlank()) return ""
        return Regex("""(?:[?&]|&amp;)code=([0-9A-Za-z_-]+)""").find(body)
            ?.groupValues?.get(1).orEmpty()
    }

    private fun resolveUrl(base: String, location: String): String {
        val resolved = runCatching { base.toHttpUrl().resolve(location) }.getOrNull()
        return resolved?.toString() ?: location
    }

    private fun cookieHeader(cookies: Map<String, String>): String =
        cookies.entries
            .filter { it.value.isNotBlank() }
            .joinToString("; ") { "${it.key}=${it.value}" }

    /** 读取二进制响应（二维码 PNG），返回 base64；同时收集 Set-Cookie。 */
    private fun requestBytes(
        url: String,
        cookies: LinkedHashMap<String, String>,
        referer: String
    ): String {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", WEB_UA)
            .header("Referer", referer)
            .header("Accept", "image/*,*/*")
            .get()
        val cookie = cookieHeader(cookies)
        if (cookie.isNotBlank()) builder.header("Cookie", cookie)
        http.newCall(builder.build()).execute().use { response ->
            parseSetCookies(response.headers("Set-Cookie")).forEach { (k, v) -> cookies[k] = v }
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val bytes = response.body.bytes()
            return java.util.Base64.getEncoder().encodeToString(bytes)
        }
    }

    private fun call(
        url: String,
        cookies: LinkedHashMap<String, String>,
        referer: String,
        origin: String? = null
    ): HttpResult {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", WEB_UA)
            .header("Referer", referer)
            .header("Accept", "*/*")
            .get()
        if (origin != null) builder.header("Origin", origin)
        val cookie = cookieHeader(cookies)
        if (cookie.isNotBlank()) builder.header("Cookie", cookie)
        http.newCall(builder.build()).execute().use { response ->
            parseSetCookies(response.headers("Set-Cookie")).forEach { (k, v) -> cookies[k] = v }
            val body = response.body.string()
            return HttpResult(
                code = response.code,
                location = response.header("Location"),
                body = body
            )
        }
    }

    private fun post(
        url: String,
        cookies: LinkedHashMap<String, String>,
        referer: String,
        body: String,
        mediaType: String,
        origin: String? = null
    ): HttpResult {
        val requestBody: RequestBody = body.toRequestBody(mediaType.toMediaType())
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", WEB_UA)
            .header("Referer", referer)
            .header("Accept", "*/*")
            .post(requestBody)
        if (origin != null) builder.header("Origin", origin)
        val cookie = cookieHeader(cookies)
        if (cookie.isNotBlank()) builder.header("Cookie", cookie)
        http.newCall(builder.build()).execute().use { response ->
            parseSetCookies(response.headers("Set-Cookie")).forEach { (k, v) -> cookies[k] = v }
            val text = response.body.string()
            return HttpResult(
                code = response.code,
                location = response.header("Location"),
                body = text
            )
        }
    }

    companion object {
        private const val TAG = "NERI-QqQrLogin"
        private const val QQ_APP_ID = "716027609"
        private const val OAUTH_CLIENT_ID = "100497308"
        private const val OAUTH_JUMP = "https://graph.qq.com/oauth2.0/login_jump"
        private const val OAUTH_AUTHORIZE = "https://graph.qq.com/oauth2.0/authorize"
        private const val MUSIC_LOGIN_API = "https://u.y.qq.com/cgi-bin/musicu.fcg"
        private const val QR_LOGIN_PAGE = "https://xui.ptlogin2.qq.com/cgi-bin/xlogin"
        private const val QR_SHOW_URL = "https://xui.ptlogin2.qq.com/ssl/ptqrshow"
        private const val QR_CHECK_URL = "https://xui.ptlogin2.qq.com/ssl/ptqrlogin"
        private const val OAUTH_WX_QR_CONNECT = "https://open.weixin.qq.com/connect/qrconnect"
        private const val WX_QR_CHECK = "https://lp.open.weixin.qq.com/connect/l/qrconnect"
        private const val WX_APP_ID = "wx48db31d50e334801"
        private const val WX_REDIRECT_URI =
            "https://y.qq.com/portal/wx_redirect.html?login_type=2&surl=https://y.qq.com/"
        private const val WX_QR_STYLE =
            "https://y.qq.com/mediastyle/music_v17/src/css/popup_wechat.css#wechat_redirect"
        private const val WEB_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

        /** QQ 扫码 ptqrtoken 算法（与官方 JS 一致）。 */
        internal fun hash33(value: String): Int {
            var hash = 0
            for (char in value) {
                hash += (hash shl 5) + char.code
            }
            return hash and 0x7fffffff
        }

        /** OAuth g_tk 算法：初值 5381，与 hash33 不同。 */
        internal fun gtk33(value: String): Int {
            var hash = 5381
            for (char in value) {
                hash += (hash shl 5) + char.code
            }
            return hash and 0x7fffffff
        }

        private fun parseSetCookies(headers: List<String>): Map<String, String> = buildMap {
            headers.forEach { header ->
                val pair = header.substringBefore(';').trim()
                val index = pair.indexOf('=')
                if (index <= 0) return@forEach
                val name = pair.substring(0, index).trim()
                val value = pair.substring(index + 1).trim()
                if (name.isNotBlank() && value.isNotBlank()) put(name, value)
            }
        }

        private fun encodeSession(session: Session): String = JSONObject()
            .put("type", session.type.name)
            .put("qrContent", session.qrContent)
            .put("expiresAtMs", session.expiresAtMs)
            .put("qrsig", session.qrsig)
            .put("loginSig", session.loginSig)
            .put("uuid", session.uuid)
            .put("state", session.state)
            .toString()

        private fun decodeSession(raw: String): Session {
            val obj = JSONObject(raw)
            return Session(
                type = runCatching { LoginType.valueOf(obj.optString("type")) }
                    .getOrDefault(LoginType.QQ),
                qrContent = obj.optString("qrContent"),
                expiresAtMs = obj.optLong("expiresAtMs"),
                qrsig = obj.optString("qrsig"),
                loginSig = obj.optString("loginSig"),
                uuid = obj.optString("uuid"),
                state = obj.optString("state")
            )
        }
    }
}
