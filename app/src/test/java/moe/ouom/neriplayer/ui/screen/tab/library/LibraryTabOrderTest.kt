package moe.ouom.neriplayer.ui.screen.tab.library

import moe.ouom.neriplayer.ui.screen.tab.library.LibraryTab.BILI
import moe.ouom.neriplayer.ui.screen.tab.library.LibraryTab.FAVORITE
import moe.ouom.neriplayer.ui.screen.tab.library.LibraryTab.KUGOU
import moe.ouom.neriplayer.ui.screen.tab.library.LibraryTab.LOCAL
import moe.ouom.neriplayer.ui.screen.tab.library.LibraryTab.NETEASE
import moe.ouom.neriplayer.ui.screen.tab.library.LibraryTab.NETEASEALBUM
import moe.ouom.neriplayer.ui.screen.tab.library.LibraryTab.QQMUSIC
import moe.ouom.neriplayer.ui.screen.tab.library.LibraryTab.QISHUI
import moe.ouom.neriplayer.ui.screen.tab.library.LibraryTab.YTMUSIC
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryTabOrderTest {

    @Test
    fun `fixed tabs stay local and favorite`() {
        assertEquals(listOf(LOCAL, FAVORITE), libraryFixedTabs())
    }

    @Test
    fun `international users see YouTube Music first in the platform picker`() {
        assertEquals(
            listOf(YTMUSIC, NETEASE, QQMUSIC, KUGOU, QISHUI, BILI),
            libraryPlatformTabs(isInternational = true, youtubeEnabled = true)
        )
    }

    @Test
    fun `domestic users see Netease first in the platform picker`() {
        assertEquals(
            listOf(NETEASE, QQMUSIC, KUGOU, QISHUI, BILI, YTMUSIC),
            libraryPlatformTabs(isInternational = false, youtubeEnabled = true)
        )
    }

    @Test
    fun `disabled YouTube removes its platform entry for every region`() {
        val expected = listOf(NETEASE, QQMUSIC, KUGOU, QISHUI, BILI)

        assertEquals(expected, libraryPlatformTabs(isInternational = true, youtubeEnabled = false))
        assertEquals(expected, libraryPlatformTabs(isInternational = false, youtubeEnabled = false))
    }

    @Test
    fun `QQ Music and KuGou are separate platform entries`() {
        listOf(true, false).forEach { international ->
            val platforms = libraryPlatformTabs(international, youtubeEnabled = true)
            assertTrue("QQ Music should be a platform", platforms.contains(QQMUSIC))
            assertTrue("KuGou should be a platform", platforms.contains(KUGOU))
            assertTrue("Qishui should be a platform", platforms.contains(QISHUI))
            assertTrue("fixed tabs must not be listed as platforms", platforms.none { it == LOCAL || it == FAVORITE })
            assertFalse("album pseudo tab should never be listed", platforms.contains(NETEASEALBUM))
        }
    }

    @Test
    fun `stored platform is restored when still available`() {
        val available = libraryPlatformTabs(isInternational = false, youtubeEnabled = true)

        assertEquals(KUGOU, resolveSelectedPlatform(KUGOU.name, available))
    }

    @Test
    fun `unknown stored platform falls back to the first available`() {
        val available = libraryPlatformTabs(isInternational = false, youtubeEnabled = true)

        assertEquals(NETEASE, resolveSelectedPlatform("MISSING", available))
        assertEquals(NETEASE, resolveSelectedPlatform(null, available))
    }

    @Test
    fun `preferred platform wins and fixed tabs are ignored`() {
        val available = libraryPlatformTabs(isInternational = false, youtubeEnabled = true)

        assertEquals(QQMUSIC, resolveSelectedPlatform(KUGOU.name, available, preferred = QQMUSIC))
        assertEquals(QQMUSIC, resolveSelectedPlatform(QQMUSIC.name, available, preferred = LOCAL))
        assertEquals(NETEASE, resolveSelectedPlatform(QQMUSIC.name, available, preferred = NETEASEALBUM))
    }

    @Test
    fun `the music server tab is gone`() {
        val names = LibraryTab.entries.map { it.name }

        assertFalse("音乐服务器入口应当移除", names.contains("MY_MUSIC"))
        listOf(true, false).forEach { international ->
            listOf(true, false).forEach { youtube ->
                val platforms = libraryPlatformTabs(international, youtube)
                assertTrue(platforms.none { it.name == "MY_MUSIC" })
            }
        }
    }

    @Test
    fun `remote catalogue tabs are refreshable including the Netease album sub tab`() {
        listOf(BILI, YTMUSIC, NETEASE, NETEASEALBUM).forEach { tab ->
            assertTrue("$tab should be refreshable", tab.isRefreshable())
        }
    }

    @Test
    fun `local and account playlist tabs are not refreshable`() {
        listOf(LOCAL, FAVORITE, QQMUSIC, KUGOU, QISHUI, null).forEach { tab ->
            assertFalse("$tab should not be refreshable", tab.isRefreshable())
        }
    }
}
