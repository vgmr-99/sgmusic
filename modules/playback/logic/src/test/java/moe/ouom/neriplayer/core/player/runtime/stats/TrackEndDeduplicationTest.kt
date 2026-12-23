package moe.ouom.neriplayer.core.player.runtime.stats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackEndDeduplicationTest {

    @Test
    fun `deduplication window is 500 milliseconds`() {
        assertEquals(500L, TRACK_END_DEDUPLICATION_WINDOW_MS)
    }

    @Test
    fun `duplicate identity is rejected only inside the window`() {
        val windowMs = TRACK_END_DEDUPLICATION_WINDOW_MS

        assertFalse(
            shouldAcceptTrackEndIdentity(
                repeatOne = false,
                lastHandledKey = "same",
                currentKey = "same",
                elapsedMs = windowMs - 1,
                windowMs = windowMs
            )
        )
        assertTrue(
            shouldAcceptTrackEndIdentity(
                repeatOne = false,
                lastHandledKey = "same",
                currentKey = "same",
                elapsedMs = windowMs,
                windowMs = windowMs
            )
        )
        assertTrue(
            shouldAcceptTrackEndIdentity(
                repeatOne = false,
                lastHandledKey = "same",
                currentKey = "same",
                elapsedMs = windowMs + 1,
                windowMs = windowMs
            )
        )
    }

    @Test
    fun `repeat one and different keys pass identity inside the window`() {
        val windowMs = TRACK_END_DEDUPLICATION_WINDOW_MS

        assertTrue(
            shouldAcceptTrackEndIdentity(
                repeatOne = true,
                lastHandledKey = "same",
                currentKey = "same",
                elapsedMs = 0L,
                windowMs = windowMs
            )
        )
        assertTrue(
            shouldAcceptTrackEndIdentity(
                repeatOne = false,
                lastHandledKey = "previous",
                currentKey = "next",
                elapsedMs = 0L,
                windowMs = windowMs
            )
        )
        assertTrue(
            shouldAcceptTrackEndIdentity(
                repeatOne = false,
                lastHandledKey = null,
                currentKey = "next",
                elapsedMs = 0L,
                windowMs = windowMs
            )
        )
    }

    @Test
    fun `same key timing is rejected only inside the window`() {
        val windowMs = TRACK_END_DEDUPLICATION_WINDOW_MS

        assertFalse(
            shouldAcceptTrackEndTiming(
                lastHandledKey = "same",
                currentKey = "same",
                elapsedMs = windowMs - 1,
                windowMs = windowMs
            )
        )
        assertTrue(
            shouldAcceptTrackEndTiming(
                lastHandledKey = "same",
                currentKey = "same",
                elapsedMs = windowMs,
                windowMs = windowMs
            )
        )
        assertTrue(
            shouldAcceptTrackEndTiming(
                lastHandledKey = "same",
                currentKey = "same",
                elapsedMs = windowMs + 1,
                windowMs = windowMs
            )
        )
    }

    @Test
    fun `different keys pass timing even inside the window`() {
        val windowMs = TRACK_END_DEDUPLICATION_WINDOW_MS

        assertTrue(
            shouldAcceptTrackEndTiming(
                lastHandledKey = "previous",
                currentKey = "next",
                elapsedMs = 0L,
                windowMs = windowMs
            )
        )
        assertTrue(
            shouldAcceptTrackEndTiming(
                lastHandledKey = null,
                currentKey = "next",
                elapsedMs = 0L,
                windowMs = windowMs
            )
        )
        assertTrue(
            shouldAcceptTrackEndTiming(
                lastHandledKey = "previous",
                currentKey = "next",
                elapsedMs = windowMs + 1,
                windowMs = windowMs
            )
        )
    }

    @Test
    fun `reported progress always ends normally`() {
        assertEquals(
            TrackEndOutcome.NORMAL_END,
            trackEndOutcome(
                progressReported = true,
                consecutiveFailuresAfterIncrement = 0,
                maxConsecutiveFailures = 10
            )
        )
        assertEquals(
            TrackEndOutcome.NORMAL_END,
            trackEndOutcome(
                progressReported = true,
                consecutiveFailuresAfterIncrement = 10,
                maxConsecutiveFailures = 10
            )
        )
    }

    @Test
    fun `no progress advances below the failure limit and stops at it`() {
        assertEquals(
            TrackEndOutcome.FAILURE_ADVANCE,
            trackEndOutcome(
                progressReported = false,
                consecutiveFailuresAfterIncrement = 1,
                maxConsecutiveFailures = 10
            )
        )
        assertEquals(
            TrackEndOutcome.FAILURE_ADVANCE,
            trackEndOutcome(
                progressReported = false,
                consecutiveFailuresAfterIncrement = 9,
                maxConsecutiveFailures = 10
            )
        )
        assertEquals(
            TrackEndOutcome.FAILURE_STOP,
            trackEndOutcome(
                progressReported = false,
                consecutiveFailuresAfterIncrement = 10,
                maxConsecutiveFailures = 10
            )
        )
        assertEquals(
            TrackEndOutcome.FAILURE_STOP,
            trackEndOutcome(
                progressReported = false,
                consecutiveFailuresAfterIncrement = 11,
                maxConsecutiveFailures = 10
            )
        )
    }
}
