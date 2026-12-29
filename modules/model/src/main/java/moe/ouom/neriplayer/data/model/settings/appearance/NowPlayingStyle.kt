package moe.ouom.neriplayer.data.model.settings.appearance

/**
 * 播放页样式，与 Mochy 的十种整页设计对齐（借鉴设计、独立重写）。
 * 旧值迁移：classic/default->Flagship，expressive->Turntable，apple_music->Lyrics。
 */
enum class NowPlayingStyle(val storageValue: String) {
    Flagship("flagship"),
    Turntable("turntable"),
    Video("video"),
    Ipod("ipod"),
    Poster("poster"),
    Timeline("timeline"),
    Lyrics("lyrics"),
    Bedside("bedside"),
    BedsideTiles("bedside_tiles"),
    Module("module");

    companion object {
        const val DEFAULT_STORAGE_VALUE = "flagship"
        fun fromStorage(value: String?): NowPlayingStyle = when (value) {
            "classic", "default" -> Flagship
            "expressive" -> Turntable
            "apple_music", "lyrics_abstract" -> Lyrics
            "simple", "simple_compact" -> Timeline
            else -> entries.firstOrNull { it.storageValue == value } ?: Flagship
        }
    }
}
