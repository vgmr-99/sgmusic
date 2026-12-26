package moe.ouom.neriplayer.core.update

/**
 * 更新下载可视化的状态模型（纯逻辑，无 Android 依赖，可单测）。
 *
 * 背景：竞速选线与系统 DownloadManager 下载过去对用户完全不可见，
 * 弹窗里只有一句「下载中」。这里把每条线路的探测状态、胜出线路、
 * 回退提示与真实下载字节数收敛成一个不可变快照，UI 只读快照渲染。
 */

/** 一条候选线路在竞速中的状态。 */
enum class UpdateLineStatus {
    /** 已列入候选，探测尚未开始。 */
    Waiting,

    /** 正在探测（与其它线路并发竞速中）。 */
    Probing,

    /** 第一个探测成功，完整下载走这条线路。 */
    Winner,

    /** 探测失败（非 2xx、读不到首字节或异常）。 */
    Failed,

    /** 还没出结果就被胜出线路/超时取消。 */
    Cancelled,
}

/** 一条线路的展示状态；[elapsedMillis] 为探测耗时，未出结果时为 null。 */
data class UpdateLineState(
    val endpointId: String,
    val status: UpdateLineStatus = UpdateLineStatus.Waiting,
    val elapsedMillis: Long? = null,
)

/** 下载整体阶段。 */
enum class UpdateDownloadPhase {
    /** 线路竞速探测中，尚未开始完整下载。 */
    Probing,

    /** 已选线（或回退直连），系统下载器下载中。 */
    Downloading,

    /** 下载完成，可安装。 */
    Completed,

    /** 下载失败，可重试。 */
    Failed,
}

/**
 * 真实下载进度，字节数来自 DownloadManager 查询，不是估算动画。
 *
 * @property bytesDownloaded 已下载字节数
 * @property totalBytes 总字节数；系统还不知道时为 -1（或 0）
 * @property speedBytesPerSec 由相邻两次采样差分平滑得到的速度，0 表示尚无采样
 * @property paused 系统下载器处于等待/暂停（STATUS_PENDING / STATUS_PAUSED）
 */
data class UpdateDownloadProgress(
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = -1L,
    val speedBytesPerSec: Long = 0L,
    val paused: Boolean = false,
) {
    /** 0f..1f 的完成比例；总大小未知时为 null，UI 走不确定进度条。 */
    val fraction: Float?
        get() = if (totalBytes > 0L) {
            (bytesDownloaded.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
        } else {
            null
        }

    /** 整数百分比；总大小未知时为 null。 */
    val percent: Int?
        get() = fraction?.let { (it * 100f).toInt().coerceIn(0, 100) }
}

/**
 * 一次更新下载的完整快照：线路列表 + 阶段 + 进度 + 回退标记。
 *
 * @property fallbackNotice 竞速全部失败/超时、已回退 GitHub 直连交给
 *   系统下载器重试时为 true，UI 必须把这件事说清楚，不能假装选了某条线。
 */
data class UpdateDownloadSnapshot(
    val lines: List<UpdateLineState>,
    val phase: UpdateDownloadPhase = UpdateDownloadPhase.Probing,
    val progress: UpdateDownloadProgress = UpdateDownloadProgress(),
    val fallbackNotice: Boolean = false,
) {
    /** 胜出线路；回退直连或尚未选出时为 null。 */
    val winner: UpdateLineState?
        get() = lines.firstOrNull { it.status == UpdateLineStatus.Winner }

    companion object {
        /** 按候选端点顺序生成初始快照，全部处于等待探测。 */
        fun initial(endpoints: List<UpdateEndpoint>): UpdateDownloadSnapshot =
            UpdateDownloadSnapshot(lines = endpoints.map { UpdateLineState(it.id) })
    }
}

/**
 * 应用一次线路状态事件，返回新快照。
 *
 * 终态（Winner/Failed/Cancelled）不被后续事件覆盖：竞速取消时迟到的
 * 失败回调不能把已胜出/已取消的线路改回去。
 */
fun UpdateDownloadSnapshot.withLineStatus(
    endpointId: String,
    status: UpdateLineStatus,
    elapsedMillis: Long? = null,
): UpdateDownloadSnapshot {
    val updated = lines.map { line ->
        when {
            line.endpointId != endpointId -> line
            line.status.isTerminal() -> line
            else -> line.copy(
                status = status,
                elapsedMillis = elapsedMillis ?: line.elapsedMillis,
            )
        }
    }
    return copy(lines = updated)
}

private fun UpdateLineStatus.isTerminal(): Boolean =
    this == UpdateLineStatus.Winner ||
        this == UpdateLineStatus.Failed ||
        this == UpdateLineStatus.Cancelled

/**
 * 选线结束、开始完整下载。
 *
 * [isFallback] 为 true 时没有胜出线路：仍在探测中的线路一律标为已取消，
 * 并置 [UpdateDownloadSnapshot.fallbackNotice] 供 UI 明示回退直连。
 */
fun UpdateDownloadSnapshot.beginDownload(isFallback: Boolean): UpdateDownloadSnapshot {
    val settled = if (isFallback) {
        lines.map { line ->
            if (line.status.isTerminal()) line
            else line.copy(status = UpdateLineStatus.Cancelled)
        }
    } else {
        lines
    }
    return copy(
        lines = settled,
        phase = UpdateDownloadPhase.Downloading,
        fallbackNotice = isFallback,
    )
}

/** 写入一次真实进度采样；阶段保持不变（完成/失败由 [finish] 收尾）。 */
fun UpdateDownloadSnapshot.withProgress(
    progress: UpdateDownloadProgress,
): UpdateDownloadSnapshot = copy(progress = progress)

/**
 * 下载收尾：成功时把进度补到 100%（总大小已知时），失败保留已下载字节数。
 */
fun UpdateDownloadSnapshot.finish(success: Boolean): UpdateDownloadSnapshot {
    val finalProgress = if (success && progress.totalBytes > 0L) {
        progress.copy(
            bytesDownloaded = progress.totalBytes,
            speedBytesPerSec = 0L,
            paused = false,
        )
    } else {
        progress.copy(speedBytesPerSec = 0L, paused = false)
    }
    return copy(
        phase = if (success) UpdateDownloadPhase.Completed else UpdateDownloadPhase.Failed,
        progress = finalProgress,
    )
}

/**
 * 由相邻两次字节采样计算平滑速度（字节/秒）。
 *
 * 首次采样、时间未推进或字节数倒退（下载器重启任务）时返回 0，
 * 不编造速度；其余情况对瞬时速度做指数平滑，避免数字乱跳。
 */
fun smoothedSpeedBytesPerSec(
    previousBytes: Long,
    previousAtMillis: Long,
    currentBytes: Long,
    currentAtMillis: Long,
    previousSpeedBytesPerSec: Long,
): Long {
    val elapsedMillis = currentAtMillis - previousAtMillis
    val deltaBytes = currentBytes - previousBytes
    if (previousAtMillis <= 0L || elapsedMillis <= 0L || deltaBytes < 0L) return 0L
    val instant = deltaBytes * 1_000L / elapsedMillis
    if (previousSpeedBytesPerSec <= 0L) return instant
    return (previousSpeedBytesPerSec + instant) / 2L
}
