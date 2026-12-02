package moe.ouom.neriplayer.data.model.settings.appearance

/**
 * 全局过渡 / 交互动画风格（设置页切换、卡片弹出、弹出菜单等 UI 切换）。
 *
 * 参考 Material Motion 与 Material 3 Expressive 的过渡模式，做成可选项让用户
 * 自由选择喜欢的交互方式：
 * - CONTAINER：容器展开（CyShineMusic 式，从被点条目「由内往外」展开成整页）
 * - SHARED_AXIS：共享轴（沿轴滑动 + 淡入，Material Motion Shared Axis）
 * - FADE_THROUGH：淡入淡出（旧内容淡出 → 新内容淡入，Material Motion Fade Through）
 * - EXPRESSIVE：弹性缩放（M3 Expressive 弹簧回弹）
 * - CIRCULAR_REVEAL：圆形揭示（从被点条目的锚点圆形放大展开）
 * - ELEVATION_SCALE：高度缩放（新页面上浮放大，旧页面缩回下层）
 */
enum class SettingsTransitionStyle(val storageValue: String) {
    CONTAINER("container"),
    SHARED_AXIS("shared_axis"),
    FADE_THROUGH("fade_through"),
    EXPRESSIVE("expressive"),
    CIRCULAR_REVEAL("circular_reveal"),
    ELEVATION_SCALE("elevation_scale");

    companion object {
        const val DEFAULT_STORAGE_VALUE = "container"

        fun fromStorage(value: String?): SettingsTransitionStyle =
            entries.firstOrNull { it.storageValue == value } ?: CONTAINER
    }
}
