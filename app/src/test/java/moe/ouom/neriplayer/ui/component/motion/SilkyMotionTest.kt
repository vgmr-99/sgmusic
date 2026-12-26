package moe.ouom.neriplayer.ui.component.motion

import moe.ouom.neriplayer.ui.screen.nowplaying.NOW_PLAYING_BUFFERING_TIMEOUT_MS
import moe.ouom.neriplayer.ui.screen.nowplaying.shouldShowBufferingTimeout
import moe.ouom.neriplayer.ui.screen.tab.library.vinylRotationForPull
import moe.ouom.neriplayer.ui.screen.tab.library.vinylSettledRotation
import moe.ouom.neriplayer.ui.theme.NeriMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SilkyMotionTest {

    @Test
    fun `silky spring keeps the smooth damping and stiffness defaults`() {
        val spec = NeriMotion.silkySpring<Float>(initialVelocity = 2f)
        assertEquals(NeriMotion.SmoothDamping, spec.dampingRatio, 0.001f)
        assertEquals(NeriMotion.SmoothStiffness, spec.stiffness, 0.001f)
        assertEquals(NeriMotion.smooth<Float>().dampingRatio, spec.dampingRatio, 0.001f)
        assertEquals(NeriMotion.smooth<Float>().stiffness, spec.stiffness, 0.001f)
    }

    @Test
    fun `silky spring can carry icon pop parameters`() {
        val spec = NeriMotion.silkySpring<Float>(
            initialVelocity = 2.2f,
            dampingRatio = NeriMotion.IconPopDamping,
            stiffness = NeriMotion.IconPopStiffness
        )
        assertEquals(NeriMotion.IconPopDamping, spec.dampingRatio, 0.001f)
        assertEquals(NeriMotion.IconPopStiffness, spec.stiffness, 0.001f)
    }

    @Test
    fun `favorite glow rays use a fixed deterministic layout`() {
        val angles = (0 until FavoriteGlowRayCount).map(::favoriteGlowRayAngle)
        assertEquals(FavoriteGlowRayCount, angles.size)
        assertEquals(angles, (0 until FavoriteGlowRayCount).map(::favoriteGlowRayAngle))
        assertEquals(FavoriteGlowRayCount, angles.distinct().size)
        assertTrue(angles.all { it in 0.0..(2 * Math.PI) })
    }

    @Test
    fun `favorite glow fades in and out without residue`() {
        assertEquals(0f, favoriteGlowRayAlpha(0f), 0.0001f)
        assertEquals(0f, favoriteGlowRayAlpha(1f), 0.0001f)
        assertTrue(favoriteGlowRayAlpha(0.5f) > 0.4f)
        assertEquals(0.30f, favoriteGlowRayRadiusFraction(0f), 0.001f)
        assertEquals(0.44f, favoriteGlowRayRadiusFraction(1f), 0.001f)
        assertTrue(favoriteGlowRayRadiusFraction(0.25f) < favoriteGlowRayRadiusFraction(0.75f))
    }

    @Test
    fun `favorite release velocity is clamped for rapid taps`() {
        assertEquals(3f, favoriteReleaseVelocity(0f), 0.001f)
        assertEquals(3f, favoriteReleaseVelocity(8f), 0.001f)
        assertEquals(0.5f, favoriteReleaseVelocity(10_000f), 0.001f)
        assertEquals(2f, favoriteReleaseVelocity(30f), 0.001f)
    }

    @Test
    fun `vinyl pull rotation tracks fraction linearly and clamps out of range`() {
        assertEquals(0f, vinylRotationForPull(0f), 0.001f)
        assertEquals(180f, vinylRotationForPull(0.5f), 0.001f)
        assertEquals(360f, vinylRotationForPull(1f), 0.001f)
        assertEquals(0f, vinylRotationForPull(-0.2f), 0.001f)
        assertEquals(360f, vinylRotationForPull(1.8f), 0.001f)
    }

    @Test
    fun `vinyl settles to nearest full turn without overshoot`() {
        assertEquals(0f, vinylSettledRotation(40f), 0.001f)
        assertEquals(360f, vinylSettledRotation(320f), 0.001f)
        assertEquals(720f, vinylSettledRotation(710f), 0.001f)
        assertEquals(0f, vinylSettledRotation(0f), 0.001f)
    }

    @Test
    fun `buffering timeout only triggers after sustained waiting`() {
        assertFalse(shouldShowBufferingTimeout(false, 60_000L))
        assertFalse(shouldShowBufferingTimeout(true, NOW_PLAYING_BUFFERING_TIMEOUT_MS - 1L))
        assertTrue(shouldShowBufferingTimeout(true, NOW_PLAYING_BUFFERING_TIMEOUT_MS))
        assertEquals(8_000L, NOW_PLAYING_BUFFERING_TIMEOUT_MS)
        assertTrue(abs(NeriMotion.NavigationTravelDamping - 0.92f) < 0.0001f)
    }
}
