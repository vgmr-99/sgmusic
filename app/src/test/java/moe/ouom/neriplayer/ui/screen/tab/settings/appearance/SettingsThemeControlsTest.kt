package moe.ouom.neriplayer.ui.screen.tab.settings.appearance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsThemeControlsTest {
    private val options = listOf("2021" to "spec 2021", "2025" to "spec 2025")

    @Test
    fun `selected color spec index falls back to the first option`() {
        assertEquals(0, selectedThemeColorSpecIndex(options, "2021"))
        assertEquals(1, selectedThemeColorSpecIndex(options, "2025"))
        assertEquals(0, selectedThemeColorSpecIndex(options, "unknown"))
    }

    @Test
    fun `color spec selection is ignored while disabled`() {
        assertEquals("2025", themeColorSpecSelection(enabled = true, options, index = 1))
        assertNull(themeColorSpecSelection(enabled = false, options, index = 1))
    }

    @Test
    fun `color spec alpha dims only while disabled`() {
        assertEquals(1f, themeColorSpecAlpha(enabled = true), 0f)
        assertEquals(0.45f, themeColorSpecAlpha(enabled = false), 0f)
    }
}
