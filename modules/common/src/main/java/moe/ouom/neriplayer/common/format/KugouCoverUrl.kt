package moe.ouom.neriplayer.common.format

/**
 * 酷狗封面地址归一化。
 *
 * 酷狗多个接口（v2 搜索的 `Image`、专辑搜索的 `img`/`imgurl`、mobilecdn 的
 * `union_cover`）都给的是带 `{size}` 占位符的模板 URL，原样交给图片加载器会拼出
 * 带字面 `{size}` 的无效地址（国内直连主搜索接口时搜索列表无封面的根因）；
 * 同时统一把 http:// 升级为 https://。
 *
 * 放在 common 而非 search 域：lxsource 定位酷狗歌曲时也要用，
 * 避免 lxsource 跨域依赖 search-client。
 */
fun normalizeKugouCoverUrl(raw: String?, size: Int = 500): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    return trimmed
        .replace("{size}", size.toString())
        .replaceFirst("http://", "https://")
}
