package moe.ouom.neriplayer.platform.auth

/*
 * Timbre - A unified Android player for streaming music and videos from multiple online platforms.
 * Copyright (C) 2025-2025 Timbre developers
 *
 * This software is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * File: moe.ouom.neriplayer.platform.auth/QishuiQrLoginClient
 * Created: 2026/12/21
 */

import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import moe.ouom.neriplayer.common.logging.NPLogger
import moe.ouom.neriplayer.network.proxy.DynamicProxySelector
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * 汽水音乐扫码登录（抖音开放平台车机 OAuth 通道）：
 *   1) `GET open.douyin.com/oauth/get_qrcode/` 出码（token + base64 PNG）
 *   2) `GET open.douyin.com/oauth/check_qrcode/` 轮询：confirmed 时拿到 auth_code
 *   3) `GET open.qishui.com/.../access/code/get/` 换 access_code
 *   4) `POST open-client.douyin.com/passport/open/get_access_ticket/` 用一次性 CSR 换
 *      ticket + guard 证书（账号接口需要本地 P-256 私钥签名）
 *   5) `POST open.douyin.com/.../me/info/` 读昵称头像（失败不影响登录）
 *
 * 扫码需使用已登录汽水音乐的「抖音 App」（二维码文案要求抖音扫码验证）。
 */
class QishuiQrLoginClient {
    private val http = OkHttpClient.Builder()
        .proxySelector(DynamicProxySelector)
        .build()

    private data class PendingSession(
        val guard: QishuiCarProtocol.Guard,
        val deviceId: String
    )

    private val pending = ConcurrentHashMap<String, PendingSession>()

    /** 创建扫码会话；qrContent 是 data URI 形式的二维码 PNG。 */
    fun createSession(): PlatformQrSession? {
        val url = "https://open.douyin.com/oauth/get_qrcode/".toHttpUrl().newBuilder()
            .apply { QishuiCarProtocol.qrParams().forEach { (k, v) -> addQueryParameter(k, v) } }
            .build()
        val root = runCatching { getJson(url) }.getOrElse {
            NPLogger.w(TAG, "createSession failed: ${it.message}")
            return null
        }
        val payload = unwrap(root)
        val token = payload.optString("token").trim()
        val qrcode = payload.optString("qrcode").trim()
        if (token.isBlank() || qrcode.isBlank()) {
            NPLogger.w(TAG, "createSession: missing token/qrcode")
            return null
        }
        pending[token] = PendingSession(QishuiCarProtocol.createGuard(), QishuiCarProtocol.newDeviceId())
        val content = if (qrcode.startsWith("data:")) qrcode else "data:image/png;base64,$qrcode"
        return PlatformQrSession(
            key = token,
            qrContent = content,
            expiresAtMs = System.currentTimeMillis() + 5 * 60_000L
        )
    }

    /** 轮询扫码状态；确认授权后在本次调用内完成换票，返回可保存的凭据 map。 */
    fun check(token: String): PlatformQrResult {
        val url = "https://open.douyin.com/oauth/check_qrcode/".toHttpUrl().newBuilder()
            .apply {
                QishuiCarProtocol.qrParams().forEach { (k, v) -> addQueryParameter(k, v) }
                addQueryParameter("token", token)
                addQueryParameter("timestamp", System.currentTimeMillis().toString())
            }
            .build()
        val root = runCatching { getJson(url) }.getOrElse {
            return PlatformQrResult(PlatformQrStatus.FAILED, it.message.orEmpty())
        }
        val payload = unwrap(root)
        val status = payload.optString("status").lowercase()
        return when (status) {
            "confirmed" -> completeLogin(token, payload)
            "scanned" -> PlatformQrResult(PlatformQrStatus.SCANNED, "已扫码，请在手机上确认")
            "expired" -> PlatformQrResult(PlatformQrStatus.EXPIRED, "二维码已过期")
            "refused", "rejected", "cancel", "cancelled" ->
                PlatformQrResult(PlatformQrStatus.FAILED, "已取消授权")
            else -> PlatformQrResult(PlatformQrStatus.WAITING, "等待扫码")
        }
    }

    private fun completeLogin(token: String, payload: JSONObject): PlatformQrResult {
        val session = pending[token]
            ?: return PlatformQrResult(PlatformQrStatus.FAILED, "登录会话已失效，请刷新二维码")
        val authCode = payload.optString("code").trim().ifBlank { payload.optString("auth_code").trim() }
        if (authCode.isBlank()) {
            return PlatformQrResult(PlatformQrStatus.FAILED, "未返回授权码，请刷新二维码后重试")
        }
        return runCatching {
            val credential = exchange(authCode, session.guard, session.deviceId)
            val profile = runCatching { fetchProfile(credential) }.getOrNull()
            pending.remove(token)
            val cookies = QishuiCarProtocol.credentialToCookies(
                credential = credential,
                nickname = profile?.optString("nickname").orEmpty(),
                avatarUrl = profile?.optString("avatarUrl").orEmpty(),
                uid = profile?.optString("id").orEmpty()
            )
            NPLogger.d(TAG, "qishui login ok: keys=${cookies.keys.joinToString()}")
            PlatformQrResult(PlatformQrStatus.SUCCESS, "登录成功", cookies)
        }.getOrElse {
            NPLogger.w(TAG, "qishui login exchange failed: ${it.message}")
            PlatformQrResult(PlatformQrStatus.FAILED, "授权已确认，但换取登录凭据失败，请刷新二维码重试")
        }
    }

    /** auth_code → access_code → ticket + guard 证书。 */
    private fun exchange(
        authCode: String,
        guard: QishuiCarProtocol.Guard,
        deviceId: String
    ): QishuiCarProtocol.Credential {
        val codeUrl = (QishuiCarProtocol.OPEN_QISHUI_HOST + QishuiCarProtocol.PREFIX + "/access/code/get/")
            .toHttpUrl().newBuilder()
            .apply {
                addQueryParameter("auth_code", authCode)
                QishuiCarProtocol.platformParams(deviceId).forEach { (k, v) -> addQueryParameter(k, v) }
            }
            .build()
        val codeJson = getJson(codeUrl)
        val access = unwrap(codeJson)
        val accessCode = access.optString("access_code").trim()
        if (accessCode.isBlank()) throw IOException("未返回访问凭据")
        val openId = access.optString("open_id").trim().ifBlank { access.optString("open_uid").trim() }
        if (openId.isBlank()) throw IOException("未返回账号标识")

        val ticketUrl = (QishuiCarProtocol.OPEN_CLIENT_HOST + "/passport/open/get_access_ticket/")
            .toHttpUrl().newBuilder()
            .addQueryParameter("aid", "1128")
            .addQueryParameter("client_key", QishuiCarProtocol.CLIENT_KEY)
            .addQueryParameter("device_platform", "android")
            .build()
        val body = FormBody.Builder()
            .add("access_code", accessCode)
            .add("open_id", openId)
            .build()
        val request = Request.Builder()
            .url(ticketUrl)
            .header("Accept", "application/json")
            .header("User-Agent", QishuiCarProtocol.OPEN_SDK_UA)
            .header("bd-ticket-guard-version", "1")
            .header("bd-ticket-guard-client-csr", guard.csrB64)
            .post(body)
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("换票失败：HTTP ${response.code}")
            val rawHeader = response.header("bd-ticket-guard-server-data")
                ?: throw IOException("未下发授权证书")
            val server = QishuiCarProtocol.decodeBase64Json(rawHeader)
                ?: throw IOException("授权证书无法解析")
            val ticket = server.optString("ticket").trim()
            val tsSign = server.optString("ts_sign").trim()
            val certRaw = server.optString("client_cert").trim()
            if (ticket.isBlank() || tsSign.isBlank() || certRaw.isBlank()) {
                throw IOException("授权证书不完整")
            }
            return QishuiCarProtocol.Credential(
                ticket = ticket,
                guardKeyB64 = guard.privateKeyB64,
                guardCertB64 = QishuiCarProtocol.normalizeCertBase64(certRaw),
                guardTsSign = tsSign,
                openId = openId,
                accessCode = accessCode,
                expiresAt = QishuiCarProtocol.parseExpiresAt(access.opt("expires_time")),
                deviceId = deviceId
            )
        }
    }

    /** 读账号资料（me/info），仅用于登录后填充昵称头像。 */
    private fun fetchProfile(credential: QishuiCarProtocol.Credential): JSONObject {
        val url = (QishuiCarProtocol.OPEN_DOUYIN_HOST + QishuiCarProtocol.PREFIX + "/me/info/")
            .toHttpUrl().newBuilder()
            .apply {
                QishuiCarProtocol.platformParams(credential.deviceId).forEach { (k, v) -> addQueryParameter(k, v) }
            }
            .build()
        val payload = JSONObject().put(
            "common_params",
            JSONObject().put("user_id", credential.openId)
        )
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", QishuiCarProtocol.OPEN_SDK_UA)
            .header("Content-Type", "application/json; charset=utf-8")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
        QishuiCarProtocol.guardHeaders(credential, "/me/info/").forEach { (k, v) -> builder.header(k, v) }
        http.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("读取账号失败：HTTP ${response.code}")
            val text = response.body.string()
            val root = runCatching { JSONObject(text) }.getOrElse { throw IOException("账号数据无法解析") }
            val data = unwrap(root)
            val user = data.optJSONObject("my_info") ?: data
            return JSONObject()
                .put("id", user.opt("id")?.toString().orEmpty())
                .put("nickname", user.optString("nickname").trim())
                .put("avatarUrl", avatarUrl(user).orEmpty())
        }
    }

    private fun avatarUrl(user: JSONObject): String? {
        fun from(value: Any?): String? = when (value) {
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
            .firstNotNullOfOrNull(::from)
    }

    private fun unwrap(root: JSONObject): JSONObject {
        val inner = root.optJSONObject("data") ?: return root
        return inner.optJSONObject("data") ?: inner
    }

    private fun getJson(url: HttpUrl): JSONObject {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", QishuiCarProtocol.OPEN_SDK_UA)
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            val text = response.body.string()
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}: ${text.take(180)}")
            return runCatching { JSONObject(text) }.getOrElse { throw IOException("返回数据无法解析") }
        }
    }

    private companion object {
        const val TAG = "NERI-QishuiQrLogin"
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
