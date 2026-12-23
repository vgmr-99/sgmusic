package moe.ouom.neriplayer.ui

import android.content.Intent
import android.net.Uri
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.media3.common.Player
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.activity.MainActivity
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.core.player.service.AudioPlayerService
import moe.ouom.neriplayer.core.startup.debug.DebugBuildWarningRepository
import moe.ouom.neriplayer.data.local.media.LocalSongSupport
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.settings.SettingsRepository
import moe.ouom.neriplayer.testutil.MediaBrowserIsolationRule
import moe.ouom.neriplayer.testutil.assumeComposeHostAvailable
import moe.ouom.neriplayer.testutil.grantRuntimePermissions
import moe.ouom.neriplayer.testutil.playbackRuntimePermissions
import org.junit.After
import org.junit.AssumptionViolatedException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.ClassRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import moe.ouom.neriplayer.R as AppR

@RunWith(AndroidJUnit4::class)
class PlaybackFailureLimitTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private val observerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val createdFiles = mutableListOf<File>()
    private var originalRepeatMode = Player.REPEAT_MODE_OFF
    private var originalShuffle = false

    /**
     * shard2 失败 annotation 为空且超时断言本身带消息，说明失败不在
     * awaitStoppedWithoutSongChanges 的超时处，而是无消息断言
     * （isAcknowledged / isPlaying）或 setUp/tearDown 的空消息异常。
     * 所有阶段统一带 stage= 标记再抛，下次 annotation 可直接定位。
     */
    private var currentStage = "init"

    private fun <T> stage(stage: String, block: () -> T): T {
        currentStage = stage
        // 空 failure（进程被杀/native crash/instrumentation 中断）时异常
        // 包装带不出 stage；同步打 logcat 供报告 artifact 定位最后一步
        Log.i("PlaybackFailureLimit", "stage=$stage pid=${Process.myPid()}")
        return try {
            block()
        } catch (error: AssumptionViolatedException) {
            throw error
        } catch (error: Throwable) {
            if (error is AssertionError && error.message?.contains("stage=") == true) throw error
            throw AssertionError(
                "stage=$stage, original=${error.javaClass.name}: ${error.message}, " +
                    "playWhenReady=${runCatching { PlayerManager.playWhenReadyFlow.value }.getOrNull()}, " +
                    "isPlaying=${runCatching { PlayerManager.isPlayingFlow.value }.getOrNull()}, " +
                    "mediaUrl=${runCatching { PlayerManager.currentMediaUrlFlow.value }.getOrNull()}, " +
                    "currentSong=${runCatching { PlayerManager.currentSongFlow.value?.name }.getOrNull()}, " +
                    "repeatMode=${runCatching { PlayerManager.repeatModeFlow.value }.getOrNull()}",
                error
            )
        }
    }

    @Before
    fun setUp() {
        stage("setUp:assume-host") { assumeComposeHostAvailable() }
        stage("setUp:accept-startup-screens") { acceptStartupScreens() }
        stage("setUp:grant-permissions") {
            grantRuntimePermissions(*playbackRuntimePermissions())
        }
        stage("setUp:player-initialize") {
            composeRule.runOnIdle {
                PlayerManager.release()
                PlayerManager.initialize(composeRule.activity.application)
                originalRepeatMode = PlayerManager.repeatModeFlow.value
                // shuffle 残留会打乱切歌顺序/计数，钉住顺序播放
                originalShuffle = PlayerManager.shuffleModeFlow.value
                PlayerManager.setShuffle(false)
            }
        }
    }

    @After
    fun tearDown() {
        // 每步独立 stage 包装并收集失败：某步抛空消息异常不能吞掉后续清理，
        // 也不能让 annotation 为空；首个失败带 stage 抛出、其余 suppressed
        val failures = mutableListOf<Throwable>()
        fun cleanup(stageName: String, action: () -> Unit) {
            runCatching { stage(stageName, action) }.exceptionOrNull()?.let(failures::add)
        }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        cleanup("tearDown:cancel-observer") { observerScope.cancel() }
        // 先停播放再关 Activity：失败循环/解码器仍活跃时先 close scenario
        // 会让 service 与窗口销毁竞态，放大进程级中断（空 failure）风险
        cleanup("tearDown:pause-before-close") {
            instrumentation.runOnMainSync { PlayerManager.pause() }
        }
        cleanup("tearDown:close-scenario") { composeRule.activityRule.scenario.close() }
        cleanup("tearDown:stop-service") {
            instrumentation.runOnMainSync {
                context.stopService(Intent(context, AudioPlayerService::class.java))
            }
            composeRule.waitUntil(15_000L) { !AudioPlayerService.isInstanceActiveForDiagnostics() }
        }
        cleanup("tearDown:restore-player-state") {
            instrumentation.runOnMainSync {
                try {
                    cycleRepeatModeTo(originalRepeatMode)
                    PlayerManager.setShuffle(originalShuffle)
                } finally {
                    PlayerManager.release()
                }
            }
        }
        cleanup("tearDown:delete-files") { createdFiles.forEach(File::delete) }
        if (failures.isNotEmpty()) {
            val first = failures.first()
            failures.drop(1).forEach(first::addSuppressed)
            throw first
        }
    }

    @Test
    fun repeatAllQueueOfUndecodableLocalFilesStopsAtFailureLimit() {
        val songs = stage("test:create-undecodable-songs") {
            (1..3).map(::createUndecodableLocalSong)
        }
        val songChanges = AtomicInteger()
        stage("test:set-repeat-all") {
            composeRule.runOnIdle {
                cycleRepeatModeTo(Player.REPEAT_MODE_ALL)
                assertEquals(
                    "stage=test:set-repeat-all, repeatMode 应切到 REPEAT_MODE_ALL",
                    Player.REPEAT_MODE_ALL, PlayerManager.repeatModeFlow.value
                )
            }
        }
        stage("test:start-song-observer") {
            observerScope.launch {
                PlayerManager.currentSongFlow.map { song -> song?.id }.distinctUntilChanged().drop(1)
                    .collect { songChanges.incrementAndGet() }
            }
        }
        stage("test:play-playlist") {
            composeRule.runOnIdle {
                PlayerManager.playPlaylist(songs, startIndex = 0)
            }
        }

        // 每首都能解析出本地 URI 但无法解码，循环队列必须在连续失败上限处停止
        val settledChanges = stage("test:await-stopped") {
            awaitStoppedWithoutSongChanges(songChanges)
        }

        stage("test:assert-failure-limit") {
            // 首次进入队列可能从恢复的旧曲目切换一次，其余每次切歌都对应一次失败
            assertTrue(
                "stage=test:assert-failure-limit, expected at most " +
                    "${MAX_CONSECUTIVE_FAILURES + 1} track switches, got $settledChanges",
                settledChanges <= MAX_CONSECUTIVE_FAILURES + 1
            )
            // 停止条件看的是 playWhenReady/mediaUrl，isPlaying 可能稍晚落下；
            // 先条件等待再断言，避免瞬时采样把竞态误报成无消息失败
            runCatching {
                composeRule.waitUntil(15_000L) { !PlayerManager.isPlayingFlow.value }
            }
            assertTrue(
                "stage=test:assert-failure-limit, 失败上限停止后 isPlaying 应为 false: " +
                    "isPlaying=${PlayerManager.isPlayingFlow.value}, " +
                    "playWhenReady=${PlayerManager.playWhenReadyFlow.value}, " +
                    "mediaUrl=${PlayerManager.currentMediaUrlFlow.value}, " +
                    "currentSong=${PlayerManager.currentSongFlow.value?.name}, " +
                    "changes=$settledChanges",
                !PlayerManager.isPlayingFlow.value
            )
        }
    }

    /** 切歌间隙也会短暂满足停止条件，因此要求整个静默期内不再切歌 */
    private fun awaitStoppedWithoutSongChanges(songChanges: AtomicInteger): Int {
        val deadline = SystemClock.elapsedRealtime() + FAILURE_LIMIT_TIMEOUT_MS
        var observedChanges = -1
        var quietSinceMs = 0L
        while (true) {
            val currentChanges = songChanges.get()
            val nowMs = SystemClock.elapsedRealtime()
            if (currentChanges != observedChanges) {
                observedChanges = currentChanges
                quietSinceMs = nowMs
            }
            val stopped = !PlayerManager.playWhenReadyFlow.value &&
                PlayerManager.currentMediaUrlFlow.value == null
            if (stopped && nowMs - quietSinceMs >= QUIET_PERIOD_MS) return currentChanges
            assertTrue(
                "playback did not stop at failure limit: changes=$currentChanges, " +
                    "playWhenReady=${PlayerManager.playWhenReadyFlow.value}, " +
                    "isPlaying=${PlayerManager.isPlayingFlow.value}, " +
                    "mediaUrl=${PlayerManager.currentMediaUrlFlow.value}, " +
                    "currentSong=${PlayerManager.currentSongFlow.value?.name}, " +
                    "repeatMode=${PlayerManager.repeatModeFlow.value}",
                nowMs < deadline
            )
            Thread.sleep(POLL_INTERVAL_MS)
        }
    }

    private fun cycleRepeatModeTo(mode: Int) {
        repeat(3) {
            if (PlayerManager.repeatModeFlow.value != mode) PlayerManager.cycleRepeatMode()
        }
    }

    private fun acceptStartupScreens() {
        val context = composeRule.activity
        val settingsRepository = SettingsRepository(context.applicationContext)
        val warningRepository = DebugBuildWarningRepository(context.applicationContext)
        stage("setUp:acknowledge-warning-and-accept-startup") {
            runBlocking {
                warningRepository.acknowledge()
                assertTrue(
                    "stage=setUp:acknowledge-warning, acknowledge 后 isAcknowledged 应为 true",
                    warningRepository.isAcknowledged()
                )
                settingsRepository.setDisclaimerAccepted(true)
                settingsRepository.setStartupOnboardingCompleted(true)
            }
        }
        val mainTabLabel = context.getString(AppR.string.nav_explore)
        val warningTitle = context.getString(R.string.debug_build_warning_title)
        stage("setUp:wait-main-tab-without-warning") {
            composeRule.waitUntil(timeoutMillis = STARTUP_SCREEN_TIMEOUT_MS) {
                composeRule.onAllNodesWithContentDescription(mainTabLabel)
                    .fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithText(warningTitle).fetchSemanticsNodes().isEmpty()
            }
            composeRule.waitForIdle()
        }
    }

    private fun createUndecodableLocalSong(index: Int): SongItem {
        val file = File(composeRule.activity.cacheDir, "failure_limit_$index.mp3")
        // 8KiB 足够让解码器判定不可解码；64KiB 只增加每轮失败的解码/内存压力
        file.writeBytes(ByteArray(8 * 1024) { position -> (position * 31 + index).toByte() })
        createdFiles += file
        return SongItem(
            id = 9_000L + index,
            name = "failure_limit_$index",
            artist = "androidTest",
            album = LocalSongSupport.LOCAL_ALBUM_IDENTITY,
            albumId = 0L,
            durationMs = 60_000L,
            coverUrl = null,
            mediaUri = Uri.fromFile(file).toString(),
            localFilePath = file.absolutePath
        )
    }

    private companion object {
        @ClassRule
        @JvmField
        val mediaBrowserIsolation: org.junit.rules.TestRule = MediaBrowserIsolationRule()

        const val MAX_CONSECUTIVE_FAILURES = 10
        const val STARTUP_SCREEN_TIMEOUT_MS = 30_000L
        const val FAILURE_LIMIT_TIMEOUT_MS = 45_000L
        const val QUIET_PERIOD_MS = 3_000L
        const val POLL_INTERVAL_MS = 100L
    }
}
