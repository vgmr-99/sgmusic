package moe.ouom.neriplayer.data.stats

import java.util.Calendar
import moe.ouom.neriplayer.data.local.database.dao.stats.PlaybackStatsArtistSumRow
import moe.ouom.neriplayer.data.local.database.dao.stats.PlaybackStatsDailySumRow
import moe.ouom.neriplayer.data.model.stats.PlaybackStatsArtistShare
import moe.ouom.neriplayer.data.model.stats.PlaybackStatsDailyPoint
import moe.ouom.neriplayer.data.model.stats.PlaybackStatsInsights
import moe.ouom.neriplayer.data.model.stats.PlaybackStatsPeriod
import moe.ouom.neriplayer.data.model.stats.resolvePlaybackStatsTimeRange

private const val DAY_MS = 86_400_000L
private const val ALL_HISTORY_WINDOW_DAYS = 365L
private const val DAY_TREND_DAYS = 7L
private const val MAX_TREND_DAILY_POINTS = 30
private const val MAX_TREND_MONTHLY_POINTS = 12
private const val MAX_ARTIST_SHARES = 5
internal const val HEATMAP_WEEKS = 12
internal const val HEATMAP_DAYS = HEATMAP_WEEKS * 7

/** 听歌足迹窗口：[start] 为 11 周前的周一零点，[end] 为本周日结束（左闭右开）。 */
internal data class PlaybackStatsHeatmapWindow(val start: Long, val end: Long)

internal data class PlaybackStatsInsightWindows(
    val trendStart: Long,
    val trendEnd: Long,
    val currentStart: Long,
    val currentEnd: Long,
    val previousStart: Long,
    val previousEnd: Long
)

/** 统计洞察的查询窗口：趋势覆盖范围与环比区间分开定义。 */
internal fun resolvePlaybackStatsInsightWindows(
    period: PlaybackStatsPeriod,
    nowMillis: Long
): PlaybackStatsInsightWindows {
    val range = period.resolvePlaybackStatsTimeRange(nowMillis)
    val end = range.endExclusive
    return when (period) {
        PlaybackStatsPeriod.DAY -> PlaybackStatsInsightWindows(
            trendStart = end - DAY_TREND_DAYS * DAY_MS,
            trendEnd = end,
            currentStart = end - DAY_MS,
            currentEnd = end,
            previousStart = end - 2 * DAY_MS,
            previousEnd = end - DAY_MS
        )
        PlaybackStatsPeriod.WEEK,
        PlaybackStatsPeriod.MONTH,
        PlaybackStatsPeriod.YEAR -> {
            val start = checkNotNull(range.startInclusive)
            val span = (end - start).coerceAtLeast(DAY_MS)
            PlaybackStatsInsightWindows(
                trendStart = start,
                trendEnd = end,
                currentStart = start,
                currentEnd = end,
                previousStart = start - span,
                previousEnd = start
            )
        }
        PlaybackStatsPeriod.ALL -> {
            val currentStart = nowMillis - ALL_HISTORY_WINDOW_DAYS * DAY_MS
            PlaybackStatsInsightWindows(
                trendStart = currentStart,
                trendEnd = nowMillis,
                currentStart = currentStart,
                currentEnd = nowMillis,
                previousStart = currentStart - ALL_HISTORY_WINDOW_DAYS * DAY_MS,
                previousEnd = currentStart
            )
        }
    }
}

/** 与 SQL 聚合口径一致的高低 32 位合并，防止溢出。 */
internal fun combineListeningMs(hi: Long, lo: Long): Long {
    val high = hi + (lo ushr 32)
    if (high > Int.MAX_VALUE.toLong()) return Long.MAX_VALUE
    return ((high shl 32) + (lo and 0xFFFFFFFFL)).coerceAtLeast(0L)
}

internal fun PlaybackStatsDailySumRow.toDailyPoint() = PlaybackStatsDailyPoint(
    dayStartAt = dayStartAt,
    listenMs = combineListeningMs(hi, lo),
    playCount = playCount.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
)

internal fun PlaybackStatsArtistSumRow.toArtistShare() = PlaybackStatsArtistShare(
    artist = artist,
    listenMs = combineListeningMs(hi, lo),
    playCount = playCount.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
)

/**
 * 纯聚合入口：把按天/按艺人汇总行转换为趋势、连续天数、周期环比与口味占比。
 */
internal fun buildPlaybackStatsInsights(
    trendRows: List<PlaybackStatsDailySumRow>,
    previousRows: List<PlaybackStatsDailySumRow>,
    artistRows: List<PlaybackStatsArtistSumRow>,
    windows: PlaybackStatsInsightWindows,
    period: PlaybackStatsPeriod,
    nowMillis: Long
): PlaybackStatsInsights {
    val trendPoints = trendRows.map { it.toDailyPoint() }
    val currentPoints = trendPoints.filter { it.dayStartAt in windows.currentStart until windows.currentEnd }
    val previousPoints = previousRows.map { it.toDailyPoint() }
    val monthly = period == PlaybackStatsPeriod.YEAR || period == PlaybackStatsPeriod.ALL
    val series = if (monthly) aggregateByMonth(currentPoints) else trendPoints.takeLast(MAX_TREND_DAILY_POINTS)
    val activeDays = (trendPoints.asSequence() + previousPoints.asSequence())
        .filter { it.playCount > 0 || it.listenMs > 0 }
        .map { it.dayStartAt }
        .toSortedSet()
    val (currentStreak, longestStreak) = computeStreaks(activeDays, nowMillis)
    return PlaybackStatsInsights(
        trendPoints = series,
        topArtists = artistRows.map { it.toArtistShare() }.take(MAX_ARTIST_SHARES),
        currentStreakDays = currentStreak,
        longestStreakDays = longestStreak,
        previousListenMs = previousPoints.sumOf { it.listenMs },
        previousPlayCount = previousPoints.sumOf { it.playCount.toLong() },
        hasComparison = true
    )
}

private fun aggregateByMonth(points: List<PlaybackStatsDailyPoint>): List<PlaybackStatsDailyPoint> {
    val monthStartToIndex = LinkedHashMap<Long, Int>()
    val aggregated = ArrayList<PlaybackStatsDailyPoint>()
    points.forEach { point ->
        val monthStart = monthStartOf(point.dayStartAt)
        val index = monthStartToIndex[monthStart]
        if (index == null) {
            monthStartToIndex[monthStart] = aggregated.size
            aggregated.add(point.copy(dayStartAt = monthStart))
        } else {
            val existing = aggregated[index]
            aggregated[index] = existing.copy(
                listenMs = existing.listenMs + point.listenMs,
                playCount = existing.playCount + point.playCount
            )
        }
    }
    return aggregated.takeLast(MAX_TREND_MONTHLY_POINTS)
}

private fun monthStartOf(dayStartAt: Long): Long = Calendar.getInstance().apply {
    timeInMillis = dayStartAt
    set(Calendar.DAY_OF_MONTH, 1)
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

private fun previousLocalDay(dayStartAt: Long): Long = Calendar.getInstance().apply {
    timeInMillis = dayStartAt
    add(Calendar.DAY_OF_YEAR, -1)
}.timeInMillis

/** 当前连续天数只在最后活跃日为今天或昨天时计入；最长连续天数基于全部已知活跃日。 */
private fun computeStreaks(
    activeDays: Set<Long>,
    nowMillis: Long
): Pair<Int, Int> {
    if (activeDays.isEmpty()) return 0 to 0
    val todayStart = rawTodayStart(nowMillis)
    val ordered = activeDays.sorted()
    var longest = 1
    var run = 1
    ordered.forEach { day ->
        run = if (activeDays.contains(previousLocalDay(day))) run + 1 else 1
        if (run > longest) longest = run
    }
    val lastDay = ordered.last()
    val current = if (lastDay != todayStart && lastDay != previousLocalDay(todayStart)) {
        0
    } else {
        var streak = 1
        var cursor = lastDay
        while (activeDays.contains(previousLocalDay(cursor))) {
            streak += 1
            cursor = previousLocalDay(cursor)
        }
        streak
    }
    return current to longest
}

private fun rawTodayStart(nowMillis: Long): Long = Calendar.getInstance().apply {
    timeInMillis = nowMillis
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

/** 算出近 12 周（周一起始）的查询窗口，便于 DAO 一次读齐日历格。 */
internal fun resolvePlaybackHeatmapWindow(nowMillis: Long): PlaybackStatsHeatmapWindow {
    val mondayStart = Calendar.getInstance().apply {
        timeInMillis = rawTodayStart(nowMillis)
        val daysFromMonday = (get(Calendar.DAY_OF_WEEK) + 5) % 7
        add(Calendar.DAY_OF_YEAR, -daysFromMonday - (HEATMAP_WEEKS - 1) * 7)
    }.timeInMillis
    val end = Calendar.getInstance().apply {
        timeInMillis = mondayStart
        add(Calendar.DAY_OF_YEAR, HEATMAP_DAYS)
    }.timeInMillis
    return PlaybackStatsHeatmapWindow(mondayStart, end)
}

/** 把区间汇总行补齐成 84 个连续本地日格，缺数据的日期填零值。 */
internal fun buildPlaybackHeatmapCells(
    rows: List<PlaybackStatsDailySumRow>,
    nowMillis: Long
): List<PlaybackStatsDailyPoint> {
    val window = resolvePlaybackHeatmapWindow(nowMillis)
    val byDay = rows.associateBy { it.dayStartAt }
    return List(HEATMAP_DAYS) { index ->
        val dayStart = Calendar.getInstance().apply {
            timeInMillis = window.start
            add(Calendar.DAY_OF_YEAR, index)
        }.timeInMillis
        byDay[dayStart]?.toDailyPoint() ?: PlaybackStatsDailyPoint(dayStart, 0L, 0)
    }
}
