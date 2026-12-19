package moe.ouom.neriplayer.ui.screen.tab

import moe.ouom.neriplayer.ui.screen.tab.library.LibraryTab
import moe.ouom.neriplayer.ui.screen.tab.library.libraryPlatformTabs
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryScreenYouTubeGateTest {

    @Test
    fun `library platform entries exclude YouTube when disabled`() {
        val platforms = libraryPlatformTabs(
            isInternational = true,
            youtubeEnabled = false
        )

        assertFalse(platforms.contains(LibraryTab.YTMUSIC))
        assertTrue(platforms.contains(LibraryTab.NETEASE))
        assertTrue(platforms.contains(LibraryTab.BILI))
    }
}
