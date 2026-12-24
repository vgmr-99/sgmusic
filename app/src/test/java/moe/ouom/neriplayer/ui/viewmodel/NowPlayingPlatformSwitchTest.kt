package moe.ouom.neriplayer.ui.viewmodel

import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.ui.viewmodel.tab.SearchSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NowPlayingPlatformSwitchTest {

    @Test
    fun `keyword uses original name and first artist`() {
        val song = song(
            name = "自定义名",
            originalName = "晴天",
            artist = "周杰伦/杨瑞代",
            originalArtist = "周杰伦 / 杨瑞代"
        )
        assertEquals("晴天 周杰伦", buildPlatformSwitchKeyword(song))
    }

    @Test
    fun `keyword falls back to plain name when artist blank`() {
        val song = song(name = "晴天", artist = "")
        assertEquals("晴天", buildPlatformSwitchKeyword(song))
    }

    @Test
    fun `match prefers exact title and artist over contains`() {
        val original = song(name = "晴天", artist = "周杰伦", durationMs = 269_000L)
        val live = song(name = "晴天 (Live)", artist = "翻唱歌手", durationMs = 300_000L, audioId = "live")
        val contains = song(name = "晴天雨天", artist = "周杰伦", durationMs = 250_000L, audioId = "other")
        val exact = song(name = "晴天", artist = "周杰伦", durationMs = 270_000L, audioId = "exact")
        val result = pickBestPlatformSwitchMatch(original, listOf(live, contains, exact))
        assertEquals("exact", result?.audioId)
    }

    @Test
    fun `match rejects same-title different artist when no artist match exists`() {
        val original = song(name = "晴天", artist = "周杰伦", durationMs = 269_000L)
        val cover = song(name = "晴天", artist = "翻唱者", durationMs = 269_000L, audioId = "cover")
        assertNull(pickBestPlatformSwitchMatch(original, listOf(cover)))
    }

    @Test
    fun `match accepts same title different artist when one side has no artist info`() {
        val original = song(name = "晴天", artist = "周杰伦", durationMs = 269_000L)
        val candidate = song(name = "晴天", artist = "", durationMs = 269_000L, audioId = "no-artist")
        assertEquals("no-artist", pickBestPlatformSwitchMatch(original, listOf(candidate))?.audioId)
    }

    @Test
    fun `match ignores unrelated songs`() {
        val original = song(name = "晴天", artist = "周杰伦")
        val other = song(name = "七里香", artist = "周杰伦", audioId = "other")
        assertNull(pickBestPlatformSwitchMatch(original, listOf(other)))
    }

    @Test
    fun `source mapping resolves known channel ids`() {
        assertEquals(SearchSource.NETEASE, platformSwitchSourceForSong(song(channelId = "netease")))
        assertEquals(SearchSource.QQ_MUSIC, platformSwitchSourceForSong(song(channelId = "tx")))
        assertEquals(SearchSource.KUGOU, platformSwitchSourceForSong(song(channelId = "kg")))
        assertEquals(SearchSource.KUWO, platformSwitchSourceForSong(song(channelId = "kw")))
        assertEquals(SearchSource.QISHUI, platformSwitchSourceForSong(song(channelId = "qishui")))
        assertNull(platformSwitchSourceForSong(song(channelId = "bilibili")))
        assertNull(platformSwitchSourceForSong(song(channelId = null)))
    }

    private fun song(
        name: String = "歌曲",
        artist: String = "歌手",
        durationMs: Long = 0L,
        channelId: String? = null,
        audioId: String? = "audio",
        originalName: String? = null,
        originalArtist: String? = null
    ) = SongItem(
        id = (channelId.hashCode().toLong() * 31) + audioId.hashCode(),
        name = name,
        artist = artist,
        album = "",
        albumId = 0L,
        durationMs = durationMs,
        coverUrl = null,
        channelId = channelId,
        audioId = audioId,
        originalName = originalName,
        originalArtist = originalArtist
    )
}
