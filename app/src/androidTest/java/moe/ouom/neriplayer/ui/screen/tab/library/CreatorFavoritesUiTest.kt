package moe.ouom.neriplayer.ui.screen.tab.library

import android.app.Application
import android.graphics.Bitmap
import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.data.playlist.favorite.FAVORITE_SOURCE_BILI_ARTIST
import moe.ouom.neriplayer.data.playlist.favorite.FAVORITE_SOURCE_NETEASE_ARTIST
import moe.ouom.neriplayer.data.playlist.favorite.FAVORITE_SOURCE_YOUTUBE_ARTIST
import moe.ouom.neriplayer.data.playlist.favorite.FavoritePlaylistRepository
import moe.ouom.neriplayer.data.model.playlist.FavoritePlaylist
import moe.ouom.neriplayer.testutil.assumeComposeHostAvailable
import moe.ouom.neriplayer.ui.screen.artist.CreatorFollowButton
import moe.ouom.neriplayer.ui.theme.NeriTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class CreatorFavoritesUiTest {
    @get:Rule val compose = createComposeRule()
    private val context by lazy {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        target.createConfigurationContext(Configuration(target.resources.configuration).apply {
            setLocale(Locale.SIMPLIFIED_CHINESE)
        })
    }

    @Before
    fun requireUnlockedEmulator() {
        assumeComposeHostAvailable()
    }

    @Test
    fun allPlatformsOpenTheirOwnCreatorsAndRenderBothThemes() {
        val repository = FavoritePlaylistRepository.getInstance(context)
        val sources = listOf(
            FAVORITE_SOURCE_NETEASE_ARTIST,
            FAVORITE_SOURCE_BILI_ARTIST,
            FAVORITE_SOURCE_YOUTUBE_ARTIST
        )
        runBlocking {
            check(repository.awaitInitialized())
            sources.forEachIndexed { index, source ->
                repository.addFavorite(
                    id = TEST_CREATOR_ID, name = "Creator ${index + 1}",
                    coverUrl = null, trackCount = 0, source = source,
                    browseId = if (source == FAVORITE_SOURCE_YOUTUBE_ARTIST) "UCsynthetic-creator" else null,
                    subtitle = "Music & stories", songs = emptyList()
                )
            }
        }
        var opened = ""
        var dark by mutableStateOf(false)
        try {
            setChineseContent {
                NeriTheme(
                    followSystemDark = false, forceDark = dark,
                    dynamicColor = false, seedColorHex = "7D5260"
                ) {
                    Surface(Modifier.fillMaxSize()) {
                        Column(Modifier.padding(top = 28.dp)) {
                            Text(
                                stringResource(CoreCommonR.string.library_tab_favorite),
                                style = MaterialTheme.typography.headlineLarge,
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp)
                            )
                            FavoritePlaylistList(
                                listState = rememberLazyListState(),
                                onNeteasePlaylistClick = {},
                                onNeteaseAlbumClick = {},
                                onNeteaseArtistClick = { opened = "netease:${it.id}" },
                                onBiliPlaylistClick = {}, onYouTubeMusicPlaylistClick = {},
                                onBiliUploaderClick = { opened = "bili:${it.mid}" },
                                onYouTubeMusicCreatorClick = { opened = "youtube:${it.browseId}" },
                                offlineMode = false
                            )
                        }
                    }
                }
            }
            compose.onNodeWithText(context.getString(CoreCommonR.string.library_favorite_tab_artists)).performClick()
            compose.onNodeWithText("Creator 1").assertIsDisplayed().performClick()
            compose.runOnIdle { assertEquals("netease:$TEST_CREATOR_ID", opened) }
            compose.onNodeWithText("Creator 2").assertIsDisplayed().performClick()
            compose.runOnIdle { assertEquals("bili:$TEST_CREATOR_ID", opened) }
            compose.onNodeWithText("Creator 3").assertIsDisplayed().performClick()
            compose.runOnIdle { assertEquals("youtube:UCsynthetic-creator", opened) }
            capture("creator-follows-light.png")
            compose.runOnIdle { dark = true }
            compose.waitForIdle()
            capture("creator-follows-dark.png")
        } finally {
            runBlocking { sources.forEach { repository.removeFavorite(TEST_CREATOR_ID, it) } }
        }
    }

    @Test
    fun creatorFollowButtonFollowsAndUnfollowsBothPlatforms() {
        val repository = FavoritePlaylistRepository.getInstance(context)
        val sources = listOf(FAVORITE_SOURCE_BILI_ARTIST, FAVORITE_SOURCE_YOUTUBE_ARTIST)
        val id = TEST_CREATOR_ID + 1
        runBlocking {
            check(repository.awaitInitialized())
            sources.forEach { repository.removeFavorite(id, it) }
        }
        var source by mutableStateOf(sources.first())
        try {
            setChineseContent {
                NeriTheme(
                    followSystemDark = false, forceDark = false,
                    dynamicColor = false, seedColorHex = "7D5260"
                ) {
                    Surface {
                        CreatorFollowButton(FavoritePlaylist(
                            id = id, name = "Synthetic creator", coverUrl = null,
                            trackCount = 0, source = source,
                            browseId = if (source == FAVORITE_SOURCE_YOUTUBE_ARTIST) "UCsynthetic-button" else null,
                            songs = emptyList()
                        ))
                    }
                }
            }
            sources.forEach { platform ->
                compose.runOnIdle { source = platform }
                compose.onNodeWithText(context.getString(CoreCommonR.string.artist_follow)).performClick()
                compose.waitUntil(5_000) { repository.isFavorite(id, platform) }
                waitForEnabledFollowButton(context.getString(CoreCommonR.string.artist_followed))
                compose.onNodeWithText(context.getString(CoreCommonR.string.artist_followed))
                    .assertIsDisplayed().performClick()
                compose.waitUntil(5_000) { !repository.isFavorite(id, platform) }
                waitForEnabledFollowButton(context.getString(CoreCommonR.string.artist_follow))
                compose.onNodeWithText(context.getString(CoreCommonR.string.artist_follow)).assertIsDisplayed()
            }
        } finally {
            runBlocking { sources.forEach { repository.removeFavorite(id, it) } }
        }
    }

    private fun capture(name: String) {
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        File(context.getExternalFilesDir(null), name).outputStream().use {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    private fun waitForEnabledFollowButton(label: String) {
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(label).fetchSemanticsNodes().any {
                !it.config.contains(SemanticsProperties.Disabled)
            }
        }
    }

    private fun setChineseContent(content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(
                LocalContext provides context,
                LocalConfiguration provides context.resources.configuration
            ) {
                content()
            }
        }
    }

    companion object {
        private const val TEST_CREATOR_ID = 9_876_543_210L
    }
}
