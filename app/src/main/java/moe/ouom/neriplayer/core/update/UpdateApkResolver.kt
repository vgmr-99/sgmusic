package moe.ouom.neriplayer.core.update

import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * APK 下载端点竞速。
 *
 * DownloadManager 一次只能收一个 URL，所以先用带 Range 的轻量探测并发问三个候选，
 * 第一个能读到首字节的胜出，再把胜出 URL 交给 DownloadManager 走完整下载。
 * 探测只读 1 字节就关闭响应，不会把整包拉进内存。
 */
internal class UpdateApkResolver(
    private val client: OkHttpClient,
    private val endpointFactory: (String) -> List<UpdateEndpoint> = UpdateEndpoints::apkCandidates,
) {
    suspend fun resolve(rawUrl: String): String {
        val probeClient = client.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()

        val fastest = UpdateEndpointRace.firstSuccess(
            endpoints = endpointFactory(rawUrl),
            timeoutMillis = 7_000L,
        ) { endpoint ->
            val request = Request.Builder()
                .url(endpoint.url)
                .header("Range", "bytes=0-1023")
                .header("User-Agent", "Timbre-Update-Download")
                .build()
            probeClient.awaitResponse(request).use { response ->
                if (response.code !in 200..299) return@use null
                val firstByte = response.body.byteStream().use { it.read() }
                if (firstByte < 0) null else endpoint.url
            }
        }
        // 竞速全部失败时仍把原始 GitHub 直链交给 DownloadManager，由它自行重试
        return fastest ?: rawUrl
    }
}
