package moe.ouom.neriplayer.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NeriMotionGroupsTest {
    @Test
    fun groupsStayWithinPerceptibleDurationBand() {
        NeriMotionGroup.entries.forEach { group ->
            assertTrue(group.durationMillis in 260..520)
            assertTrue(group.bounce in 0.0..0.15)
        }
        assertEquals(7, NeriMotionGroup.entries.size)
    }

    @Test
    fun speedScalesDurationInverselyAndClamps() {
        assertEquals(400, NeriMotionScale.scaledDurationMillis(NeriMotionGroup.Pages, 1.0f))
        assertEquals(200, NeriMotionScale.scaledDurationMillis(NeriMotionGroup.Pages, 2.0f))
        assertEquals(800, NeriMotionScale.scaledDurationMillis(NeriMotionGroup.Pages, 0.5f))
        assertEquals(200, NeriMotionScale.scaledDurationMillis(NeriMotionGroup.Pages, 99f))
        assertEquals(800, NeriMotionScale.scaledDurationMillis(NeriMotionGroup.Pages, 0.01f))
        assertEquals(400, NeriMotionScale.scaledDurationMillis(NeriMotionGroup.Pages, Float.NaN))
        assertEquals(400, NeriMotionScale.scaledDurationMillis(NeriMotionGroup.Pages, Float.POSITIVE_INFINITY))
    }

    @Test
    fun disabledMotionLandsImmediately() {
        assertEquals(
            0,
            NeriMotionScale.scaledDurationMillis(NeriMotionGroup.Player, 1.0f, motionEnabled = false)
        )
        assertEquals(1.0f, NeriMotionScale.pressTargetScale(pressed = true, motionEnabled = false), 0f)
    }

    @Test
    fun pressScaleIsClearlyPerceptible() {
        val pressed = NeriMotionScale.pressTargetScale(pressed = true)
        assertEquals(0.92f, pressed, 0f)
        assertTrue(NeriMotionScale.RestScale - pressed >= 0.04f)
        assertEquals(1.0f, NeriMotionScale.pressTargetScale(pressed = false), 0f)
    }
}
