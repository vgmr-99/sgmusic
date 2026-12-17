package moe.ouom.neriplayer.ui.screen.nowplaying

import org.junit.Assert.assertEquals
import org.junit.Test

class NowPlayingCoverCarouselTest {

    @Test
    fun `slot offset centres the current item and shifts with drag`() {
        assertEquals(0f, resolveCarouselSlotOffset(3, 3f, 0f, 100f), 0.0001f)
        assertEquals(1f, resolveCarouselSlotOffset(4, 3f, 0f, 100f), 0.0001f)
        assertEquals(1.5f, resolveCarouselSlotOffset(4, 3f, 50f, 100f), 0.0001f)
        assertEquals(0f, resolveCarouselSlotOffset(4, 3f, 0f, 0f), 0f)
    }

    @Test
    fun `snap target follows the dragged visual centre and clamps to the queue`() {
        assertEquals(3, resolveCarouselCenterSnapTarget(3f, 0f, 100f, 9))
        assertEquals(2, resolveCarouselCenterSnapTarget(3f, 120f, 100f, 9))
        assertEquals(4, resolveCarouselCenterSnapTarget(3f, -60f, 100f, 9))
        assertEquals(0, resolveCarouselCenterSnapTarget(0f, 200f, 100f, 9))
        assertEquals(9, resolveCarouselCenterSnapTarget(9f, -200f, 100f, 9))
        assertEquals(0, resolveCarouselCenterSnapTarget(3f, 50f, 0f, 9))
        assertEquals(0, resolveCarouselCenterSnapTarget(3f, 0f, 100f, 0))
    }

    @Test
    fun `cover scale alpha and tilt degrade with distance from centre`() {
        assertEquals(1f, resolveCarouselCoverScale(0f), 0.0001f)
        assertEquals(0.88f, resolveCarouselCoverScale(1f), 0.0001f)
        assertEquals(0.7f, resolveCarouselCoverScale(3f), 0.0001f)
        assertEquals(0.7f, resolveCarouselCoverScale(5f), 0.0001f)

        assertEquals(1f, resolveCarouselCoverAlpha(0f), 0.0001f)
        assertEquals(0.84f, resolveCarouselCoverAlpha(1f), 0.0001f)
        assertEquals(0.52f, resolveCarouselCoverAlpha(3f), 0.0001f)
        assertEquals(0.5f, resolveCarouselCoverAlpha(6f), 0.0001f)

        assertEquals(0f, resolveCarouselCoverRotationY(0f), 0.0001f)
        assertEquals(-10f, resolveCarouselCoverRotationY(1f), 0.0001f)
        assertEquals(10f, resolveCarouselCoverRotationY(-1f), 0.0001f)
        assertEquals(-50f, resolveCarouselCoverRotationY(9f), 0.0001f)
        assertEquals(50f, resolveCarouselCoverRotationY(-9f), 0.0001f)
    }
}
