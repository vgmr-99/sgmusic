package moe.ouom.neriplayer.platform.scrobble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrobblePolicyTest {

    @Test
    fun `short tracks and missing metadata never scrobble`() {
        assertFalse(ScrobblePolicy.shouldScrobble(20_000L, 20_000L, "A", "T"))
        assertFalse(ScrobblePolicy.shouldScrobble(240_000L, 240_000L, "", "T"))
        assertFalse(ScrobblePolicy.shouldScrobble(240_000L, 240_000L, "A", " "))
        assertFalse(ScrobblePolicy.isEligible(30_000L, "A", "T"))
        assertTrue(ScrobblePolicy.isEligible(30_001L, "A", "T"))
    }

    @Test
    fun `half duration or four minutes whichever is smaller`() {
        // 4 分钟的歌：听满 2 分钟即可
        assertFalse(ScrobblePolicy.shouldScrobble(240_000L, 119_000L, "A", "T"))
        assertTrue(ScrobblePolicy.shouldScrobble(240_000L, 120_000L, "A", "T"))
        // 20 分钟的歌：听满 4 分钟即可，不必等 10 分钟
        assertEquals(240_000L, ScrobblePolicy.requiredListenMs(1_200_000L))
        assertTrue(ScrobblePolicy.shouldScrobble(1_200_000L, 240_000L, "A", "T"))
    }

    @Test
    fun `credentials readiness requires complete lastfm triple`() {
        assertFalse(ScrobbleCredentials(lastFmApiKey = "k").anyReady)
        assertTrue(
            ScrobbleCredentials(
                lastFmApiKey = "k", lastFmApiSecret = "s", lastFmSessionKey = "sk"
            ).lastFmReady
        )
        assertTrue(ScrobbleCredentials(listenBrainzToken = "t").listenBrainzReady)
    }

    @Test
    fun `lastfm signature sorts params and appends secret`() {
        val sig = ScrobbleClient.lastFmSignature(
            mapOf("method" to "track.scrobble", "api_key" to "KEY", "artist" to "A"),
            "SECRET"
        )
        // 手工核对：md5("api_keyKEYartistAmethodtrack.scrobbleSECRET")
        val expected = java.security.MessageDigest.getInstance("MD5")
            .digest("api_keyKEYartistAmethodtrack.scrobbleSECRET".toByteArray())
            .joinToString("") { "%02x".format(it) }
        assertEquals(expected, sig)
        assertEquals(32, sig.length)
    }
}
