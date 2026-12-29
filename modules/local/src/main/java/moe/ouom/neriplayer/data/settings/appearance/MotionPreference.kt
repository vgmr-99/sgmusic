package moe.ouom.neriplayer.data.settings.appearance

import kotlin.math.roundToInt
import moe.ouom.neriplayer.data.model.settings.appearance.NeriMotionPreset

const val DEFAULT_UI_MOTION_SPEED = 1.0f
const val MIN_UI_MOTION_SPEED = 0.5f
const val MAX_UI_MOTION_SPEED = 2.0f
const val UI_MOTION_SPEED_STEP = 0.1f
const val DEFAULT_UI_MOTION_PRESET = NeriMotionPreset.DEFAULT_STORAGE_VALUE

/** 动效速度归一化：非有限值回默认，钳制 0.5–2.0 并吸附到 0.1 档位。 */
object UiMotionSpeedPreference {
    fun normalize(speed: Float): Float {
        if (!speed.isFinite()) return DEFAULT_UI_MOTION_SPEED
        val clamped = speed.coerceIn(MIN_UI_MOTION_SPEED, MAX_UI_MOTION_SPEED)
        val steps = (clamped / UI_MOTION_SPEED_STEP).roundToInt()
        return (steps * UI_MOTION_SPEED_STEP).coerceIn(MIN_UI_MOTION_SPEED, MAX_UI_MOTION_SPEED)
    }
}

/** 动效风格归一化：未知存储值回落到均衡预设。 */
object UiMotionPresetPreference {
    fun normalize(value: String): String = NeriMotionPreset.fromStorage(value).storageValue
}
