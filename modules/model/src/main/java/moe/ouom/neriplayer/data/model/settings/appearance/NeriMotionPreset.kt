package moe.ouom.neriplayer.data.model.settings.appearance

import java.util.Locale

/**
 * 界面动效风格预设：同时缩放过渡时长与回弹强度。
 *
 * - Calm：时长拉长 15%、回弹减半，沉稳克制
 * - Balanced：默认参数，不缩放
 * - Expressive：时长缩短 10%、回弹放大 1.5 倍，灵动明显
 */
enum class NeriMotionPreset(
    val storageValue: String,
    val durationScale: Float,
    val bounceScale: Float
) {
    Calm("calm", 1.15f, 0.5f),
    Balanced("balanced", 1.0f, 1.0f),
    Expressive("expressive", 0.9f, 1.5f);

    companion object {
        const val DEFAULT_STORAGE_VALUE = "balanced"

        fun fromStorage(value: String?): NeriMotionPreset =
            entries.firstOrNull { it.storageValue == value?.trim()?.lowercase(Locale.ROOT) }
                ?: Balanced
    }
}
