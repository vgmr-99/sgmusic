package moe.ouom.neriplayer.data.local.audioimport

import android.net.Uri
import moe.ouom.neriplayer.data.local.media.source.CrashLogCleanup
import moe.ouom.neriplayer.data.local.media.source.LocalMediaCoverAccess
import moe.ouom.neriplayer.data.local.media.source.LocalMediaDownloadAccess
import moe.ouom.neriplayer.data.local.media.source.LocalMediaHostAccess
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.local.LocalAudioImportResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.mock

class LocalAudioImportTrashedDocumentTest {
    private val documentUri: Uri = mock(Uri::class.java)

    @Before
    fun bindMediaHost() {
        val downloads = mock(LocalMediaDownloadAccess::class.java)
        doReturn(emptyList<String>()).`when`(downloads).candidateFileNameTemplates(null)
        LocalMediaHostAccess.bind(downloads, mock(LocalMediaCoverAccess::class.java), CrashLogCleanup { false })
    }

    @Test
    fun `trashed audio documents are never scan candidates`() {
        val trashed = child(mimeType = "audio/mpeg", displayName = ".trashed-1700000000-Song.mp3")
        val real = child(mimeType = "audio/mpeg", displayName = "Song.mp3")

        assertFalse(isAudioDocumentChild(trashed))
        assertFalse(with(LocalAudioImportManager) { trashed.isSupportedAudioDocument() })
        assertTrue(isAudioDocumentChild(real))
        assertTrue(with(LocalAudioImportManager) { real.isSupportedAudioDocument() })
    }

    @Test
    fun `trashed sidecars are never indexed`() {
        assertFalse(LocalAudioImportManager.isLocalSidecarIndexCandidate(".trashed-1700000000-Song.lrc"))
        assertFalse(LocalAudioImportManager.isLocalSidecarIndexCandidate(".trashed-1700000000-cover.jpg"))
        assertTrue(LocalAudioImportManager.isLocalSidecarIndexCandidate("Song.lrc"))
    }

    @Test
    fun `media store rows are trashed by flag or by renamed display name`() {
        assertTrue(isTrashedMediaStoreRow("Song.mp3", isTrashedFlag = 1))
        assertTrue(isTrashedMediaStoreRow(".trashed-1700000000-Song.mp3", isTrashedFlag = 0))
        assertTrue(isTrashedMediaStoreRow(".trashed-1700000000-Song.mp3", isTrashedFlag = null))
        assertFalse(isTrashedMediaStoreRow("Song.mp3", isTrashedFlag = 0))
        assertFalse(isTrashedMediaStoreRow("Song.mp3", isTrashedFlag = null))
        assertFalse(isTrashedMediaStoreRow(null, isTrashedFlag = null))
    }

    @Test
    fun `folder scan merge drops trashed songs from both scan paths`() {
        val trashedSaf = song(
            id = 1,
            localFileName = ".trashed-1700000000-Song.mp3",
            mediaUri = "content://com.android.externalstorage.documents/document/" +
                "primary%3AMusic%2F.trashed-1700000000-Song.mp3"
        )
        val trashedMediaStore = song(
            id = 2,
            localFileName = ".trashed-1700000001-Other.mp3",
            mediaUri = "content://media/external/audio/media/42"
        )
        val real = song(
            id = 3,
            localFileName = "Song.mp3",
            mediaUri = "content://com.android.externalstorage.documents/document/primary%3AMusic%2FSong.mp3"
        )

        val merged = LocalAudioImportManager.mergeFolderScanResults(
            mediaStoreResult = result(listOf(trashedMediaStore)),
            safResult = result(listOf(trashedSaf, real))
        )
        val safOnly = LocalAudioImportManager.mergeFolderScanResults(
            mediaStoreResult = null,
            safResult = result(listOf(trashedSaf, real))
        )

        assertEquals(listOf(3L), merged.songs.map(SongItem::id))
        assertEquals(listOf(3L), safOnly.songs.map(SongItem::id))
    }

    private fun child(mimeType: String, displayName: String) =
        QueriedFolderChild(documentUri, displayName, mimeType, isDirectory = false)

    private fun result(songs: List<SongItem>) = LocalAudioImportResult(
        songs = songs,
        failedCount = 0,
        completed = true,
        metadataDeferred = false
    )

    private fun song(id: Long, localFileName: String, mediaUri: String) = SongItem(
        id = id,
        name = "Song",
        artist = "Artist",
        album = "Album",
        albumId = 0,
        durationMs = 1_000,
        coverUrl = null,
        mediaUri = mediaUri,
        localFileName = localFileName,
        channelId = "local",
        audioId = id.toString()
    )
}
