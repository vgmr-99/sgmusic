package moe.ouom.neriplayer.ui.screen.history.stats

import moe.ouom.neriplayer.data.model.stats.TrackStat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WrappedAggregationTest {

    @Test
    fun `albums aggregate play counts and pick the most played track as cover`() {
        val tracks = listOf(
            track(name = "Song A", artist = "Artist A", album = "Album X", playCount = 5),
            track(name = "Song B", artist = "Artist A", album = "Album X", playCount = 3),
            track(name = "Song C", artist = "Artist B", album = "Album Y", playCount = 6),
            track(name = "Song D", artist = "", album = "", playCount = 2),
            track(name = "Ignored", artist = "Artist C", album = "Album Z", playCount = 0)
        )

        val albums = aggregateWrappedAlbums(tracks)

        assertEquals(3, albums.size)
        assertEquals("Album X", albums[0].name)
        assertEquals(8L, albums[0].playCount)
        assertEquals(2, albums[0].trackCount)
        assertEquals("Song A", albums[0].coverTrack.name)
        assertEquals("Album Y", albums[1].name)
        assertEquals(6L, albums[1].playCount)
        assertEquals(UnknownAlbumName, albums[2].name)
        assertEquals(UnknownArtistName, albums[2].artist)
        assertTrue(albums.none { it.name == "Album Z" })
    }

    @Test
    fun `empty album list stays empty when nothing was played`() {
        assertTrue(aggregateWrappedAlbums(emptyList()).isEmpty())
        assertTrue(aggregateWrappedAlbums(listOf(track("S", "A", "Al", 0))).isEmpty())
    }

    private fun track(name: String, artist: String, album: String, playCount: Int) = TrackStat(
        id = name.hashCode().toLong(),
        name = name,
        artist = artist,
        album = album,
        coverUrl = null,
        durationMs = 180_000L,
        totalListenMs = playCount * 180_000L,
        playCount = playCount,
        lastPlayedAt = 0L,
        firstPlayedAt = 0L,
        mediaUri = null,
        localFilePath = null,
        localFileName = null,
        customName = null,
        customArtist = null,
        customCoverUrl = null,
        identityKey = "track:$name"
    )
}
