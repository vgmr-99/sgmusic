package com.mocharealm.accompanist.lyrics.ui.composable.lyrics

import com.mocharealm.accompanist.lyrics.core.model.karaoke.KaraokeSyllable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KaraokeCharEmphasisTest {

    @Test
    fun `char emphasis rise starts at zero overshoots once and settles at one`() {
        assertEquals(0f, charEmphasisRise(0f), 0f)
        assertEquals(0f, charEmphasisRise(-50f), 0f)

        val peak = (1..400).maxOf { charEmphasisRise(it.toFloat()) }
        // 阻尼比 0.55 的阶跃响应过冲约 12.6%
        assertTrue("峰值应略高于 1，实际 $peak", peak in 1.05f..1.2f)

        assertEquals(1f, charEmphasisRise(1500f), 0.01f)
        assertTrue(charEmphasisRise(60f) in 0.2f..0.9f)
    }

    @Test
    fun `char emphasis is zero before start rises while sung and falls back after end`() {
        val fall = 320
        assertEquals(0f, resolveCharEmphasis(999, 1000, 1500, fall), 0f)
        assertEquals(0f, resolveCharEmphasis(1000, 1000, 1500, fall), 0f)

        val whileSung = resolveCharEmphasis(1200, 1000, 1500, fall)
        assertTrue("演唱中应已起跳，实际 $whileSung", whileSung > 0.5f)

        val atEnd = resolveCharEmphasis(1500, 1000, 1500, fall)
        val afterEnd = resolveCharEmphasis(1600, 1000, 1500, fall)
        val later = resolveCharEmphasis(1800, 1000, 1500, fall)
        assertTrue(afterEnd < atEnd)
        assertTrue(later < afterEnd)
        assertEquals(0f, resolveCharEmphasis(1500 + fall, 1000, 1500, fall), 0f)
        assertEquals(0f, resolveCharEmphasis(5000, 1000, 1500, fall), 0f)
    }

    @Test
    fun `char emphasis stays continuous when the sung window is shorter than the rise`() {
        val fall = 320
        val shortWindowEnd = resolveCharEmphasis(120, 100, 120, fall)
        val justAfterEnd = resolveCharEmphasis(121, 100, 120, fall)
        assertEquals(shortWindowEnd, justAfterEnd, 0.02f)
        assertTrue(shortWindowEnd > 0f)
    }

    @Test
    fun `char windows split the syllable evenly and never collapse`() {
        assertEquals(1000 to 1500, resolveCharWindowBounds(1000, 1500, 1, 0))
        assertEquals(1000 to 1250, resolveCharWindowBounds(1000, 1500, 2, 0))
        assertEquals(1250 to 1500, resolveCharWindowBounds(1000, 1500, 2, 1))

        // 零时值音节：每个字至少 40ms
        val (start, end) = resolveCharWindowBounds(1000, 1000, 2, 1)
        assertEquals(1040, start)
        assertEquals(1080, end)

        // 窗口不小于 40ms，结束时间不会早于开始时间
        val (fastStart, fastEnd) = resolveCharWindowBounds(1000, 1020, 4, 3)
        assertTrue(fastEnd > fastStart)
        assertTrue(fastStart >= 1000)
    }

    @Test
    fun `syllable is emphasizing only between its start and the end of the fall back`() {
        val syllable = KaraokeSyllable(content = "你", start = 1000, end = 1500)
        assertFalse(isSyllableEmphasizing(syllable, 1000, 320))
        assertTrue(isSyllableEmphasizing(syllable, 1001, 320))
        assertTrue(isSyllableEmphasizing(syllable, 1500, 320))
        assertTrue(isSyllableEmphasizing(syllable, 1819, 320))
        assertFalse(isSyllableEmphasizing(syllable, 1820, 320))

        val zeroLength = KaraokeSyllable(content = "好", start = 1000, end = 1000)
        assertTrue(isSyllableEmphasizing(zeroLength, 1010, 320))
        assertFalse(isSyllableEmphasizing(zeroLength, 1000, 320))
        assertFalse(isSyllableEmphasizing(zeroLength, 1400, 320))
    }

    @Test
    fun `per char emphasis only applies to text that can be split safely`() {
        assertTrue("你好".canSplitIntoChars())
        assertTrue("Hello".canSplitIntoChars())
        assertTrue("，。".canSplitIntoChars())
        assertFalse("".canSplitIntoChars())
        assertFalse("مرحبا".canSplitIntoChars())
        assertFalse("नमस्ते".canSplitIntoChars())
        assertFalse("🙂".canSplitIntoChars())

        assertTrue("你好".hasEmphasizableChar())
        assertTrue("好，".hasEmphasizableChar())
        assertFalse("，".hasEmphasizableChar())
        assertFalse("  ".hasEmphasizableChar())
    }
}
