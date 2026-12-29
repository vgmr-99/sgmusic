package moe.ouom.neriplayer.core.player.policy.crossmix

import kotlin.math.cos
import kotlin.math.sin

/**
 * Crossmix DJ 过渡的纯逻辑（批次 C2）：与已有的单播放器淡入淡出不同，
 * Crossmix 在当前曲结束前 [overlapMs] 用副播放器提前起下一首，
 * 两首歌真实重叠播放并按等功率曲线交叉增益。
 */
object CrossmixPolicy {
    const val MIN_OVERLAP_MS: Long = 2_000L
    const val MAX_OVERLAP_MS: Long = 12_000L
    const val DEFAULT_OVERLAP_MS: Long = 6_000L

    /** 短于此的曲目不做重叠（片头/提示音/播客片段重叠只会糊成一团）。 */
    const val MIN_TRACK_DURATION_MS: Long = 60_000L

    fun normalizeOverlapMs(rawMs: Long): Long =
        rawMs.coerceIn(MIN_OVERLAP_MS, MAX_OVERLAP_MS)

    /**
     * 是否应在当前进度启动重叠。条件：已启用、时长足够、剩余时间进入重叠窗、
     * 且还没播过头（剩余为负说明已结束，走正常切歌）。
     */
    fun shouldStartOverlap(
        enabled: Boolean,
        positionMs: Long,
        durationMs: Long,
        overlapMs: Long,
        hasNextTrack: Boolean,
        shuffleEnabled: Boolean,
        repeatOne: Boolean
    ): Boolean {
        if (!enabled || !hasNextTrack || shuffleEnabled || repeatOne) return false
        if (durationMs < MIN_TRACK_DURATION_MS) return false
        val overlap = normalizeOverlapMs(overlapMs)
        // 重叠窗不能超过曲目时长的四分之一，避免整首都在混
        if (overlap > durationMs / 4) return false
        val remainingMs = durationMs - positionMs
        return remainingMs in 1..overlap
    }

    /** 等功率交叉增益：progress 0→1 时 outgoing 从 1→0、incoming 从 0→1，总功率恒定。 */
    fun outgoingGain(progress: Float): Float =
        cos(progress.coerceIn(0f, 1f) * HALF_PI).toFloat()

    fun incomingGain(progress: Float): Float =
        sin(progress.coerceIn(0f, 1f) * HALF_PI).toFloat()

    private const val HALF_PI: Double = Math.PI / 2.0
}
