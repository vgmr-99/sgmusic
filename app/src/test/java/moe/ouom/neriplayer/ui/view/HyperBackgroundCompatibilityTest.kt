package moe.ouom.neriplayer.ui.view

import android.app.Application
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [28], application = Application::class)
class HyperBackgroundCompatibilityTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun unsupportedAndroidVersionLeavesTheBackdropWithoutAnAndroidView() {
        composeRule.setContent {
            Box(Modifier.size(192.dp).testTag("backdrop-host")) {
                HyperBackground(
                    modifier = Modifier.fillMaxSize().testTag("runtime-shader-view"),
                    isDark = true,
                    coverUrl = null
                )
            }
        }

        composeRule.onNodeWithTag("backdrop-host").assertIsDisplayed()
        composeRule.onNodeWithTag("runtime-shader-view").assertDoesNotExist()
    }

    @Test
    fun localCoverSourcesAreHandedToCoilAsUriOrFile() {
        // Coil 的 String 映射只保证 http(s)；本地封面必须转 Uri/File，
        // 否则提色静默失败、动态背景停在默认调色板
        assertEquals(
            Uri.parse("file:///data/cover.png"),
            dynamicBackgroundCoverData("file:///data/cover.png")
        )
        assertEquals(
            Uri.parse("content://media/external/audio/albumart/7"),
            dynamicBackgroundCoverData("content://media/external/audio/albumart/7")
        )
        assertEquals(File("/data/cover.png"), dynamicBackgroundCoverData("/data/cover.png"))
        assertEquals(
            "https://example.com/cover.jpg",
            dynamicBackgroundCoverData("https://example.com/cover.jpg")
        )
    }
}
