package moe.ouom.neriplayer.ui.component.download

import moe.ouom.neriplayer.data.identity.stableKey
import moe.ouom.neriplayer.data.model.download.DownloadStage

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.data.model.download.DownloadStatus
import moe.ouom.neriplayer.data.model.download.DownloadTask
import moe.ouom.neriplayer.core.download.presentation.formatDownloadTransferProgress
import moe.ouom.neriplayer.core.download.presentation.hasDownloadTaskStartedWork
import moe.ouom.neriplayer.core.download.presentation.visibleDownloadProgressTasks
import moe.ouom.neriplayer.core.player.download.AudioDownloadManager
import moe.ouom.neriplayer.data.local.media.displayName
import moe.ouom.neriplayer.data.model.stableKey
import ui.feice.mochi.basic.MochiTaskProgressCard

/** 把设置档位与 LX 实际档位统一映射成用户可读的质量文案。 */
internal fun downloadQualityLabelResource(code: String): Int = when (code.trim().lowercase()) {
    "standard", "128k" -> CoreCommonR.string.quality_standard
    "higher", "192k" -> CoreCommonR.string.quality_high
    "exhigh", "320k" -> CoreCommonR.string.quality_very_high
    "lossless", "flac", "flac24bit" -> CoreCommonR.string.quality_lossless
    "hires" -> CoreCommonR.string.quality_hires
    "jyeffect", "atmos" -> CoreCommonR.string.quality_hd_surround
    "sky" -> CoreCommonR.string.quality_surround
    "jymaster", "master" -> CoreCommonR.string.settings_audio_quality_jymaster
    else -> CoreCommonR.string.quality_very_high
}

internal fun downloadStageLabelResource(
    stage: DownloadStage
): Int? {
    return when (stage) {
        DownloadStage.WAITING_HOST -> CoreCommonR.string.download_waiting_host
        DownloadStage.WAITING_DELETE_CLEANUP ->
            CoreCommonR.string.download_waiting_delete_cleanup
        DownloadStage.RESOLVING_SOURCE -> CoreCommonR.string.download_resolving_source
        DownloadStage.PREPARING_STORAGE ->
            CoreCommonR.string.download_preparing_storage
        DownloadStage.VERIFYING_AUDIO -> CoreCommonR.string.download_verifying_audio
        DownloadStage.COMMITTING_CORE -> CoreCommonR.string.download_committing_core
        DownloadStage.ASSETS_ENRICHING ->
            CoreCommonR.string.download_assets_enriching
        DownloadStage.WAITING_RETRY -> CoreCommonR.string.download_waiting_retry
        DownloadStage.TRANSFERRING,
        DownloadStage.FINALIZING -> null
    }
}

/** 把多段状态文案拼成一行（丢掉空段），Mochi 任务卡只接受单行 status。 */
internal fun joinDownloadStatusLines(vararg parts: String?): String? =
    parts.filterNot { it.isNullOrBlank() }.joinToString(" · ").takeIf { it.isNotEmpty() }

/** 根据字节进度算出 0..1 的确定进度；总量未知时返回 null 让卡片显示不定进度条。 */
internal fun downloadTaskFraction(bytesRead: Long, totalBytes: Long): Float? =
    if (totalBytes > 0L) (bytesRead.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else null

@Composable
private fun downloadQualityStatusText(
    requestedQuality: String?,
    resolvedQuality: String?
): String? {
    if (resolvedQuality == null) return null
    return if (
        requestedQuality != null &&
        !requestedQuality.equals(resolvedQuality, ignoreCase = true)
    ) {
        stringResource(
            CoreCommonR.string.download_quality_downgraded,
            stringResource(downloadQualityLabelResource(resolvedQuality)),
            stringResource(downloadQualityLabelResource(requestedQuality))
        )
    } else {
        stringResource(
            CoreCommonR.string.download_actual_quality,
            stringResource(downloadQualityLabelResource(resolvedQuality))
        )
    }
}

/**
 * 正在进行的下载任务列表：每个任务是一张 Mochi 任务进度卡
 * （标题超长自动滚动、状态/速率行模糊替换、百分比计数与进度条）。
 * 保留原有「实际音质 / 音质已降级」提示，降级信息拼进状态行。
 */
@Composable
fun ActiveDownloadTaskList(
    tasks: List<DownloadTask>,
    modifier: Modifier = Modifier,
    maxVisibleTasks: Int = AudioDownloadManager.DEFAULT_MAX_CONCURRENT_DOWNLOADS,
    maxHeight: androidx.compose.ui.unit.Dp = 320.dp
) {
    val visibleTasks = remember(tasks, maxVisibleTasks) {
        visibleDownloadProgressTasks(tasks)
            .filter(::hasDownloadTaskStartedWork)
            .take(maxVisibleTasks)
    }
    if (visibleTasks.isEmpty()) {
        return
    }

    Column(
        modifier = modifier
            .heightIn(max = maxHeight)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        visibleTasks.forEach { task ->
            key(task.song.stableKey(), task.attemptId) {
                val progress = task.progress
                val qualityText = downloadQualityStatusText(
                    requestedQuality = progress?.requestedQuality,
                    resolvedQuality = progress?.resolvedQuality
                )
                val statusText: String?
                val rateText: String?
                val fraction: Float?
                when {
                    progress != null &&
                        progress.stage != DownloadStage.TRANSFERRING &&
                        progress.stage != DownloadStage.FINALIZING &&
                        progress.stage != DownloadStage.WAITING_RETRY -> {
                        val stageLabel = stringResource(
                            downloadStageLabelResource(progress.stage) ?: CoreCommonR.string.download_progress
                        )
                        statusText = joinDownloadStatusLines(stageLabel, qualityText)
                        rateText = formatDownloadTransferProgress(progress, showSpeed = false)
                        fraction = downloadTaskFraction(progress.bytesRead, progress.totalBytes)
                    }

                    progress?.stage == DownloadStage.FINALIZING -> {
                        statusText = joinDownloadStatusLines(
                            stringResource(CoreCommonR.string.download_finalizing),
                            qualityText
                        )
                        rateText = null
                        fraction = null
                    }

                    progress?.stage == DownloadStage.WAITING_RETRY -> {
                        val retryLabel = stringResource(
                            if (task.status == DownloadStatus.WAITING_NETWORK) {
                                CoreCommonR.string.download_waiting_network_recovery
                            } else {
                                CoreCommonR.string.download_waiting_retry
                            }
                        )
                        statusText = joinDownloadStatusLines(retryLabel, qualityText)
                        rateText = formatDownloadTransferProgress(progress, showSpeed = false)
                        fraction = downloadTaskFraction(progress.bytesRead, progress.totalBytes)
                    }

                    progress != null -> {
                        statusText = joinDownloadStatusLines(qualityText)
                        rateText = formatDownloadTransferProgress(progress)
                        fraction = downloadTaskFraction(progress.bytesRead, progress.totalBytes)
                    }

                    else -> {
                        val queuedLabel = stringResource(
                            when (task.status) {
                                DownloadStatus.QUEUED -> CoreCommonR.string.download_queued_status
                                DownloadStatus.WAITING_NETWORK ->
                                    CoreCommonR.string.download_waiting_network_recovery
                                DownloadStatus.DOWNLOADING -> CoreCommonR.string.download_waiting_host
                                else -> CoreCommonR.string.download_progress
                            }
                        )
                        statusText = joinDownloadStatusLines(queuedLabel, qualityText)
                        rateText = null
                        fraction = null
                    }
                }
                MochiTaskProgressCard(
                    title = task.song.displayName(),
                    progress = fraction,
                    modifier = Modifier.fillMaxWidth(),
                    status = statusText,
                    rate = rateText
                )
            }
        }
    }
}
