package moe.ouom.neriplayer.core.player.policy.crossmix

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrossmixPolicyTest {

    private fun shouldStart(
        enabled: Boolean = true,
        positionMs: Long = 236_000L,
        durationMs: Long = 240_000L,
        overlapMs: Long = 6_000L,
        hasNextTrack: Boolean = true,
        shuffleEnabled: Boolean = false,
        repeatOne: Boolean = false
    ) = CrossmixPolicy.shouldStartOverlap(
        enabled, positionMs, durationMs, overlapMs, hasNextTrack, shuffleEnabled, repeatOne
    )

    @Test
    fun `starts inside the overlap window only`() {
        assertTrue(shouldStart(positionMs = 234_000L))
        assertTrue(shouldStart(positionMs = 239_500L))
        assertFalse(shouldStart(positionMs = 200_000L))
        assertFalse(shouldStart(positionMs = 240_000L))
    }

    @Test
    fun `disabled shuffle repeat-one and missing next never start`() {
        assertFalse(shouldStart(enabled = false))
        assertFalse(shouldStart(shuffleEnabled = true))
        assertFalse(shouldStart(repeatOne = true))
        assertFalse(shouldStart(hasNextTrack = false))
    }

    @Test
    fun `short tracks and oversized overlap are rejected`() {
        assertFalse(shouldStart(positionMs = 28_000L, durationMs = 30_000L))
        // 60s 曲目配 12s 重叠 > 时长/4=15s? 12<=15 放行；20s 被钳到 12s 仍放行
        assertTrue(shouldStart(positionMs = 55_000L, durationMs = 60_000L, overlapMs = 20_000L))
        assertEquals(12_000L, CrossmixPolicy.normalizeOverlapMs(99_000L))
        assertEquals(2_000L, CrossmixPolicy.normalizeOverlapMs(10L))
    }

    @Test
    fun `equal power gains keep total power constant`() {
        listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach { progress ->
            val out = CrossmixPolicy.outgoingGain(progress)
            val inc = CrossmixPolicy.incomingGain(progress)
            assertEquals(1.0, (out * out + inc * inc).toDouble(), 0.001)
        }
        assertEquals(1f, CrossmixPolicy.outgoingGain(0f), 0.001f)
        assertEquals(1f, CrossmixPolicy.incomingGain(1f), 0.001f)
    }
}
