package moe.ouom.neriplayer.core.player.policy.audio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SilenceSkipPolicyTest {

    @Test
    fun `enabled for a normal track when setting is on`() {
        assertTrue(
            resolveSilenceSkipEnabled(
                settingEnabled = true,
                isLive = false,
                durationMs = 180_000L,
                listenTogetherActive = false
            )
        )
    }

    @Test
    fun `disabled by default when setting is off`() {
        assertFalse(
            resolveSilenceSkipEnabled(
                settingEnabled = false,
                isLive = false,
                durationMs = 180_000L,
                listenTogetherActive = false
            )
        )
    }

    @Test
    fun `disabled for live streams`() {
        assertFalse(
            resolveSilenceSkipEnabled(
                settingEnabled = true,
                isLive = true,
                durationMs = 180_000L,
                listenTogetherActive = false
            )
        )
    }

    @Test
    fun `disabled while listen together is active`() {
        assertFalse(
            resolveSilenceSkipEnabled(
                settingEnabled = true,
                isLive = false,
                durationMs = 180_000L,
                listenTogetherActive = true
            )
        )
    }

    @Test
    fun `disabled for short or unknown duration tracks`() {
        assertFalse(
            resolveSilenceSkipEnabled(
                settingEnabled = true,
                isLive = false,
                durationMs = SILENCE_SKIP_MIN_TRACK_DURATION_MS - 1L,
                listenTogetherActive = false
            )
        )
        assertFalse(
            resolveSilenceSkipEnabled(
                settingEnabled = true,
                isLive = false,
                durationMs = 0L,
                listenTogetherActive = false
            )
        )
    }

    @Test
    fun `enabled at exactly the minimum duration`() {
        assertTrue(
            resolveSilenceSkipEnabled(
                settingEnabled = true,
                isLive = false,
                durationMs = SILENCE_SKIP_MIN_TRACK_DURATION_MS,
                listenTogetherActive = false
            )
        )
    }

    @Test
    fun `change is applied only when the target differs`() {
        assertTrue(shouldApplySilenceSkipChange(applied = null, desired = false))
        assertTrue(shouldApplySilenceSkipChange(applied = false, desired = true))
        assertTrue(shouldApplySilenceSkipChange(applied = true, desired = false))
        assertFalse(shouldApplySilenceSkipChange(applied = true, desired = true))
        assertFalse(shouldApplySilenceSkipChange(applied = false, desired = false))
    }
}
