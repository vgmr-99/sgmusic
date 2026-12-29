package moe.ouom.neriplayer.data.model.settings.home

import java.util.Locale

/**
 * 首页样式。
 *
 * - Hero：主视觉，「继续播放」置顶且单卡全宽 16:9 大封面横滑
 * - CompactGrid：紧凑网格，默认样式，与历史首页布局一致
 * - BigCards：大卡片，网格最小格与间距放大，单列大图浏览
 */
enum class HomeStyle(val storageValue: String) {
    Hero("hero"),
    CompactGrid("compact_grid"),
    BigCards("big_cards");

    companion object {
        const val DEFAULT_STORAGE_VALUE = "compact_grid"

        fun fromStorage(value: String?): HomeStyle =
            entries.firstOrNull { it.storageValue == value?.trim()?.lowercase(Locale.ROOT) }
                ?: CompactGrid
    }
}
