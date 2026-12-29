package moe.ouom.neriplayer.data.settings.appearance

import moe.ouom.neriplayer.data.model.settings.appearance.NeriMotionPreset
import org.junit.Assert.assertEquals
import org.junit.Test

class MotionPreferenceTest {
    @Test
    fun speedNormalizerClampsSnapsAndDefaults() {
        assertEquals(1.0f, UiMotionSpeedPreference.normalize(1.0f), 0f)
        assertEquals(1.2f, UiMotionSpeedPreference.normalize(1.24f), 0.001f)
        assertEquals(1.3f, UiMotionSpeedPreference.normalize(1.26f), 0.001f)
        assertEquals(0.5f, UiMotionSpeedPreference.normalize(0.1f), 0f)
        assertEquals(2.0f, UiMotionSpeedPreference.normalize(99f), 0f)
        assertEquals(1.0f, UiMotionSpeedPreference.normalize(Float.NaN), 0f)
        assertEquals(1.0f, UiMotionSpeedPreference.normalize(Float.POSITIVE_INFINITY), 0f)
    }

    @Test
    fun presetStorageRoundTripsAndDefaultsToBalanced() {
        assertEquals(NeriMotionPreset.Calm, NeriMotionPreset.fromStorage("calm"))
        assertEquals(NeriMotionPreset.Expressive, NeriMotionPreset.fromStorage(" Expressive "))
        assertEquals(NeriMotionPreset.Balanced, NeriMotionPreset.fromStorage("unknown"))
        assertEquals(NeriMotionPreset.Balanced, NeriMotionPreset.fromStorage(null))
        assertEquals("calm", UiMotionPresetPreference.normalize("CALM"))
        assertEquals(DEFAULT_UI_MOTION_PRESET, UiMotionPresetPreference.normalize("nope"))
    }

    @Test
    fun presetScalesMatchDesign() {
        assertEquals(1.15f, NeriMotionPreset.Calm.durationScale, 0f)
        assertEquals(0.5f, NeriMotionPreset.Calm.bounceScale, 0f)
        assertEquals(1.0f, NeriMotionPreset.Balanced.durationScale, 0f)
        assertEquals(1.0f, NeriMotionPreset.Balanced.bounceScale, 0f)
        assertEquals(0.9f, NeriMotionPreset.Expressive.durationScale, 0f)
        assertEquals(1.5f, NeriMotionPreset.Expressive.bounceScale, 0f)
    }
}
