package moe.ouom.neriplayer.ui.theme.reveal

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.PixelCopy
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.platform.graphics.HardwareRendererCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import moe.ouom.neriplayer.R as AppR
import moe.ouom.neriplayer.activity.MainActivity
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.common.locale.LanguageManager
import moe.ouom.neriplayer.core.startup.debug.DebugBuildWarningRepository
import moe.ouom.neriplayer.core.startup.debug.debugBuildWarningDataStore
import moe.ouom.neriplayer.data.model.settings.appearance.AdvancedBlurQuality
import moe.ouom.neriplayer.data.model.settings.appearance.UiStyle
import moe.ouom.neriplayer.data.settings.SettingsRepository
import moe.ouom.neriplayer.data.settings.appearance.PreviewThemePromptRepository
import moe.ouom.neriplayer.data.settings.dataStore
import moe.ouom.neriplayer.data.sync.store.github.SecureTokenStorage
import moe.ouom.neriplayer.data.traffic.hasLikelyInternetAccess
import moe.ouom.neriplayer.navigation.Destinations
import moe.ouom.neriplayer.testutil.EmulatorOfflineNetworkFixture
import moe.ouom.neriplayer.testutil.UiFailureDiagnostics
import moe.ouom.neriplayer.testutil.assumeComposeHostAvailable
import moe.ouom.neriplayer.ui.theme.NeriMotionStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONArray
import org.json.JSONObject

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
class MainActivityThemeRevealContinuityTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    @Test
    fun cleanThemeRoundTripsKeepRealBackgroundsAndNavigationUsable() = verifyRoundTrips(UiStyle.Clean)

    @Test
    fun materialThemeRoundTripsKeepRealBackgroundsAndNavigationUsable() = verifyRoundTrips(UiStyle.Material)

    @Test
    fun cleanMainTabScrollingViewportsReachTheWindowBottom() = verifyRoundTrips(UiStyle.Clean, pageViewportOnly = true)

    @Test
    fun materialMainTabScrollingViewportsReachTheWindowBottom() = verifyRoundTrips(UiStyle.Material, pageViewportOnly = true)

    private fun verifyRoundTrips(style: UiStyle, pageViewportOnly: Boolean = false) {
        assumeTrue("整应用夹具仅在模拟器运行", Build.HARDWARE in setOf("ranchu", "goldfish"))
        assumeNoSyncTargets()
        assumeComposeHostAvailable()
        val settings = SettingsRepository(context)
        val savedSettings = boundedBlocking("read saved settings") { context.dataStore.data.first() }
        val savedWarning = boundedBlocking("read saved warning") { context.debugBuildWarningDataStore.data.first() }
        val savedCaches = CacheNames.map { SavedCache.read(context, it) }
        val savedMotion = NeriMotionStyle.clean
        val savedNightMode = AppCompatDelegate.getDefaultNightMode().let { mode ->
            // UNSPECIFIED 与 FOLLOW_SYSTEM 解析相同，但公开 setter 不接受前者
            if (mode == AppCompatDelegate.MODE_NIGHT_UNSPECIFIED) AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM else mode
        }
        val savedLanguage = LanguageManager.getCurrentLanguage(context)
        val localized = LanguageManager.localizedContext(context, savedLanguage)
        val directory = File(context.cacheDir, "main-theme-reveal-${style.name}-${System.nanoTime()}")
        var network: EmulatorOfflineNetworkFixture? = null
        var scenario: ActivityScenario<MainActivity>? = null
        var noImageFrame: Bitmap? = null
        var viewportDirectory: File? = null
        var failure: Throwable? = null
        val autoAdvance = composeRule.mainClock.autoAdvance
        val drawingWasEnabled = HardwareRendererCompat.isDrawingEnabled()
        stage("start style=$style viewport=$pageViewportOnly drawingWasEnabled=$drawingWasEnabled")
        try {
            // 测试模拟器默认可关闭硬件绘制（HardwareRenderer.setDrawingEnabled）；
            // 只在 captureWindow 里临时打开时，生产路径的 PixelCopy 在主题切换
            // 期间面对的是不产帧的窗口，只能超时走回退。整应用真实背景往返
            // 必须像真机一样全程产帧，结束在 cleanup 恢复原状态。
            if (!drawingWasEnabled) HardwareRendererCompat.setDrawingEnabled(true)
            if (pageViewportOnly) {
                assumeTrue("真实探索 grid 需要普通联网页面，不能用离线 fallback 代替", context.hasLikelyInternetAccess())
            } else {
                network = EmulatorOfflineNetworkFixture.start(context)
            }
            check(directory.mkdirs())
            val background = createBackground(directory)
            stage("write-settings style=$style viewport=$pageViewportOnly")
            boundedBlocking("write test settings") {
                DebugBuildWarningRepository(context).acknowledge()
                PreviewThemePromptRepository(context).answer(enable = false)
                settings.setDisclaimerAccepted(true)
                settings.setStartupOnboardingCompleted(true)
                settings.setDefaultStartDestination(Destinations.Settings.route)
                settings.setUiStyle(style)
                settings.setThemeMode(followSystemDark = false, forceDark = false)
                settings.setDynamicColor(false)
                settings.setUiDensityScale(1f)
                settings.setAdvancedBlurEnabled(true)
                settings.setEnhancedAdvancedBlurEnabled(true)
                settings.setAdvancedBlurQuality(AdvancedBlurQuality.High)
                settings.setBackgroundImageUri(null)
                settings.setBackgroundImageBlur(12f)
                settings.setBackgroundImageAlpha(0.75f)
                if (pageViewportOnly) settings.setInternationalizationEnabled(false)
            }
            stage("launch style=$style")
            val activeScenario = ActivityScenario.launch(MainActivity::class.java)
            scenario = activeScenario
            lateinit var originalActivity: MainActivity
            activeScenario.onActivity { originalActivity = it }
            val settingsLabel = localized.getString(AppR.string.nav_settings)
            val libraryLabel = localized.getString(AppR.string.nav_library)
            val darkAction = localized.getString(CoreCommonR.string.settings_theme_toggle_dark)
            val lightAction = localized.getString(CoreCommonR.string.settings_theme_toggle_light)
            stage("launched await-dark style=$style")
            awaitDisplayed(darkAction)
            navigationTab(settingsLabel).assertIsSelected()
            composeRule.mainClock.autoAdvance = false
            advanceFrames(SettleFrames)
            stage("settled style=$style viewport=$pageViewportOnly")

            if (pageViewportOnly) {
                UiFailureDiagnostics.onFailure("main-page-viewports-${style.name}") {
                    val diagnostics = File(context.cacheDir, "main-page-viewports-${style.name}-${System.nanoTime()}")
                    viewportDirectory = diagnostics
                    assertMainPageViewports(style, activeScenario, localized, diagnostics)
                }
                return
            }

            UiFailureDiagnostics.onFailure("main-theme-reveal-${style.name}") {
                for (withImage in listOf(false, true)) {
                    stage("roundtrip style=$style image=$withImage")
                    boundedBlocking("set background image") { settings.setBackgroundImageUri(background.toURI().toString().takeIf { withImage }) }
                    advanceFrames(SettleFrames)
                    if (withImage) {
                        awaitDisplayed(localized.getString(CoreCommonR.string.cd_app_background))
                        awaitLoadedBackground(activeScenario, checkNotNull(noImageFrame))
                    }
                    val initial = captureWindow(activeScenario)
                    try {
                        assertNonEmpty(initial, "$style image=$withImage initial")
                        if (!withImage) noImageFrame = initial.copy(Bitmap.Config.ARGB_8888, false)
                        toggleAndCapture(settings, activeScenario, originalActivity, darkAction, lightAction, true)
                        toggleAndCapture(settings, activeScenario, originalActivity, lightAction, darkAction, false)
                        val returned = captureWindow(activeScenario)
                        try {
                            assertNonEmpty(returned, "$style image=$withImage returned")
                            assertTrue("浅色往返后必须重新显示当前页面，而非残留深色截图",
                                changedPixelFraction(initial, returned) < 0.15)
                        } finally {
                            returned.recycle()
                        }
                        assertTabsRemainUsable(activeScenario, settingsLabel, libraryLabel)
                        activeScenario.onActivity { assertSame("主题往返不能重建 Activity", originalActivity, it) }
                        assertEquals("测试不应修改当前语言", savedLanguage, LanguageManager.getCurrentLanguage(context))
                    } finally {
                        initial.recycle()
                    }
                }
            }
        } catch (error: Throwable) {
            failure = error
            throw error
        } finally {
            stage("cleanup style=$style failure=${failure != null}")
            val cleanupFailures = mutableListOf<Throwable>()
            fun cleanup(action: () -> Unit) {
                runCatching(action).exceptionOrNull()?.let(cleanupFailures::add)
            }
            cleanup { composeRule.mainClock.autoAdvance = true }
            cleanup { scenario?.let { boundedThread("scenario-close", CleanupTimeoutMs) { it.close() } } }
            cleanup { if (!drawingWasEnabled) HardwareRendererCompat.setDrawingEnabled(false) }
            cleanup { noImageFrame?.recycle() }
            cleanup { boundedBlocking("restore settings") { context.dataStore.updateData { savedSettings } } }
            cleanup { boundedBlocking("restore warning") { context.debugBuildWarningDataStore.updateData { savedWarning } } }
            cleanup {
                runOnMainBounded("restore night mode") {
                    AppCompatDelegate.setDefaultNightMode(savedNightMode)
                    assertEquals("应恢复进程默认夜间模式", savedNightMode, AppCompatDelegate.getDefaultNightMode())
                }
            }
            cleanup { savedCaches.forEach { it.restore(context) } }
            cleanup { NeriMotionStyle.clean = savedMotion }
            cleanup { network?.let { boundedThread("network-close", NetworkCleanupTimeoutMs) { it.close() } } }
            cleanup { check(!directory.exists() || directory.deleteRecursively()) }
            cleanup {
                viewportDirectory?.let { diagnostics ->
                    if (failure == null && cleanupFailures.isEmpty()) {
                        check(!diagnostics.exists() || diagnostics.deleteRecursively())
                    } else {
                        // 失败时保留现场，按日志路径用 run-as 从模拟器取回
                        android.util.Log.e("MainThemeReveal", "viewport diagnostics retained: ${diagnostics.absolutePath}")
                    }
                }
            }
            cleanup { composeRule.mainClock.autoAdvance = autoAdvance }
            if (failure != null) cleanupFailures.forEach(failure::addSuppressed)
            else if (cleanupFailures.isNotEmpty()) {
                val first = cleanupFailures.first()
                cleanupFailures.drop(1).forEach(first::addSuppressed)
                throw first
            }
        }
    }

    private fun assumeNoSyncTargets() {
        val noTargets = runCatching {
            val keysets = setOf("__androidx_security_crypto_encrypted_prefs_key_keyset__",
                "__androidx_security_crypto_encrypted_prefs_value_keyset__")
            val webDavEmpty = context.getSharedPreferences("webdav_secure_prefs", Context.MODE_PRIVATE)
                .all.keys.all { it in keysets }
            val github = SecureTokenStorage(context)
            webDavEmpty && github.isPersistent && github.getToken().isNullOrEmpty() &&
                github.getRepoOwner().isNullOrEmpty() && github.getRepoName().isNullOrEmpty()
        }.getOrDefault(false)
        assumeTrue("专用模拟器不能配置 GitHub 或 WebDAV 同步目标", noTargets)
    }

    private fun assertMainPageViewports(
        style: UiStyle,
        scenario: ActivityScenario<MainActivity>,
        localized: Context,
        directory: File
    ) {
        check(directory.mkdirs())
        val pages = listOf("home" to AppR.string.nav_home, "explore" to AppR.string.nav_explore,
            "settings" to AppR.string.nav_settings)
        val records = JSONArray()
        val failures = mutableListOf<String>()
        var homeControlPassed = false
        for ((page, labelId) in pages) {
            stage("viewport style=$style page=$page")
            val label = localized.getString(labelId)
            navigationTab(label).performClick()
            advanceFrames(SettleFrames)
            navigationTab(label).assertIsSelected()
            val scrolling = composeRule.onAllNodes(
                hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange),
                useUnmergedTree = true
            )
            val nodes = scrolling.fetchSemanticsNodes()
            val displayed = nodes.indices.filter { scrolling[it].isDisplayed() }
            assertEquals("真实当前页面应只有一个竖向滚动视口: $page", 1, displayed.size)
            val node = nodes[displayed.single()]
            val viewport = node.boundsInWindow
            val frame = captureWindow(scenario)
            var screen: Bitmap? = null
            val record = JSONObject().put("page", page).put("style", style.name)
                .put("composeClockMs", composeRule.mainClock.currentTime)
                .put("scrollerBoundsInRoot", node.boundsInRoot.toString())
                .put("scrollerBoundsInWindow", viewport.toString())
            try {
                screen = boundedThread("take-screenshot", ScreenshotTimeoutMs) {
                    checkNotNull(instrumentation.uiAutomation.takeScreenshot())
                }
                File(directory, "$page-window.png").outputStream().use {
                    check(frame.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
                File(directory, "$page-system.png").outputStream().use {
                    check(screen.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
                scenario.onActivity { activity ->
                    val decor = activity.window.decorView
                    val insets = checkNotNull(ViewCompat.getRootWindowInsets(decor))
                    val navigation = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
                    record.put("rootWidth", decor.width).put("rootHeight", decor.height)
                        .put("rootHasFocus", activity.hasWindowFocus())
                        .put("navigationInsets", navigation.toString())
                        .put("tappableInsets", insets.getInsets(WindowInsetsCompat.Type.tappableElement()).toString())
                        .put("imeInsets", insets.getInsets(WindowInsetsCompat.Type.ime()).toString())
                        .put("imeVisible", insets.isVisible(WindowInsetsCompat.Type.ime()))
                        .put("navigationVisible", insets.isVisible(WindowInsetsCompat.Type.navigationBars()))
                        .put("bottomGapPx", decor.height - viewport.bottom)
                    assertTrue("页面测量必须由真实 Activity 持有焦点", activity.hasWindowFocus())
                    assertTrue("页面测量时 IME 必须关闭", !insets.isVisible(WindowInsetsCompat.Type.ime()))
                    assumeTrue("首轮仅验证底部手势导航", navigation.bottom > 0 &&
                        insets.getInsets(WindowInsetsCompat.Type.tappableElement()).bottom == 0)
                    val gap = decor.height - viewport.bottom
                    val reachesBottom = if (page == "home") {
                        gap >= -1f && gap < navigation.bottom - 1f
                    } else abs(gap) <= 1f
                    record.put("bottomOraclePassed", reachesBottom)
                    if (page == "home") {
                        homeControlPassed = reachesBottom
                        record.put("knownHomeOuterVerticalPaddingDp", 4)
                    }
                    if (!reachesBottom) {
                        failures += "$page viewport.bottom=${viewport.bottom}, window.bottom=${decor.height}, nav=${navigation.bottom}"
                    }
                }
            } finally {
                frame.recycle()
                screen?.recycle()
                records.put(record)
                File(directory, "bounds.json").writeText(records.toString(2))
            }
        }
        assertTrue("首页控制必须实际延伸进导航区域: ${failures.joinToString()}", homeControlPassed)
        assertTrue("真实探索/设置滚动视口必须延伸到窗口底部: ${failures.joinToString()}", failures.isEmpty())
    }

    private fun toggleAndCapture(
        settings: SettingsRepository,
        scenario: ActivityScenario<MainActivity>,
        originalActivity: MainActivity,
        action: String,
        nextAction: String,
        dark: Boolean
    ) {
        stage("toggle dark=$dark click")
        composeRule.onNodeWithContentDescription(action).assertIsDisplayed().performClick()
        composeRule.waitUntil(UiTimeoutMs) {
            advanceFrames(1)
            boundedBlocking("read forceDark", FlowTimeoutMs) { settings.forceDarkFlow.first() } == dark
        }
        stage("toggle dark=$dark persisted composeClockMs=${composeRule.mainClock.currentTime}")
        awaitDisplayed(nextAction)
        stage("toggle dark=$dark next-action composeClockMs=${composeRule.mainClock.currentTime}")
        // 从持久化交接后逐帧推进，记录中间画面而不把主机等待解释为响应时延
        advanceFrames(2)
        captureWindow(scenario).let { frame ->
            try { assertNonEmpty(frame, "dark=$dark handoff") } finally { frame.recycle() }
        }
        advanceFrames(8)
        val intermediate = captureWindow(scenario)
        try {
            assertNonEmpty(intermediate, "dark=$dark intermediate")
            advanceFrames(SettleFrames)
            assertEquals(dark, boundedBlocking("read forceDark settled", FlowTimeoutMs) { settings.forceDarkFlow.first() })
            assertEquals(false, boundedBlocking("read followSystemDark", FlowTimeoutMs) { settings.followSystemDarkFlow.first() })
            scenario.onActivity { assertSame(originalActivity, it) }
            val settled = captureWindow(scenario)
            try {
                assertNonEmpty(settled, "dark=$dark settled")
                assertTrue("揭示的中间帧与末帧必须不同，不能直接跳过动画",
                    changedPixelFraction(intermediate, settled) > 0.005)
            } finally {
                settled.recycle()
            }
        } finally {
            intermediate.recycle()
        }
    }

    private fun assertTabsRemainUsable(scenario: ActivityScenario<MainActivity>, settings: String, library: String) {
        val settingsFrame = captureWindow(scenario)
        try {
            navigationTab(library).performClick()
            advanceFrames(SettleFrames)
            navigationTab(library).assertIsSelected()
            val libraryFrame = captureWindow(scenario)
            try {
                assertNonEmpty(libraryFrame, "library after reveal")
                assertTrue("切换标签后画面必须改变，不能被旧主题快照覆盖",
                    changedPixelFraction(settingsFrame, libraryFrame) > 0.01)
            } finally {
                libraryFrame.recycle()
            }
            navigationTab(settings).performClick()
            advanceFrames(SettleFrames)
            navigationTab(settings).assertIsSelected()
        } finally {
            settingsFrame.recycle()
        }
    }

    private fun navigationTab(label: String): SemanticsNodeInteraction = composeRule.onNode(
        hasClickAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected) and
            hasAnyDescendant(hasContentDescription(label)),
        useUnmergedTree = true
    )

    private fun awaitLoadedBackground(scenario: ActivityScenario<MainActivity>, noImage: Bitmap) {
        composeRule.waitUntil(UiTimeoutMs) {
            advanceFrames(1)
            val frame = captureWindow(scenario)
            try { changedPixelFraction(noImage, frame) > 0.03 } finally { frame.recycle() }
        }
    }

    private fun awaitDisplayed(description: String) {
        composeRule.waitUntil(UiTimeoutMs) {
            if (!composeRule.mainClock.autoAdvance) advanceFrames(1)
            val nodes = composeRule.onAllNodesWithContentDescription(description)
            nodes.fetchSemanticsNodes().indices.any { nodes[it].isDisplayed() }
        }
    }

    private fun advanceFrames(count: Int) {
        repeat(count) { composeRule.mainClock.advanceTimeByFrame() }
        // 不在此 waitForIdle：autoAdvance=false 的整应用宿主存在常驻帧回调/重组，
        // idle 可能永不到达且该等待无超时，还会让外层 waitUntil 的超时无法触发
        // （CI 中该宿主曾挂满 60 分钟 job 超时）。advanceTimeByFrame 已同步推进
        // 帧回调与重组；后续语义断言与 captureWindow 自带同步和有界等待。
    }

    private fun stage(name: String) {
        Log.i(TAG, "stage=$name")
    }

    private fun <T> boundedBlocking(
        label: String,
        timeoutMs: Long = IoTimeoutMs,
        block: suspend () -> T
    ): T = try {
        runBlocking { withTimeout(timeoutMs.milliseconds) { block() } }
    } catch (error: TimeoutCancellationException) {
        throw AssertionError("有界等待超时: $label (${timeoutMs}ms)", error)
    }

    private fun <T> boundedThread(label: String, timeoutMs: Long, block: () -> T): T {
        val task = FutureTask(Callable { block() })
        val thread = Thread(task, "theme-reveal-$label").apply { isDaemon = true; start() }
        return try {
            task.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (error: TimeoutException) {
            val stack = thread.stackTrace.joinToString("\n") { "    at $it" }
            Log.e(TAG, "bounded wait timeout: $label (${timeoutMs}ms)\n$stack")
            throw AssertionError("有界等待超时: $label (${timeoutMs}ms)\n$stack", error)
        } catch (error: ExecutionException) {
            throw error.cause ?: error
        }
    }

    private fun runOnMainBounded(label: String, timeoutMs: Long = MainSyncTimeoutMs, block: () -> Unit) {
        val done = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>()
        Handler(Looper.getMainLooper()).post {
            try {
                block()
            } catch (error: Throwable) {
                failure.set(error)
            } finally {
                done.countDown()
            }
        }
        assertTrue(
            "有界等待超时: $label (${timeoutMs}ms), main thread stack:\n" +
                Looper.getMainLooper().thread.stackTrace.joinToString("\n") { "    at $it" },
            done.await(timeoutMs, TimeUnit.MILLISECONDS)
        )
        failure.get()?.let { throw it }
    }

    private fun captureWindow(scenario: ActivityScenario<MainActivity>): Bitmap {
        check(Looper.myLooper() != Looper.getMainLooper())
        val committed = CountDownLatch(1)
        var observer: ViewTreeObserver? = null
        var callback: Runnable? = null
        var registeredAt = 0L
        var width = 0
        var height = 0
        var decorView: View? = null
        lateinit var window: Window
        val drawingEnabled = HardwareRendererCompat.isDrawingEnabled()
        try {
            if (!drawingEnabled) HardwareRendererCompat.setDrawingEnabled(true)
            scenario.onActivity { activity ->
                window = activity.window
                val decor = window.decorView
                decorView = decor
                check(decor.isAttachedToWindow && decor.isHardwareAccelerated)
                width = decor.width
                height = decor.height
                check(width > 0 && height > 0)
                val registeredObserver = decor.viewTreeObserver
                val frameCallback = Runnable { committed.countDown() }
                observer = registeredObserver
                callback = frameCallback
                registeredObserver.registerFrameCommitCallback(frameCallback)
                registeredAt = System.nanoTime()
                // 原生窗口重绘不会推进冻结的 Compose 动画时钟
                decor.invalidate()
            }
            val committedFrame = awaitFrameCommit(committed, decorView, registeredAt)
            assertTrue(
                "主题窗口未提交实际渲染帧 drawingEnabled=${HardwareRendererCompat.isDrawingEnabled()}" +
                    " attached=${decorView?.isAttachedToWindow}" +
                    " hardwareAccelerated=${decorView?.isHardwareAccelerated}" +
                    " visibility=${decorView?.visibility}",
                committedFrame
            )
            val frame = copyWindow(window, width, height)
            Log.i(TAG, "stage=capture-window committed elapsedMs=" +
                "${TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - registeredAt)} config=${frame.config}")
            return frame
        } finally {
            try {
                // 注销是尽力清理：主线程无响应时不能用无界 runOnMainSync 把已定位的失败变成挂死
                runCatching {
                    runOnMainBounded("unregister frame callback", MainSyncTimeoutMs) {
                        val registeredObserver = observer
                        val frameCallback = callback
                        if (registeredObserver != null && registeredObserver.isAlive && frameCallback != null) {
                            registeredObserver.unregisterFrameCommitCallback(frameCallback)
                        }
                    }
                }.onFailure { Log.e(TAG, "unregister frame callback failed", it) }
            } finally {
                if (!drawingEnabled) HardwareRendererCompat.setDrawingEnabled(false)
            }
        }
    }

    private fun awaitFrameCommit(committed: CountDownLatch, decorView: View?, registeredAt: Long): Boolean {
        // 总预算不变（5s）；单次 invalidate 可能被遍历合并、或在绘制刚
        // 重新启用时丢失，分片等待并重复 invalidate 直到预算耗尽
        val deadline = registeredAt + TimeUnit.MILLISECONDS.toNanos(FrameCommitTimeoutMs)
        while (true) {
            val remaining = deadline - System.nanoTime()
            if (remaining <= 0L) return committed.count == 0L
            val slice = minOf(remaining, TimeUnit.MILLISECONDS.toNanos(FrameCommitRetryMs))
            if (committed.await(slice, TimeUnit.NANOSECONDS)) return true
            Handler(Looper.getMainLooper()).post { decorView?.invalidate() }
        }
    }

    private fun copyWindow(window: Window, width: Int, height: Int): Bitmap {
        // 模拟器上单次 PixelCopy 可返回 ERROR_SOURCE_NO_DATA（窗口当下无
        // 可复制帧），与生产捕获同因；有界重试并在每次之间强制重绘，
        // 成功断言不变，全部失败仍按原断言报错并带最后结果码。
        var lastResult = PixelCopy.ERROR_UNKNOWN
        repeat(PixelCopyAttempts) { attempt ->
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val finished = CountDownLatch(1)
            val ownership = Any()
            var abandoned = false
            var completed = false
            var copyResult = PixelCopy.ERROR_UNKNOWN
            try {
                PixelCopy.request(window, bitmap, { result ->
                    synchronized(ownership) {
                        copyResult = result
                        completed = true
                        if (abandoned) bitmap.recycle()
                    }
                    finished.countDown()
                }, Handler(Looper.getMainLooper()))
            } catch (failure: Throwable) {
                bitmap.recycle()
                throw failure
            }
            val finishedInTime = finished.await(PixelCopyTimeoutMs, TimeUnit.MILLISECONDS)
            if (!finishedInTime) {
                synchronized(ownership) {
                    abandoned = true
                    if (completed) bitmap.recycle()
                }
                assertTrue("主题窗口 PixelCopy 超时 attempt=$attempt", false)
            }
            if (copyResult == PixelCopy.SUCCESS) {
                // 目标按 ARGB_8888 分配；防御性归一化，后续 getPixel/copy/compress
                // 永远不碰 Config.HARDWARE 位图
                if (bitmap.config != Bitmap.Config.HARDWARE) return bitmap
                val softwareBitmap = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                bitmap.recycle()
                return checkNotNull(softwareBitmap)
            }
            lastResult = copyResult
            bitmap.recycle()
            Log.i(TAG, "stage=copy-window retry attempt=$attempt result=$copyResult")
            if (attempt < PixelCopyAttempts - 1) {
                Handler(Looper.getMainLooper()).post { window.decorView.invalidate() }
                Thread.sleep(PixelCopyRetryDelayMs)
            }
        }
        assertEquals("主题窗口 PixelCopy 失败", PixelCopy.SUCCESS, lastResult)
        error("unreachable")
    }

    private fun assertNonEmpty(bitmap: Bitmap, stage: String) {
        assertTrue("窗口截图尺寸无效: $stage", bitmap.width > 0 && bitmap.height > 0)
        val samples = samplePixels(bitmap)
        assertTrue("窗口截图缺少不透明内容: $stage", samples.count { Color.alpha(it) >= 250 } > samples.size * 0.95)
        val range = (0..16 step 8).maxOf { shift ->
            samples.maxOf { (it shr shift) and 255 } - samples.minOf { (it shr shift) and 255 }
        }
        // 诊断区分两种单色成因：快照缺失时遮罩以旧主题背景色纯色近全屏
        // 覆盖（均值接近旧背景、不同色极少），与真实页面本身近单色
        // （均值接近当前主题、仍有多种表面色）。阈值与断言本身不变。
        val meanRed = samples.sumOf { Color.red(it) } / samples.size
        val meanGreen = samples.sumOf { Color.green(it) } / samples.size
        val meanBlue = samples.sumOf { Color.blue(it) } / samples.size
        assertTrue(
            "窗口截图为空白或单色: $stage range=$range distinct=${samples.distinct().size}" +
                " meanRgb=($meanRed,$meanGreen,$meanBlue) composeClockMs=${composeRule.mainClock.currentTime}",
            range > 24
        )
    }

    private fun changedPixelFraction(first: Bitmap, second: Bitmap): Double {
        assertEquals(first.width, second.width)
        assertEquals(first.height, second.height)
        val before = samplePixels(first)
        val after = samplePixels(second)
        return before.indices.count { index ->
            maxOf(abs(Color.red(before[index]) - Color.red(after[index])),
                abs(Color.green(before[index]) - Color.green(after[index])),
                abs(Color.blue(before[index]) - Color.blue(after[index]))) > 24
        }.toDouble() / before.size
    }

    private fun samplePixels(bitmap: Bitmap): List<Int> = buildList {
        for (y in 2 until 18) for (x in 1 until 19) {
            add(bitmap.getPixel(bitmap.width * x / 20, bitmap.height * y / 20))
        }
    }

    private fun createBackground(directory: File): File {
        val bitmap = Bitmap.createBitmap(240, 360, Bitmap.Config.ARGB_8888)
        try {
            for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
                bitmap.setPixel(x, y, when ((x / 60 + y / 90) % 3) {
                    0 -> Color.rgb(232, 80, 64)
                    1 -> Color.rgb(48, 120, 224)
                    else -> Color.rgb(240, 192, 48)
                })
            }
            return File(directory, "background.png").also { file ->
                file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            }
        } finally {
            bitmap.recycle()
        }
    }

    private data class SavedCache(val name: String, val values: Map<String, Any>) {
        fun restore(context: Context) {
            val editor = context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear()
            values.forEach { (key, value) ->
                when (value) {
                    is Boolean -> editor.putBoolean(key, value)
                    is String -> editor.putString(key, value)
                    is Int -> editor.putInt(key, value)
                    is Long -> editor.putLong(key, value)
                    is Float -> editor.putFloat(key, value)
                    is Set<*> -> editor.putStringSet(key, stringSet(value))
                    else -> error("不支持的设置镜像类型: $name/$key")
                }
            }
            assertTrue("未恢复设置镜像: $name", editor.commit())
        }

        companion object {
            fun read(context: Context, name: String): SavedCache {
                val preferences: SharedPreferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
                return SavedCache(name, preferences.all.mapValues { (key, value) ->
                    when (value) {
                        is Boolean, is String, is Int, is Long, is Float -> checkNotNull(value)
                        is Set<*> -> stringSet(value)
                        else -> error("不支持的设置镜像类型: $name/$key")
                    }
                })
            }

            private fun stringSet(value: Set<*>): Set<String> = value.map { entry ->
                check(entry is String)
                entry
            }.toSet()
        }
    }

    private companion object {
        const val TAG = "MainThemeReveal"
        const val UiTimeoutMs = 20_000L
        const val IoTimeoutMs = 20_000L
        const val FlowTimeoutMs = 5_000L
        const val MainSyncTimeoutMs = 10_000L
        const val ScreenshotTimeoutMs = 15_000L
        const val FrameCommitTimeoutMs = 5_000L
        const val FrameCommitRetryMs = 500L
        const val PixelCopyTimeoutMs = 5_000L
        const val PixelCopyAttempts = 5
        const val PixelCopyRetryDelayMs = 250L
        const val CleanupTimeoutMs = 30_000L
        const val NetworkCleanupTimeoutMs = 60_000L
        const val SettleFrames = 80
        val CacheNames = listOf("startup_progress_cache", "theme_snapshot_cache",
            "playback_snapshot_cache", "bootstrap_settings_snapshot")
    }
}
