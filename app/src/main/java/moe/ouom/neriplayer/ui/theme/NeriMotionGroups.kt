package moe.ouom.neriplayer.ui.theme

import kotlin.math.roundToInt

/**
 * Mochy 移植阶段 1：动效地基。
 *
 * 借鉴 Mochy-Music 的 MotionGroup 思路（按场景分组、时长 + 弹跳参数化），
 * 数值按拾光感知底线重写：常规过渡 300–460ms、弹跳克制。
 * 本文件只提供纯逻辑，设置开关/速度与各调用点接线在后续提交完成。
 */
enum class NeriMotionGroup(
    val durationMillis: Int,
    val bounce: Double
) {
    Sheets(420, 0.08),
    Player(460, 0.10),
    Pages(400, 0.05),
    Bars(380, 0.04),
    Tabs(400, 0.06),
    Taps(300, 0.12),
    Fades(350, 0.0)
}

object NeriMotionScale {
    const val MinSpeed = 0.5f
    const val MaxSpeed = 2.0f
    const val DefaultSpeed = 1.0f

    /** 按压目标缩放：与静止态差 8%，满足一眼可感知且不改布局边界（只走 graphicsLayer）。 */
    const val PressedScale = 0.92f
    const val RestScale = 1.0f

    fun clampSpeed(speed: Float): Float =
        if (speed.isFinite()) speed.coerceIn(MinSpeed, MaxSpeed) else DefaultSpeed

    /**
     * 分组时长按用户速度缩放：速度越快时长越短。
     * 动效关闭时返回 0，调用方应直接落到终态。
     */
    fun scaledDurationMillis(
        group: NeriMotionGroup,
        speed: Float = DefaultSpeed,
        motionEnabled: Boolean = true
    ): Int {
        if (!motionEnabled) return 0
        val scaled = (group.durationMillis / clampSpeed(speed)).roundToInt()
        return scaled.coerceAtLeast(1)
    }

    fun pressTargetScale(pressed: Boolean, motionEnabled: Boolean = true): Float =
        if (pressed && motionEnabled) PressedScale else RestScale
}
