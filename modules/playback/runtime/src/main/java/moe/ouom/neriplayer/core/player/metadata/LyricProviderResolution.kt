package moe.ouom.neriplayer.core.player.metadata

import moe.ouom.neriplayer.core.player.PlayerLyricsPreferences
import moe.ouom.neriplayer.data.model.settings.lyrics.LyricProviderOrder
import moe.ouom.neriplayer.data.model.settings.lyrics.LyricSourcePreference

/** 当前生效的歌词提供方顺序（设置流同步进来的运行时快照）。 */
internal fun currentLyricProviderOrder(): LyricProviderOrder =
    PlayerLyricsPreferences.lyricProviderOrder

/**
 * 按尝试链逐个加载，返回第一个非空结果；全部未命中返回 null。
 * 单个提供方的失败由 [loader] 自己收口成 null，这里不吞异常，
 * 取消等控制流异常照常向上传播。
 */
internal suspend fun <T> firstLyricProviderResult(
    chain: List<LyricSourcePreference>,
    loader: suspend (LyricSourcePreference) -> T?
): T? {
    for (source in chain) {
        loader(source)?.let { return it }
    }
    return null
}
