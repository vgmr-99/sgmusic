package moe.ouom.neriplayer.ui.component.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class MicroMotionMathTest {
    @Test
    fun `favorite burst particles fly out then gather back and fade`() {
        val start = favoriteBurstParticle(0, FAVORITE_BURST_COUNT, 0f)
        val mid = favoriteBurstParticle(0, FAVORITE_BURST_COUNT, 0.5f)
        val end = favoriteBurstParticle(0, FAVORITE_BURST_COUNT, 1f)
        assertEquals(0f, start.alpha, 0.0001f)
        assertEquals(0f, end.alpha, 0.0001f)
        assertEquals(1f, mid.alpha, 0.0001f)
        assertTrue(hypot(mid.offsetX, mid.offsetY) > 1.2f)
        // Every bead stays inside a bounded ring around the icon.
        repeat(FAVORITE_BURST_COUNT) { index ->
            val particle = favoriteBurstParticle(index, FAVORITE_BURST_COUNT, 0.55f)
            assertTrue(hypot(particle.offsetX, particle.offsetY) <= 1.9f)
            assertTrue(particle.alpha in 0f..1f)
        }
        assertEquals(0f, favoriteBurstParticle(99, FAVORITE_BURST_COUNT, 0.5f).alpha, 0.0001f)
    }

    @Test
    fun `ink stretch grows with speed and saturates`() {
        assertEquals(1f, inkStretchScale(0f, 200f), 0.0001f)
        assertTrue(inkStretchScale(400f, 200f) > inkStretchScale(100f, 200f))
        assertEquals(1.28f, inkStretchScale(200f, 200f), 0.0001f)
        assertEquals(1.45f, inkStretchScale(100_000f, 200f), 0.0001f)
        assertEquals(1f, inkStretchScale(Float.NaN, 200f), 0.0001f)
        assertEquals(1f, inkStretchScale(400f, 0f), 0.0001f)
    }

    @Test
    fun `elastic overshoot is damped signed and bounded`() {
        assertEquals(0f, elasticOvershootPx(0f, 24f), 0.0001f)
        val small = elasticOvershootPx(12f, 48f)
        val large = elasticOvershootPx(240f, 48f)
        // Thumb follows at least half the finger travel past the end.
        assertTrue(small in 6f..12f)
        assertTrue(large > small)
        assertTrue(large < 48f)
        assertEquals(-large, elasticOvershootPx(-240f, 48f), 0.0001f)
        assertEquals(0f, elasticOvershootPx(Float.POSITIVE_INFINITY, 24f), 0.0001f)
    }

    @Test
    fun `vinyl tonearm and rotation follow pull fraction`() {
        assertEquals(0f, vinylTonearmAngleDeg(0f, refreshing = false), 0.0001f)
        assertEquals(21f, vinylTonearmAngleDeg(0.5f, refreshing = false), 0.0001f)
        assertEquals(42f, vinylTonearmAngleDeg(0f, refreshing = true), 0.0001f)
        assertEquals(42f, vinylTonearmAngleDeg(2f, refreshing = false), 0.0001f)
        assertEquals(0f, vinylPullRotationDeg(-1f), 0.0001f)
        assertTrue(vinylPullRotationDeg(1f) > vinylPullRotationDeg(0.5f))
    }

    @Test
    fun `cassette loading waits before showing and reels turn at different speeds`() {
        assertFalse(shouldShowDelayedLoading(399L))
        assertTrue(shouldShowDelayedLoading(400L))
        assertTrue(shouldShowDelayedLoading(0L, delayMs = 0L))
        val supply = cassetteReelAngleDeg(500L, takeUp = false)
        val takeUp = cassetteReelAngleDeg(500L, takeUp = true)
        assertEquals(210f, supply, 0.01f)
        assertEquals(135f, takeUp, 0.01f)
        assertTrue(supply > takeUp)
        assertTrue(abs(cassetteReelAngleDeg(-5L, takeUp = false)) < 0.0001f)
        assertTrue(cassetteReelAngleDeg(100_000L, takeUp = false) in 0f..360f)
    }

    @Test
    fun `seek bubble time formats minutes and hours`() {
        assertEquals("0:00", formatSeekBubbleTime(0L))
        assertEquals("0:00", formatSeekBubbleTime(-1_000L))
        assertEquals("1:05", formatSeekBubbleTime(65_000L))
        assertEquals("59:59", formatSeekBubbleTime(3_599_000L))
        assertEquals("1:00:00", formatSeekBubbleTime(3_600_000L))
        assertEquals("1:02:03", formatSeekBubbleTime(3_723_000L))
    }
}
