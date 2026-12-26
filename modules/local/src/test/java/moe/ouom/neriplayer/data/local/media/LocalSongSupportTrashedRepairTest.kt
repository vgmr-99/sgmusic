package moe.ouom.neriplayer.data.local.media

import moe.ouom.neriplayer.data.model.SongItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalSongSupportTrashedRepairTest {
    @Test
    fun `trashed document names are recognised and the original name is recovered`() {
        assertTrue(LocalSongSupport.isTrashedDocumentName(".trashed-1700000000-Song.mp3"))
        assertTrue(LocalSongSupport.isTrashedDocumentName("/storage/emulated/0/Music/.trashed-1-Song.mp3"))
        assertFalse(LocalSongSupport.isTrashedDocumentName("Song.mp3"))
        assertFalse(LocalSongSupport.isTrashedDocumentName(".trashed-Song.mp3"))
        assertFalse(LocalSongSupport.isTrashedDocumentName("trashed-1700000000-Song.mp3"))
        assertFalse(LocalSongSupport.isTrashedDocumentName(null))

        assertEquals("Song.mp3", LocalSongSupport.trashedOriginalFileName(".trashed-1700000000-Song.mp3"))
        assertNull(LocalSongSupport.trashedOriginalFileName("Song.mp3"))
    }

    @Test
    fun `trashed references are recognised through saf encoding and plain paths`() {
        assertTrue(
            LocalSongSupport.isTrashedLocalReference(
                "content://com.android.externalstorage.documents/document/" +
                    "primary%3AMusic%2F.trashed-1700000000-Song%20One.mp3"
            )
        )
        assertTrue(LocalSongSupport.isTrashedLocalReference("/storage/emulated/0/Music/.trashed-1-Song.mp3"))
        assertFalse(
            LocalSongSupport.isTrashedLocalReference(
                "content://com.android.externalstorage.documents/document/primary%3AMusic%2FSong.mp3"
            )
        )
        assertFalse(LocalSongSupport.isTrashedLocalReference("content://media/external/audio/media/42"))
        assertFalse(LocalSongSupport.isTrashedLocalReference(null))
    }

    @Test
    fun `dead entries are detected from saf and media store shapes`() {
        assertTrue(LocalSongSupport.isTrashedLocalSong(deadSafSong()))
        // MediaStore 的 content URI 不带文件名, 靠 localFileName 判定
        assertTrue(
            LocalSongSupport.isTrashedLocalSong(
                deadSafSong().copy(mediaUri = "content://media/external/audio/media/42", localFilePath = null)
            )
        )
        assertFalse(LocalSongSupport.isTrashedLocalSong(scannedSong()))
        // 另有可直接寻址的真实路径时不算失效
        assertFalse(
            LocalSongSupport.isTrashedLocalSong(
                deadSafSong().copy(localFilePath = "/storage/emulated/0/Music/Song.mp3")
            )
        )
    }

    @Test
    fun `dead entries contribute no duplicate keys and do not block re-adding`() {
        val dead = deadSafSong()
        val scanned = scannedSong()

        assertEquals(emptySet<String>(), LocalSongSupport.localDuplicateKeys(dead, includeMetadataFallback = true))
        assertTrue(LocalSongSupport.localDuplicateKeys(scanned).isNotEmpty())
        assertFalse(LocalSongSupport.hasSameLocalSource(dead, scanned, includeMetadataFallback = true))
    }

    @Test
    fun `import repairs a dead entry matched by original file name and duration`() {
        val dead = deadSafSong()
        val scanned = scannedSong()

        val repaired = LocalSongSupport.repairTrashedLocalEntries(
            existingSongs = listOf(dead),
            scannedSongs = listOf(scanned)
        ).single()

        assertEquals(scanned.mediaUri, repaired.mediaUri)
        assertEquals("Song.mp3", repaired.localFileName)
        assertEquals(scanned.localFilePath, repaired.localFilePath)
        assertFalse(LocalSongSupport.isTrashedLocalSong(repaired))
        // 成员时间与用户字段保留, 修复后通过正常去重挡住重复添加
        assertEquals(dead.addedAt, repaired.addedAt)
        assertEquals(dead.membershipAddedAtMs, repaired.membershipAddedAtMs)
        assertEquals(dead.customName, repaired.customName)
        assertTrue(LocalSongSupport.hasSameLocalSource(repaired, scanned))
    }

    @Test
    fun `import repairs a dead entry matched only by audio id`() {
        val dead = deadSafSong().copy(
            name = "Renamed",
            artist = "Someone",
            durationMs = 2_000,
            audioId = "shared-audio"
        )
        val scanned = scannedSong().copy(
            name = "Other",
            artist = "Else",
            localFileName = "Different.mp3",
            localFilePath = "/storage/emulated/0/Music/Different.mp3",
            mediaUri = "/storage/emulated/0/Music/Different.mp3",
            durationMs = 3_000,
            audioId = "shared-audio"
        )

        val repaired = LocalSongSupport.repairTrashedLocalSong(dead, scanned)

        assertEquals(scanned.mediaUri, repaired?.mediaUri)
        assertEquals("Different.mp3", repaired?.localFileName)
    }

    @Test
    fun `unmatched dead entries stay untouched and real entries are never repaired`() {
        val dead = deadSafSong()
        val unrelated = scannedSong().copy(
            name = "Other",
            artist = "Else",
            localFileName = "Other.mp3",
            localFilePath = "/storage/emulated/0/Music/Other.mp3",
            mediaUri = "/storage/emulated/0/Music/Other.mp3",
            durationMs = 9_999,
            audioId = "other-audio"
        )

        assertNull(LocalSongSupport.repairTrashedLocalSong(dead, unrelated))
        assertEquals(
            listOf(dead),
            LocalSongSupport.repairTrashedLocalEntries(listOf(dead), listOf(unrelated))
        )
        assertNull(LocalSongSupport.repairTrashedLocalSong(scannedSong(), scannedSong()))
        assertNull(LocalSongSupport.repairTrashedLocalSong(dead, dead))
    }

    private fun deadSafSong() = SongItem(
        id = 11,
        name = "Song",
        artist = "Artist",
        album = LocalSongSupport.LOCAL_ALBUM_IDENTITY,
        albumId = 0,
        durationMs = 1_000,
        coverUrl = null,
        mediaUri = "content://com.android.externalstorage.documents/document/" +
            "primary%3AMusic%2F.trashed-1700000000-Song.mp3",
        localFileName = ".trashed-1700000000-Song.mp3",
        localFilePath = "/storage/emulated/0/Music/.trashed-1700000000-Song.mp3",
        channelId = "local",
        audioId = "dead-audio",
        customName = "My Song",
        addedAt = 100,
        membershipAddedAtMs = 200
    )

    private fun scannedSong() = SongItem(
        id = 22,
        name = "Song",
        artist = "Artist",
        album = LocalSongSupport.LOCAL_ALBUM_IDENTITY,
        albumId = 0,
        durationMs = 1_000,
        coverUrl = null,
        mediaUri = "content://com.android.externalstorage.documents/document/primary%3AMusic%2FSong.mp3",
        localFileName = "Song.mp3",
        localFilePath = "/storage/emulated/0/Music/Song.mp3",
        channelId = "local",
        audioId = "scanned-audio",
        addedAt = 300,
        membershipAddedAtMs = 400
    )
}
