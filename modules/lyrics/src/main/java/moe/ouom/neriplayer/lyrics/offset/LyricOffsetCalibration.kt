package moe.ouom.neriplayer.lyrics.offset

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * 歌词偏移自动校准（点按采样）。
 *
 * 用户在某一行真正开唱的瞬间点按，采样记录当时的播放位置与该行时间戳。
 * 显示约定：位置 + 有效偏移 >= 行时间戳时该行高亮，所以单次采样的修正量为
 * 行时间戳 - (点按位置 + 当前有效偏移)。多次采样取中位数并剔除离群点，
 * 结果按 50ms 对齐、夹在手动偏移的合法范围内，再叠加到当前每首歌的用户偏移上。
 * 采样只在内存中保留，校准结果经既有每首歌偏移通道持久化。
 */
data class LyricCalibrationSample(
    val tapPositionMs: Long,
    val lineStartMs: Long
)

const val MIN_LYRIC_CALIBRATION_SAMPLES = 3
const val MAX_LYRIC_CALIBRATION_DELTA_MS = 3000L
const val LYRIC_CALIBRATION_OUTLIER_MS = 750L

/** 点按时与当前显示位置最接近的行首；相距过远视为点错行，返回 null 不采样。 */
fun nearestCalibrationLineStartMs(
    lineStartsMs: List<Long>,
    tapPositionMs: Long,
    effectiveOffsetMs: Long
): Long? {
    val displayedPositionMs = saturatingAddLyricOffsetMs(tapPositionMs, effectiveOffsetMs)
    val nearest = lineStartsMs.minByOrNull { abs(it - displayedPositionMs) } ?: return null
    return nearest.takeIf { abs(it - displayedPositionMs) <= MAX_LYRIC_CALIBRATION_DELTA_MS }
}

/**
 * 由采样估计新的每首歌用户偏移；有效采样不足 [MIN_LYRIC_CALIBRATION_SAMPLES] 时返回 null，
 * 调用方应继续采样而不是应用不可靠的结果。
 */
fun estimateCalibratedUserLyricOffsetMs(
    samples: List<LyricCalibrationSample>,
    currentUserOffsetMs: Long,
    currentEffectiveOffsetMs: Long
): Long? {
    val deltas = samples
        .map { it.lineStartMs - saturatingAddLyricOffsetMs(it.tapPositionMs, currentEffectiveOffsetMs) }
        .filter { abs(it) <= MAX_LYRIC_CALIBRATION_DELTA_MS }
    if (deltas.size < MIN_LYRIC_CALIBRATION_SAMPLES) return null
    val median = medianOf(deltas)
    val inliers = deltas.filter { abs(it - median) <= LYRIC_CALIBRATION_OUTLIER_MS }
    val correction = if (inliers.size >= MIN_LYRIC_CALIBRATION_SAMPLES) medianOf(inliers) else median
    val snapped = (correction.toDouble() / LYRIC_DEFAULT_OFFSET_STEP_MS).roundToLong() *
        LYRIC_DEFAULT_OFFSET_STEP_MS
    return saturatingAddLyricOffsetMs(currentUserOffsetMs, snapped)
        .coerceIn(MIN_LYRIC_DEFAULT_OFFSET_MS, MAX_LYRIC_DEFAULT_OFFSET_MS)
}

private fun medianOf(values: List<Long>): Long {
    val sorted = values.sorted()
    val middle = sorted.size / 2
    return if (sorted.size % 2 == 1) {
        sorted[middle]
    } else {
        // 偶数个取中间两数均值，避免溢出先各除以二再补余数
        sorted[middle - 1] / 2 + sorted[middle] / 2 +
            (sorted[middle - 1] % 2 + sorted[middle] % 2) / 2
    }
}
