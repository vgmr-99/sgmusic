package moe.ouom.neriplayer.ui.screen.about

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.MutableStateFlow
import moe.ouom.neriplayer.data.settings.SettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.`when`
import org.mockito.Mockito.mock
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h800dp-mdpi")
class AboutScreenDevModeTapTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun mockRepo(enabled: Boolean = false): SettingsRepository =
        mock(SettingsRepository::class.java).apply {
            `when`(devModeEnabledFlow).thenReturn(MutableStateFlow(enabled))
        }

    @Test
    fun `tapping about card three times enables developer mode`() {
        var devModeEnabled = false
        composeRule.setContent {
            AboutScreen(
                onBack = {},
                settingsRepo = mockRepo(),
                onDevModeChanged = { devModeEnabled = it }
            )
        }

        composeRule.onNodeWithTag(ABOUT_CARD_TAG).performClick()
        composeRule.onNodeWithTag(ABOUT_CARD_TAG).performClick()
        assertEquals(false, devModeEnabled)

        composeRule.onNodeWithTag(ABOUT_CARD_TAG).performClick()
        composeRule.waitForIdle()
        assertEquals(true, devModeEnabled)
    }

    @Test
    fun `tapping twice does not enable developer mode`() {
        var devModeEnabled = false
        composeRule.setContent {
            AboutScreen(
                onBack = {},
                settingsRepo = mockRepo(),
                onDevModeChanged = { devModeEnabled = it }
            )
        }

        composeRule.onNodeWithTag(ABOUT_CARD_TAG).performClick()
        composeRule.onNodeWithTag(ABOUT_CARD_TAG).performClick()
        composeRule.waitForIdle()
        assertEquals(false, devModeEnabled)
    }
}
