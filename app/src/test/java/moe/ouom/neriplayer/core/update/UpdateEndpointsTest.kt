package moe.ouom.neriplayer.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 端点清单：直连与镜像候选的顺序、URL 拼接。 */
class UpdateEndpointsTest {

    @Test
    fun `api candidates are direct plus gh-proxy`() {
        val candidates = UpdateEndpoints.apiCandidates()
        assertEquals(listOf("github", "gh-proxy"), candidates.map { it.id })
        assertEquals(
            "https://api.github.com/repos/vgmr-99/sgmusic/releases/latest",
            candidates[0].url,
        )
        assertEquals(
            "https://gh-proxy.com/https://api.github.com/repos/vgmr-99/sgmusic/releases/latest",
            candidates[1].url,
        )
        assertTrue(candidates.none { "ghproxy.net" in it.url })
    }

    @Test
    fun `apk candidates keep direct url and prefix mirrors`() {
        val raw = "https://github.com/vgmr-99/sgmusic/releases/download/v1.5.2/Timbre-1.5.2.apk"
        val candidates = UpdateEndpoints.apkCandidates(raw)
        assertEquals(listOf("github", "gh-proxy", "ghfast"), candidates.map { it.id })
        assertEquals(raw, candidates[0].url)
        assertEquals("https://gh-proxy.com/$raw", candidates[1].url)
        assertEquals("https://ghfast.top/$raw", candidates[2].url)
    }
}
