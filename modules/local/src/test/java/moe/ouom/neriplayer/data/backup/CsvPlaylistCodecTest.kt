package moe.ouom.neriplayer.data.backup

import moe.ouom.neriplayer.data.model.SongItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvPlaylistCodecTest {

    private fun song(
        id: Long = 123L,
        name: String = "Song, \"A\"",
        artist: String = "Artist A",
        album: String = "Album A",
        durationMs: Long = 210_000L,
        channelId: String? = "netease",
        audioId: String? = "123",
        mediaUri: String? = null,
        localFilePath: String? = null
    ) = SongItem(
        id = id,
        name = name,
        artist = artist,
        album = album,
        albumId = 9L,
        durationMs = durationMs,
        coverUrl = "https://img.example/a.jpg",
        mediaUri = mediaUri,
        localFilePath = localFilePath,
        channelId = channelId,
        audioId = audioId
    )

    @Test
    fun `encode writes bom header quoting and stable source identity`() {
        val text = CsvPlaylistCodec.encode(listOf(song()))

        assertTrue(text.startsWith("\uFEFFtitle,artist,album,duration_ms,duration,source,id,url"))
        assertTrue(text.contains("\"Song, \"\"A\"\"\""))
        assertTrue(text.contains(",210000,3:30,netease,123,"))
        assertTrue(text.endsWith("\r\n"))
    }

    @Test
    fun `encode and decode roundtrip preserves fields`() {
        val original = song(name = "多行\n歌名", artist = "=Formula", album = " 专辑 ")
        val parsed = CsvPlaylistCodec.decode(CsvPlaylistCodec.encode(listOf(original)))

        assertEquals(0, parsed.skippedRows)
        val entry = parsed.entries.single()
        assertEquals("多行\n歌名", entry.title)
        assertEquals("=Formula", entry.artist)
        assertEquals("专辑", entry.album)
        assertEquals(210_000L, entry.durationMs)
        assertEquals("netease", entry.source)
        assertEquals("123", entry.id)
        assertEquals("https://img.example/a.jpg", entry.coverUrl)
    }

    @Test
    fun `encode hides legacy channel album and local identity`() {
        val legacy = song(album = "Netease", channelId = null, audioId = null)
        val local = song(
            id = 7L, album = "__local_files__", channelId = "local", audioId = "7",
            mediaUri = "content://media/external/audio/7"
        )
        val entries = CsvPlaylistCodec.decode(CsvPlaylistCodec.encode(listOf(legacy, local))).entries

        assertEquals("netease", entries[0].source)
        assertEquals("", entries[0].album)
        assertEquals("123", entries[0].id)
        assertEquals("local", entries[1].source)
        assertEquals("", entries[1].album)
        assertEquals("content://media/external/audio/7", entries[1].url)
    }

    @Test
    fun `decode accepts chinese header aliases and semicolons`() {
        val text = "歌名;歌手;专辑;时长;平台;歌曲ID\n晴天;周杰伦;叶惠美;4:29;网易云;186016\n"
        val parsed = CsvPlaylistCodec.decode(text)

        val entry = parsed.entries.single()
        assertEquals("晴天", entry.title)
        assertEquals("周杰伦", entry.artist)
        assertEquals(269_000L, entry.durationMs)
        assertEquals("netease", entry.source)
        assertEquals("186016", entry.id)
        assertTrue(CsvPlaylistCodec.looksLikeCsv(text))
    }

    @Test
    fun `decode accepts english aliases tabs and quoted newlines`() {
        val text = "Track Name\tSinger\tLength\tProvider\tTrack ID\n" +
            "\"Line1\nLine2\"\tSinger A\t1:02:03\tQQ音乐\tabc123\n"
        val entry = CsvPlaylistCodec.decode(text).entries.single()

        assertEquals("Line1\nLine2", entry.title)
        assertEquals(3_723_000L, entry.durationMs)
        assertEquals("qq", entry.source)
        assertEquals("abc123", entry.id)
    }

    @Test
    fun `decode without header uses positional columns and counts skipped rows`() {
        val text = "Song A,Artist A,Album A,3:00,netease,1,\n" +
            ",,,,,,\n" +
            "\n" +
            "Song B,Artist B,,200,qq,mid2,\n"
        val parsed = CsvPlaylistCodec.decode(text)

        assertEquals(2, parsed.entries.size)
        assertEquals(1, parsed.skippedRows)
        assertEquals(3, parsed.totalRows)
        assertEquals(200_000L, parsed.entries[1].durationMs)
        assertFalse(CsvPlaylistCodec.looksLikeCsv(text))
    }

    @Test
    fun `decode derives title from url and handles empty input`() {
        val parsed = CsvPlaylistCodec.decode("title,url\n,/music/my-song.mp3\n")

        assertEquals("my-song", parsed.entries.single().title)
        assertEquals(0, CsvPlaylistCodec.decode("").totalRows)
        assertEquals(0, CsvPlaylistCodec.decode("  \n").entries.size)
        assertFalse(CsvPlaylistCodec.looksLikeCsv(""))
    }

    @Test
    fun `duration parsing covers millis seconds clock and chinese forms`() {
        assertEquals(210_000L, parseDurationMs("210000", ""))
        assertEquals(210_000L, parseDurationMs("", "210"))
        assertEquals(210_000L, parseDurationMs("", "210000"))
        assertEquals(210_000L, parseDurationMs("", "3:30"))
        assertEquals(210_000L, parseDurationMs("", "3分30秒"))
        assertEquals(180_000L, parseDurationMs("", "3分"))
        assertNull(parseDurationMs("", ""))
        assertNull(parseDurationMs("0", "abc"))
        assertEquals("3:30", formatDuration(210_000L))
        assertEquals("1:02:03", formatDuration(3_723_000L))
        assertEquals("", formatDuration(0L))
    }

    @Test
    fun `resolver reconstructs remote songs and dedupes by source identity`() {
        val entries = listOf(
            CsvEntry(title = "A", artist = "X", source = "netease", id = "42", durationMs = 1000L),
            CsvEntry(title = "A again", artist = "X", source = "netease", id = "42"),
            CsvEntry(title = "B", artist = "Y", source = "kugou", id = "kg1", platformHash = "hash1")
        )
        val result = CsvPlaylistResolver.resolve(entries, emptyList())

        assertEquals(2, result.songs.size)
        assertEquals(1, result.duplicateCount)
        assertEquals(0, result.unmatchedCount)
        assertEquals(42L, result.songs[0].id)
        assertEquals("netease", result.songs[0].channelId)
        assertEquals("42", result.songs[0].audioId)
        assertEquals("hash1", result.songs[1].platformHash)
        assertEquals("kugou", result.songs[1].channelId)
    }

    @Test
    fun `resolver prefers local exact match then meta match and counts unmatched`() {
        val local = song(
            id = 5L, name = "Local Song", artist = "Local Artist",
            channelId = "local", audioId = "5", localFilePath = "/music/local.mp3"
        )
        val entries = listOf(
            CsvEntry(title = "Whatever", url = "/music/local.mp3"),
            CsvEntry(title = "local song", artist = "Local"),
            CsvEntry(title = "Missing", artist = "Nobody"),
            CsvEntry(title = "Missing", artist = "Nobody")
        )
        val result = CsvPlaylistResolver.resolve(entries, listOf(local))

        assertEquals(listOf(local), result.songs)
        assertEquals(2, result.duplicateCount)
        assertEquals(1, result.unmatchedCount)
    }

    @Test
    fun `resolver skips unknown source without id and subsonic without url`() {
        val entries = listOf(
            CsvEntry(title = "A", source = "unknown-platform", id = "1"),
            CsvEntry(title = "B", source = "subsonic", id = "v1:x:y"),
            CsvEntry(
                title = "C", source = "subsonic", id = "v1:x:z",
                url = "neri-server://profile/song/z"
            )
        )
        val result = CsvPlaylistResolver.resolve(entries, emptyList())

        assertEquals(1, result.songs.size)
        assertEquals(2, result.unmatchedCount)
        assertEquals("neri-server://profile/song/z", result.songs.single().mediaUri)
    }
}
