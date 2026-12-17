package moe.ouom.neriplayer.ui.screen.nowplaying

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NowPlayingWideLyricsPerspectiveTest {

    @Test
    fun `perspective rotation and camera factor follow the switch`() {
        assertEquals(-45f, resolveWideLyricsPerspectiveRotationY(true), 0f)
        assertEquals(0f, resolveWideLyricsPerspectiveRotationY(false), 0f)
        assertEquals(0.15f, resolveWideLyricsPerspectiveCameraFactor(true), 0.0001f)
    }

    @Test
    fun `cover edge feather is transparent at both ends and opaque in the middle band`() {
        val stops = coverEdgeFeatherStops(ratio = 0.3f)
        assertTrue(stops.size >= 2)

        // 色标按位置升序排列
        val positions = stops.map { it.first }
        assertEquals(positions.sorted(), positions)

        assertEquals(0f, stops.first().first, 0f)
        assertEquals(0f, stops.first().second.alpha, 0.001f)
        assertEquals(1f, stops.last().first, 0f)
        assertEquals(0f, stops.last().second.alpha, 0.001f)

        // 羽化带（0.3~0.7）内为完全不透明
        val center = stops.filter { it.first in 0.3f..0.7f }
        assertTrue(center.isNotEmpty())
        assertTrue(center.all { it.second.alpha >= 0.999f })

        // 边缘到羽化带末端透明度单调上升
        val leftBand = stops.filter { it.first <= 0.3f }.map { it.second.alpha }
        assertEquals(leftBand.sorted(), leftBand)
        assertTrue(leftBand.last() >= 0.999f)
    }

    @Test
    fun `zero ratio disables the feather`() {
        val stops = coverEdgeFeatherStops(ratio = 0f)
        assertEquals(2, stops.size)
        assertTrue(stops.all { it.second.alpha >= 1f })
    }

    @Test
    fun `smooth feather alpha is clamped`() {
        assertEquals(0f, smoothFeatherAlpha(-1f), 0f)
        assertEquals(0f, smoothFeatherAlpha(0f), 0f)
        assertEquals(1f, smoothFeatherAlpha(1f), 0f)
        assertEquals(1f, smoothFeatherAlpha(2f), 0f)
        assertEquals(0.5f, smoothFeatherAlpha(0.5f), 0.0001f)
    }
}
