package moe.ouom.neriplayer.platform.auth

import java.io.IOException
import java.util.concurrent.TimeUnit
import moe.ouom.neriplayer.common.logging.NPLogger
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * 酷狗签名网关与设备注册/资料接口。
 *
 * 所有敏感请求统一带真实设备指纹（mid/dfid）与 android 签名，
 * 并补齐 kg-* 公共请求头；注册设备通过 AES-128-CBC + RSA 包装完成。
 */
internal object KugouGateway {
    private const val TAG = "NERI-KugouGateway"
    private val JSON_MEDIA = "application/json".toMediaType()
    private val TEXT_MEDIA = "text/plain".toMediaType()

    data class Response(
        val status: Int,
        val json: JSONObject?,
        val raw: String
    )

    fun request(
        http: OkHttpClient,
        path: String,
        params: Map<String, String>,
        device: KugouProtocol.Device,
        token: String = "",
        userid: String = "",
        method: String = "GET",
        bodyText: String = "",
        router: String? = null,
        timeoutSeconds: Long = 15L
    ): Response {
        val clientTime = (System.currentTimeMillis() / 1000L).toString()
        val merged = KugouProtocol.gatewayDefaults(device, token, userid, clientTime)
        merged.putAll(params)
        val signature = KugouProtocol.androidSignature(merged, bodyText)
        val url = (KugouProtocol.GATEWAY_HOST + path).toHttpUrl().newBuilder().apply {
            merged.forEach { (key, value) -> addQueryParameter(key, value) }
            addQueryParameter("signature", signature)
        }.build()
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", KugouProtocol.UA_ANDROID)
            .header("dfid", device.dfid)
            .header("mid", device.mid)
            .header("clienttime", clientTime)
            .header("kg-rc", "1")
            .header("kg-thash", "5d816a0")
            .header("kg-rec", "1")
            .header("kg-rf", "B9EDA08A64250DEFFBCADDEE00F8F25F")
        if (!router.isNullOrBlank()) builder.header("x-router", router)
        if (method.equals("POST", true)) {
            builder.header("Content-Type", "application/json")
            builder.post(bodyText.toRequestBody(JSON_MEDIA))
        } else {
            builder.get()
        }
        return http.newBuilder().callTimeout(timeoutSeconds, TimeUnit.SECONDS).build()
            .newCall(builder.build()).execute().use { response ->
                val raw = response.body.string()
                val json = raw.takeIf { it.isNotBlank() }
                    ?.let { runCatching { JSONObject(it) }.getOrNull() }
                Response(status = response.code, json = json, raw = raw)
            }
    }

    /**
     * 注册设备身份换取真实 dfid；失败返回 null（调用方可降级继续，但敏感接口可能被风控）。
     */
    fun registerDevice(
        http: OkHttpClient,
        device: KugouProtocol.Device,
        token: String = "",
        userid: String = ""
    ): KugouProtocol.Device? {
        return try {
            val sealed = KugouProtocol.registrationPayload(device.guid)
            val p = KugouProtocol.rsaWrap(
                JSONObject().apply {
                    put("aes", sealed.seed)
                    put("uid", userid)
                    put("token", token)
                }
            )
            val clientTime = (System.currentTimeMillis() / 1000L).toString()
            val merged = KugouProtocol.gatewayDefaults(device, token, userid, clientTime).apply {
                put("part", "1")
                put("platid", "1")
                put("p", p)
            }
            val signature = KugouProtocol.androidSignature(merged, sealed.cipherBase64)
            val url = "https://userservice.kugou.com/risk/v2/r_register_dev".toHttpUrl().newBuilder()
                .apply {
                    merged.forEach { (key, value) -> addQueryParameter(key, value) }
                    addQueryParameter("signature", signature)
                }
                .build()
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", KugouProtocol.UA_ANDROID)
                .header("dfid", device.dfid)
                .header("mid", device.mid)
                .header("clienttime", clientTime)
                .header("kg-rc", "1")
                .header("kg-thash", "5d816a0")
                .header("kg-rec", "1")
                .header("kg-rf", "B9EDA08A64250DEFFBCADDEE00F8F25F")
                .header("Content-Type", "text/plain")
                .post(sealed.cipherBase64.toRequestBody(TEXT_MEDIA))
                .build()
            http.newBuilder().callTimeout(15, TimeUnit.SECONDS).build()
                .newCall(request).execute().use { response ->
                    val rawBytes = response.body.bytes()
                    if (rawBytes.isEmpty()) {
                        NPLogger.w(TAG, "registerDevice empty body, HTTP ${response.code}")
                        return null
                    }
                    val plain = runCatching { KugouProtocol.aesUnseal(sealed.seed, rawBytes) }.getOrNull()
                    if (plain == null) {
                        NPLogger.w(TAG, "registerDevice response not decryptable, HTTP ${response.code}")
                        return null
                    }
                    val json = runCatching { JSONObject(plain) }.getOrNull()
                    val dfid = json?.optJSONObject("data")?.optString("dfid").orEmpty().trim()
                    if (json == null || json.optInt("status", 0) != 1 || dfid.isBlank()) {
                        NPLogger.w(
                            TAG,
                            "registerDevice failed: ${json?.optString("error").orEmpty().ifBlank { plain.take(160) }}"
                        )
                        return null
                    }
                    device.copy(dfid = dfid)
                }
        } catch (error: Exception) {
            NPLogger.w(TAG, "registerDevice failed: ${error.message}")
            null
        }
    }

    /** 获取当前登录用户资料（昵称/头像），失败返回 null。接口仅支持 HTTP。 */
    fun fetchProfile(
        http: OkHttpClient,
        device: KugouProtocol.Device,
        token: String,
        userid: String
    ): JSONObject? {
        if (token.isBlank() || userid.isBlank()) return null
        return try {
            val clientTimeMs = System.currentTimeMillis().toString()
            val p = KugouProtocol.rsaWrap(
                JSONObject().apply {
                    put("clienttime", clientTimeMs.toLong())
                    put("token", token)
                }
            )
            val dataMap = JSONObject().apply {
                put("p", p)
                put("appid", KugouProtocol.APPID)
                put("mid", device.mid)
                put("clientver", KugouProtocol.CLIENTVER)
                put("source", 0)
                put("clienttime", clientTimeMs.toLong())
                put("uuid", "-")
                put("userid", userid.toLongOrNull() ?: 0L)
                put("key", KugouProtocol.signParamsKey(clientTimeMs))
            }.toString()
            val clientTimeSec = (System.currentTimeMillis() / 1000L).toString()
            val query = KugouProtocol.gatewayDefaults(device, token, userid, clientTimeSec)
            val signature = KugouProtocol.androidSignature(query, dataMap)
            val url = "http://relation.user.kugou.com/v1/get_my_userinfo".toHttpUrl().newBuilder()
                .apply {
                    query.forEach { (key, value) -> addQueryParameter(key, value) }
                    addQueryParameter("signature", signature)
                }
                .build()
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", KugouProtocol.UA_ANDROID)
                .header("dfid", device.dfid)
                .header("mid", device.mid)
                .header("clienttime", clientTimeSec)
                .header("kg-rc", "1")
                .header("kg-thash", "5d816a0")
                .header("kg-rec", "1")
                .header("kg-rf", "B9EDA08A64250DEFFBCADDEE00F8F25F")
                .header("Content-Type", "application/json")
                .post(dataMap.toRequestBody(JSON_MEDIA))
                .build()
            http.newBuilder().callTimeout(12, TimeUnit.SECONDS).build()
                .newCall(request).execute().use { response ->
                    val raw = response.body.string()
                    val json = raw.takeIf { it.isNotBlank() }
                        ?.let { runCatching { JSONObject(it) }.getOrNull() }
                    if (json == null || json.optInt("status", 0) != 1) {
                        if (json != null) {
                            NPLogger.w(TAG, "fetchProfile failed: ${KugouProtocol.explainError(json, response.code)}")
                        }
                        null
                    } else {
                        json.optJSONObject("data")
                    }
                }
        } catch (error: IOException) {
            NPLogger.w(TAG, "fetchProfile failed: ${error.message}")
            null
        } catch (error: Exception) {
            NPLogger.w(TAG, "fetchProfile failed: ${error.message}")
            null
        }
    }
}
