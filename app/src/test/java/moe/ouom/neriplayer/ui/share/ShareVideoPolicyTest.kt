package moe.ouom.neriplayer.ui.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareVideoPolicyTest {

    @Test
    fun `clip starts at one third for long songs and zero for short`() {
        assertEquals(0L, ShareVideoPolicy.clipStartMs(8_000L))
        assertEquals(80_000L, ShareVideoPolicy.clipStartMs(240_000L))
        assertEquals(0L, ShareVideoPolicy.clipStartMs(0L))
    }

    @Test
    fun `only aac audio can be muxed directly`() {
        assertTrue(ShareVideoPolicy.canMuxAudioMime("audio/mp4a-latm"))
        assertFalse(ShareVideoPolicy.canMuxAudioMime("audio/mpeg"))
        assertFalse(ShareVideoPolicy.canMuxAudioMime("audio/flac"))
        assertFalse(ShareVideoPolicy.canMuxAudioMime(null))
    }

    @Test
    fun `lyric line is trimmed and truncated`() {
        assertEquals("hello", ShareVideoPolicy.displayLyricLine("  hello  "))
        assertEquals("", ShareVideoPolicy.displayLyricLine(null))
        assertEquals(42, ShareVideoPolicy.displayLyricLine("x".repeat(100)).length)
    }

    @Test
    fun `frame count matches duration and rate`() {
        assertEquals(300, ShareVideoPolicy.frameCount())
    }
}
