package moe.ouom.neriplayer.platform.lxsource

import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 批次 C1：LX 脚本网络沙箱（白名单/私网拦截/限流）单测。 */
class LxNetworkGuardTest {

    @Test
    fun `allowlist matches platform domains and subdomains only`() {
        assertTrue(LxNetworkGuard.isAllowlistedHost("music.163.com"))
        assertTrue(LxNetworkGuard.isAllowlistedHost("c.y.qq.com"))
        assertTrue(LxNetworkGuard.isAllowlistedHost("QQ.COM"))
        assertFalse(LxNetworkGuard.isAllowlistedHost("evil-qq.com"))
        assertFalse(LxNetworkGuard.isAllowlistedHost("qq.com.evil.example.com"))
        assertFalse(LxNetworkGuard.isAllowlistedHost("my-lx-server.example.com"))
    }

    @Test
    fun `private and loopback urls are blocked`() {
        listOf(
            "http://127.0.0.1/admin",
            "http://10.0.0.5/",
            "http://172.16.1.1/",
            "http://192.168.1.1/router",
            "http://169.254.169.254/latest/meta-data",
            "http://100.64.0.1/",
            "http://[::1]/",
            "http://[fe80::1]/",
            "http://[fd00::1]/",
            "http://[::ffff:127.0.0.1]/",
            "http://localhost:8080/",
            "http://nas.local/",
            "http://printer.lan/",
            "http://intranet/",
            "http://0177.0.0.1/"
        ).forEach { url ->
            assertNotNull(url, LxNetworkGuard.validateUrl(url))
        }
    }

    @Test
    fun `public urls pass and bad schemes or credentials are blocked`() {
        assertNull(LxNetworkGuard.validateUrl("https://music.163.com/api/song"))
        assertNull(LxNetworkGuard.validateUrl("https://my-lx-server.example.com:8443/api"))
        assertNull(LxNetworkGuard.validateUrl("https://8.8.8.8/dns"))
        assertNotNull(LxNetworkGuard.validateUrl("file:///etc/passwd"))
        assertNotNull(LxNetworkGuard.validateUrl("ftp://example.com/x"))
        assertNotNull(LxNetworkGuard.validateUrl("https://user:pass@example.com/"))
        assertNotNull(LxNetworkGuard.validateUrl("not a url"))
    }

    @Test
    fun `dns results with any private address are rejected`() {
        assertTrue(LxNetworkGuard.isPublicAddress(InetAddress.getByName("8.8.8.8")))
        assertFalse(LxNetworkGuard.isPublicAddress(InetAddress.getByName("192.168.0.1")))
        assertFalse(LxNetworkGuard.isPublicAddress(InetAddress.getByName("100.100.0.1")))
        assertFalse(LxNetworkGuard.isPublicAddress(InetAddress.getByName("::1")))
        assertFalse(LxNetworkGuard.isPublicAddress(InetAddress.getByName("fd12::1")))
    }

    @Test
    fun `rate guard enforces window and concurrency`() {
        var now = 0L
        val guard = LxRequestRateGuard(maxPerMinute = 3, maxConcurrent = 2) { now }
        assertTrue(guard.tryAcquire())
        assertTrue(guard.tryAcquire())
        assertFalse(guard.tryAcquire()) // 并发上限
        guard.release()
        assertTrue(guard.tryAcquire())
        guard.release(); guard.release()
        assertFalse(guard.tryAcquire()) // 窗口内次数上限
        now += LxRequestRateGuard.WINDOW_MS + 1
        assertTrue(guard.tryAcquire())
    }

    @Test
    fun `timeout and size caps are bounded`() {
        assertEquals(30_000L, LxNetworkGuard.MAX_TIMEOUT_MS)
        assertTrue(LxNetworkGuard.MAX_RESPONSE_BYTES in 1..(16L * 1024 * 1024))
    }
}
