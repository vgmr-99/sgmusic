package moe.ouom.neriplayer.data.model.settings.lyrics

import moe.ouom.neriplayer.data.model.lyrics.matching.EditableLyricMatchSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricProviderOrderTest {

    @Test
    fun `default order matches historical external match order with all enabled`() {
        assertTrue(LyricProviderOrder.DEFAULT.isDefault)
        assertEquals(
            listOf(
                EditableLyricMatchSource.KUGOU,
                EditableLyricMatchSource.CLOUD_MUSIC,
                EditableLyricMatchSource.QQ_MUSIC,
                EditableLyricMatchSource.LRCLIB
            ),
            LyricProviderOrder.DEFAULT.externalMatchSources()
        )
        LyricProviderOrder.PROVIDERS.forEach { source ->
            assertTrue(LyricProviderOrder.DEFAULT.isEnabled(source))
        }
    }

    @Test
    fun `default order keeps single preferred source behavior`() {
        assertEquals(
            listOf(LyricSourcePreference.QqMusic),
            LyricProviderOrder.DEFAULT.preferredChain(LyricSourcePreference.QqMusic)
        )
        assertEquals(
            emptyList<LyricSourcePreference>(),
            LyricProviderOrder.DEFAULT.preferredChain(LyricSourcePreference.Automatic)
        )
    }

    @Test
    fun `reordered chain puts preferred first then remaining enabled in user order`() {
        val order = LyricProviderOrder.DEFAULT
            .moved(LyricSourcePreference.LrcLib, -3)
            .withEnabled(LyricSourcePreference.Kugou, false)
        assertFalse(order.isDefault)
        assertEquals(
            listOf(
                LyricSourcePreference.QqMusic,
                LyricSourcePreference.LrcLib,
                LyricSourcePreference.CloudMusic,
                LyricSourcePreference.AmllTtml
            ),
            order.preferredChain(LyricSourcePreference.QqMusic)
        )
        assertEquals(
            listOf(
                EditableLyricMatchSource.LRCLIB,
                EditableLyricMatchSource.CLOUD_MUSIC,
                EditableLyricMatchSource.QQ_MUSIC
            ),
            order.externalMatchSources()
        )
    }

    @Test
    fun `disabled preferred source is skipped and chain follows user order`() {
        val order = LyricProviderOrder.DEFAULT
            .withEnabled(LyricSourcePreference.Kugou, false)
        assertEquals(
            listOf(
                LyricSourcePreference.CloudMusic,
                LyricSourcePreference.QqMusic,
                LyricSourcePreference.LrcLib,
                LyricSourcePreference.AmllTtml
            ),
            order.preferredChain(LyricSourcePreference.Kugou)
        )
    }

    @Test
    fun `all disabled yields empty chains`() {
        var order = LyricProviderOrder.DEFAULT
        LyricProviderOrder.PROVIDERS.forEach { order = order.withEnabled(it, false) }
        assertEquals(emptyList<LyricSourcePreference>(), order.enabledSources())
        assertEquals(emptyList<EditableLyricMatchSource>(), order.externalMatchSources())
        assertEquals(
            emptyList<LyricSourcePreference>(),
            order.preferredChain(LyricSourcePreference.Kugou)
        )
    }

    @Test
    fun `move at boundaries and unknown source are no-ops`() {
        assertEquals(
            LyricProviderOrder.DEFAULT,
            LyricProviderOrder.DEFAULT.moved(LyricSourcePreference.Kugou, -1)
        )
        assertEquals(
            LyricProviderOrder.DEFAULT,
            LyricProviderOrder.DEFAULT.moved(LyricSourcePreference.AmllTtml, 1)
        )
        assertEquals(
            LyricProviderOrder.DEFAULT,
            LyricProviderOrder.DEFAULT.moved(LyricSourcePreference.Automatic, 1)
        )
    }

    @Test
    fun `normalized drops automatic duplicates and appends missing providers enabled`() {
        val order = LyricProviderOrder.normalized(
            listOf(
                LyricProviderEntry(LyricSourcePreference.Automatic),
                LyricProviderEntry(LyricSourcePreference.QqMusic, enabled = false),
                LyricProviderEntry(LyricSourcePreference.QqMusic)
            )
        )
        assertEquals(
            listOf(
                LyricProviderEntry(LyricSourcePreference.QqMusic, enabled = false),
                LyricProviderEntry(LyricSourcePreference.Kugou),
                LyricProviderEntry(LyricSourcePreference.CloudMusic),
                LyricProviderEntry(LyricSourcePreference.LrcLib),
                LyricProviderEntry(LyricSourcePreference.AmllTtml)
            ),
            order.entries
        )
    }
}
