package moe.ouom.neriplayer.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Settings
import androidx.navigation.NavDestination
import androidx.navigation.NavGraph
import moe.ouom.neriplayer.navigation.Destinations
import moe.ouom.neriplayer.ui.component.navigation.BottomDockMode
import moe.ouom.neriplayer.ui.navigation.AppBottomBarPresentation
import moe.ouom.neriplayer.ui.navigation.bottomDockTargetProgress
import moe.ouom.neriplayer.ui.navigation.resolveBottomDockMode
import moe.ouom.neriplayer.ui.navigation.resolveCurrentTabEntry
import moe.ouom.neriplayer.ui.navigation.shouldReserveMiniPlayerSpace
import org.mockito.Mockito.`when`
import org.mockito.Mockito.mock
import moe.ouom.neriplayer.ui.navigation.playbackSourceNavigationAction
import moe.ouom.neriplayer.ui.navigation.shouldSuppressPlaybackNavigation
import moe.ouom.neriplayer.ui.navigation.reservedMiniPlayerHeight
import moe.ouom.neriplayer.ui.navigation.appSnackbarStartInset
import moe.ouom.neriplayer.ui.navigation.AppNavigationRailWidth
import moe.ouom.neriplayer.ui.component.playback.NeriMiniPlayerDefaults
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.ui.settings.route.isAppSettingsVisible
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppPlaybackNavigationPresentationTest {
    @Test
    fun `page insets reserve the visible player height for the actual device class`() {
        assertEquals(NeriMiniPlayerDefaults.Height, reservedMiniPlayerHeight(true, false, 599))
        assertEquals(NeriMiniPlayerDefaults.TabletHeight, reservedMiniPlayerHeight(true, false, 600))
        for (width in listOf(360, 800)) {
            assertEquals(0.dp, reservedMiniPlayerHeight(false, false, width))
            assertEquals(0.dp, reservedMiniPlayerHeight(false, true, width))
            assertEquals(0.dp, reservedMiniPlayerHeight(true, true, width))
        }
    }

    @Test
    fun `snackbar avoids the visible rail but uses full width over the player`() {
        assertEquals(AppNavigationRailWidth, appSnackbarStartInset(true, false))
        assertEquals(0.dp, appSnackbarStartInset(true, true))
        assertEquals(0.dp, appSnackbarStartInset(false, false))
        assertEquals(0.dp, appSnackbarStartInset(false, true))
    }

    @Test
    fun `open playback suppresses navigation before returning begins`() {
        assertTrue(shouldSuppressPlaybackNavigation(playbackOpen = true))
    }

    @Test
    fun `closed playback restores navigation without waiting for overlay disposal`() {
        assertFalse(shouldSuppressPlaybackNavigation(playbackOpen = false))
    }

    @Test
    fun `a back gesture on the player reveals navigation on phones and tablets`() {
        for (open in listOf(false, true)) {
            assertFalse(shouldSuppressPlaybackNavigation(open, backGestureRevealing = true))
        }
    }

    @Test
    fun `settings side effects run only for the selected tab without the player`() {
        assertTrue(isAppSettingsVisible(Destinations.Settings.route, playbackOpen = false))
        assertFalse(isAppSettingsVisible(Destinations.Settings.route, playbackOpen = true))
        assertFalse(isAppSettingsVisible(Destinations.Home.route, playbackOpen = false))
        assertFalse(isAppSettingsVisible(Destinations.Home.route, playbackOpen = true))
    }

    @Test
    fun `missing playback source does not expose a navigation action`() {
        val visited = mutableListOf<String>()
        assertNull(playbackSourceNavigationAction(null, visited::add))
        assertTrue(visited.isEmpty())
    }

    @Test
    fun `mini and expanded player share deferred navigation to the bound source`() {
        val visited = mutableListOf<String>()
        val route = "playlist/123"
        val action = requireNotNull(playbackSourceNavigationAction(route, visited::add))
        assertTrue(visited.isEmpty())
        action()
        assertEquals(listOf(route), visited)
        val nextAction = requireNotNull(playbackSourceNavigationAction("artist/456", visited::add))
        nextAction()
        assertEquals(listOf(route, "artist/456"), visited)
    }

    @Test
    fun `mini player space is reserved only with a song outside ime`() {
        assertTrue(shouldReserveMiniPlayerSpace(hasSong = true, yieldsToIme = false))
        assertFalse(shouldReserveMiniPlayerSpace(hasSong = true, yieldsToIme = true))
        assertFalse(shouldReserveMiniPlayerSpace(hasSong = false, yieldsToIme = false))
        assertFalse(shouldReserveMiniPlayerSpace(hasSong = false, yieldsToIme = true))
    }

    @Test
    fun `bottom dock progress targets and mode switch at the halfway point`() {
        assertEquals(1f, bottomDockTargetProgress(compact = true), 0f)
        assertEquals(0f, bottomDockTargetProgress(compact = false), 0f)
        assertEquals(BottomDockMode.EXPANDED, resolveBottomDockMode(0f))
        assertEquals(BottomDockMode.EXPANDED, resolveBottomDockMode(0.49f))
        assertEquals(BottomDockMode.COMPACT, resolveBottomDockMode(0.5f))
        assertEquals(BottomDockMode.COMPACT, resolveBottomDockMode(1f))
    }

    @Test
    fun `current tab entry prefers the authoritative route over hierarchy`() {
        val items = listOf(
            Destinations.Home to Icons.Outlined.Home,
            Destinations.Library to Icons.Outlined.LibraryMusic,
            Destinations.Settings to Icons.Outlined.Settings
        )
        fun presentation(
            currentDestination: NavDestination?,
            selectedMainTabRoute: String?
        ) = AppBottomBarPresentation(
            items = items,
            currentDestination = currentDestination,
            selectedMainTabRoute = selectedMainTabRoute,
            showNowPlaying = false,
            offlineMode = false,
            alwaysUseNewTabStyle = false,
            backgroundImageUri = null
        )

        // 子页面 hierarchy 里没有主 Tab，靠权威 route 找到当前项
        val stats = destination(route = "playback_stats", parent = graph(route = null, parent = null))
        assertEquals(
            items[1],
            resolveCurrentTabEntry(presentation(stats, Destinations.Library.route))
        )
        // 权威 route 与 hierarchy 不一致时以权威 route 为准
        val libraryDetail = destination(
            route = "playlist_detail",
            parent = graph(route = Destinations.Library.route, parent = null)
        )
        assertEquals(
            items[2],
            resolveCurrentTabEntry(presentation(libraryDetail, Destinations.Settings.route))
        )
        // 权威 route 无匹配时退回 hierarchy
        assertEquals(
            items[1],
            resolveCurrentTabEntry(presentation(libraryDetail, "unknown_route"))
        )
        // 没有权威 route 时只靠 hierarchy
        assertEquals(
            items[1],
            resolveCurrentTabEntry(presentation(libraryDetail, null))
        )
        // 两边都找不到时没有当前项（收紧态圆钮不显示图标）
        assertNull(resolveCurrentTabEntry(presentation(stats, null)))
        assertNull(resolveCurrentTabEntry(presentation(null, null)))
    }

    private fun destination(route: String?, parent: NavGraph? = null): NavDestination =
        mock(NavDestination::class.java).also { destination ->
            `when`(destination.route).thenReturn(route)
            `when`(destination.parent).thenReturn(parent)
        }

    private fun graph(route: String?, parent: NavGraph?): NavGraph =
        mock(NavGraph::class.java).also { graph ->
            `when`(graph.route).thenReturn(route)
            `when`(graph.parent).thenReturn(parent)
        }
}
