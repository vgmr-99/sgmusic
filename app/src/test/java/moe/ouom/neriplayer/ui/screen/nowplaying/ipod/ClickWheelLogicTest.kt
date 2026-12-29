package moe.ouom.neriplayer.ui.screen.nowplaying.ipod

import org.junit.Assert.assertEquals
import org.junit.Test

class ClickWheelLogicTest {

    @Test
    fun `angle delta wraps across the 180 degree seam`() {
        assertEquals(20f, clickWheelAngleDeltaDegrees(170f, -170f), 0.001f)
        assertEquals(-20f, clickWheelAngleDeltaDegrees(-170f, 170f), 0.001f)
        assertEquals(30f, clickWheelAngleDeltaDegrees(10f, 40f), 0.001f)
        assertEquals(-30f, clickWheelAngleDeltaDegrees(40f, 10f), 0.001f)
        assertEquals(0f, clickWheelAngleDeltaDegrees(90f, 90f), 0.001f)
    }

    @Test
    fun `angle is measured clockwise from the right of the center`() {
        assertEquals(0f, clickWheelAngleDegrees(110f, 100f, 100f, 100f), 0.001f)
        assertEquals(90f, clickWheelAngleDegrees(100f, 110f, 100f, 100f), 0.001f)
        assertEquals(-90f, clickWheelAngleDegrees(100f, 90f, 100f, 100f), 0.001f)
        assertEquals(180f, clickWheelAngleDegrees(90f, 100f, 100f, 100f), 0.001f)
    }

    @Test
    fun `accumulator keeps the remainder between small drags`() {
        val accumulator = ClickWheelAccumulator(degreesPerStep = 24f)
        assertEquals(0, accumulator.accumulate(10f))
        assertEquals(0, accumulator.accumulate(10f))
        assertEquals(1, accumulator.accumulate(10f))
        assertEquals(2, accumulator.accumulate(50f))
        assertEquals(-1, accumulator.accumulate(-30f))
        accumulator.reset()
        assertEquals(0, accumulator.accumulate(10f))
    }

    @Test
    fun `selection clamps at both ends and handles empty lists`() {
        assertEquals(3, moveClickWheelSelection(currentIndex = 1, steps = 2, itemCount = 5))
        assertEquals(4, moveClickWheelSelection(currentIndex = 3, steps = 9, itemCount = 5))
        assertEquals(0, moveClickWheelSelection(currentIndex = 2, steps = -9, itemCount = 5))
        assertEquals(-1, moveClickWheelSelection(currentIndex = 0, steps = 1, itemCount = 0))
        assertEquals(2, initialClickWheelSelection(currentDisplayIndex = 2, itemCount = 5))
        assertEquals(4, initialClickWheelSelection(currentDisplayIndex = 99, itemCount = 5))
        assertEquals(0, initialClickWheelSelection(currentDisplayIndex = -1, itemCount = 5))
        assertEquals(-1, initialClickWheelSelection(currentDisplayIndex = 0, itemCount = 0))
    }
}
