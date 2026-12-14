package moe.ouom.neriplayer.ui.screen.tab

import androidx.compose.runtime.mutableIntStateOf
import moe.ouom.neriplayer.ui.screen.tab.settings.about.SettingsAboutCardTapOwner
import org.junit.Assert.assertEquals
import org.junit.Test
import moe.ouom.neriplayer.R as AppR

class SettingsAboutInteractionsTest {
    @Test
    fun `third about-card tap enables developer mode and resets the sequence`() {
        val count = mutableIntStateOf(0)
        var enableCount = 0
        val messages = mutableListOf<Int>()
        val owner = SettingsAboutCardTapOwner(
            tapCount = count,
            devModeEnabled = false,
            onEnableDevMode = { enableCount++ },
            onMessage = messages::add
        )

        repeat(2) { owner.onAboutCardClick() }
        assertEquals(2, count.intValue)
        assertEquals(0, enableCount)
        assertEquals(emptyList<Int>(), messages)

        owner.onAboutCardClick()
        assertEquals(0, count.intValue)
        assertEquals(1, enableCount)
        assertEquals(listOf(AppR.string.debug_mode_opened), messages)
    }

    @Test
    fun `fourth tap after enabling only reports status`() {
        val count = mutableIntStateOf(1)
        val messages = mutableListOf<Int>()
        val owner = SettingsAboutCardTapOwner(
            tapCount = count,
            devModeEnabled = true,
            onEnableDevMode = { error("already enabled") },
            onMessage = messages::add
        )

        owner.onAboutCardClick()
        assertEquals(1, count.intValue)
        assertEquals(listOf(AppR.string.debug_mode_enabled), messages)
    }

    @Test
    fun `required taps is three`() {
        assertEquals(3, SettingsAboutCardTapOwner.REQUIRED_TAPS)
    }
}
