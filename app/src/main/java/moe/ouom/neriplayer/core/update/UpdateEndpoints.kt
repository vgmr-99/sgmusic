package moe.ouom.neriplayer.core.update

/**
 * 更新链路里的一个候选端点。
 *
 * [id] 只用于日志和测试标识，[url] 是实际请求地址。
 */
data class UpdateEndpoint(
    val id: String,
    val url: String,
)

/**
 * 检查更新与下载更新包共用的端点清单。
 *
 * 竞速策略：直连 GitHub 与实测可用的代理同时发起，谁先返回有效结果用谁；
 * 全部失败才回退到下一层（下载阶段回退直连 URL 交给 DownloadManager）。
 * ghproxy.net 实测超时，不纳入候选，避免拖慢整体超时。
 */
object UpdateEndpoints {

    /** gh-proxy 支持把原生 https URL 直接拼在域名后。 */
    private const val GH_PROXY = "https://gh-proxy.com/"

    /** ghfast 只实测 APK 可用，API 不纳入。 */
    private const val GH_FAST = "https://ghfast.top/"

    fun apiUrl(): String =
        "https://api.github.com/repos/${AppUpdateLogic.GITHUB_REPO}/releases/latest"

    /** Release API 候选：直连 + gh-proxy。 */
    fun apiCandidates(): List<UpdateEndpoint> = listOf(
        UpdateEndpoint("github", apiUrl()),
        UpdateEndpoint("gh-proxy", GH_PROXY + apiUrl()),
    )

    /**
     * APK 直链候选：直连 + gh-proxy + ghfast。
     * [rawUrl] 必须是 GitHub 原始直链（不含任何代理前缀），镜像前缀在此统一拼接。
     */
    fun apkCandidates(rawUrl: String): List<UpdateEndpoint> = listOf(
        UpdateEndpoint("github", rawUrl),
        UpdateEndpoint("gh-proxy", GH_PROXY + rawUrl),
        UpdateEndpoint("ghfast", GH_FAST + rawUrl),
    )
}
