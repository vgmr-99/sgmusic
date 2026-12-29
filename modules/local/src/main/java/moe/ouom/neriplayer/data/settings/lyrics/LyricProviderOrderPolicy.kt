package moe.ouom.neriplayer.data.settings.lyrics

import moe.ouom.neriplayer.data.model.settings.lyrics.LyricProviderEntry
import moe.ouom.neriplayer.data.model.settings.lyrics.LyricProviderOrder
import moe.ouom.neriplayer.data.model.settings.lyrics.LyricSourcePreference
import java.util.Locale

/**
 * 歌词提供方顺序的持久化编解码。
 *
 * 存储格式：逗号分隔的 `storageValue:1|0`，顺序即尝试顺序，1 为启用、0 为关闭，
 * 例如默认 `kugou:1,cloud_music:1,qq_music:1,lrclib:1,amll_ttml:1`。
 * 解码容错：未知/重复/Automatic 条目丢弃，缺失的提供方按默认顺序启用补齐，
 * 空值回退默认配置，保证旧备份与未来新增提供方都能平滑恢复。
 */
object LyricProviderOrderPolicy {

    fun encode(order: LyricProviderOrder): String =
        order.entries.joinToString(",") { entry ->
            "${entry.source.storageValue}:${if (entry.enabled) 1 else 0}"
        }

    fun decode(value: String?): LyricProviderOrder {
        val raw = value.orEmpty()
            .split(',')
            .mapNotNull { token -> parseEntry(token) }
        if (raw.isEmpty()) return LyricProviderOrder.DEFAULT
        return LyricProviderOrder.normalized(raw)
    }

    fun normalize(value: String): String = encode(decode(value))

    private fun parseEntry(token: String): LyricProviderEntry? {
        val parts = token.trim().lowercase(Locale.ROOT).split(':')
        val source = LyricSourcePreferencePolicy.fromStorage(parts.firstOrNull())
        if (source == LyricSourcePreference.Automatic) return null
        val enabled = when (parts.getOrNull(1)?.trim()) {
            null, "", "1", "true" -> true
            "0", "false" -> false
            else -> return null
        }
        return LyricProviderEntry(source, enabled)
    }
}
