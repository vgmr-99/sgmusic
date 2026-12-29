package moe.ouom.neriplayer.ui.theme

import kotlin.math.roundToInt
import moe.ouom.neriplayer.data.model.settings.appearance.NeriMotionPreset

/**
 * Mochy 移植阶段 1：动效地基。
 *
 * 借鉴 Mochy-Music 的 MotionGroup 思路（按场景分组、时长 + 弹跳参数化），
 * 数值按拾光感知底线重写：常规过渡 300–460ms、弹跳克制。
 * 设置开关/速度/风格由 NeriMotion 读取本文件的缩放纯逻辑统一生效。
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
        motionEnabled: Boolean = true,
        preset: NeriMotionPreset = NeriMotionPreset.Balanced
    ): Int = scaledDurationMillis(group.durationMillis, speed, motionEnabled, preset)

    /** 任意时长按速度与风格缩放：时长倍率 = 风格时长倍率 / 速度。 */
    fun scaledDurationMillis(
        durationMillis: Int,
        speed: Float = DefaultSpeed,
        motionEnabled: Boolean = true,
        preset: NeriMotionPreset = NeriMotionPreset.Balanced
    ): Int {
        if (!motionEnabled) return 0
        val scaled = (durationMillis * preset.durationScale / clampSpeed(speed)).roundToInt()
        return scaled.coerceAtLeast(1)
    }

    /** 弹簧刚度与时长平方成反比：速度翻倍刚度变 4 倍，风格拉长时长则刚度按平方减小。 */
    fun scaledStiffness(
        stiffness: Float,
        speed: Float = DefaultSpeed,
        preset: NeriMotionPreset = NeriMotionPreset.Balanced
    ): Float {
        val clamped = clampSpeed(speed)
        return stiffness * clamped * clamped / (preset.durationScale * preset.durationScale)
    }

    /** 回弹量 = 1 - 阻尼比，按风格缩放后换回阻尼比；临界阻尼（1）保持不变。 */
    fun scaledDamping(
        dampingRatio: Float,
        preset: NeriMotionPreset = NeriMotionPreset.Balanced
    ): Float {
        val bounce = (1f - dampingRatio.coerceIn(0f, 1f)) * preset.bounceScale
        return (1f - bounce).coerceIn(0.05f, 1f)
    }

    fun scaledBounce(
        bounce: Double,
        preset: NeriMotionPreset = NeriMotionPreset.Balanced
    ): Double = bounce * preset.bounceScale

    fun pressTargetScale(pressed: Boolean, motionEnabled: Boolean = true): Float =
        if (pressed && motionEnabled) PressedScale else RestScale
}
