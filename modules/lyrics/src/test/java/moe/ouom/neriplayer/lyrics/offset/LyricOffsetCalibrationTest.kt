package moe.ouom.neriplayer.lyrics.offset

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LyricOffsetCalibrationTest {

    @Test
    fun `nearest line is chosen around displayed position and far taps are rejected`() {
        val lines = listOf(1_000L, 5_000L, 9_000L)
        // 有效偏移 1000：播放位置 3900 时显示位置 4900，最接近 5000
        assertEquals(5_000L, nearestCalibrationLineStartMs(lines, 3_900L, 1_000L))
        assertEquals(1_000L, nearestCalibrationLineStartMs(lines, 0L, 1_000L))
        assertNull(nearestCalibrationLineStartMs(lines, 20_000L, 1_000L))
        assertNull(nearestCalibrationLineStartMs(emptyList(), 0L, 0L))
    }

    @Test
    fun `late lyrics produce a positive correction snapped to the step`() {
        // 每行都在显示前 320ms 就开唱：修正 +320，对齐到 +300
        val samples = listOf(
            LyricCalibrationSample(tapPositionMs = 4_680L, lineStartMs = 6_000L),
            LyricCalibrationSample(tapPositionMs = 8_660L, lineStartMs = 10_000L),
            LyricCalibrationSample(tapPositionMs = 12_700L, lineStartMs = 14_000L)
        )
        assertEquals(
            300L,
            estimateCalibratedUserLyricOffsetMs(samples, currentUserOffsetMs = 0L, currentEffectiveOffsetMs = 1_000L)
        )
    }

    @Test
    fun `early lyrics produce a negative correction on top of the saved offset`() {
        val samples = listOf(
            LyricCalibrationSample(tapPositionMs = 5_400L, lineStartMs = 6_000L),
            LyricCalibrationSample(tapPositionMs = 9_420L, lineStartMs = 10_000L),
            LyricCalibrationSample(tapPositionMs = 13_380L, lineStartMs = 14_000L)
        )
        // 修正约 -400，叠加已有 +100 后为 -300
        assertEquals(
            -300L,
            estimateCalibratedUserLyricOffsetMs(samples, currentUserOffsetMs = 100L, currentEffectiveOffsetMs = 1_000L)
        )
    }

    @Test
    fun `outlier taps do not move the median estimate`() {
        val samples = listOf(
            LyricCalibrationSample(tapPositionMs = 4_700L, lineStartMs = 6_000L),
            LyricCalibrationSample(tapPositionMs = 8_700L, lineStartMs = 10_000L),
            LyricCalibrationSample(tapPositionMs = 12_700L, lineStartMs = 14_000L),
            // 点错一行：修正量 -1700，应被剔除
            LyricCalibrationSample(tapPositionMs = 19_700L, lineStartMs = 19_000L)
        )
        assertEquals(
            300L,
            estimateCalibratedUserLyricOffsetMs(samples, currentUserOffsetMs = 0L, currentEffectiveOffsetMs = 1_000L)
        )
    }

    @Test
    fun `too few or implausible samples yield no estimate`() {
        assertNull(
            estimateCalibratedUserLyricOffsetMs(
                listOf(LyricCalibrationSample(0L, 1_000L), LyricCalibrationSample(4_000L, 5_000L)),
                currentUserOffsetMs = 0L,
                currentEffectiveOffsetMs = 1_000L
            )
        )
        val implausible = List(3) { LyricCalibrationSample(tapPositionMs = 0L, lineStartMs = 60_000L) }
        assertNull(
            estimateCalibratedUserLyricOffsetMs(implausible, currentUserOffsetMs = 0L, currentEffectiveOffsetMs = 0L)
        )
    }

    @Test
    fun `estimate is clamped to the manual offset range`() {
        val samples = List(3) { index ->
            LyricCalibrationSample(tapPositionMs = index * 4_000L, lineStartMs = index * 4_000L + 2_900L)
        }
        assertEquals(
            MAX_LYRIC_DEFAULT_OFFSET_MS,
            estimateCalibratedUserLyricOffsetMs(samples, currentUserOffsetMs = 4_000L, currentEffectiveOffsetMs = 0L)
        )
        val negative = List(3) { index ->
            LyricCalibrationSample(tapPositionMs = index * 4_000L + 2_900L, lineStartMs = index * 4_000L)
        }
        assertEquals(
            MIN_LYRIC_DEFAULT_OFFSET_MS,
            estimateCalibratedUserLyricOffsetMs(negative, currentUserOffsetMs = -4_000L, currentEffectiveOffsetMs = 0L)
        )
    }

    @Test
    fun `even sample counts average the middle pair`() {
        val samples = listOf(
            LyricCalibrationSample(tapPositionMs = 4_800L, lineStartMs = 6_000L),
            LyricCalibrationSample(tapPositionMs = 8_700L, lineStartMs = 10_000L),
            LyricCalibrationSample(tapPositionMs = 12_600L, lineStartMs = 14_000L),
            LyricCalibrationSample(tapPositionMs = 16_500L, lineStartMs = 18_000L)
        )
        // 修正量 200/300/400/500，中位数 350 已对齐
        assertEquals(
            350L,
            estimateCalibratedUserLyricOffsetMs(samples, currentUserOffsetMs = 0L, currentEffectiveOffsetMs = 1_000L)
        )
    }
}
