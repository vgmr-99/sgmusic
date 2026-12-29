package moe.ouom.neriplayer.data.model.settings.lyrics

import moe.ouom.neriplayer.data.model.lyrics.matching.EditableLyricMatchSource

/** 一个可排序、可启停的歌词提供方条目。[LyricSourcePreference.Automatic] 不是提供方，不会出现在这里。 */
data class LyricProviderEntry(
    val source: LyricSourcePreference,
    val enabled: Boolean = true
)

/**
 * 用户配置的歌词提供方顺序与启停状态。
 *
 * [DEFAULT] 与历史行为一致：多源高置信匹配按酷狗 → 网易云 → QQ → LRCLIB 尝试，
 * AMLL TTML 作为逐词补充排在最后，全部启用。用户没有调整过时（[isDefault]），
 * 解析路径保持旧行为；调整过之后，指定源未命中时按这里的顺序继续尝试其余已启用源，
 * 被关闭的源不再参与匹配。
 *
 * 本地/内嵌歌词、平台自带歌词、LX 脚本、B 站 CC 字幕和 YouTube 自带歌词不属于
 * 这里的匹配提供方，不受顺序与开关影响。
 */
data class LyricProviderOrder(
    val entries: List<LyricProviderEntry>
) {
    val isDefault: Boolean
        get() = entries == DEFAULT.entries

    fun isEnabled(source: LyricSourcePreference): Boolean =
        entries.firstOrNull { it.source == source }?.enabled ?: false

    /** 已启用的提供方，按用户顺序。 */
    fun enabledSources(): List<LyricSourcePreference> =
        entries.filter { it.enabled }.map { it.source }

    /**
     * 多源高置信匹配的尝试顺序。AMLL TTML 走独立的逐词补充通道，不参与这条链，
     * 与历史行为一致。
     */
    fun externalMatchSources(): List<EditableLyricMatchSource> =
        enabledSources()
            .filter { it != LyricSourcePreference.AmllTtml }
            .mapNotNull { it.matchSource }

    /**
     * 指定默认源时的尝试链：默认源（若已启用）排第一，其余已启用源按用户顺序跟上。
     * [LyricSourcePreference.Automatic] 不走指定源链，返回空。
     * 未调整过顺序时只返回默认源本身，保持历史的单源尝试行为。
     */
    fun preferredChain(preferred: LyricSourcePreference): List<LyricSourcePreference> {
        if (preferred == LyricSourcePreference.Automatic) return emptyList()
        if (isDefault) return listOf(preferred)
        val enabled = enabledSources()
        return if (preferred in enabled) {
            listOf(preferred) + enabled.filter { it != preferred }
        } else {
            enabled
        }
    }

    /** 把某个提供方上移/下移一位；越界或未知来源时原样返回。 */
    fun moved(source: LyricSourcePreference, delta: Int): LyricProviderOrder {
        val from = entries.indexOfFirst { it.source == source }
        val to = from + delta
        if (from < 0 || to !in entries.indices) return this
        val reordered = entries.toMutableList()
        val entry = reordered.removeAt(from)
        reordered.add(to, entry)
        return LyricProviderOrder(reordered)
    }

    fun withEnabled(source: LyricSourcePreference, enabled: Boolean): LyricProviderOrder =
        LyricProviderOrder(
            entries.map { entry ->
                if (entry.source == source) entry.copy(enabled = enabled) else entry
            }
        )

    companion object {
        /** 全部可配置提供方，顺序即默认尝试顺序。 */
        val PROVIDERS: List<LyricSourcePreference> = listOf(
            LyricSourcePreference.Kugou,
            LyricSourcePreference.CloudMusic,
            LyricSourcePreference.QqMusic,
            LyricSourcePreference.LrcLib,
            LyricSourcePreference.AmllTtml
        )

        val DEFAULT: LyricProviderOrder =
            LyricProviderOrder(PROVIDERS.map { LyricProviderEntry(it) })

        /**
         * 把任意来源的条目列表收口成完整配置：丢弃 Automatic、未知与重复条目，
         * 缺失的提供方按默认顺序以启用状态补到末尾。
         */
        fun normalized(raw: List<LyricProviderEntry>): LyricProviderOrder {
            val seen = mutableSetOf<LyricSourcePreference>()
            val kept = raw.filter { entry ->
                entry.source in PROVIDERS && seen.add(entry.source)
            }
            val missing = PROVIDERS
                .filter { it !in seen }
                .map { LyricProviderEntry(it) }
            return LyricProviderOrder(kept + missing)
        }
    }
}
