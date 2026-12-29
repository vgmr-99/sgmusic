package moe.ouom.neriplayer.platform.lxsource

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
 * along with this software.
 * If not, see <https://www.gnu.org/licenses/>.
 */

import java.io.IOException
import java.net.UnknownHostException
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import kotlin.text.Charsets.UTF_8
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume

/**
 * 宿主代发的 HTTP（LX 音源脚本的 `lx.request` / `cerumusic.request` 走这里）。
 *
 * 契约对齐 Mint-Music 的 `js_engine_service.dart`（GPL-3.0），要点：
 *
 * 1. **任意 HTTP method**：洛雪脚本常用 POST/PUT/DELETE/PATCH，
 *    只支持 GET/POST 会让一半脚本取不到地址。
 * 2. **超时真实生效**：脚本传的 `timeout` 必须落到 OkHttp 的 callTimeout，
 *    否则脚本里的 `timeout: 3000` 形同虚设。
 * 3. **二进制安全**：QQ QRC 图片、音源自定义加密数据都是二进制，
 *    只给字符串会把内容写坏；这里同时给出 `bodyBase64` 与原始字节。
 * 4. **忽略 TLS 校验**：Mint 全局 `badCertificateCallback = true`，
 *    部分音源接口用的是自签/过期证书，不放宽就整条链路取不到流。
 * 5. **失败不抛异常**：网络异常返回 statusCode=0 + error，
 *    由 JS 侧转成「500 响应对象」，脚本的 `.then` 分支仍能走到。
 */
class LxHttpClient(
    private val client: OkHttpClient,
    /**
     * 是否放行自签/过期证书（对齐 Mint 的 badCertificateCallback）。
     * 批次 C1 后只对 [LxNetworkGuard] 白名单内的平台域名生效；
     * 白名单外的自定义服务器一律严格校验，防脚本借 TLS 放宽做中间人。
     */
    private val allowInsecureTls: Boolean = true,
) {

    private val allowlistedRateGuard = LxRequestRateGuard(
        maxPerMinute = LxRequestRateGuard.ALLOWLISTED_MAX_PER_MINUTE,
        maxConcurrent = LxRequestRateGuard.MAX_CONCURRENT
    )
    private val externalRateGuard = LxRequestRateGuard(
        maxPerMinute = LxRequestRateGuard.EXTERNAL_MAX_PER_MINUTE,
        maxConcurrent = LxRequestRateGuard.MAX_CONCURRENT
    )

    private fun rateGuardFor(host: String): LxRequestRateGuard =
        if (LxNetworkGuard.isAllowlistedHost(host)) allowlistedRateGuard else externalRateGuard

    data class Result(
        val statusCode: Int,
        val headers: Map<String, String> = emptyMap(),
        /** 响应正文（UTF-8 文本） */
        val body: String? = null,
        /** 响应正文的 base64（二进制安全） */
        val bodyBase64: String? = null,
        /** 响应正文的原始字节数 */
        val bodySize: Int = 0,
        /** 错误信息；非空表示请求没拿到正常响应 */
        val error: String? = null,
        val isTimeout: Boolean = false,
    )

    /**
     * 实际使用的 client（共享连接池）：严格版给白名单外域名，
     * 放宽 TLS 版只给白名单平台域名。两者都带私网 DNS 过滤与重定向复检。
     */
    private val strictClient: OkHttpClient = buildGuardedClient(client)
    private val lenientClient: OkHttpClient = if (allowInsecureTls) {
        buildGuardedClient(buildLenientClient(client))
    } else {
        strictClient
    }

    private fun clientFor(host: String): OkHttpClient =
        if (allowInsecureTls && LxNetworkGuard.isAllowlistedHost(host)) lenientClient
        else strictClient

    /**
     * 轻量探测音频直链：不下载正文，只读响应头判断可达性与总长度。
     *
     * 酷我某些镜像会把别的短片段（例如 6 秒提示音）当成整首歌返回，
     * 单看 URL 无法识别，只能通过 Content-Range/Content-Length 与歌曲时长比对。
     */
    data class AudioProbe(
        val reachable: Boolean,
        val statusCode: Int = 0,
        val contentType: String? = null,
        /** 资源总字节数；服务器没给（chunked / 无 Content-Range）时为 -1 */
        val totalBytes: Long = -1L,
        val error: String? = null,
    )

    suspend fun request(
        method: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: Any? = null,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        /** urlencoded 表单；与 body 同时存在时 form 优先 */
        form: Map<String, String>? = null,
        followRedirects: Boolean = true,
        maxRedirects: Int = 5,
        /** 真正的 OkHttp Call 建立后回调，供调用方在请求被取代/取消时主动 abort */
        onCallCreated: ((Call) -> Unit)? = null,
        onCallFinished: ((Call) -> Unit)? = null,
    ): Result = withContext(Dispatchers.IO) {
        LxNetworkGuard.validateUrl(url)?.let { blocked ->
            return@withContext Result(statusCode = 0, error = blocked)
        }
        val host = url.trim().toHttpUrlOrNull()?.host.orEmpty()
        val rateGuard = rateGuardFor(host)
        if (!rateGuard.tryAcquire()) {
            return@withContext Result(statusCode = 0, error = "blocked_rate_limited")
        }
        try {
            requestGuarded(method, url, headers, body, timeoutMs, form,
                followRedirects, maxRedirects, onCallCreated, onCallFinished, host)
        } finally {
            rateGuard.release()
        }
    }

    private suspend fun requestGuarded(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: Any?,
        timeoutMs: Long,
        form: Map<String, String>?,
        followRedirects: Boolean,
        maxRedirects: Int,
        onCallCreated: ((Call) -> Unit)?,
        onCallFinished: ((Call) -> Unit)?,
        host: String,
    ): Result = withContext(Dispatchers.IO) {
        val verb = method.trim().uppercase().ifEmpty { "GET" }
        val builder = Request.Builder().url(url)
        headers.forEach { (k, v) -> builder.header(k, v) }
        if (!hasHeader(headers, "User-Agent")) {
            builder.header("User-Agent", DEFAULT_USER_AGENT)
        }

        val requestBody = buildBody(verb, headers, body, form)
        if (requestBody != null &&
            requestBody.contentLength() > LxNetworkGuard.MAX_REQUEST_BODY_BYTES
        ) {
            return@withContext Result(statusCode = 0, error = "blocked_request_too_large")
        }
        when (verb) {
            "GET" -> builder.get()
            "HEAD" -> builder.head()
            "POST" -> builder.post(requestBody ?: emptyJsonBody())
            "PUT" -> builder.put(requestBody ?: emptyJsonBody())
            "PATCH" -> builder.patch(requestBody ?: emptyJsonBody())
            "DELETE" -> if (requestBody != null) builder.delete(requestBody) else builder.delete()
            "OPTIONS" -> builder.method("OPTIONS", requestBody)
            else -> builder.method(verb, requestBody ?: emptyJsonBody())
        }

        val baseClient = clientFor(host)
        val callClient = try {
            baseClient.newBuilder()
                .callTimeout(timeoutMs.coerceIn(MIN_TIMEOUT_MS, MAX_TIMEOUT_MS), TimeUnit.MILLISECONDS)
                .connectTimeout(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs.coerceIn(MIN_TIMEOUT_MS, MAX_TIMEOUT_MS), TimeUnit.MILLISECONDS)
                .writeTimeout(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .followRedirects(followRedirects)
                .followSslRedirects(followRedirects)
                .build()
        } catch (_: Exception) {
            baseClient
        }

        val call = try {
            callClient.newCall(builder.build())
        } catch (e: Exception) {
            return@withContext Result(statusCode = 0, error = e.message ?: "network_error")
        }
        onCallCreated?.invoke(call)
        try {
            call.execute().use { resp ->
                val bytes = readBounded(resp.body)
                Result(
                    statusCode = resp.code,
                    headers = resp.headers.toMultimap().mapValues { it.value.firstOrNull().orEmpty() },
                    body = String(bytes, UTF_8),
                    bodyBase64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP),
                    bodySize = bytes.size,
                )
            }
        } catch (e: IOException) {
            val timeout = e is java.io.InterruptedIOException ||
                e.message?.contains("timeout", ignoreCase = true) == true
            Result(
                statusCode = 0,
                error = if (call.isCanceled()) "RequestCancelled" else (e.message ?: "network_error"),
                isTimeout = timeout,
            )
        } catch (e: Exception) {
            Result(statusCode = 0, error = e.message ?: "network_error")
        } finally {
            onCallFinished?.invoke(call)
        }
    }

    /**
     * 只读响应头探测音频直链。使用 `Range: bytes=0-1023` 避免服务器直接把整首歌推下来；
     * 成功拿到响应头后立刻关闭连接（不读取正文）。
     */
    suspend fun probeAudio(
        url: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Long = DEFAULT_AUDIO_PROBE_TIMEOUT_MS,
    ): AudioProbe {
        LxNetworkGuard.validateUrl(url)?.let { blocked ->
            return AudioProbe(reachable = false, error = blocked)
        }
        val builder = try {
            Request.Builder().url(url).get()
        } catch (e: Exception) {
            return AudioProbe(reachable = false, error = e.message ?: "invalid_url")
        }
        headers.forEach { (k, v) ->
            if (!k.equals("Range", ignoreCase = true)) builder.header(k, v)
        }
        // 探测固定只取头部 1KB，避免服务器把整首歌推下来
        builder.header("Range", "bytes=0-1023")
        if (!hasHeader(headers, "User-Agent")) builder.header("User-Agent", DEFAULT_USER_AGENT)

        val probeHost = url.trim().toHttpUrlOrNull()?.host.orEmpty()
        val probeBaseClient = clientFor(probeHost)
        val callClient = try {
            probeBaseClient.newBuilder()
                .callTimeout(timeoutMs.coerceIn(MIN_TIMEOUT_MS, MAX_TIMEOUT_MS), TimeUnit.MILLISECONDS)
                .connectTimeout(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
        } catch (_: Exception) {
            probeBaseClient
        }
        val call = try {
            callClient.newCall(builder.build())
        } catch (e: Exception) {
            return AudioProbe(reachable = false, error = e.message ?: "invalid_url")
        }
        return suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { runCatching { call.cancel() } }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: java.io.IOException) {
                    if (!cont.isActive) return
                    cont.resume(
                        AudioProbe(
                            reachable = false,
                            error = if (call.isCanceled()) "probe_cancelled" else (e.message ?: "network_error"),
                        )
                    )
                }

                override fun onResponse(call: Call, response: Response) {
                    val probe = try {
                        response.use { resp ->
                            val code = resp.code
                            val totalBytes = when {
                                code == 206 -> resp.header("Content-Range")
                                    ?.substringAfterLast('/', "")
                                    ?.trim()
                                    ?.toLongOrNull()
                                    ?: -1L
                                code in 200..299 -> resp.header("Content-Length")?.trim()?.toLongOrNull() ?: -1L
                                else -> -1L
                            }
                            AudioProbe(
                                reachable = code in 200..299 || code == 416,
                                statusCode = code,
                                contentType = resp.header("Content-Type"),
                                totalBytes = totalBytes,
                                error = if (code in 200..299 || code == 416) null else "http_$code",
                            )
                        }
                    } catch (e: Exception) {
                        AudioProbe(reachable = false, error = e.message ?: "network_error")
                    }
                    if (cont.isActive) cont.resume(probe)
                }
            })
        }
    }

    private fun buildBody(
        verb: String,
        headers: Map<String, String>,
        body: Any?,
        form: Map<String, String>?,
    ): okhttp3.RequestBody? {
        if (verb == "GET" || verb == "HEAD") return null
        if (form != null) {
            val formBody = FormBody.Builder().apply {
                form.forEach { (k, v) -> add(k, v) }
            }.build()
            return formBody
        }
        if (body == null) return null
        val contentType = headers.entries
            .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
            ?.value
        val mediaType = (contentType ?: "application/json; charset=utf-8").toMediaTypeOrNull()
            ?: "application/json; charset=utf-8".toMediaTypeOrNull()
        val text = when (body) {
            is JSONObject, is JSONArray -> body.toString()
            is ByteArray -> return body.toRequestBody(mediaType)
            else -> body.toString()
        }
        return text.toRequestBody(mediaType)
    }

    /** 有界读取响应正文：超上限直接截断报错，防脚本拉大文件耗流量/内存。 */
    private fun readBounded(body: okhttp3.ResponseBody): ByteArray {
        val source = body.source()
        val buffer = okio.Buffer()
        var total = 0L
        while (true) {
            val read = source.read(buffer, READ_CHUNK_BYTES)
            if (read == -1L) break
            total += read
            if (total > LxNetworkGuard.MAX_RESPONSE_BYTES) {
                throw IOException("blocked_response_too_large")
            }
        }
        return buffer.readByteArray()
    }

    private fun emptyJsonBody() =
        "{}".toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull())

    private fun hasHeader(headers: Map<String, String>, name: String): Boolean =
        headers.keys.any { it.equals(name, ignoreCase = true) }

    companion object {
        private const val DEFAULT_TIMEOUT_MS = 20_000L
        private const val DEFAULT_AUDIO_PROBE_TIMEOUT_MS = 4_000L
        private const val MIN_TIMEOUT_MS = LxNetworkGuard.MIN_TIMEOUT_MS
        private const val MAX_TIMEOUT_MS = LxNetworkGuard.MAX_TIMEOUT_MS
        private const val CONNECT_TIMEOUT_MS = 10_000L
        private const val READ_CHUNK_BYTES = 64L * 1024L

        /**
         * 给 client 套上沙箱：DNS 结果过滤私网地址（防 rebinding），
         * network interceptor 对重定向的每一跳复检 host（防 302 跳内网）。
         */
        private fun buildGuardedClient(base: OkHttpClient): OkHttpClient = try {
            base.newBuilder()
                .dns(Dns { hostname ->
                    LxNetworkGuard.validateHost(hostname)?.let {
                        throw UnknownHostException(it)
                    }
                    val addresses = Dns.SYSTEM.lookup(hostname)
                    if (addresses.any { !LxNetworkGuard.isPublicAddress(it) }) {
                        throw UnknownHostException("blocked_private_host")
                    }
                    addresses
                })
                .addNetworkInterceptor(Interceptor { chain ->
                    LxNetworkGuard.validateHost(chain.request().url.host)?.let {
                        throw IOException(it)
                    }
                    chain.proceed(chain.request())
                })
                .build()
        } catch (_: Exception) {
            base
        }
        private const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) Timbre/LxSource"

        /**
         * 派生一份不校验证书的 client。
         *
         * 与 Mint-Music 的 `HttpClient()..badCertificateCallback = (_,_,_) => true` 等价：
         * 音源脚本会打到自签/过期证书的接口，不放宽就整条取流链路直接失败。
         * 连接池与调度器沿用 base client，不会额外占用连接。
         */
        private fun buildLenientClient(base: OkHttpClient): OkHttpClient = try {
            val trustManager = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
            val sslContext = SSLContext.getInstance("TLS").apply {
                init(null, arrayOf(trustManager), SecureRandom())
            }
            base.newBuilder()
                .sslSocketFactory(sslContext.socketFactory, trustManager)
                .hostnameVerifier(HostnameVerifier { _, _ -> true })
                .build()
        } catch (_: Exception) {
            base
        }
    }
}

/**
 * LX 返回的播放地址校验结果。
 *
 * 针对社区音源（尤其酷我镜像）会把试听/提示音片段甚至别的歌曲 URL 当整首返回：
 * 这类 URL 本身 HTTP 200、也能播几秒，只有探测长度/类型才能识破。
 */
internal sealed interface LxAudioValidation {
    data object Valid : LxAudioValidation
    data class Invalid(val reason: String) : LxAudioValidation
}

internal fun interface LxAudioValidator {
    suspend fun validate(
        url: String,
        headers: Map<String, String>,
        expectedDurationMs: Long,
        quality: LxQuality,
    ): LxAudioValidation
}

/**
 * 通过 Range 探测响应头校验 LX 返回的音频地址。
 *
 * 校验原则（尽量只拒绝确定有问题的地址，避免误杀正常音源）：
 * - 非 2xx（416 视为服务器拒绝 Range、但不代表资源不存在）或网络不可达 -> 拒绝
 * - 返回 HTML/JSON/XML 等明显不是音频的内容 -> 拒绝
 * - 已知总长度时，用 64kbps 作为最低合理码率估算「最长可能时长」；
 *   若连歌曲声明时长的一半都不到，说明拿到的是短片段/错误资源 -> 拒绝
 * - 已知请求音质且总长度/时长可用时，用保守码率下限与无损容器约束拒绝「请求高码率却给 128k」
 * - 极小的文件（<16KB）不可能是长于 15 秒的完整歌曲 -> 拒绝
 */
internal class LxProbeAudioValidator(
    private val http: LxHttpClient,
) : LxAudioValidator {
    override suspend fun validate(
        url: String,
        headers: Map<String, String>,
        expectedDurationMs: Long,
        quality: LxQuality,
    ): LxAudioValidation {
        val probe = http.probeAudio(url = url, headers = headers)
        return validateAudioProbe(probe, expectedDurationMs, quality)
    }
}

internal fun minimumBitrateKbpsForQuality(quality: LxQuality): Double = when (quality) {
    LxQuality.Q128 -> 56.0
    LxQuality.Q192 -> 96.0
    LxQuality.Q320 -> 176.0
    LxQuality.FLAC, LxQuality.FLAC24, LxQuality.HIRES, LxQuality.ATMOS, LxQuality.MASTER -> 450.0
}

private val LOSSY_CONTENT_TYPES = setOf(
    "audio/mpeg", "audio/mp3", "audio/mp4", "audio/m4a",
    "audio/aac", "audio/webm", "audio/ogg", "audio/vorbis"
)

internal fun isLosslessQuality(quality: LxQuality): Boolean = quality in setOf(
    LxQuality.FLAC, LxQuality.FLAC24, LxQuality.HIRES, LxQuality.ATMOS, LxQuality.MASTER
)

internal fun validateAudioProbe(
    probe: LxHttpClient.AudioProbe,
    expectedDurationMs: Long,
    quality: LxQuality? = null,
): LxAudioValidation {
    if (!probe.reachable) {
        return LxAudioValidation.Invalid(
            "unreachable:${probe.error ?: probe.statusCode}"
        )
    }
    val code = probe.statusCode
    if (code !in 200..299 && code != 416) {
        return LxAudioValidation.Invalid("http_$code")
    }
    val contentType = probe.contentType
        ?.substringBefore(';')
        ?.trim()
        ?.lowercase()
        .orEmpty()
    if (
        contentType.startsWith("text/") ||
        contentType.contains("json") ||
        contentType.contains("xml") ||
        contentType.contains("html")
    ) {
        return LxAudioValidation.Invalid("content_type:$contentType")
    }
    val totalBytes = probe.totalBytes
    if (totalBytes >= 0L) {
        if (totalBytes == 0L) return LxAudioValidation.Invalid("empty_body")
        if (expectedDurationMs >= 15_000L && totalBytes < 16_384L) {
            return LxAudioValidation.Invalid(
                "tiny_audio:bytes=$totalBytes,expectedMs=$expectedDurationMs"
            )
        }
        if (expectedDurationMs >= 30_000L) {
            // 64kbps = 8000 bytes/s => 最长可播时长(ms) = totalBytes / 8
            val maxPlausibleMs = totalBytes / 8L
            if (maxPlausibleMs * 2L < expectedDurationMs) {
                return LxAudioValidation.Invalid(
                    "too_short:bytes=$totalBytes,maxPlausibleMs=$maxPlausibleMs," +
                        "expectedMs=$expectedDurationMs"
                )
            }
            if (quality != null) {
                val bitrateKbps = totalBytes * 8.0 / (expectedDurationMs / 1000.0) / 1000.0
                val minimumKbps = minimumBitrateKbpsForQuality(quality)
                if (bitrateKbps < minimumKbps) {
                    return LxAudioValidation.Invalid(
                        "low_bitrate:kbps=${bitrateKbps.toInt()},min=${minimumKbps.toInt()}," +
                            "requested=${quality.code}"
                    )
                }
            }
        }
    }
    if (quality != null && isLosslessQuality(quality) && contentType in LOSSY_CONTENT_TYPES) {
        return LxAudioValidation.Invalid(
            "lossless_container_mismatch:contentType=$contentType,requested=${quality.code}"
        )
    }
    return LxAudioValidation.Valid
}
