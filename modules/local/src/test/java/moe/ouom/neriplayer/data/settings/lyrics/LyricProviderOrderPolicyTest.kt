package moe.ouom.neriplayer.data.settings.lyrics

import moe.ouom.neriplayer.data.model.settings.lyrics.DEFAULT_LYRIC_PROVIDER_ORDER
import moe.ouom.neriplayer.data.model.settings.lyrics.LyricProviderOrder
import moe.ouom.neriplayer.data.model.settings.lyrics.LyricSourcePreference
import org.junit.Assert.assertEquals
import org.junit.Test

class LyricProviderOrderPolicyTest {

    @Test
    fun `default storage value decodes to default order and encodes back`() {
        assertEquals(
            LyricProviderOrder.DEFAULT,
            LyricProviderOrderPolicy.decode(DEFAULT_LYRIC_PROVIDER_ORDER)
        )
        assertEquals(
            DEFAULT_LYRIC_PROVIDER_ORDER,
            LyricProviderOrderPolicy.encode(LyricProviderOrder.DEFAULT)
        )
        assertEquals(
            DEFAULT_LYRIC_PROVIDER_ORDER,
            LyricProviderOrderPolicy.normalize(DEFAULT_LYRIC_PROVIDER_ORDER)
        )
    }

    @Test
    fun `custom order and toggles round trip through storage`() {
        val custom = LyricProviderOrder.DEFAULT
            .moved(LyricSourcePreference.AmllTtml, -4)
            .moved(LyricSourcePreference.QqMusic, -1)
            .withEnabled(LyricSourcePreference.CloudMusic, false)
            .withEnabled(LyricSourcePreference.LrcLib, false)
        val encoded = LyricProviderOrderPolicy.encode(custom)
        assertEquals(custom, LyricProviderOrderPolicy.decode(encoded))
        assertEquals(encoded, LyricProviderOrderPolicy.normalize(encoded))
    }

    @Test
    fun `blank and unknown values fall back to default`() {
        listOf(null, "", "  ", "future_source:1", "automatic:1").forEach { value ->
            assertEquals(value, LyricProviderOrder.DEFAULT, LyricProviderOrderPolicy.decode(value))
        }
    }

    @Test
    fun `partial legacy values keep stored choices and append missing enabled`() {
        val decoded = LyricProviderOrderPolicy.decode("qq:0,kugou")
        assertEquals(
            listOf(
                LyricSourcePreference.QqMusic,
                LyricSourcePreference.Kugou,
                LyricSourcePreference.CloudMusic,
                LyricSourcePreference.LrcLib,
                LyricSourcePreference.AmllTtml
            ),
            decoded.entries.map { it.source }
        )
        assertEquals(false, decoded.isEnabled(LyricSourcePreference.QqMusic))
        assertEquals(true, decoded.isEnabled(LyricSourcePreference.Kugou))
        assertEquals(
            "qq_music:0,kugou:1,cloud_music:1,lrclib:1,amll_ttml:1",
            LyricProviderOrderPolicy.normalize("qq:0,kugou")
        )
    }

    @Test
    fun `duplicates and malformed toggles are dropped`() {
        val decoded = LyricProviderOrderPolicy.decode("kugou:maybe,kugou:0,kugou:1")
        assertEquals(false, decoded.isEnabled(LyricSourcePreference.Kugou))
        assertEquals(
            LyricSourcePreference.Kugou,
            decoded.entries.first().source
        )
    }
}
