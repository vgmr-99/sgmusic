package moe.ouom.neriplayer.ui.screen.history.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Locale
import moe.ouom.neriplayer.data.model.stats.PlaybackStatsDailyPoint
import moe.ouom.neriplayer.data.model.stats.PlaybackStatsInsights
import moe.ouom.neriplayer.data.model.stats.PlaybackStatsPeriod
import moe.ouom.neriplayer.data.stats.PlaybackStatsSummary
import moe.ouom.neriplayer.ui.effect.glass.AdvancedGlassRole
import moe.ouom.neriplayer.ui.effect.glass.AdvancedGlassSurface
import moe.ouom.neriplayer.ui.theme.neriRoundedShape
import moe.ouom.neriplayer.R as AppR

private val InsightBarHeight = 96.dp

/**
 * 统计洞察卡片组：听歌趋势柱图、连续天数与周期环比、艺人口味占比。
 * 仅从现有按天分桶读取，不改变统计同步模型。
 */
@Composable
internal fun PlaybackStatsInsightCards(
    insights: PlaybackStatsInsights,
    summary: PlaybackStatsSummary,
    period: PlaybackStatsPeriod,
    modifier: Modifier = Modifier
) {
    if (insights.trendPoints.isEmpty() && insights.topArtists.isEmpty() && insights.longestStreakDays == 0) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (insights.trendPoints.isNotEmpty()) {
            StatsInsightSurface(testTag = "statsTrendCard") {
                StatsTrendChart(insights.trendPoints, period)
            }
        }
        StatsInsightSurface(testTag = "statsStreakCard") {
            StatsStreakAndComparison(insights, summary)
        }
        if (insights.heatmapDays.isNotEmpty()) {
            StatsInsightSurface(testTag = "statsHeatmapCard") {
                StatsListeningHeatmap(insights.heatmapDays)
            }
        }
        if (insights.topArtists.isNotEmpty()) {
            StatsInsightSurface(testTag = "statsTasteCard") {
                StatsArtistTaste(insights)
            }
        }
    }
}

@Composable
private fun StatsInsightSurface(testTag: String, content: @Composable () -> Unit) {
    AdvancedGlassSurface(
        role = AdvancedGlassRole.SemanticCard,
        modifier = Modifier.fillMaxWidth().testTag(testTag),
        shape = neriRoundedShape(20.dp),
        fallbackColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.75f),
        tintColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Box(Modifier.padding(16.dp)) { content() }
    }
}

@Composable
private fun StatsTrendChart(points: List<PlaybackStatsDailyPoint>, period: PlaybackStatsPeriod) {
    val dateFormat = remember(period) {
        SimpleDateFormat(
            if (period == PlaybackStatsPeriod.YEAR || period == PlaybackStatsPeriod.ALL) "yyyy/M" else "M/d",
            Locale.getDefault()
        )
    }
    val maxMs = points.maxOf { it.listenMs }.coerceAtLeast(1L)
    val averageMs = points.sumOf { it.listenMs } / points.size.coerceAtLeast(1)
    val primary = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val averageHeight = (averageMs.toFloat() / maxMs * InsightBarHeight.value).dp.coerceAtLeast(1.dp)
    val trendDescription = "${stringResource(AppR.string.stats_insights_trend)}: " +
        points.joinToString { "${dateFormat.format(it.dayStartAt)} ${formatListenDuration(it.listenMs)}" }

    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Text(
                stringResource(AppR.string.stats_insights_trend),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "${stringResource(AppR.string.stats_insights_trend_average)} ${formatListenDuration(averageMs)} · " +
                    "${stringResource(AppR.string.stats_insights_trend_peak)} ${formatListenDuration(maxMs)}",
                style = MaterialTheme.typography.labelSmall,
                color = muted
            )
        }
        Spacer(Modifier.height(16.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(InsightBarHeight)
                .semantics { contentDescription = trendDescription }
        ) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                points.forEach { point ->
                    val fraction = point.listenMs.toFloat() / maxMs
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height((fraction * InsightBarHeight.value).dp.coerceAtLeast(2.dp))
                            .background(
                                color = if (point.listenMs == maxMs) primary else primary.copy(alpha = 0.48f),
                                shape = RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)
                            )
                    )
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .offset(y = -averageHeight)
                    .height(1.dp)
                    .background(muted.copy(alpha = 0.6f))
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(dateFormat.format(points.first().dayStartAt), style = MaterialTheme.typography.labelSmall, color = muted)
            if (points.size > 2) {
                Text(dateFormat.format(points[points.size / 2].dayStartAt), style = MaterialTheme.typography.labelSmall, color = muted)
            }
            Text(dateFormat.format(points.last().dayStartAt), style = MaterialTheme.typography.labelSmall, color = muted)
        }
    }
}

@Composable
private fun StatsStreakAndComparison(insights: PlaybackStatsInsights, summary: PlaybackStatsSummary) {
    val daysUnit = stringResource(AppR.string.stats_insights_days)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(AppR.string.stats_insights_streak),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "${stringResource(AppR.string.stats_insights_streak_current)} ${insights.currentStreakDays}$daysUnit · " +
                    "${stringResource(AppR.string.stats_insights_streak_longest)} ${insights.longestStreakDays}$daysUnit",
                style = MaterialTheme.typography.bodySmall,
                color = muted
            )
        }
        HorizontalDividerSafe()
        Text(
            stringResource(AppR.string.stats_insights_comparison),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        if (!insights.hasComparison || insights.previousListenMs <= 0L) {
            Text(
                stringResource(AppR.string.stats_insights_no_comparison),
                style = MaterialTheme.typography.bodySmall,
                color = muted
            )
        } else {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                ComparisonMetric(
                    label = stringResource(AppR.string.stats_insights_comparison_time),
                    change = percentChange(summary.totalListenMs, insights.previousListenMs),
                    modifier = Modifier.weight(1f)
                )
                ComparisonMetric(
                    label = stringResource(AppR.string.stats_insights_comparison_plays),
                    change = percentChange(summary.totalPlayCount, insights.previousPlayCount),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun ComparisonMetric(label: String, change: Double?, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Text(
            text = change?.let { formatPercentChange(it) } ?: "—",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun StatsListeningHeatmap(days: List<PlaybackStatsDailyPoint>) {
    val weeks = days.chunked(7)
    val maxMs = days.maxOf { it.listenMs }.coerceAtLeast(1L)
    val activeDays = days.count { it.listenMs > 0L }
    val primary = MaterialTheme.colorScheme.primary
    val emptyCell = MaterialTheme.colorScheme.surfaceContainerHighest
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val description = "${stringResource(AppR.string.stats_insights_heatmap)}: " +
        stringResource(AppR.string.stats_insights_heatmap_summary, activeDays)
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(AppR.string.stats_insights_heatmap),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                stringResource(AppR.string.stats_insights_heatmap_range),
                style = MaterialTheme.typography.labelSmall,
                color = muted
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = description },
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            weeks.forEach { week ->
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    week.forEach { day ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .background(
                                    color = if (day.listenMs > 0L) {
                                        primary.copy(alpha = heatmapCellAlpha(day.listenMs, maxMs))
                                    } else {
                                        emptyCell.copy(alpha = 0.55f)
                                    },
                                    shape = RoundedCornerShape(3.dp)
                                )
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            stringResource(AppR.string.stats_insights_heatmap_summary, activeDays),
            style = MaterialTheme.typography.labelSmall,
            color = muted
        )
    }
}

private fun heatmapCellAlpha(listenMs: Long, maxMs: Long): Float {
    if (listenMs <= 0L) return 0f
    val fraction = (listenMs.toFloat() / maxMs).coerceIn(0f, 1f)
    return when {
        fraction >= 0.75f -> 0.95f
        fraction >= 0.5f -> 0.72f
        fraction >= 0.25f -> 0.5f
        else -> 0.32f
    }
}

@Composable
private fun StatsArtistTaste(insights: PlaybackStatsInsights) {
    val total = insights.topArtists.sumOf { it.listenMs }.coerceAtLeast(1L)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val primary = MaterialTheme.colorScheme.primary
    val unknownArtist = stringResource(AppR.string.stats_insights_unknown_artist)
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            stringResource(AppR.string.stats_insights_taste),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        insights.topArtists.take(5).forEachIndexed { index, artist ->
            val fraction = artist.listenMs.toFloat() / total
            val percent = (fraction * 100).toInt()
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${index + 1}. ${artist.artist.ifBlank { unknownArtist }}",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "$percent% · ${formatListenDuration(artist.listenMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = muted
                    )
                }
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth().height(4.dp),
                    color = primary.copy(alpha = (1f - index * 0.14f).coerceAtLeast(0.4f)),
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                )
            }
        }
    }
}

@Composable
private fun HorizontalDividerSafe() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    )
}

private fun percentChange(current: Long, previous: Long): Double? =
    if (previous <= 0L) null else ((current - previous).toDouble() / previous) * 100.0

private fun formatPercentChange(change: Double): String {
    val rounded = kotlin.math.round(change).toInt()
    return if (rounded >= 0) "+$rounded%" else "$rounded%"
}
