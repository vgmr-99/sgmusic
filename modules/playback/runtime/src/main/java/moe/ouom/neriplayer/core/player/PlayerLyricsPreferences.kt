package moe.ouom.neriplayer.core.player

import moe.ouom.neriplayer.data.model.settings.lyrics.LyricProviderOrder

/**
 * 歌词相关的运行时开关。
 *
 * 单独成文件，避免 PlayerManager 继续膨胀。
 */
internal object PlayerLyricsPreferences {
    /**
     * 跨歌词源合并：逐字歌词优先，其余行用其它源补齐。
     *
     * 默认关闭以保持原有单源行为不变。
     */
    @Volatile
    var mergeLyricsAcrossSources: Boolean = false

    /**
     * 用户配置的歌词提供方顺序与启停。默认与历史行为一致，
     * 由设置流在启动后同步进来，变化时清空歌词缓存。
     */
    @Volatile
    var lyricProviderOrder: LyricProviderOrder = LyricProviderOrder.DEFAULT
}
