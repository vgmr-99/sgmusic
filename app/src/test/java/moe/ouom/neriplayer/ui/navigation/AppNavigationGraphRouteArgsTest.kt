package moe.ouom.neriplayer.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Test

class AppNavigationGraphRouteArgsTest {

    @Test
    fun `account playlist args keep provided values`() {
        val arguments = mapOf(
            "channelId" to "kugou",
            "playlistId" to "42",
            "playlistName" to "收藏"
        )

        assertEquals(
            AccountPlaylistRouteArgs(
                channelId = "kugou",
                playlistId = "42",
                playlistName = "收藏"
            ),
            accountPlaylistRouteArgs(arguments::get)
        )
    }

    @Test
    fun `account playlist args fall back when arguments are missing`() {
        assertEquals(
            AccountPlaylistRouteArgs(
                channelId = "qq",
                playlistId = "",
                playlistName = ""
            ),
            accountPlaylistRouteArgs { null }
        )
    }

    @Test
    fun `account playlist args fall back per missing argument`() {
        val arguments = mapOf("playlistId" to "7")

        assertEquals(
            AccountPlaylistRouteArgs(
                channelId = "qq",
                playlistId = "7",
                playlistName = ""
            ),
            accountPlaylistRouteArgs(arguments::get)
        )
        assertEquals(
            AccountPlaylistRouteArgs(
                channelId = "kuwo",
                playlistId = "",
                playlistName = "歌单"
            ),
            accountPlaylistRouteArgs { key ->
                when (key) {
                    "channelId" -> "kuwo"
                    "playlistName" -> "歌单"
                    else -> null
                }
            }
        )
    }
}
