package moe.ouom.neriplayer.ui.screen.about

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.BuildConfig
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.common.format.formatFileSize
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.core.update.AppUpdateCheckResult
import moe.ouom.neriplayer.core.update.AppUpdateChecker
import moe.ouom.neriplayer.core.update.AppUpdateInfo
import moe.ouom.neriplayer.core.update.AppUpdateInstaller
import moe.ouom.neriplayer.core.update.AppUpdateNotifier
import moe.ouom.neriplayer.core.update.UpdateApkResolver
import moe.ouom.neriplayer.core.update.UpdateDownloadPhase
import moe.ouom.neriplayer.core.update.UpdateDownloadProgress
import moe.ouom.neriplayer.core.update.UpdateDownloadSnapshot
import moe.ouom.neriplayer.core.update.UpdateLineState
import moe.ouom.neriplayer.core.update.UpdateLineStatus
import moe.ouom.neriplayer.core.update.beginDownload
import moe.ouom.neriplayer.core.update.finish
import moe.ouom.neriplayer.core.update.smoothedSpeedBytesPerSec
import moe.ouom.neriplayer.core.update.withLineStatus
import moe.ouom.neriplayer.core.update.withProgress
import moe.ouom.neriplayer.ui.haptic.HapticTextButton
import moe.ouom.neriplayer.util.platform.tryStartActivity

/** 检查更新流程的 UI 状态。 */
internal enum class AppUpdateUiState {
    /** 初始：未检查。 */
    Idle,

    /** 正在请求远端版本。 */
    Checking,

    /** 远端没有比当前更新的版本。 */
    UpToDate,

    /** 检查请求本身失败（网络/解析），与「已是最新」互斥。 */
    CheckFailed,

    /** 发现新版本，等待用户决定下载。 */
    Available,

    /** 更新包下载中。 */
    Downloading,

    /** 更新包就绪，可拉起安装。 */
    ReadyToInstall,

    /** 下载失败，可重试。 */
    DownloadFailed,
}

/**
 * 关于页「检查更新」的状态控制器。
 *
 * 职责：发起检查 → 展示结果 → 下载 → 拉起安装。
 * 下载用系统 DownloadManager；竞速选线过程与真实下载字节数通过
 * [downloadSnapshot] 实时暴露给弹窗（线路状态、胜出线路、进度条、
 * 百分比、已下载/总大小、速度、回退直连提示），不再只有一句「下载中」。
 */
@Stable
internal class AppUpdateController(
    private val scope: CoroutineScope,
) {
    var state by mutableStateOf(AppUpdateUiState.Idle)
        private set

    var info by mutableStateOf<AppUpdateInfo?>(null)
        private set

    /** 当前/最近一次下载的可视化快照；未开始下载时为 null。 */
    var downloadSnapshot by mutableStateOf<UpdateDownloadSnapshot?>(null)
        private set

    private var pollJob: Job? = null

    /** 竞速事件来自 IO 线程，快照更新统一加锁串行化。 */
    private val snapshotLock = Any()

    private fun updateSnapshot(
        transform: (UpdateDownloadSnapshot?) -> UpdateDownloadSnapshot?,
    ) {
        synchronized(snapshotLock) {
            downloadSnapshot = transform(downloadSnapshot)
        }
    }

    /** 发起一次版本检查（纯网络调用，不需要 context）。 */
    fun check() {
        if (state == AppUpdateUiState.Checking) return
        state = AppUpdateUiState.Checking
        scope.launch(Dispatchers.IO) {
            val checker = AppUpdateChecker(AppContainer.sharedOkHttpClient)
            val result = checker.checkLatestRelease(BuildConfig.VERSION_NAME)
            withContext(Dispatchers.Main) {
                val mapped = mapCheckResult(result)
                info = mapped.info
                state = mapped.state
            }
        }
    }

    /**
     * 开始下载更新包：先竞速选最快可用的 APK 端点，再交给 DownloadManager。
     *
     * 竞速的每条线路状态实时写入 [downloadSnapshot]；入队后每 500ms 查询
     * DownloadManager 的真实已下载/总字节数并差分出速度，直到成功或失败。
     */
    fun download(context: Context) {
        val target = info ?: return
        val rawUrl = target.apkUrl ?: return
        if (state == AppUpdateUiState.Downloading) return
        state = AppUpdateUiState.Downloading
        pollJob?.cancel()
        pollJob = scope.launch {
            val resolver = UpdateApkResolver(AppContainer.sharedOkHttpClient)
            updateSnapshot { UpdateDownloadSnapshot.initial(resolver.candidates(rawUrl)) }
            // 竞速全部失败/超时会回退原始直链并在快照里明示；
            // 关闭弹窗时整段任务一并取消（系统下载器里的任务不受影响）
            val resolution = withContext(Dispatchers.IO) {
                resolver.resolve(rawUrl) { endpoint, status, elapsedMillis ->
                    updateSnapshot { snapshot ->
                        snapshot?.withLineStatus(endpoint.id, status, elapsedMillis)
                    }
                }
            }
            updateSnapshot { it?.beginDownload(resolution.isFallback) }
            val id = AppUpdateInstaller.enqueueDownload(context, target, resolution.url)
            if (id < 0L) {
                updateSnapshot { it?.finish(success = false) }
                state = AppUpdateUiState.DownloadFailed
                return@launch
            }
            pollDownloadProgress(context)
        }
    }

    /** 轮询 DownloadManager 的真实进度，直到成功、失败或任务消失。 */
    private suspend fun pollDownloadProgress(context: Context) {
        var previousBytes = 0L
        var previousAtMillis = 0L
        var speedBytesPerSec = 0L
        while (true) {
            val query = withContext(Dispatchers.IO) {
                AppUpdateInstaller.queryDownload(context)
            } ?: return
            val nowMillis = System.currentTimeMillis()
            val paused = query.status == DownloadManager.STATUS_PENDING ||
                query.status == DownloadManager.STATUS_PAUSED
            speedBytesPerSec = if (paused) {
                0L
            } else {
                smoothedSpeedBytesPerSec(
                    previousBytes = previousBytes,
                    previousAtMillis = previousAtMillis,
                    currentBytes = query.bytesDownloaded,
                    currentAtMillis = nowMillis,
                    previousSpeedBytesPerSec = speedBytesPerSec,
                )
            }
            previousBytes = query.bytesDownloaded
            previousAtMillis = nowMillis
            updateSnapshot { snapshot ->
                snapshot?.withProgress(
                    UpdateDownloadProgress(
                        bytesDownloaded = query.bytesDownloaded,
                        totalBytes = query.totalBytes,
                        speedBytesPerSec = speedBytesPerSec,
                        paused = paused,
                    )
                )
            }
            when (query.status) {
                DownloadManager.STATUS_SUCCESSFUL -> {
                    updateSnapshot { it?.finish(success = true) }
                    state = AppUpdateUiState.ReadyToInstall
                    return
                }
                DownloadManager.STATUS_FAILED -> {
                    updateSnapshot { it?.finish(success = false) }
                    state = AppUpdateUiState.DownloadFailed
                    return
                }
            }
            delay(500)
        }
    }

    /** 点击「安装」：无权限先引导授权（返回 false），有权限直接拉起安装器。 */
    fun onInstallClick(context: Context): Boolean {
        if (!AppUpdateInstaller.canInstall(context)) {
            AppUpdateInstaller.requestInstallPermission(context)
            return false
        }
        return AppUpdateInstaller.installApk(context)
    }

    /** 关闭弹窗时回到初始态，保留 info 与下载快照供下次打开展示。 */
    fun reset() {
        pollJob?.cancel()
        state = AppUpdateUiState.Idle
    }
}

/** 检查结果 → UI 状态/信息 的唯一映射，标题与正文都只读 [AppUpdateUiState]。 */
internal data class AppUpdateCheckUi(
    val state: AppUpdateUiState,
    val info: AppUpdateInfo?,
)

internal fun mapCheckResult(result: AppUpdateCheckResult): AppUpdateCheckUi = when (result) {
    is AppUpdateCheckResult.Available -> AppUpdateCheckUi(AppUpdateUiState.Available, result.info)
    AppUpdateCheckResult.UpToDate -> AppUpdateCheckUi(AppUpdateUiState.UpToDate, null)
    AppUpdateCheckResult.Failed -> AppUpdateCheckUi(AppUpdateUiState.CheckFailed, null)
}

@Composable
internal fun rememberAppUpdateController(): AppUpdateController {
    val scope = rememberCoroutineScope()
    return remember(scope) { AppUpdateController(scope) }
}

/**
 * 关于页的检查更新弹窗。
 *
 * 一个弹窗承载全部状态：Checking / UpToDate / CheckFailed / Available / Downloading /
 * ReadyToInstall / DownloadFailed，按 [controller.state] 切换内容与按钮。
 * 标题与正文都只依据 [controller.state]，避免互斥状态出现矛盾文案。
 * 下载相关状态额外展示竞速线路列表与真实进度（见 [UpdateDownloadSection]）。
 */
@Composable
internal fun AppUpdateDialog(
    controller: AppUpdateController,
    onDismiss: () -> Unit,
) {
    val state = controller.state
    val info = controller.info
    val downloadSnapshot = controller.downloadSnapshot
    val appContext = LocalContext.current.applicationContext

    AlertDialog(
        onDismissRequest = {
            controller.reset()
            onDismiss()
        },
        title = {
            Text(
                when {
                    state == AppUpdateUiState.Checking ->
                        stringResource(R.string.about_update_checking)
                    state == AppUpdateUiState.ReadyToInstall ->
                        stringResource(R.string.about_update_ready_title)
                    state == AppUpdateUiState.Downloading ->
                        stringResource(R.string.about_update_downloading_title)
                    state == AppUpdateUiState.DownloadFailed ->
                        stringResource(R.string.about_update_download_failed_title)
                    state == AppUpdateUiState.CheckFailed ->
                        stringResource(R.string.about_update_check_failed_title)
                    info != null ->
                        stringResource(R.string.about_update_new_version_title, info.latestVersion)
                    else ->
                        stringResource(R.string.about_update_up_to_date_title)
                }
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when {
                    state == AppUpdateUiState.Checking ->
                        Text(stringResource(R.string.about_update_checking_message))

                    state == AppUpdateUiState.Downloading -> {
                        if (downloadSnapshot != null) {
                            UpdateDownloadSection(downloadSnapshot)
                        } else {
                            Text(stringResource(R.string.about_update_downloading_message))
                        }
                    }

                    state == AppUpdateUiState.ReadyToInstall -> {
                        Text(stringResource(R.string.about_update_ready_message))
                        downloadSnapshot?.let { UpdateDownloadSection(it) }
                    }

                    state == AppUpdateUiState.DownloadFailed -> {
                        Text(stringResource(R.string.about_update_download_failed_message))
                        downloadSnapshot?.let { UpdateDownloadSection(it) }
                    }

                    state == AppUpdateUiState.CheckFailed ->
                        Text(stringResource(R.string.about_update_check_failed_message))

                    info != null && state == AppUpdateUiState.Available -> {
                        Text(
                            stringResource(
                                R.string.about_update_current_version,
                                info.currentVersion
                            )
                        )
                        if (info.releaseNotes.isNotBlank()) {
                            Text(info.releaseNotes)
                        }
                    }

                    else -> Text(
                        stringResource(
                            R.string.about_update_up_to_date_message,
                            BuildConfig.VERSION_NAME
                        )
                    )
                }
            }
        },
        confirmButton = {
            when (state) {
                AppUpdateUiState.Available -> HapticTextButton(
                    onClick = {
                        if (info?.apkUrl != null) {
                            controller.download(appContext)
                        } else {
                            // Release 没挂 APK 资产，引导去网页下载
                            info?.releaseUrl?.let { url ->
                                appContext.tryStartActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
                            }
                        }
                    }
                ) {
                    Text(
                        if (info?.apkUrl != null) {
                            stringResource(R.string.about_update_action_download)
                        } else {
                            stringResource(R.string.about_update_action_open_release)
                        }
                    )
                }
                AppUpdateUiState.ReadyToInstall -> HapticTextButton(
                    onClick = { controller.onInstallClick(appContext) }
                ) {
                    Text(stringResource(R.string.about_update_action_install))
                }
                AppUpdateUiState.DownloadFailed -> HapticTextButton(
                    onClick = { controller.download(appContext) }
                ) {
                    Text(stringResource(R.string.about_update_action_retry))
                }
                AppUpdateUiState.CheckFailed -> HapticTextButton(
                    onClick = { controller.check() }
                ) {
                    Text(stringResource(R.string.about_update_action_retry))
                }
                else -> Unit
            }
        },
        dismissButton = {
            HapticTextButton(onClick = {
                controller.reset()
                onDismiss()
            }) {
                Text(stringResource(R.string.about_update_action_close))
            }
        }
    )
}

/**
 * 竞速 + 下载进度可视化：线路列表（探测中转圈、胜出高亮打勾、失败/取消
 * 灰显并标注耗时）、回退直连提示、进度条与百分比/字节数/速度。
 */
@Composable
private fun UpdateDownloadSection(snapshot: UpdateDownloadSnapshot) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            snapshot.phase == UpdateDownloadPhase.Probing -> Text(
                text = stringResource(R.string.about_update_racing_message),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            snapshot.fallbackNotice -> Text(
                text = stringResource(R.string.about_update_fallback_message),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
            else -> Unit
        }
        snapshot.lines.forEach { line -> UpdateLineRow(line) }
        if (snapshot.phase != UpdateDownloadPhase.Probing) {
            UpdateProgressBlock(snapshot)
        }
    }
}

/** 一条线路：状态图标 + 名称 + 状态文案/探测耗时，胜出线路整行高亮。 */
@Composable
private fun UpdateLineRow(line: UpdateLineState) {
    val isWinner = line.status == UpdateLineStatus.Winner
    val isDimmed = line.status == UpdateLineStatus.Failed ||
        line.status == UpdateLineStatus.Cancelled
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (isWinner) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                }
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier.size(20.dp),
            contentAlignment = Alignment.Center,
        ) {
            when (line.status) {
                UpdateLineStatus.Probing -> CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                )
                UpdateLineStatus.Winner -> Text(
                    text = "✓",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                UpdateLineStatus.Failed -> Text(
                    text = "✕",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.error,
                )
                UpdateLineStatus.Waiting, UpdateLineStatus.Cancelled -> Text(
                    text = "–",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            text = updateLineLabel(line.endpointId),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (isWinner) FontWeight.SemiBold else FontWeight.Normal,
            color = when {
                isWinner -> MaterialTheme.colorScheme.onPrimaryContainer
                isDimmed -> MaterialTheme.colorScheme.onSurfaceVariant
                else -> MaterialTheme.colorScheme.onSurface
            },
        )
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = updateLineStatusLabel(line.status),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (isWinner) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isWinner) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            line.elapsedMillis?.let { elapsed ->
                Text(
                    text = stringResource(R.string.about_update_line_elapsed, elapsed),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun updateLineLabel(endpointId: String): String = when (endpointId) {
    "github" -> stringResource(R.string.about_update_line_github)
    "gh-proxy" -> stringResource(R.string.about_update_line_gh_proxy)
    "ghfast" -> stringResource(R.string.about_update_line_ghfast)
    else -> endpointId
}

@Composable
private fun updateLineStatusLabel(status: UpdateLineStatus): String = when (status) {
    UpdateLineStatus.Waiting -> stringResource(R.string.about_update_line_waiting)
    UpdateLineStatus.Probing -> stringResource(R.string.about_update_line_probing)
    UpdateLineStatus.Winner -> stringResource(R.string.about_update_line_winner)
    UpdateLineStatus.Failed -> stringResource(R.string.about_update_line_failed)
    UpdateLineStatus.Cancelled -> stringResource(R.string.about_update_line_cancelled)
}

/** 进度条 + 百分比/等待状态 + 已下载/总大小与速度，全部来自真实采样。 */
@Composable
private fun UpdateProgressBlock(snapshot: UpdateDownloadSnapshot) {
    val progress = snapshot.progress
    val barFraction = progress.fraction
        ?: if (snapshot.phase == UpdateDownloadPhase.Completed) 1f else null
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (barFraction != null) {
            LinearProgressIndicator(
                progress = { barFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
            )
        } else {
            // 总大小未知：不确定进度条，字节数照常如实显示
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = updateProgressHeadline(snapshot),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = updateProgressDetail(snapshot),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun updateProgressHeadline(snapshot: UpdateDownloadSnapshot): String {
    val progress = snapshot.progress
    val percent = progress.percent
    return when {
        progress.paused -> stringResource(R.string.about_update_progress_paused)
        percent != null ->
            stringResource(R.string.about_update_progress_percent, percent)
        snapshot.phase == UpdateDownloadPhase.Completed ->
            stringResource(R.string.about_update_progress_percent, 100)
        else -> stringResource(R.string.about_update_progress_waiting)
    }
}

@Composable
private fun updateProgressDetail(snapshot: UpdateDownloadSnapshot): String {
    val progress = snapshot.progress
    val bytesText = if (progress.totalBytes > 0L) {
        stringResource(
            R.string.about_update_progress_bytes,
            formatFileSize(progress.bytesDownloaded),
            formatFileSize(progress.totalBytes),
        )
    } else {
        stringResource(
            R.string.about_update_progress_bytes_unknown,
            formatFileSize(progress.bytesDownloaded),
        )
    }
    return if (snapshot.phase == UpdateDownloadPhase.Downloading &&
        progress.speedBytesPerSec > 0L
    ) {
        bytesText + " · " + stringResource(
            R.string.about_update_progress_speed,
            formatFileSize(progress.speedBytesPerSec),
        )
    } else {
        bytesText
    }
}

/**
 * 启动静默检查的弹窗宿主：主界面顶层放一次即可。
 *
 * 进程内只检查一次：启动延迟数秒后请求远端版本，发现新版本时经
 * [AppUpdateNotifier] 弹窗提示（确认按钮跳 Release 网页，完整下载流程
 * 在关于页里做）；检查失败完全静默，不打扰使用。
 */
@Composable
fun AppUpdateAutoCheckHost() {
    val pending by AppUpdateNotifier.pendingUpdate.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val update = pending ?: return
    AlertDialog(
        onDismissRequest = { AppUpdateNotifier.dismiss() },
        title = {
            Text(stringResource(R.string.about_update_new_version_title, update.latestVersion))
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    stringResource(
                        R.string.about_update_current_version,
                        update.currentVersion
                    )
                )
                if (update.releaseNotes.isNotBlank()) {
                    Text(update.releaseNotes)
                }
            }
        },
        confirmButton = {
            HapticTextButton(onClick = {
                context.tryStartActivity(
                    Intent(Intent.ACTION_VIEW, update.releaseUrl.toUri())
                )
                AppUpdateNotifier.dismiss()
            }) {
                Text(stringResource(R.string.about_update_action_view_release))
            }
        },
        dismissButton = {
            HapticTextButton(onClick = { AppUpdateNotifier.dismiss() }) {
                Text(stringResource(R.string.about_update_action_dismiss))
            }
        }
    )
}
