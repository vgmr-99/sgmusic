package moe.ouom.neriplayer.core.update

import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 一次 APK 选线的结果。
 *
 * @property url 交给系统 DownloadManager 的完整下载地址
 * @property winnerEndpointId 竞速胜出的线路 id；全部失败回退直连时为 null
 * @property isFallback 是否走了「竞速全失败 → 回退 GitHub 原始直链」
 */
internal data class UpdateApkResolution(
    val url: String,
    val winnerEndpointId: String?,
    val isFallback: Boolean,
)

/**
 * APK 下载端点竞速。
 *
 * DownloadManager 一次只能收一个 URL，所以先用带 Range 的轻量探测并发问三个候选，
 * 第一个能读到首字节的胜出，再把胜出 URL 交给 DownloadManager 走完整下载。
 * 探测只读 1 字节就关闭响应，不会把整包拉进内存。
 *
 * [resolve] 的 onLineStatus 实时上报每条线路的探测状态与耗时，
 * UI 据此画出和官网下载页一样的竞速过程；选线语义本身不变。
 */
internal class UpdateApkResolver(
    private val client: OkHttpClient,
    private val endpointFactory: (String) -> List<UpdateEndpoint> = UpdateEndpoints::apkCandidates,
) {
    /** 本次竞速的候选线路，UI 用它生成初始线路列表。 */
    fun candidates(rawUrl: String): List<UpdateEndpoint> = endpointFactory(rawUrl)

    suspend fun resolve(
        rawUrl: String,
        onLineStatus: (UpdateEndpoint, UpdateLineStatus, Long?) -> Unit = { _, _, _ -> },
    ): UpdateApkResolution {
        val probeClient = client.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()

        val fastest = UpdateEndpointRace.firstSuccess(
            endpoints = candidates(rawUrl),
            timeoutMillis = 7_000L,
            onLineStatus = onLineStatus,
        ) { endpoint ->
            val request = Request.Builder()
                .url(endpoint.url)
                .header("Range", "bytes=0-1023")
                .header("User-Agent", "Timbre-Update-Download")
                .build()
            probeClient.awaitResponse(request).use { response ->
                if (response.code !in 200..299) return@use null
                val firstByte = response.body.byteStream().use { it.read() }
                if (firstByte < 0) null else endpoint
            }
        }
        // 竞速全部失败时仍把原始 GitHub 直链交给 DownloadManager，由它自行重试；
        // isFallback 让 UI 明示回退，而不是假装某条线路胜出了
        return if (fastest != null) {
            UpdateApkResolution(
                url = fastest.url,
                winnerEndpointId = fastest.id,
                isFallback = false,
            )
        } else {
            UpdateApkResolution(
                url = rawUrl,
                winnerEndpointId = null,
                isFallback = true,
            )
        }
    }
}
