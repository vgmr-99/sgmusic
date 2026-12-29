package moe.ouom.neriplayer.data.stats

import java.util.Calendar
import moe.ouom.neriplayer.data.local.database.dao.stats.PlaybackStatsArtistSumRow
import moe.ouom.neriplayer.data.local.database.dao.stats.PlaybackStatsDailySumRow
import moe.ouom.neriplayer.data.model.stats.PlaybackStatsPeriod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackStatsInsightAggregatorTest {

    @Test
    fun `combine listening ms reassembles 64 bit limbs and clamps overflow`() {
        val value = 12L * (1L shl 32) + 0x12345678L
        assertEquals(value, combineListeningMs(12L, 0x12345678L))
        assertEquals(Long.MAX_VALUE, combineListeningMs(Int.MAX_VALUE.toLong(), 0xFFFFFFFFL))
    }

    @Test
    fun `build insights computes streak, comparison and artist shares`() {
        val now = localDayStart(2026, 12, 29) + 3 * 3_600_000L
        val windows = resolvePlaybackStatsInsightWindows(PlaybackStatsPeriod.WEEK, now)
        val days = (4..6).map { offset ->
            val day = shiftDays(localDayStart(2026, 12, 29), -(6 - offset))
            dailyRow(day, 60_000L, 2)
        }
        val previous = listOf(dailyRow(shiftDays(localDayStart(2026, 12, 29), -10), 30_000L, 1))
        val artists = listOf(
            artistRow("Artist A", 120_000L, 4),
            artistRow("Artist B", 60_000L, 2)
        )
        val insights = buildPlaybackStatsInsights(days, previous, artists, windows, PlaybackStatsPeriod.WEEK, now)
        assertEquals(3, insights.currentStreakDays)
        assertEquals(3, insights.longestStreakDays)
        assertEquals(30_000L, insights.previousListenMs)
        assertEquals(1L, insights.previousPlayCount)
        assertEquals(2, insights.topArtists.size)
        assertEquals("Artist A", insights.topArtists.first().artist)
        assertEquals(3, insights.trendPoints.size)
    }

    @Test
    fun `year period aggregates daily buckets by month`() {
        val now = localDayStart(2026, 12, 29) + 3 * 3_600_000L
        val windows = resolvePlaybackStatsInsightWindows(PlaybackStatsPeriod.YEAR, now)
        val jan = dailyRow(localDayStart(2026, 1, 10), 20_000L, 1)
        val jan2 = dailyRow(localDayStart(2026, 1, 18), 30_000L, 2)
        val feb = dailyRow(localDayStart(2026, 2, 5), 40_000L, 1)
        val insights = buildPlaybackStatsInsights(listOf(jan, jan2, feb), emptyList(), emptyList(), windows, PlaybackStatsPeriod.YEAR, now)
        assertEquals(2, insights.trendPoints.size)
        assertEquals(50_000L, insights.trendPoints.first().listenMs)
        assertEquals(3, insights.trendPoints.first().playCount)
        assertEquals(40_000L, insights.trendPoints[1].listenMs)
    }

    @Test
    fun `stale last active day resets current streak but keeps longest streak`() {
        val now = localDayStart(2026, 12, 29) + 3 * 3_600_000L
        val windows = resolvePlaybackStatsInsightWindows(PlaybackStatsPeriod.MONTH, now)
        val rows = listOf(
            dailyRow(localDayStart(2026, 12, 10), 10_000L, 1),
            dailyRow(localDayStart(2026, 12, 11), 10_000L, 1),
            dailyRow(localDayStart(2026, 12, 12), 10_000L, 1)
        )
        val insights = buildPlaybackStatsInsights(rows, emptyList(), emptyList(), windows, PlaybackStatsPeriod.MONTH, now)
        assertEquals(0, insights.currentStreakDays)
        assertEquals(3, insights.longestStreakDays)
    }

    @Test
    fun `resolve windows keep previous period adjacent without overlap`() {
        val now = localDayStart(2026, 12, 29) + 3 * 3_600_000L
        val windows = resolvePlaybackStatsInsightWindows(PlaybackStatsPeriod.WEEK, now)
        assertTrue(windows.previousStart < windows.previousEnd)
        assertEquals(windows.previousEnd, windows.currentStart)
        assertEquals(windows.currentStart, windows.trendStart)
        assertEquals(windows.currentEnd, windows.trendEnd)
    }

    @Test
    fun `heatmap fills twelve monday first weeks and leaves missing days empty`() {
        val now = localDayStart(2026, 12, 29) + 15 * 3_600_000L
        val window = resolvePlaybackHeatmapWindow(now)
        val expectedStart = localDayStart(2026, 10, 12)
        val expectedEnd = localDayStart(2027, 1, 4)
        assertEquals(expectedStart, window.start)
        assertEquals(expectedEnd, window.end)

        val rows = listOf(
            dailyRow(localDayStart(2026, 12, 28), 40_000L, 2),
            dailyRow(localDayStart(2026, 12, 29), 90_000L, 4)
        )
        val cells = buildPlaybackHeatmapCells(rows, now)
        assertEquals(HEATMAP_DAYS, cells.size)
        assertEquals(expectedStart, cells.first().dayStartAt)
        assertEquals(localDayStart(2027, 1, 3), cells.last().dayStartAt)
        // 2026-12-28 是周一，落在第 78 格（11 周前周一之后的第 77 天）
        assertEquals(77, cells.indexOfFirst { it.dayStartAt == localDayStart(2026, 12, 28) })
        assertEquals(90_000L, cells[78].listenMs)
        assertEquals(4, cells[78].playCount)
        assertEquals(40_000L, cells[77].listenMs)
        assertEquals(0L, cells[0].listenMs)
        assertEquals(0, cells[0].playCount)
    }

    private fun dailyRow(dayStartAt: Long, listenMs: Long, playCount: Long) = PlaybackStatsDailySumRow(
        dayStartAt = dayStartAt,
        hi = listenMs ushr 32,
        lo = listenMs and 0xFFFFFFFFL,
        playCount = playCount
    )

    private fun artistRow(artist: String, listenMs: Long, playCount: Long) = PlaybackStatsArtistSumRow(
        artist = artist,
        hi = listenMs ushr 32,
        lo = listenMs and 0xFFFFFFFFL,
        playCount = playCount
    )

    private fun localDayStart(year: Int, month: Int, day: Int): Long = Calendar.getInstance().apply {
        clear()
        set(year, month - 1, day, 0, 0, 0)
    }.timeInMillis

    private fun shiftDays(dayStartAt: Long, days: Int): Long = Calendar.getInstance().apply {
        timeInMillis = dayStartAt
        add(Calendar.DAY_OF_YEAR, days)
    }.timeInMillis
}
