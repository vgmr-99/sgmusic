package moe.ouom.neriplayer.ui.screen.nowplaying.ipod

import kotlin.math.atan2

/**
 * iPod 点击转盘的纯逻辑：环形拖动的角度差换算成列表步进。
 * 顺时针为正（向下滚动），每 [CLICK_WHEEL_DEGREES_PER_STEP] 度移动一项，
 * 余数保留在累加器里，慢速小角度拖动也不会丢步。
 */
const val CLICK_WHEEL_DEGREES_PER_STEP = 24f

/** 归一化到 (-180, 180] 的角度差，跨越 ±180° 边界时不跳变。 */
internal fun clickWheelAngleDeltaDegrees(previousDegrees: Float, currentDegrees: Float): Float {
    var delta = (currentDegrees - previousDegrees) % 360f
    if (delta > 180f) delta -= 360f
    if (delta <= -180f) delta += 360f
    return delta
}

/** 以转盘中心为原点的角度（度），正右为 0、顺时针为正，与屏幕坐标一致。 */
internal fun clickWheelAngleDegrees(x: Float, y: Float, centerX: Float, centerY: Float): Float =
    Math.toDegrees(atan2((y - centerY).toDouble(), (x - centerX).toDouble())).toFloat()

internal class ClickWheelAccumulator(
    private val degreesPerStep: Float = CLICK_WHEEL_DEGREES_PER_STEP
) {
    private var remainderDegrees = 0f

    /** 累加一次角度差，返回本次应移动的步数（可为负）。 */
    fun accumulate(deltaDegrees: Float): Int {
        remainderDegrees += deltaDegrees
        val steps = (remainderDegrees / degreesPerStep).toInt()
        remainderDegrees -= steps * degreesPerStep
        return steps
    }

    fun reset() {
        remainderDegrees = 0f
    }
}

/** 选中项移动：夹在列表范围内不回绕，与经典点击转盘一致；空列表返回 -1。 */
internal fun moveClickWheelSelection(currentIndex: Int, steps: Int, itemCount: Int): Int {
    if (itemCount <= 0) return -1
    return (currentIndex + steps).coerceIn(0, itemCount - 1)
}

/** 初始选中：当前播放项优先，越界时夹回范围内，空列表返回 -1。 */
internal fun initialClickWheelSelection(currentDisplayIndex: Int, itemCount: Int): Int =
    if (itemCount <= 0) -1 else currentDisplayIndex.coerceIn(0, itemCount - 1)
