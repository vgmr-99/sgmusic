package moe.ouom.neriplayer.data.model.settings.appearance

/**
 * 视频播放样式的画面来源。
 *
 * 只有用户切到「视频」播放样式时才生效；[Off] 表示不联网搜索 MV，
 * 舞台直接回退封面。默认 [Auto]：原生平台直达，其余双源搜索取匹配度高者。
 */
enum class VideoStageSource(val storageValue: String) {
    Auto("auto"),
    YouTube("youtube"),
    Bilibili("bilibili"),
    Off("off");

    companion object {
        const val DEFAULT_STORAGE_VALUE = "auto"
        fun fromStorage(value: String?): VideoStageSource =
            entries.firstOrNull { it.storageValue == value } ?: Auto
    }
}
