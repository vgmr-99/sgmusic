package moe.ouom.neriplayer.data.model.stats

/** 趋势图数据点：DAY/WEEK/MONTH 为按天，YEAR/ALL 为按月聚合。 */
data class PlaybackStatsDailyPoint(
    val dayStartAt: Long,
    val listenMs: Long,
    val playCount: Int
)

/** 艺人聆听占比。 */
data class PlaybackStatsArtistShare(
    val artist: String,
    val listenMs: Long,
    val playCount: Int
)

/** 统计页洞察数据：趋势、连续天数、周期环比、口味占比与听歌足迹。 */
data class PlaybackStatsInsights(
    val trendPoints: List<PlaybackStatsDailyPoint> = emptyList(),
    val topArtists: List<PlaybackStatsArtistShare> = emptyList(),
    val currentStreakDays: Int = 0,
    val longestStreakDays: Int = 0,
    val previousListenMs: Long = 0,
    val previousPlayCount: Long = 0,
    val hasComparison: Boolean = false,
    /** 近 12 周按周一到周日排列的每日收听格，共 84 格，无记录日期为零值。 */
    val heatmapDays: List<PlaybackStatsDailyPoint> = emptyList()
)
