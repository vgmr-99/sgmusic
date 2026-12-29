package moe.ouom.neriplayer.core.player.metadata

import kotlinx.coroutines.test.runTest
import moe.ouom.neriplayer.data.model.lyrics.matching.EditableLyricMatchCandidate
import moe.ouom.neriplayer.data.model.lyrics.matching.EditableLyricMatchConfidence
import moe.ouom.neriplayer.data.model.lyrics.matching.EditableLyricMatchRequest
import moe.ouom.neriplayer.data.model.lyrics.matching.EditableLyricMatchSource
import moe.ouom.neriplayer.data.model.lyrics.matching.RankedEditableLyricMatch
import moe.ouom.neriplayer.data.model.settings.lyrics.LyricProviderOrder
import moe.ouom.neriplayer.data.model.settings.lyrics.LyricSourcePreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LyricProviderResolutionTest {

    @Test
    fun `chain falls through misses in configured order and stops at first hit`() = runTest {
        val order = LyricProviderOrder.DEFAULT
            .moved(LyricSourcePreference.QqMusic, -2)
            .withEnabled(LyricSourcePreference.CloudMusic, false)
        val chain = order.preferredChain(LyricSourcePreference.QqMusic)
        val visited = mutableListOf<LyricSourcePreference>()
        val result = firstLyricProviderResult(chain) { source ->
            visited += source
            if (source == LyricSourcePreference.LrcLib) "lrclib-lyrics" else null
        }
        assertEquals("lrclib-lyrics", result)
        assertEquals(
            listOf(
                LyricSourcePreference.QqMusic,
                LyricSourcePreference.Kugou,
                LyricSourcePreference.LrcLib
            ),
            visited
        )
    }

    @Test
    fun `chain returns null when every enabled provider misses`() = runTest {
        val visited = mutableListOf<LyricSourcePreference>()
        val result = firstLyricProviderResult(
            LyricProviderOrder.DEFAULT.preferredChain(LyricSourcePreference.Kugou)
        ) { source ->
            visited += source
            null
        }
        assertNull(result)
        assertEquals(listOf(LyricSourcePreference.Kugou), visited)
    }

    @Test
    fun `external matching follows user order and skips disabled providers`() = runTest {
        val order = LyricProviderOrder.DEFAULT
            .moved(LyricSourcePreference.LrcLib, -3)
            .withEnabled(LyricSourcePreference.Kugou, false)
        val sourceOrder = order.externalMatchSources()
        val visited = mutableListOf<EditableLyricMatchSource>()
        val selected = PlayerLyricsProvider.loadFirstUsableAutomaticExternalLyrics(
            request = EditableLyricMatchRequest(
                keyword = "Signal Artist One",
                trackName = "Signal",
                artistName = "Artist One",
                durationMs = 240_000L,
                sources = sourceOrder.toSet()
            ),
            expectedDurationMs = 240_000L,
            expectedTitle = "Signal",
            expectedArtist = "Artist One",
            sourceOrder = sourceOrder
        ) { source ->
            visited += source
            if (source == EditableLyricMatchSource.QQ_MUSIC) {
                listOf(rankedCandidate(source, "[00:01.00]QQ original"))
            } else {
                emptyList()
            }
        }
        assertEquals(EditableLyricMatchSource.QQ_MUSIC, selected?.source)
        assertEquals(
            listOf(
                EditableLyricMatchSource.LRCLIB,
                EditableLyricMatchSource.CLOUD_MUSIC,
                EditableLyricMatchSource.QQ_MUSIC
            ),
            visited
        )
    }

    private fun rankedCandidate(
        source: EditableLyricMatchSource,
        lyrics: String
    ): RankedEditableLyricMatch = RankedEditableLyricMatch(
        candidate = EditableLyricMatchCandidate(
            id = source.name.lowercase(),
            source = source,
            title = "Signal",
            artist = "Artist One",
            durationMs = 240_000L,
            lyrics = lyrics
        ),
        score = 120,
        durationDeltaMs = 0L,
        confidence = EditableLyricMatchConfidence.HIGH
    )
}
