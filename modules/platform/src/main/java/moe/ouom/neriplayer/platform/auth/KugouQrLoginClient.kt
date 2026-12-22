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
 * 酷狗扫码登录协议（参考社区实测协议，独立实现）：
 *   0) 生成 GUID→mid 设备身份并调用 r_register_dev 换取真实 dfid（token 与设备绑定）
 *   1) GET /v2/qrcode（appid=1001，带 mid/dfid）拿 qrcode key + qrcode_img(base64 PNG)
 *   2) GET /v2/get_userinfo_qrcode 轮询：0 过期 / 1 等待 / 2 待确认 / 4 成功(带 token+userid)
 *   3) 成功后抓取一次用户资料（昵称/头像），失败不阻断登录
 */

import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import moe.ouom.neriplayer.common.logging.NPLogger
import moe.ouom.neriplayer.network.proxy.DynamicProxySelector
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

class KugouQrLoginClient {
    private val http = OkHttpClient.Builder()
        .proxySelector(DynamicProxySelector)
        .build()

    /** token -> 本次扫码会话的设备身份；轮询必须与出码使用同一组 mid/dfid。 */
    private val pendingDevices = ConcurrentHashMap<String, DeviceState>()

    private data class DeviceState(
        val device: KugouProtocol.Device,
        val registered: Boolean
    )

    /** 创建扫码会话；qrContent 是 base64 data URI 的二维码图片。 */
    fun createSession(): PlatformQrSession? {
        val baseDevice = KugouProtocol.createDeviceIdentity()
        val registered = KugouGateway.registerDevice(http, baseDevice)
        val device = registered ?: baseDevice
        if (registered == null) {
            NPLogger.w(TAG, "device register failed, continue with temporary identity")
        }
        val state = DeviceState(device = device, registered = registered != null)
        val json = runCatching {
            signedWebGet(
                "/v2/qrcode",
                mapOf(
                    "appid" to KugouProtocol.QR_APPID_CREATE,
                    "type" to "1",
                    "plat" to "4",
                    "qrcode_txt" to QRCODE_TXT,
                    "srcappid" to KugouProtocol.SRCAPPID.toString(),
                    "dfid" to device.dfid,
                    "mid" to device.mid,
                    "uuid" to "-",
                    "clientver" to KugouProtocol.CLIENTVER.toString()
                )
            )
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
        pendingDevices[qrcode] = state
        val content = if (image.startsWith("data:")) image else "data:image/png;base64,$image"
        return PlatformQrSession(
            key = qrcode,
            qrContent = content,
            expiresAtMs = System.currentTimeMillis() + 5 * 60_000L
        )
    }

    /** 轮询扫码状态；应在 IO 协程调用。 */
    fun check(qrcode: String): PlatformQrResult {
        val state = pendingDevices[qrcode] ?: DeviceState(
            device = KugouProtocol.createDeviceIdentity(),
            registered = false
        )
        val device = state.device
        val json = runCatching {
            signedWebGet(
                "/v2/get_userinfo_qrcode",
                mapOf(
                    "plat" to "4",
                    "appid" to KugouProtocol.QR_APPID_CHECK,
                    "srcappid" to KugouProtocol.SRCAPPID.toString(),
                    "qrcode" to qrcode,
                    "dev" to "",
                    "dfid" to device.dfid,
                    "mid" to device.mid,
                    "uuid" to "-",
                    "clientver" to KugouProtocol.CLIENTVER.toString()
                )
            )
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
                    pendingDevices.remove(qrcode)
                    val profile = runCatching {
                        KugouGateway.fetchProfile(http, device, token, userid)
                    }.getOrNull()
                    PlatformQrResult(
                        PlatformQrStatus.SUCCESS,
                        "登录成功",
                        buildMap {
                            putAll(KugouProtocol.deviceToCookies(device, registered = state.registered))
                            put("token", token)
                            if (userid.isNotBlank()) put("userid", userid)
                            listOf("vip_type", "vip_token").forEach { source ->
                                val value = data.optString(source).trim()
                                if (value.isNotBlank()) put(source, value)
                            }
                            profile?.let { info ->
                                val nickname = info.optString("nickname").trim()
                                val pic = info.optString("pic").trim()
                                if (nickname.isNotBlank()) put("nickname", nickname)
                                if (pic.isNotBlank()) put("pic", pic)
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

    /** 带 web 签名的 GET（登录域）。 */
    private fun signedWebGet(path: String, extra: Map<String, String>): org.json.JSONObject {
        val clientTime = (System.currentTimeMillis() / 1000L).toString()
        val params = linkedMapOf(
            "appid" to KugouProtocol.APPID.toString(),
            "clientver" to KugouProtocol.CLIENTVER.toString(),
            "clienttime" to clientTime
        ).apply { putAll(extra) }
        params["signature"] = KugouProtocol.webSignature(params)
        val url = (BASE_URL + path).toHttpUrl().newBuilder().apply {
            params.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", KugouProtocol.UA_WEB)
            .header("Referer", "https://www.kugou.com/")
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

        /** 兼容旧调用：酷狗 web 签名委托到协议实现。 */
        internal fun webSignature(params: Map<String, String>): String =
            KugouProtocol.webSignature(params)
    }
}
