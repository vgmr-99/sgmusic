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
 * File: moe.ouom.neriplayer.platform.auth/KugouQrLoginClient
 * Created: 2026/12/19
 *
 * 酷狗扫码登录协议（参考 MakcRe/KuGouMusicApi, MIT，仅参考协议、独立实现）：
 *   1) GET /v2/qrcode 拿 qrcode key + qrcode_img(base64 PNG)
 *   2) GET /v2/get_userinfo_qrcode 轮询：0 过期 / 1 等待 / 2 待确认 / 4 成功(带 token+userid)
 *   签名：MD5(盐 + 按 key 排序的 key=value 串 + 盐)，盐与 web 盐一致。
 */

import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import moe.ouom.neriplayer.common.logging.NPLogger
import moe.ouom.neriplayer.network.proxy.DynamicProxySelector
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

class KugouQrLoginClient {
    private val http = OkHttpClient.Builder()
        .proxySelector(DynamicProxySelector)
        .build()

    /** 创建扫码会话；qrContent 是 base64 data URI 的二维码图片。 */
    fun createSession(): PlatformQrSession? {
        val json = runCatching {
            signedGet(BASE_URL, "/v2/qrcode", mapOf(
                "type" to "1",
                "plat" to "4",
                "qrcode_txt" to QRCODE_TXT,
                "appid" to "1001",
                "srcappid" to "2919"
            ))
        }.getOrElse {
            NPLogger.w(TAG, "createSession failed: ${it.message}")
            return null
        }
        val errorCode = json.optInt("error_code", 0)
        val data = json.optJSONObject("data")
        if (data == null) {
            NPLogger.w(TAG, "createSession: no data, error_code=$errorCode, body=${json}")
            return null
        }
        val qrcode = data.optString("qrcode").trim()
        val image = data.optString("qrcode_img").trim()
        if (qrcode.isBlank() || image.isBlank()) {
            NPLogger.w(TAG, "createSession: missing qrcode or image, error_code=$errorCode")
            return null
        }
        val content = if (image.startsWith("data:")) image else "data:image/png;base64,$image"
        return PlatformQrSession(
            key = qrcode,
            qrContent = content,
            expiresAtMs = System.currentTimeMillis() + 5 * 60_000L
        )
    }

    /** 轮询扫码状态；应在 IO 协程调用。 */
    fun check(qrcode: String): PlatformQrResult {
        val json = runCatching {
            signedGet(BASE_URL, "/v2/get_userinfo_qrcode", mapOf(
                "plat" to "4",
                "qrcode" to qrcode,
                "srcappid" to "2919"
            ))
        }.getOrElse { return PlatformQrResult(PlatformQrStatus.FAILED, it.message.orEmpty()) }
        val data = json.optJSONObject("data") ?: json
        val status = data.optInt("status", json.optInt("status", -1))
        return when (status) {
            4 -> {
                val token = data.optString("token").trim()
                val userid = data.optString("userid").trim()
                if (token.isBlank()) {
                    PlatformQrResult(PlatformQrStatus.FAILED, "token missing")
                } else {
                    PlatformQrResult(
                        PlatformQrStatus.SUCCESS,
                        "登录成功",
                        buildMap {
                            put("token", token)
                            if (userid.isNotBlank()) put("userid", userid)
                            listOf(
                                "mid" to "kg_mid",
                                "vip_type" to "vip_type",
                                "vip_token" to "vip_token",
                                "nickname" to "nickname",
                                "pic" to "pic"
                            ).forEach { (source, target) ->
                                val value = data.optString(source).trim()
                                if (value.isNotBlank()) put(target, value)
                            }
                        }
                    )
                }
            }
            0 -> PlatformQrResult(PlatformQrStatus.EXPIRED, "二维码已过期")
            1 -> PlatformQrResult(PlatformQrStatus.WAITING, "等待扫码")
            2 -> PlatformQrResult(PlatformQrStatus.SCANNED, "已扫码，请在手机上确认")
            else -> PlatformQrResult(PlatformQrStatus.FAILED, json.optString("error_msg").ifBlank { "未知状态 $status" })
        }
    }

    /** 带 web 签名的 GET。 */
    private fun signedGet(baseUrl: String, path: String, extra: Map<String, String>): org.json.JSONObject {
        val clientTime = (System.currentTimeMillis() / 1000L).toString()
        val mid = "undefined"
        val params = linkedMapOf(
            "dfid" to "-",
            "mid" to mid,
            "uuid" to "-",
            "appid" to "1005",
            "clientver" to "20489",
            "clienttime" to clientTime
        ).apply { putAll(extra) }
        params["signature"] = webSignature(params)
        val url = (baseUrl + path).toHttpUrl().newBuilder().apply {
            params.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", WEB_UA)
            .header("Referer", "https://www.kugou.com/")
            .header("dfid", "-")
            .header("clienttime", clientTime)
            .header("mid", mid)
            .header("kg-rc", "1")
            .header("kg-thash", "5d816a0")
            .header("kg-rec", "1")
            .header("kg-rf", "B9EDA08A64250DEFFBCADDEE00F8F25F")
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            val text = response.body.string()
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}: $text")
            return org.json.JSONObject(text)
        }
    }

    companion object {
        private const val TAG = "NERI-KugouQrLogin"
        private const val BASE_URL = "https://login-user.kugou.com"
        private const val QRCODE_TXT =
            "https://h5.kugou.com/apps/loginQRCode/html/index.html?appid=1005&"
        private const val SIGN_SALT = "NVPh5oo715z5DIWAeQlhMDsWXXQV4hwt"
        private const val WEB_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

        /** 酷狗 web 签名：MD5(盐 + 排序 key=value 串 + 盐)。 */
        internal fun webSignature(params: Map<String, String>): String {
            val joined = params.entries
                .sortedBy { it.key }
                .joinToString("") { "${it.key}=${it.value}" }
            val digest = MessageDigest.getInstance("MD5")
                .digest((SIGN_SALT + joined + SIGN_SALT).toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { byte -> "%02x".format(Locale.US, byte.toInt() and 0xff) }
        }
    }
}
