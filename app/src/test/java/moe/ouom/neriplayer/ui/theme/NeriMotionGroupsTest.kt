package moe.ouom.neriplayer.ui.theme

import moe.ouom.neriplayer.data.model.settings.appearance.NeriMotionPreset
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
    fun presetScalesGroupDuration() {
        assertEquals(
            460,
            NeriMotionScale.scaledDurationMillis(
                NeriMotionGroup.Pages, 1.0f, preset = NeriMotionPreset.Calm
            )
        )
        assertEquals(
            360,
            NeriMotionScale.scaledDurationMillis(
                NeriMotionGroup.Pages, 1.0f, preset = NeriMotionPreset.Expressive
            )
        )
        assertEquals(
            230,
            NeriMotionScale.scaledDurationMillis(
                NeriMotionGroup.Pages, 2.0f, preset = NeriMotionPreset.Calm
            )
        )
        assertEquals(800, NeriMotionScale.scaledDurationMillis(400, 0.5f))
        assertEquals(
            0,
            NeriMotionScale.scaledDurationMillis(400, 1.0f, motionEnabled = false)
        )
    }

    @Test
    fun speedAndPresetScaleStiffnessDampingAndBounce() {
        assertEquals(1520f, NeriMotionScale.scaledStiffness(380f, 2.0f), 0.01f)
        assertEquals(
            380f / 1.3225f,
            NeriMotionScale.scaledStiffness(380f, 1.0f, NeriMotionPreset.Calm),
            0.01f
        )
        assertEquals(380f, NeriMotionScale.scaledStiffness(380f, Float.NaN), 0.01f)
        assertEquals(0.94f, NeriMotionScale.scaledDamping(0.88f, NeriMotionPreset.Calm), 0.001f)
        assertEquals(
            0.82f,
            NeriMotionScale.scaledDamping(0.88f, NeriMotionPreset.Expressive),
            0.001f
        )
        assertEquals(1f, NeriMotionScale.scaledDamping(1f, NeriMotionPreset.Expressive), 0f)
        assertEquals(0.15, NeriMotionScale.scaledBounce(0.10, NeriMotionPreset.Expressive), 0.0001)
        assertEquals(0.05, NeriMotionScale.scaledBounce(0.10, NeriMotionPreset.Calm), 0.0001)
    }

    @Test
    fun pressScaleIsClearlyPerceptible() {
        val pressed = NeriMotionScale.pressTargetScale(pressed = true)
        assertEquals(0.92f, pressed, 0f)
        assertTrue(NeriMotionScale.RestScale - pressed >= 0.04f)
        assertEquals(1.0f, NeriMotionScale.pressTargetScale(pressed = false), 0f)
    }
}
