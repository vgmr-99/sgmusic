package moe.ouom.neriplayer.ui.component.playlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistFastScrollTest {
    @Test
    fun `fast scroll is enabled only for lists longer than a screen`() {
        assertTrue(playlistFastScrollEnabled(totalItems = 459, visibleItems = 8))
        assertFalse(playlistFastScrollEnabled(totalItems = 12, visibleItems = 7))
        assertFalse(playlistFastScrollEnabled(totalItems = 16, visibleItems = 7))
        assertTrue(playlistFastScrollEnabled(totalItems = 17, visibleItems = 7))
        assertFalse(playlistFastScrollEnabled(totalItems = 24, visibleItems = 22))
    }

    @Test
    fun `pointer position maps to thumb fraction with thumb centered under finger`() {
        val thumb = 40f
        val travel = 400f
        assertEquals(0f, playlistFastScrollFraction(pointerY = 20f, thumbHeightPx = thumb, travelPx = travel), 0f)
        assertEquals(0.5f, playlistFastScrollFraction(pointerY = 220f, thumbHeightPx = thumb, travelPx = travel), 1e-4f)
        assertEquals(1f, playlistFastScrollFraction(pointerY = 460f, thumbHeightPx = thumb, travelPx = travel), 0f)
        assertEquals(0f, playlistFastScrollFraction(pointerY = -50f, thumbHeightPx = thumb, travelPx = travel), 0f)
        assertEquals(0f, playlistFastScrollFraction(pointerY = 200f, thumbHeightPx = thumb, travelPx = 0f), 0f)
    }

    @Test
    fun `fraction maps to target index between first and last item`() {
        assertEquals(0, playlistFastScrollTargetIndex(0f, totalItems = 459))
        assertEquals(229, playlistFastScrollTargetIndex(0.5f, totalItems = 459))
        assertEquals(458, playlistFastScrollTargetIndex(1f, totalItems = 459))
        assertEquals(0, playlistFastScrollTargetIndex(0.5f, totalItems = 1))
        assertEquals(0, playlistFastScrollTargetIndex(-1f, totalItems = 10))
        assertEquals(9, playlistFastScrollTargetIndex(2f, totalItems = 10))
    }

    @Test
    fun `current scroll position converts to fraction including partial item offset`() {
        assertEquals(
            0f,
            playlistFastScrollFraction(
                firstVisibleItemIndex = 0,
                firstVisibleItemScrollOffset = 0,
                firstVisibleItemSizePx = 100,
                totalItems = 459
            ),
            0f
        )
        assertEquals(
            0.5f,
            playlistFastScrollFraction(
                firstVisibleItemIndex = 229,
                firstVisibleItemScrollOffset = 0,
                firstVisibleItemSizePx = 100,
                totalItems = 459
            ),
            1e-4f
        )
        assertEquals(
            1f,
            playlistFastScrollFraction(
                firstVisibleItemIndex = 458,
                firstVisibleItemScrollOffset = 0,
                firstVisibleItemSizePx = 100,
                totalItems = 459
            ),
            1e-4f
        )
        assertEquals(
            50.5f / 458f,
            playlistFastScrollFraction(
                firstVisibleItemIndex = 50,
                firstVisibleItemScrollOffset = 50,
                firstVisibleItemSizePx = 100,
                totalItems = 459
            ),
            1e-5f
        )
    }
}
