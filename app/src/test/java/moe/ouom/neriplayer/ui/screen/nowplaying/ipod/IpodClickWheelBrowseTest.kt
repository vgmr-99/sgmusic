package moe.ouom.neriplayer.ui.screen.nowplaying.ipod

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.playback.queue.PlayerQueueDisplayItem
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class IpodClickWheelBrowseTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun song(id: Long, name: String) = SongItem(
        id = id,
        name = name,
        artist = "Artist $id",
        album = "Album",
        albumId = 0L,
        durationMs = 180_000L,
        coverUrl = null
    )

    @Test
    fun `wheel browse renders queue and center menu pill interactions work`() {
        val played = mutableListOf<Int>()
        val items = listOf(
            PlayerQueueDisplayItem(queueIndex = 10, song = song(1L, "First Song")),
            PlayerQueueDisplayItem(queueIndex = 11, song = song(2L, "Second Song")),
            PlayerQueueDisplayItem(queueIndex = 12, song = song(3L, "Third Song"))
        )
        composeRule.setContent {
            IpodClickWheelBrowse(
                items = items,
                currentDisplayIndex = 1,
                isPlaying = true,
                onPlayQueueIndex = { played += it },
                onPrevious = {},
                onNext = {},
                onTogglePlayPause = {}
            )
        }

        composeRule.onNodeWithTag(IpodBrowseListTag).assertIsDisplayed()
        composeRule.onNodeWithText("Second Song").assertIsDisplayed()
        composeRule.onNodeWithTag(IpodClickWheelTag).assertIsDisplayed()

        // 中心键播放当前选中项（初始为正在播放的第二首）
        composeRule.onNodeWithTag(IpodWheelCenterTag).performClick()
        assertEquals(listOf(11), played)

        // 点列表行直接播放该行
        composeRule.onNodeWithText("Third Song").performClick()
        assertEquals(listOf(11, 12), played)

        // MENU 返回收起为药丸，点药丸重新展开
        composeRule.onNodeWithTag(IpodWheelMenuTag).performClick()
        composeRule.onNodeWithTag(IpodBrowsePillTag).assertIsDisplayed()
        composeRule.onNodeWithTag(IpodBrowsePillTag).performClick()
        composeRule.onNodeWithTag(IpodClickWheelTag).assertIsDisplayed()
    }

    @Test
    fun `empty queue still renders the wheel`() {
        composeRule.setContent {
            IpodClickWheelBrowse(
                items = emptyList(),
                currentDisplayIndex = -1,
                isPlaying = false,
                onPlayQueueIndex = {},
                onPrevious = {},
                onNext = {},
                onTogglePlayPause = {}
            )
        }
        composeRule.onNodeWithTag(IpodClickWheelTag).assertIsDisplayed()
        composeRule.onNodeWithTag(IpodWheelCenterTag).performClick()
    }
}
