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

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * LX 音源脚本的网络沙箱策略（批次 C1）。
 *
 * 脚本是用户导入的第三方 JS，宿主代发请求等于把手机的网络位置借给脚本：
 * 不加约束时脚本可以打内网路由器/局域网服务（SSRF）、用重定向绕过首跳检查、
 * 用 DNS rebinding 把公网域名解析到私网地址、或无限刷请求/拉超大响应耗流量。
 *
 * 策略分三层：
 * 1. **域名白名单** [isAllowlistedHost]：已知音乐平台域名。白名单内才允许放宽
 *    TLS 校验（自签/过期证书的历史兼容）并享受更高频率额度；白名单外的公网
 *    域名仍可访问（自定义音源服务器是 LX 生态的常态），但走严格 TLS + 更低额度。
 * 2. **私网硬拦截** [validateUrl] / [isPublicAddress]：loopback、私网、链路本地、
 *    CGNAT、文档/保留段、组播一律拒绝；DNS 解析结果逐个过滤，防 rebinding；
 *    重定向每一跳由 network interceptor 复检。
 * 3. **流量/频率守卫** [LxRequestRateGuard] + 响应大小上限，见 [LxHttpClient]。
 */
object LxNetworkGuard {

    /** 单次响应正文上限：音源接口返回的是 JSON/歌词/小图，8MB 已远超正常需要。 */
    const val MAX_RESPONSE_BYTES: Long = 8L * 1024L * 1024L

    /** 脚本请求体上限，防止脚本把大文件当请求体外发。 */
    const val MAX_REQUEST_BODY_BYTES: Long = 2L * 1024L * 1024L

    /** 单请求超时上限（此前 120s，脚本预算本身只有 12~20s，收紧到 30s）。 */
    const val MAX_TIMEOUT_MS: Long = 30_000L
    const val MIN_TIMEOUT_MS: Long = 1_000L

    /**
     * 已知音乐平台域名后缀白名单（按注册域后缀匹配，子域自动命中）。
     * 只收录平台官方域名，不收录任何第三方解析/镜像站——那些走严格模式。
     */
    val ALLOWLISTED_SUFFIXES: Set<String> = setOf(
        // QQ 音乐 / 腾讯
        "qq.com", "gtimg.cn", "qpic.cn",
        // 网易云
        "163.com", "126.net", "netease.com",
        // 酷狗
        "kugou.com", "kugou.net",
        // 酷我
        "kuwo.cn", "kuwo.com",
        // 咪咕
        "migu.cn", "miguvideo.com",
        // 汽水 / 抖音 / 字节
        "qishui.com", "douyin.com", "iesdouyin.com", "byteimg.com", "bytecdn.cn",
        // Bilibili
        "bilibili.com", "bilivideo.com", "biliimg.com", "hdslb.com",
        // YouTube / Google
        "youtube.com", "youtu.be", "googlevideo.com", "ytimg.com", "googleapis.com",
        // Apple Music
        "apple.com", "mzstatic.com",
        // Spotify
        "spotify.com", "scdn.co",
        // 其他常见官方
        "lrclib.net", "musicbrainz.org", "last.fm", "listenbrainz.org"
    )

    private val BLOCKED_HOST_SUFFIXES = listOf(
        ".local", ".internal", ".lan", ".home", ".corp", ".intranet", ".localhost"
    )

    fun normalizeHost(host: String): String =
        host.trim().trimEnd('.').lowercase().removeSurrounding("[", "]")

    fun isAllowlistedHost(host: String): Boolean {
        val normalized = normalizeHost(host)
        if (normalized.isEmpty()) return false
        return ALLOWLISTED_SUFFIXES.any { suffix ->
            normalized == suffix || normalized.endsWith(".$suffix")
        }
    }

    /**
     * 校验脚本给出的 URL。返回 null 表示放行，否则是稳定的错误码字符串
     * （脚本侧只看到失败响应，不泄露内网拓扑细节）。
     */
    fun validateUrl(rawUrl: String): String? {
        // OkHttp 会把 0177.0.0.1 这类八进制写法规范化掉，先看原始 host
        val rawHost = rawUrl.trim().substringAfter("://", "")
            .substringBefore('/').substringBefore('?').substringBefore('#')
            .substringAfterLast('@').substringBefore(':').trim('[', ']')
        if (rawHost.split('.').any { it.length > 1 && it.startsWith("0") && it.all { c -> c.isDigit() } }) {
            return "blocked_private_host"
        }
        val url = rawUrl.trim().toHttpUrlOrNull() ?: return "blocked_invalid_url"
        if (url.scheme != "http" && url.scheme != "https") return "blocked_scheme"
        // URL 里内嵌账号密码是钓鱼/混淆常用手法，音源接口不需要
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) {
            return "blocked_embedded_credentials"
        }
        return validateHost(url.host)
    }

    /** 校验单个 host（重定向每一跳、DNS 前都走这里）。 */
    fun validateHost(host: String): String? {
        val normalized = normalizeHost(host)
        if (normalized.isEmpty()) return "blocked_empty_host"
        if (normalized == "localhost") return "blocked_private_host"
        if (BLOCKED_HOST_SUFFIXES.any { normalized.endsWith(it) }) {
            return "blocked_private_host"
        }
        // 无点主机名只可能靠局域网 DNS/mDNS 解析，按私网处理
        if (!normalized.contains('.') && !normalized.contains(':')) {
            return "blocked_private_host"
        }
        parseIpv4(normalized)?.let { octets ->
            return if (isPublicIpv4(octets)) null else "blocked_private_host"
        }
        if (normalized.contains(':')) {
            return if (isPublicIpv6Literal(normalized)) null else "blocked_private_host"
        }
        return null
    }

    /** DNS 解析结果过滤：任一地址非公网即整组拒绝，防 rebinding 混排。 */
    fun isPublicAddress(address: InetAddress): Boolean {
        if (address.isLoopbackAddress || address.isLinkLocalAddress ||
            address.isSiteLocalAddress || address.isMulticastAddress ||
            address.isAnyLocalAddress
        ) {
            return false
        }
        return when (address) {
            is Inet4Address -> {
                val b = address.address
                isPublicIpv4(intArrayOf(b[0].toInt() and 0xFF, b[1].toInt() and 0xFF,
                    b[2].toInt() and 0xFF, b[3].toInt() and 0xFF))
            }
            is Inet6Address -> {
                val b = address.address
                // IPv4-mapped ::ffff:a.b.c.d 按内嵌 v4 判断
                val mapped = (0 until 10).all { b[it] == 0.toByte() } &&
                    b[10] == 0xFF.toByte() && b[11] == 0xFF.toByte()
                if (mapped) {
                    isPublicIpv4(intArrayOf(b[12].toInt() and 0xFF, b[13].toInt() and 0xFF,
                        b[14].toInt() and 0xFF, b[15].toInt() and 0xFF))
                } else {
                    // fc00::/7 唯一本地、2001:db8::/32 文档段
                    val first = b[0].toInt() and 0xFF
                    val second = b[1].toInt() and 0xFF
                    val third = b[2].toInt() and 0xFF
                    val fourth = b[3].toInt() and 0xFF
                    (first and 0xFE) != 0xFC &&
                        !(first == 0x20 && second == 0x01 && third == 0x0D && fourth == 0xB8)
                }
            }
            else -> false
        }
    }

    internal fun parseIpv4(host: String): IntArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val octets = IntArray(4)
        for ((index, part) in parts.withIndex()) {
            if (part.isEmpty() || part.length > 3 || !part.all { it.isDigit() }) return null
            // 前导零的八进制写法（0177.0.0.1）一律按可疑拒绝
            if (part.length > 1 && part.startsWith("0")) return intArrayOf(127, 0, 0, 1)
            val value = part.toIntOrNull() ?: return null
            if (value > 255) return null
            octets[index] = value
        }
        return octets
    }

    internal fun isPublicIpv4(o: IntArray): Boolean {
        val a = o[0]; val b = o[1]; val c = o[2]
        return when {
            a == 0 -> false                       // 0.0.0.0/8 本网络
            a == 10 -> false                      // 私网
            a == 127 -> false                     // loopback
            a == 100 && b in 64..127 -> false     // CGNAT 100.64/10
            a == 169 && b == 254 -> false         // 链路本地
            a == 172 && b in 16..31 -> false      // 私网
            a == 192 && b == 0 && c == 0 -> false // 192.0.0/24
            a == 192 && b == 0 && c == 2 -> false // TEST-NET-1
            a == 192 && b == 88 && c == 99 -> false
            a == 192 && b == 168 -> false         // 私网
            a == 198 && b in 18..19 -> false      // 基准测试 198.18/15
            a == 198 && b == 51 && c == 100 -> false // TEST-NET-2
            a == 203 && b == 0 && c == 113 -> false  // TEST-NET-3
            a >= 224 -> false                     // 组播 + 保留
            else -> true
        }
    }

    internal fun isPublicIpv6Literal(host: String): Boolean {
        val lower = host.lowercase()
        if (lower == "::1" || lower == "::") return false
        // IPv4-mapped / 兼容写法里内嵌的 v4
        val lastColon = lower.lastIndexOf(':')
        val tail = lower.substring(lastColon + 1)
        parseIpv4(tail)?.let { return isPublicIpv4(it) }
        val firstGroup = lower.substringBefore(':')
        val firstValue = firstGroup.toIntOrNull(16) ?: return false
        if (firstValue in 0xFE80..0xFEBF) return false   // fe80::/10 链路本地
        if (firstValue in 0xFC00..0xFDFF) return false   // fc00::/7 唯一本地
        if (firstValue in 0xFF00..0xFFFF) return false   // 组播
        if (lower.startsWith("2001:db8:") || lower == "2001:db8::") return false
        return true
    }
}

/**
 * 脚本请求频率/并发守卫：滑动窗口限速 + 并发上限。
 * 超限直接拒绝（脚本收到失败响应），不排队——排队会把单线程 JS 引擎堵死。
 */
class LxRequestRateGuard(
    private val maxPerMinute: Int,
    private val maxConcurrent: Int,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val timestamps = ArrayDeque<Long>()
    private var inFlight = 0

    @Synchronized
    fun tryAcquire(): Boolean {
        val now = clockMs()
        while (timestamps.isNotEmpty() && now - timestamps.first() >= WINDOW_MS) {
            timestamps.removeFirst()
        }
        if (inFlight >= maxConcurrent) return false
        if (timestamps.size >= maxPerMinute) return false
        timestamps.addLast(now)
        inFlight++
        return true
    }

    @Synchronized
    fun release() {
        if (inFlight > 0) inFlight--
    }

    companion object {
        const val WINDOW_MS: Long = 60_000L
        /** 白名单平台域名：多后端轮询音源一分钟几十次是常态，给足但封顶。 */
        const val ALLOWLISTED_MAX_PER_MINUTE: Int = 240
        /** 白名单外自定义服务器：更严，防脚本拿手机当流量放大器。 */
        const val EXTERNAL_MAX_PER_MINUTE: Int = 120
        const val MAX_CONCURRENT: Int = 8
    }
}
