package moe.ouom.neriplayer.ui.screen.tab.settings.audio

import androidx.activity.ComponentActivity
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import moe.ouom.neriplayer.ui.theme.NeriTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h800dp-mdpi")
class AudioEffectsSectionPickerTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun setPicker(
        selected: AudioEffectsSection = AudioEffectsSection.PRESETS,
        onSelect: (AudioEffectsSection) -> Unit = {}
    ) {
        composeRule.setContent {
            NeriTheme(
                followSystemDark = false,
                forceDark = false,
                dynamicColor = false,
                seedColorHex = "885522"
            ) {
                val state = rememberSectionPickerState()
                SectionPickerHeader(state = state, selected = selected, onSelect = onSelect)
                SectionPickerSheet(state = state, selected = selected, onSelect = onSelect)
            }
        }
    }

    private fun assertOptionAbsent(section: AudioEffectsSection) {
        assertTrue(
            section.name,
            composeRule.onAllNodesWithTag(SECTION_OPTION_TAG_PREFIX + section.name)
                .fetchSemanticsNodes().isEmpty()
        )
    }

    @Test
    fun `trigger shows current section only and options stay hidden until tapped`() {
        setPicker(selected = AudioEffectsSection.SPEED)
        composeRule.onNodeWithTag(SECTION_TRIGGER_TAG).assertIsDisplayed()
        AudioEffectsSection.entries.forEach { assertOptionAbsent(it) }
    }

    @Test
    fun `tapping trigger reveals all eight sections in a grid`() {
        setPicker()
        composeRule.onNodeWithTag(SECTION_TRIGGER_TAG).performClick()
        composeRule.waitForIdle()
        AudioEffectsSection.entries.forEach { section ->
            composeRule.onNodeWithTag(SECTION_OPTION_TAG_PREFIX + section.name).assertIsDisplayed()
        }
    }

    @Test
    fun `tapping an option selects it and closes the sheet`() {
        var selected: AudioEffectsSection? = null
        setPicker(onSelect = { selected = it })
        composeRule.onNodeWithTag(SECTION_TRIGGER_TAG).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(SECTION_OPTION_TAG_PREFIX + AudioEffectsSection.TONE.name).performClick()
        composeRule.waitForIdle()
        assertEquals(AudioEffectsSection.TONE, selected)
        assertOptionAbsent(AudioEffectsSection.TONE)
    }

    @Test
    fun `all eight sections have a distinct icon`() {
        val icons = AudioEffectsSection.entries.map { it.icon }
        assertEquals(icons.size, icons.toSet().size)
        assertEquals(8, icons.size)
    }

    @Test
    fun `section count is eight`() {
        assertEquals(8, AudioEffectsSection.entries.size)
    }
}
