package moe.ouom.neriplayer.data.model.settings.appearance

/**
 * 分享卡片样式。
 *
 * COVER 保留模糊封面与深色遮罩的封面氛围；
 * MIDNIGHT 压暗为近黑底色，圆角更小；
 * PAPER 使用暖白纸底与墨色文字；
 * SUNSET 叠加暖橙到酒红的渐变，圆角更大。
 * 样式同时决定底部引导文案，供歌曲、歌词与听歌总结分享卡片共用。
 */
enum class ShareCardStyle(val storageValue: String) {
    COVER("cover"),
    MIDNIGHT("midnight"),
    PAPER("paper"),
    SUNSET("sunset");

    companion object {
        const val DEFAULT_STORAGE_VALUE = "cover"

        fun fromStorage(value: String?): ShareCardStyle =
            entries.firstOrNull { it.storageValue == value } ?: COVER
    }
}
