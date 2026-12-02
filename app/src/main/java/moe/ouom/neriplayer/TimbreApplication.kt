package moe.ouom.neriplayer

/*
 * NeriPlayer - A unified Android player for streaming music and videos from multiple online platforms.
 * Copyright (C) 2025-2025 NeriPlayer developers
 * https://github.com/cwuom/NeriPlayer
 *
 * This software is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 3 of the License, or
 * (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this software.
 * If not, see <https://www.gnu.org/licenses/>.
 *
 * File: moe.ouom.neriplayer/TimbreApplication
 * Created: 2025/8/19
 */

import android.app.Application
import android.content.res.Configuration
import android.os.Build
import android.webkit.WebView
import androidx.work.Configuration as WorkConfiguration
import moe.ouom.neriplayer.activity.UsbDeviceAttachHandling
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.core.di.player.installPlayerDependencies
import moe.ouom.neriplayer.core.di.player.installPlaybackStatsCaptureBarrier
import moe.ouom.neriplayer.core.download.GlobalDownloadManager
import moe.ouom.neriplayer.core.download.ManagedDownloadStorage
import moe.ouom.neriplayer.core.download.execution.scheduling.ids.newDownloadWorkManagerConfigurationBuilder
import moe.ouom.neriplayer.core.download.execution.uidt.UidtDownloadJobService
import moe.ouom.neriplayer.core.download.storage.backend.recoverInterruptedManagedTemporaryWrites
import moe.ouom.neriplayer.lyrics.lyricon.LyriconManager
import moe.ouom.neriplayer.common.logging.NPLogger
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.core.player.lyrics.FloatingLyricsOverlayManager
import moe.ouom.neriplayer.core.startup.AppStartupWorkGate
import moe.ouom.neriplayer.core.startup.app.AppImageLoaderInitializer
import moe.ouom.neriplayer.core.startup.app.AppProcessClassifier
import moe.ouom.neriplayer.core.startup.app.AppStartupPlanner
import moe.ouom.neriplayer.core.startup.app.WebViewDataDirectorySuffix
import moe.ouom.neriplayer.core.startup.app.YouTubeMusicUiGatewayInitializer
import moe.ouom.neriplayer.core.player.shizuku.AndroidRuntimeCompatibility
import moe.ouom.neriplayer.data.auth.youtube.YouTubeAuthRotationWorker
import moe.ouom.neriplayer.data.local.media.metadata.LocalMediaMetadataRecoveryStore
import moe.ouom.neriplayer.data.playlist.favorite.FavoritePlaylistRepository
import moe.ouom.neriplayer.data.settings.playback.readPlaybackPreferenceSnapshotSync
import moe.ouom.neriplayer.util.crash.AnrWatchdog
import moe.ouom.neriplayer.core.crash.ExceptionHandler
import moe.ouom.neriplayer.common.locale.LanguageManager
import moe.ouom.neriplayer.util.crash.NativeCrashHandler
import moe.ouom.neriplayer.core.startup.safemode.SafeModeManager
import moe.ouom.neriplayer.ui.feedback.AppFeedback
import moe.ouom.neriplayer.widget.PlaybackWidgetUpdater

class TimbreApplication : Application(), WorkConfiguration.Provider {
    @Volatile
    private var normalComponentsInitialized = false

    override val workManagerConfiguration: WorkConfiguration
        get() = newDownloadWorkManagerConfigurationBuilder()
            // 系统可能在重启恢复旧任务时拒绝调度，不能让库异常穿透到进程
            .setSchedulingExceptionHandler { error ->
                NPLogger.e(
                    "NERI-WorkManager",
                    "系统暂时拒绝后台任务调度，保留持久下载队列等待恢复: " +
                        error.message,
                    error
                )
            }
            .build()

    override fun onCreate() {
        super.onCreate()
        AndroidRuntimeCompatibility.installHiddenApiExemptions()
        AppFeedback.initialize(this)
        installPlayerDependencies(this)
        // 冷启动首个播放点击可能早于 Compose 的 SideEffect, 先把 Application 绑给播放器
        PlayerManager.bindApplication(this)
        val runningInMainProcess = AppProcessClassifier.isMainProcess(
            currentProcessName = getProcessName(),
            configuredMainProcessName = applicationInfo.processName,
            packageName = packageName
        )
        installPlaybackStatsCaptureBarrier(runningInMainProcess)
        configureWebViewDataDirectoryIfNeeded(runningInMainProcess)

        // 初始化语言设置
        LanguageManager.init(this)
        val startupPlan = AppStartupPlanner.plan(
            runningInMainProcess = runningInMainProcess,
            safeModeRequested = runningInMainProcess && SafeModeManager.shouldEnterSafeMode(this)
        )
        if (startupPlan.shouldCapturePreviousAnr) {
            AnrWatchdog.capturePreviousAnrIfNeeded(this)
        }
        ExceptionHandler.init(
            this,
            installNativeCrashHandler = startupPlan.shouldInstallNativeCrashHandler
        )

        NPLogger.i(
            "TimbreApplication",
            "startup plan: main=$runningInMainProcess safeMode=${startupPlan.enterSafeMode} " +
                "initNormal=${startupPlan.shouldInitializeNormalComponents}"
        )
        if (!startupPlan.shouldInitializeNormalComponents) {
            return
        }
        initializeNormalComponents()
        if (shouldTrimUidtPendingJobs(runningInMainProcess, Build.VERSION.SDK_INT)) {
            AppContainer.launchBackgroundIo {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    UidtDownloadJobService.trimPendingJobs(this@TimbreApplication)
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        LanguageManager.applyLanguage(this)
        if (AppProcessClassifier.isMainProcess(
                currentProcessName = getProcessName(),
                configuredMainProcessName = applicationInfo.processName,
                packageName = packageName,
            )
        ) {
            PlaybackWidgetUpdater.refreshForConfigurationChange(this)
        }
    }

    private fun configureWebViewDataDirectoryIfNeeded(runningInMainProcess: Boolean) {
        if (runningInMainProcess) {
            return
        }
        WebView.setDataDirectorySuffix(
            WebViewDataDirectorySuffix.forProcess(getProcessName())
        )
    }

    internal fun initializeNormalComponents() {
        NPLogger.i("TimbreApplication", "initializeNormalComponents start")
        if (normalComponentsInitialized) return
        synchronized(this) {
            if (normalComponentsInitialized) {
                return@synchronized
            }

            NativeCrashHandler.init(this)
            AppContainer.initialize(this)
            // LX 自定义源：文件落盘 + 脚本初始化不阻塞启动（失败仅记日志，兜底链保持休眠）。
            // 不等交互门槛：脚本 init 只读 filesDir 与求值 JS，并不依赖 UI 就绪，等门槛反而拖慢启动。
            AppContainer.launchBackgroundIo {
                runCatching { AppContainer.lxSourceRepository.init() }
                    .onFailure { NPLogger.e("LxSource", "init fail", it) }
            }
            AppContainer.launchBackgroundIo {
                val recoveredMetadataWrites = LocalMediaMetadataRecoveryStore.recoverInterruptedWrites(
                    this@TimbreApplication
                )
                val recoveredTemporaryWrites = recoverInterruptedManagedTemporaryWrites(
                    this@TimbreApplication
                )
                if (recoveredMetadataWrites > 0 || recoveredTemporaryWrites > 0) {
                    NPLogger.i(
                        "TimbreApplication",
                        "启动恢复未完成写入: metadata=$recoveredMetadataWrites, " +
                            "temporary=$recoveredTemporaryWrites"
                    )
                }
            }

            // 后台预热收藏仓库: 首次构造会同步 loadFromDisk, 放到 IO 线程避免首个 UI 触达在主线程读盘
            AppContainer.launchBackgroundIo {
                AppStartupWorkGate.awaitInteractiveContentOrTimeout()
                FavoritePlaylistRepository.getInstance(this@TimbreApplication)
            }
            AppContainer.launchBackgroundIo {
                AppStartupWorkGate.awaitInteractiveContentOrTimeout()
                AppContainer.playHistoryRepo
            }
            // 这些统计仓库首次创建会读取完整快照，预热后详情页不会在主线程首次读盘
            AppContainer.launchBackgroundIo {
                AppStartupWorkGate.awaitInteractiveContentOrTimeout()
                AppContainer.playlistUsageRepo
                AppContainer.localPlaylistPlaybackStatsRepo
                AppContainer.playbackStatsRepo
                AppContainer.trafficStatsRepo
            }
            AppContainer.launchBackgroundIo {
                AppStartupWorkGate.awaitInteractiveContentOrTimeout()
                AppContainer.neteasePlaylistCacheRepo.importLegacyCaches()
                AppContainer.biliFavoriteFolderCacheRepo.importLegacyCaches()
                AppContainer.biliArchiveCacheRepo.importLegacyCaches()
                AppContainer.youtubeMusicPlaylistCacheRepo.importLegacyCaches()
            }
            AppContainer.launchBackgroundIo {
                AppContainer.settingsRepo.usbDeviceAttachHandlingEnabledFlow.collect { enabled ->
                    UsbDeviceAttachHandling.applyComponentState(
                        this@TimbreApplication,
                        enabled
                    )
                }
            }

            // 提前注册前后台回调, 避免等播放器初始化后才开始统计 Activity 状态
            FloatingLyricsOverlayManager.initialize(this)
            ManagedDownloadStorage.initialize(this)

            YouTubeMusicUiGatewayInitializer.initialize()

            // WorkManager 首次 getInstance() 会同步打开/迁移它的 Room 数据库；
            // 若在主线程做会阻塞首帧，无论是否开启动态启动页都会白屏数秒。
            // 会话保活周期任务与全局下载管理器都不参与首帧渲染，移到后台 IO 线程，
            // 首帧之后再做，彻底消除冷启动首帧前的阻塞。
            AppContainer.launchBackgroundIo {
                YouTubeAuthRotationWorker.schedulePeriodicRotation(this@TimbreApplication)
                GlobalDownloadManager.initialize(this@TimbreApplication)
            }

            // 初始化 LyriconManager, 如果用户启用了 Lyricon 功能
            if (readPlaybackPreferenceSnapshotSync(this).lyriconEnabled) {
                LyriconManager.initialize(this)
            }

            AppImageLoaderInitializer.initialize(this)
            normalComponentsInitialized = true
        }
    }
}

internal fun shouldTrimUidtPendingJobs(runningInMainProcess: Boolean, sdkInt: Int): Boolean {
    return runningInMainProcess && sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
}
