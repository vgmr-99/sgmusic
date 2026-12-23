package moe.ouom.neriplayer.activity

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import android.os.Process
import android.util.Log
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.espresso.Espresso
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.common.locale.LanguageManager
import moe.ouom.neriplayer.common.locale.LanguageManager.Language
import moe.ouom.neriplayer.core.startup.debug.DebugBuildWarningRepository
import moe.ouom.neriplayer.core.startup.debug.debugBuildWarningDataStore
import moe.ouom.neriplayer.data.model.settings.appearance.UiStyle
import moe.ouom.neriplayer.data.settings.SettingsRepository
import moe.ouom.neriplayer.data.settings.appearance.PreviewThemePromptRepository
import moe.ouom.neriplayer.data.settings.dataStore
import moe.ouom.neriplayer.navigation.Destinations
import moe.ouom.neriplayer.ui.screen.tab.settings.navigation.settingsPageTransitionSceneTag
import moe.ouom.neriplayer.ui.screen.tab.settings.page.SettingsPage
import moe.ouom.neriplayer.ui.screen.tab.settings.page.buildSettingsSearchEntries
import moe.ouom.neriplayer.ui.screen.tab.settings.page.searchSettingsEntries
import moe.ouom.neriplayer.ui.screen.tab.settings.page.settingsPageRowTestTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.AssumptionViolatedException
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale
import java.io.File
import moe.ouom.neriplayer.R as AppR

@RunWith(AndroidJUnit4::class)
class MainActivityLanguageContinuityTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    /**
     * 当前阶段标记。shard0 失败 annotation 曾为空（failure 元素无 type/message/text），
     * 说明失败不是带消息的断言/超时，而是无消息断言或 Espresso/Compose 注入类
     * 空消息异常；所有失败统一在 withPreparedActivity 出口带上本标记再抛，
     * 下次 annotation 至少能定位到具体步骤。
     */
    private var currentStage = "init"

    private fun markStage(stage: String) {
        currentStage = stage
        // 空 failure（进程被杀/instrumentation 中断）时内存里的 stage 标记
        // 带不出来；同步打 logcat，报告 artifact 的 logcat 文件可定位最后一步
        Log.i("LanguageContinuity", "stage=$stage pid=${Process.myPid()}")
    }

    /**
     * 语言切换经 LocaleManager.applicationLocales 同步到系统（API 33+），
     * 配置变更广播异步到达；MainActivity 声明了 locale|layoutDirection
     * configChanges 不 recreate，但整树重组/资源重载仍在广播后发生。
     * 点击后先等系统 idle 再断言，避免广播与下一次点击/断言叠加放大
     * 进程压力（空 failure 疑似进程级中断，见 markStage 注释）。
     */
    private fun settleAfterLanguageSwitch() {
        instrumentation.waitForIdleSync()
        composeRule.waitForIdle()
    }

    private fun <T> stage(stage: String, block: () -> T): T {
        markStage(stage)
        return try {
            block()
        } catch (error: AssumptionViolatedException) {
            throw error
        } catch (error: Throwable) {
            throw stagedFailure(stage, error)
        }
    }

    private fun stagedFailure(stage: String, error: Throwable): AssertionError {
        if (error is AssertionError && error.message?.contains("stage=") == true) return error
        return AssertionError(
            "stage=$stage, language=${runCatching { LanguageManager.getCurrentLanguage(context) }.getOrNull()}, " +
                "original=${error.javaClass.name}: ${error.message}",
            error
        )
    }

    @Test
    fun onboardingLanguageRoundTripsKeepActivityAndStepAndLocalizeTheNextDialog() =
        withPreparedActivity(onboarding = true) { scenario, originalActivity ->
            waitForText(label(AppR.string.onboarding_language_title, Language.CHINESE))
            LanguageRoundTrips.forEach { language ->
                val previous = LanguageManager.getCurrentLanguage(context)
                val option = when (language) {
                    Language.CHINESE -> CoreCommonR.string.language_display_chinese
                    Language.ENGLISH -> CoreCommonR.string.language_display_english
                    Language.SYSTEM -> error("此回归只切换显式语言")
                }
                composeRule.onNodeWithText(label(option, previous)).performScrollTo().performClick()
                settleAfterLanguageSwitch()
                waitForText(label(AppR.string.onboarding_language_title, language))
                assertSameActivity(scenario, originalActivity)
                assertStep(language, 1)
                capture("onboarding-${language.code}")

                clickText(AppR.string.onboarding_action_next, language)
                waitForText(label(AppR.string.onboarding_platforms_title, language))
                assertStep(language, 2)
                assertSameActivity(scenario, originalActivity)
                clickText(CoreCommonR.string.action_back, language)
                waitForText(label(AppR.string.onboarding_language_title, language))
                assertStep(language, 1)
            }

            clickText(AppR.string.onboarding_action_next, Language.CHINESE)
            waitForText(label(AppR.string.onboarding_platforms_title, Language.CHINESE))
            assertStep(Language.CHINESE, 2)
            clickText(AppR.string.onboarding_action_next, Language.CHINESE)
            awaitUi {
                composeRule.onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty() ||
                    textIsDisplayed(AppR.string.onboarding_playback_sources_title, Language.CHINESE)
            }
            if (composeRule.onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty()) {
                assertDialogText(AppR.string.onboarding_platforms_no_login_title)
                assertDialogText(AppR.string.onboarding_platforms_no_login_desc)
                clickText(AppR.string.onboarding_platforms_no_login_connect, Language.CHINESE)
                waitForText(label(AppR.string.onboarding_platforms_title, Language.CHINESE))
                assertStep(Language.CHINESE, 2)
            } else {
                // 已有授权时使用播放源说明弹窗，不点击连接、管理或退出账号
                composeRule.onNode(isToggleable()).performScrollTo().performClick()
                awaitUi { composeRule.onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty() }
                assertDialogText(AppR.string.onboarding_playback_sources_confirm_title)
                assertDialogText(AppR.string.onboarding_playback_sources_confirm_desc)
                clickText(CoreCommonR.string.action_cancel, Language.CHINESE)
                assertStep(Language.CHINESE, 3)
            }
            assertSameActivity(scenario, originalActivity)
            assertFalse("语言往返后启动引导仍应未完成", runBlocking {
                SettingsRepository(context).startupOnboardingCompletedFlow.filterNotNull().first()
            })
        }

    @Test
    fun settingsLanguageRoundTripsKeepTheLanguagePageAndLocalizeItsDialog() =
        withPreparedActivity(onboarding = false) { scenario, originalActivity ->
            val languagePage = settingsPageRowTestTag(SettingsPage.Language)
            val homeScene = settingsPageTransitionSceneTag(null)
            waitForTag(homeScene)
            composeRule.onNode(
                androidx.compose.ui.test.hasScrollToIndexAction() and
                    hasAnyAncestor(hasTestTag(homeScene)),
                useUnmergedTree = true
            ).performScrollToNode(hasTestTag(languagePage))
            composeRule.onNodeWithTag(languagePage).performClick()
            val detailScene = settingsPageTransitionSceneTag(SettingsPage.Language)
            waitForTag(detailScene)
            waitForSceneGone(homeScene)

            LanguageRoundTrips.forEach { language ->
                val previous = LanguageManager.getCurrentLanguage(context)
                clickText(CoreCommonR.string.language_setting_title, previous)
                waitForText(label(CoreCommonR.string.language_select_title, previous))
                val option = if (language == Language.CHINESE) {
                    CoreCommonR.string.language_display_chinese
                } else {
                    CoreCommonR.string.language_display_english
                }
                composeRule.onNodeWithText(label(option, previous)).performClick()
                settleAfterLanguageSwitch()
                awaitUi { composeRule.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
                waitForText(label(CoreCommonR.string.language_setting_title, language))
                waitForTag(detailScene)
                assertSameActivity(scenario, originalActivity)
                capture("settings-${language.code}")
            }

            clickText(CoreCommonR.string.language_setting_title, Language.CHINESE)
            waitForText(label(CoreCommonR.string.language_select_title, Language.CHINESE))
            assertDialogText(CoreCommonR.string.language_select_title)
            assertDialogText(CoreCommonR.string.action_close)
            clickText(CoreCommonR.string.action_close, Language.CHINESE)
            waitForTag(detailScene)
            assertSameActivity(scenario, originalActivity)
        }

    @Test
    fun settingsSearchLanguageRoundTripsKeepQueryAndLocalizeTitlesAndCategories() =
        withPreparedActivity(onboarding = false) { scenario, originalActivity ->
            val homeScene = settingsPageTransitionSceneTag(null)
            val languagePage = settingsPageRowTestTag(SettingsPage.Language)
            val detailScene = settingsPageTransitionSceneTag(SettingsPage.Language)
            markStage("settings-search:wait-home")
            waitForTag(homeScene)
            val search = composeRule.onNode(
                hasSetTextAction() and hasAnyAncestor(hasTestTag(homeScene))
            )
            awaitUi("settings-search:search-field-displayed") { search.isDisplayed() }
            markStage("settings-search:set-query")
            // 通过真实输入框更新草稿，避免键盘返回事件干扰设置页返回路径
            search.performSemanticsAction(SemanticsActions.SetText) {
                assertTrue(
                    "设置搜索输入框应接受 SetText 草稿: query=$BluetoothSearchQuery, " +
                        "language=${LanguageManager.getCurrentLanguage(context)}",
                    it(AnnotatedString(BluetoothSearchQuery))
                )
            }
            assertBluetoothSearchResults(Language.CHINESE)

            LanguageRoundTrips.forEach { language ->
                // 转场/重排动画期间行可能尚未稳定显示，条件等待滚动到位后再点
                awaitUi("settings-search:scroll-to-language-row-${language.code}") {
                    settingsHomeList().performScrollToNode(hasTestTag(languagePage))
                    composeRule.onNodeWithTag(languagePage).isDisplayed()
                }
                markStage("settings-search:click-language-row-${language.code}")
                composeRule.onNodeWithTag(languagePage).assertIsEnabled()
                    .performSemanticsAction(SemanticsActions.OnClick) {
                        assertTrue(
                            "语言设置行 OnClick 语义动作应被消费: " +
                                "language=${LanguageManager.getCurrentLanguage(context)}",
                            it()
                        )
                    }
                waitForTag(detailScene)
                waitForSceneGone(homeScene)
                val previous = LanguageManager.getCurrentLanguage(context)
                clickText(CoreCommonR.string.language_setting_title, previous)
                waitForText(label(CoreCommonR.string.language_select_title, previous))
                val option = if (language == Language.CHINESE) {
                    CoreCommonR.string.language_display_chinese
                } else {
                    CoreCommonR.string.language_display_english
                }
                // 对话框入场动画未完成时选项节点可能未显示，直接点击会落空/抛空断言
                waitForText(label(option, previous))
                markStage("settings-search:click-language-option-${language.code}")
                composeRule.onNodeWithText(label(option, previous)).performClick()
                settleAfterLanguageSwitch()
                awaitUi("settings-search:dialog-dismissed-${language.code}") {
                    composeRule.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty()
                }
                waitForText(label(CoreCommonR.string.language_setting_title, language))
                waitForTag(detailScene)
                markStage("settings-search:assert-same-activity-detail-${language.code}")
                assertSameActivity(scenario, originalActivity)

                markStage("settings-search:press-back-${language.code}")
                Espresso.pressBack()
                waitForTag(homeScene)
                waitForSceneGone(detailScene)
                assertBluetoothSearchResults(language)
                markStage("settings-search:assert-same-activity-home-${language.code}")
                assertSameActivity(scenario, originalActivity)
                stage("settings-search:capture-${language.code}") {
                    capture("settings-search-${language.code}")
                }
            }
        }

    private fun settingsHomeList() = composeRule.onNode(
        hasScrollToIndexAction() and hasAnyAncestor(hasTestTag(settingsPageTransitionSceneTag(null)))
    )

    private fun assertBluetoothSearchResults(language: Language) {
        val homeScene = settingsPageTransitionSceneTag(null)
        // 返回首页后列表滚动状态恢复在语言行附近，滚回顶部与重组都需条件等待，
        // 不能在 performScrollToIndex 后立即断言（动画/回收期间节点可能未显示）
        awaitUi("settings-search:results-scroll-top-${language.code}") {
            settingsHomeList().performScrollToIndex(0)
            composeRule.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag(homeScene)))
                .isDisplayed()
        }
        markStage("settings-search:results-query-retained-${language.code}")
        composeRule.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag(homeScene)))
            .assertIsDisplayed().assertTextEquals(BluetoothSearchQuery)
        val resources = localizedContext(language).resources
        // 中文别名的排名不保证蓝牙开关进入前八，按当前语言独立重建期望索引来检查全部实际结果
        val results = searchSettingsEntries(
            entries = buildSettingsSearchEntries(resources),
            query = BluetoothSearchQuery,
            limit = 8
        )
        assertTrue("blueto 应产生真实设置搜索结果", results.isNotEmpty())
        try {
            results.forEach { entry ->
                val title = entry.title
                val category = resources.getString(entry.page.titleRes)
                val result = hasClickAction() and SemanticsMatcher.expectValue(
                    SemanticsProperties.Text,
                    listOf(AnnotatedString(title), AnnotatedString(category))
                ) and hasAnyAncestor(hasTestTag(homeScene))
                // 搜索结果卡是单个 Lazy item，行在卡内下方时一次 scrollToNode 未必
                // 把行本身带入视口；条件等待滚动到行真正显示，再做严格文本断言
                awaitUi("settings-search:result-row-${language.code}-${entry.id}") {
                    settingsHomeList().performScrollToNode(result)
                    composeRule.onNode(result).isDisplayed()
                }
                markStage("settings-search:result-assert-${language.code}-${entry.id}")
                composeRule.onNode(result).assertIsDisplayed().assertTextEquals(title, category)
            }
        } catch (failure: AssertionError) {
            runCatching { settingsHomeList().performScrollToIndex(1) }
            val actualRows = runCatching {
                composeRule.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag(homeScene)))
                    .fetchSemanticsNodes().map { node ->
                        node.config.getOrNull(SemanticsProperties.Text)?.map { it.text }
                    }
            }.getOrNull()
            val expectedRows = results.map { entry ->
                "${entry.id}: ${entry.title} / ${resources.getString(entry.page.titleRes)}"
            }
            throw AssertionError(
                "设置搜索结果不一致，language=${language.code}, query=$BluetoothSearchQuery, " +
                    "expectedTop8=$expectedRows, actualClickableRows=$actualRows",
                failure
            )
        }
        markStage("settings-search:results-scroll-top-final-${language.code}")
        settingsHomeList().performScrollToIndex(0)
        awaitUi("settings-search:results-heading-${language.code}") {
            val headings = composeRule.onAllNodes(
                hasText(label(CoreCommonR.string.settings_title, language)) and
                    hasAnyAncestor(hasTestTag(homeScene))
            )
            headings.fetchSemanticsNodes().indices.any { headings[it].isDisplayed() }
        }
    }

    private fun capture(stage: String) {
        val prefix = InstrumentationRegistry.getArguments().getString("capturePrefix")
            ?.takeIf(String::isNotBlank) ?: return
        val safePrefix = prefix.replace(Regex("[^a-zA-Z0-9_-]"), "-").take(60)
        val directory = checkNotNull(context.getExternalFilesDir(null)) {
            "stage=capture-$stage, externalFilesDir 不可用"
        }
        val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot()) {
            "stage=capture-$stage, takeScreenshot 返回 null"
        }
        try {
            File(directory, "$safePrefix-$stage.png").outputStream().use {
                assertTrue(
                    "stage=capture-$stage, 截图 PNG 压缩应成功",
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                )
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun withPreparedActivity(
        onboarding: Boolean,
        verify: (ActivityScenario<MainActivity>, MainActivity) -> Unit
    ) {
        assertTrue("真实宿主回归只能在模拟器执行", Build.HARDWARE in setOf("ranchu", "goldfish"))
        val settings = SettingsRepository(context)
        val preferences = context.getSharedPreferences("language_settings", Context.MODE_PRIVATE)
        val savedLanguageCode = preferences.getString("selected_language", null)
        val savedLanguage = LanguageManager.getCurrentLanguage(context)
        val savedLocale = Locale.getDefault()
        val localeManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.getSystemService(LocaleManager::class.java)
        } else null
        val savedPlatformLocales = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            localeManager?.applicationLocales
        } else null
        val savedDisclaimer = runBlocking { settings.disclaimerAcceptedFlow.filterNotNull().first() }
        val savedOnboarding = runBlocking { settings.startupOnboardingCompletedFlow.filterNotNull().first() }
        val savedDestination = runBlocking { settings.defaultStartDestinationFlow.first() }
        val savedUiStyle = runBlocking { settings.uiStyleFlow.first() }
        val savedUiDensityScale = runBlocking { settings.uiDensityScaleFlow.first() }
        val savedInternationalization = runBlocking { settings.internationalizationEnabledFlow.first() }
        val savedAutoSource = runBlocking { settings.neteaseAutoSourceSwitchFlow.first() }
        val savedLocalFallback = runBlocking { settings.neteaseLocalSourceFallbackFlow.first() }
        val previewKey = booleanPreferencesKey("preview_theme_prompt_answered")
        val warningKey = booleanPreferencesKey("acknowledged")
        val savedPreview = runBlocking { context.dataStore.data.first()[previewKey] }
        val savedWarning = runBlocking { context.debugBuildWarningDataStore.data.first()[warningKey] }
        var scenario: ActivityScenario<MainActivity>? = null
        var failure: Throwable? = null
        try {
            markStage("fixture-setup:onboarding=$onboarding")
            runBlocking {
                DebugBuildWarningRepository(context).acknowledge()
                PreviewThemePromptRepository(context).answer(enable = false)
                settings.setDisclaimerAccepted(true)
                settings.setStartupOnboardingCompleted(!onboarding)
                settings.setDefaultStartDestination(Destinations.Settings.route)
                settings.setUiStyle(UiStyle.Clean)
                settings.setUiDensityScale(1f)
                // 生产搜索索引按存储值建、期望索引按默认值（false）建，必须钉住一致
                settings.setInternationalizationEnabled(false)
                if (onboarding) settings.setNeteasePlaybackSourceFallback(false)
            }
            instrumentation.runOnMainSync { LanguageManager.setLanguage(context, Language.CHINESE) }
            instrumentation.waitForIdleSync()
            // 回读验证：状态被污染时在这里带信息失败，而不是进 UI 后空断言
            assertEquals(
                "夹具应钉住中文语言", Language.CHINESE,
                LanguageManager.getCurrentLanguage(context)
            )
            runBlocking {
                assertEquals(
                    "夹具应钉住免责声明状态", true,
                    settings.disclaimerAcceptedFlow.filterNotNull().first()
                )
                assertEquals(
                    "夹具应钉住引导完成状态: onboarding=$onboarding", !onboarding,
                    settings.startupOnboardingCompletedFlow.filterNotNull().first()
                )
                assertEquals(
                    "夹具应钉住默认启动页", Destinations.Settings.route,
                    settings.defaultStartDestinationFlow.first()
                )
                assertEquals("夹具应钉住 UI 风格", UiStyle.Clean, settings.uiStyleFlow.first())
                assertEquals(
                    "夹具应钉住 UI 缩放", 1f, settings.uiDensityScaleFlow.first(), 0.0001f
                )
                assertEquals(
                    "夹具应钉住国际化开关", false, settings.internationalizationEnabledFlow.first()
                )
            }
            markStage("fixture-launch:onboarding=$onboarding")
            val activeScenario = ActivityScenario.launch(MainActivity::class.java)
            scenario = activeScenario
            lateinit var originalActivity: MainActivity
            activeScenario.onActivity { originalActivity = it }
            markStage("verify:onboarding=$onboarding")
            verify(activeScenario, originalActivity)
        } catch (error: AssumptionViolatedException) {
            failure = error
            throw error
        } catch (error: Throwable) {
            // 空消息异常（无消息断言/注入失败）在此补上最后阶段标记，
            // 避免 annotation 再次为空；已有 stage= 的失败原样保留
            val staged = stagedFailure(currentStage, error)
            failure = staged
            throw staged
        } finally {
            val stageBeforeCleanup = currentStage
            markStage("cleanup:after=$stageBeforeCleanup")
            val cleanupFailures = mutableListOf<Throwable>()
            fun cleanup(action: () -> Unit) {
                runCatching(action).exceptionOrNull()?.let(cleanupFailures::add)
            }
            cleanup { scenario?.close() }
            cleanup {
                runBlocking {
                    settings.setDisclaimerAccepted(savedDisclaimer)
                    settings.setStartupOnboardingCompleted(savedOnboarding)
                    settings.setDefaultStartDestination(savedDestination)
                    settings.setUiStyle(savedUiStyle)
                    settings.setUiDensityScale(savedUiDensityScale)
                    settings.setInternationalizationEnabled(savedInternationalization)
                    if (onboarding) {
                        settings.setNeteaseAutoSourceSwitch(savedAutoSource)
                        settings.setNeteaseLocalSourceFallback(savedLocalFallback)
                    }
                    context.dataStore.edit {
                        if (savedPreview == null) it.remove(previewKey) else it[previewKey] = savedPreview
                    }
                    context.debugBuildWarningDataStore.edit {
                        if (savedWarning == null) it.remove(warningKey) else it[warningKey] = savedWarning
                    }
                }
            }
            cleanup { instrumentation.runOnMainSync { LanguageManager.setLanguage(context, savedLanguage) } }
            cleanup {
                val editor = preferences.edit()
                if (savedLanguageCode == null) editor.remove("selected_language")
                else editor.putString("selected_language", savedLanguageCode)
                assertTrue("应恢复语言设置", editor.commit())
            }
            cleanup {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && savedPlatformLocales != null &&
                    localeManager?.applicationLocales != savedPlatformLocales
                ) {
                    // setLanguage(savedLanguage) 已同步过一次；值相同再写会多触发
                    // 一次全应用配置广播，cleanup 阶段无谓放大进程压力
                    localeManager?.applicationLocales = savedPlatformLocales
                    instrumentation.waitForIdleSync()
                    assertEquals("应恢复系统应用语言", savedPlatformLocales, localeManager?.applicationLocales)
                }
            }
            Locale.setDefault(savedLocale)
            if (failure != null) cleanupFailures.forEach(failure::addSuppressed)
            else if (cleanupFailures.isNotEmpty()) {
                val first = cleanupFailures.first()
                cleanupFailures.drop(1).forEach(first::addSuppressed)
                throw stagedFailure(currentStage, first)
            }
        }
    }

    private fun assertSameActivity(scenario: ActivityScenario<MainActivity>, expected: MainActivity) {
        scenario.onActivity { assertSame("切换语言应保留当前 Activity", expected, it) }
    }

    private fun assertStep(language: Language, step: Int) {
        val localized = localizedContext(language)
        composeRule.onNodeWithText(localized.getString(AppR.string.onboarding_step_counter, step, 9))
            .assertIsDisplayed()
    }

    private fun assertDialogText(resource: Int) {
        composeRule.onNode(
            androidx.compose.ui.test.hasText(label(resource, Language.CHINESE)) and hasAnyAncestor(isDialog())
        ).assertIsDisplayed()
    }

    private fun clickText(resource: Int, language: Language) {
        val text = label(resource, language)
        waitForText(text)
        awaitUi("click-text-enabled[$text]") {
            composeRule.onNodeWithText(text).assertIsEnabled(); true
        }
        markStage("click-text[$text]")
        composeRule.onNodeWithText(text).performClick()
    }

    private fun localizedContext(language: Language): Context = context.createConfigurationContext(
        Configuration().apply { setLocale(Locale.forLanguageTag(language.code)) }
    )

    private fun label(resource: Int, language: Language): String = localizedContext(language).getString(resource)

    private fun textIsDisplayed(resource: Int, language: Language): Boolean =
        composeRule.onNodeWithText(label(resource, language)).isDisplayed()

    private fun waitForText(text: String) =
        awaitUi("wait-text[$text]") { composeRule.onNodeWithText(text).isDisplayed() }

    private fun waitForTag(tag: String) = awaitUi("wait-tag[$tag]") {
        composeRule.onNodeWithTag(tag, useUnmergedTree = true).isDisplayed()
    }

    // AnimatedContent 转场期间新旧场景共存，只等新场景显示会在旧场景未移除时断言
    private fun waitForSceneGone(tag: String) = awaitUi("wait-scene-gone[$tag]") {
        composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
    }

    private fun awaitUi(stageName: String? = null, condition: () -> Boolean) {
        val effectiveStage = stageName ?: currentStage
        markStage(effectiveStage)
        try {
            composeRule.waitUntil(timeoutMillis = 30_000L) {
                runCatching(condition).getOrDefault(false)
            }
        } catch (error: AssumptionViolatedException) {
            throw error
        } catch (error: Throwable) {
            throw AssertionError(
                "stage=$effectiveStage, awaitUi 条件 30s 内未满足, " +
                    "language=${runCatching { LanguageManager.getCurrentLanguage(context) }.getOrNull()}, " +
                    "original=${error.javaClass.name}: ${error.message}",
                error
            )
        }
    }

    private companion object {
        const val BluetoothSearchQuery = "blueto"
        val LanguageRoundTrips = listOf(Language.ENGLISH, Language.CHINESE, Language.ENGLISH, Language.CHINESE)
    }
}
