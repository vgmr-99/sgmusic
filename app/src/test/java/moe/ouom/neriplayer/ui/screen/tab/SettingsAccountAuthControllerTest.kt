package moe.ouom.neriplayer.ui.screen.tab

import androidx.compose.runtime.mutableIntStateOf
import moe.ouom.neriplayer.ui.i18n.UiText
import androidx.compose.runtime.mutableStateOf
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.ui.screen.tab.settings.auth.GenericCookieRepositoryPort
import moe.ouom.neriplayer.ui.screen.tab.settings.auth.SettingsAccountAuthController
import moe.ouom.neriplayer.ui.screen.tab.settings.auth.parseGenericCookieMap
import moe.ouom.neriplayer.ui.screen.tab.settings.auth.selectGenericCookieRepository
import moe.ouom.neriplayer.ui.screen.tab.settings.auth.SettingsAuthDialogState
import moe.ouom.neriplayer.ui.screen.tab.settings.auth.SettingsAccountPlatform
import moe.ouom.neriplayer.ui.viewmodel.auth.BiliAuthEvent
import moe.ouom.neriplayer.ui.viewmodel.auth.BiliAuthViewModel
import moe.ouom.neriplayer.ui.viewmodel.auth.YouTubeAuthEvent
import moe.ouom.neriplayer.ui.viewmodel.auth.YouTubeAuthViewModel
import moe.ouom.neriplayer.ui.viewmodel.debug.NeteaseAuthEvent
import moe.ouom.neriplayer.ui.viewmodel.debug.NeteaseAuthViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions

class SettingsAccountAuthControllerTest {
    private val neteaseVm = mock(NeteaseAuthViewModel::class.java)
    private val biliVm = mock(BiliAuthViewModel::class.java)
    private val youtubeVm = mock(YouTubeAuthViewModel::class.java)
    private val dialogs = SettingsAuthDialogState(
        biliTab = mutableIntStateOf(0),
        neteaseTab = mutableIntStateOf(0),
        youtubeTab = mutableIntStateOf(0)
    )
    private val messages = mutableListOf<UiText?>()
    private val latestMessageAction = mutableStateOf<(UiText?) -> Unit>({ messages += it })
    private val controller = SettingsAccountAuthController(
        neteaseVm, biliVm, youtubeVm, dialogs, latestMessageAction
    )

    @Test
    fun `platform login opens only its own sheet and resets its selected tab`() {
        listOf(
            SettingsAccountPlatform.Netease,
            SettingsAccountPlatform.Bilibili,
            SettingsAccountPlatform.YouTube
        ).forEach { platform ->
            dialogs.showNeteaseSheet = false
            dialogs.showBiliSheet = false
            dialogs.showYouTubeSheet = false
            dialogs.neteaseTab.intValue = 2
            dialogs.biliTab.intValue = 3
            dialogs.youtubeTab.intValue = 4

            controller.actions.openPlatformLogin(platform)

            assertEquals(platform == SettingsAccountPlatform.Netease, dialogs.showNeteaseSheet)
            assertEquals(platform == SettingsAccountPlatform.Bilibili, dialogs.showBiliSheet)
            assertEquals(platform == SettingsAccountPlatform.YouTube, dialogs.showYouTubeSheet)
            assertEquals(if (platform == SettingsAccountPlatform.Netease) 0 else 2, dialogs.neteaseTab.intValue)
            assertEquals(if (platform == SettingsAccountPlatform.Bilibili) 0 else 3, dialogs.biliTab.intValue)
            assertEquals(if (platform == SettingsAccountPlatform.YouTube) 0 else 4, dialogs.youtubeTab.intValue)
        }
        assertEquals(listOf<UiText?>(null, null, null), messages)
        verifyNoInteractions(neteaseVm, biliVm, youtubeVm)
    }

    @Test
    fun `platform saved authorization opens only its own management dialog`() {
        listOf(
            SettingsAccountPlatform.Netease,
            SettingsAccountPlatform.Bilibili,
            SettingsAccountPlatform.YouTube
        ).forEach { platform ->
            dialogs.showNeteaseSavedCookieDialog = false
            dialogs.showBiliSavedCookieDialog = false
            dialogs.showYouTubeSavedCookieDialog = false

            controller.actions.openPlatformSavedAuthorization(platform)

            assertEquals(platform == SettingsAccountPlatform.Netease, dialogs.showNeteaseSavedCookieDialog)
            assertEquals(platform == SettingsAccountPlatform.Bilibili, dialogs.showBiliSavedCookieDialog)
            assertEquals(platform == SettingsAccountPlatform.YouTube, dialogs.showYouTubeSavedCookieDialog)
            assertFalse(dialogs.showNeteaseSheet)
            assertFalse(dialogs.showBiliSheet)
            assertFalse(dialogs.showYouTubeSheet)
        }
        assertEquals(listOf<UiText?>(null, null, null), messages)
        verifyNoInteractions(neteaseVm, biliVm, youtubeVm)
    }

    @Test
    fun `every generic platform opens its generic sheet and saved authorization dialog`() {
        listOf(
            SettingsAccountPlatform.QqMusic,
            SettingsAccountPlatform.Kugou,
            SettingsAccountPlatform.Kuwo,
            SettingsAccountPlatform.Qishui
        ).forEach { platform ->
            controller.actions.openPlatformLogin(platform)
            assertTrue(dialogs.showGenericSheet)
            assertEquals(platform, dialogs.genericSheetPlatform)
            controller.actions.openPlatformSavedAuthorization(platform)
            assertEquals(platform, dialogs.genericSavedPlatform)
        }
        verifyNoInteractions(neteaseVm, biliVm, youtubeVm)
    }

    @Test
    fun `qq platform opens generic sheet and saved authorization dialog`() {
        messages += UiText.Literal("retained")
        dialogs.neteaseTab.intValue = 2
        dialogs.biliTab.intValue = 3
        dialogs.youtubeTab.intValue = 4

        controller.actions.openPlatformLogin(SettingsAccountPlatform.QqMusic)
        controller.actions.openPlatformSavedAuthorization(SettingsAccountPlatform.QqMusic)

        assertFalse(dialogs.showNeteaseSheet)
        assertFalse(dialogs.showBiliSheet)
        assertFalse(dialogs.showYouTubeSheet)
        assertFalse(dialogs.showNeteaseSavedCookieDialog)
        assertFalse(dialogs.showBiliSavedCookieDialog)
        assertFalse(dialogs.showYouTubeSavedCookieDialog)
        assertTrue(dialogs.showGenericSheet)
        assertEquals(SettingsAccountPlatform.QqMusic, dialogs.genericSheetPlatform)
        assertEquals(SettingsAccountPlatform.QqMusic, dialogs.genericSavedPlatform)
        assertEquals(2, dialogs.neteaseTab.intValue)
        assertEquals(3, dialogs.biliTab.intValue)
        assertEquals(4, dialogs.youtubeTab.intValue)
        assertEquals(listOf<UiText?>(UiText.Literal("retained"), null, null), messages)
        verifyNoInteractions(neteaseVm, biliVm, youtubeVm)
    }

    @Test
    fun `login events own their sheet and success state`() {
        controller.actions.openNeteaseAtTab(2)
        controller.actions.openNeteaseSavedCookieDialog()
        controller.onNeteaseEvent(NeteaseAuthEvent.ShowSnack(UiText.Literal("netease error")))
        controller.onNeteaseEvent(NeteaseAuthEvent.AskConfirmSend("***1234"))
        assertEquals(2, dialogs.neteaseTab.intValue)
        assertTrue(dialogs.showNeteaseConfirmDialog)
        assertEquals("***1234", dialogs.confirmPhoneMasked)

        controller.onNeteaseEvent(NeteaseAuthEvent.LoginSuccess)
        assertFalse(dialogs.showNeteaseSheet)
        assertFalse(dialogs.showNeteaseSavedCookieDialog)
        assertEquals(CoreCommonR.string.settings_netease_login_success, dialogs.loginSuccessTitleRes)
        assertEquals(listOf(null, null, UiText.Literal("netease error"), null), messages)
        verify(neteaseVm).refreshAuthHealth()
        controller.actions.dismissLoginSuccess()
        assertEquals(null, dialogs.loginSuccessTitleRes)
    }

    @Test
    fun `bili and youtube actions keep their own tabs and credentials`() {
        controller.actions.openBiliAtTab(1)
        controller.actions.openBiliSavedCookieDialog()
        controller.onBiliEvent(BiliAuthEvent.ShowSnack(UiText.Literal("bili error")))
        controller.onBiliEvent(BiliAuthEvent.LoginSuccess)
        assertEquals(1, dialogs.biliTab.intValue)
        assertFalse(dialogs.showBiliSheet)
        assertFalse(dialogs.showBiliSavedCookieDialog)
        assertEquals(CoreCommonR.string.settings_bili_login_success, dialogs.loginSuccessTitleRes)
        verify(biliVm).refreshAuthHealth()

        controller.actions.openYouTubeAtTab(2)
        controller.actions.openYouTubeSavedCookieDialog()
        controller.onYouTubeEvent(YouTubeAuthEvent.ShowSnack(UiText.Literal("youtube error")))
        controller.onYouTubeEvent(YouTubeAuthEvent.LoginSuccess)
        assertEquals(2, dialogs.youtubeTab.intValue)
        assertFalse(dialogs.showYouTubeSheet)
        assertFalse(dialogs.showYouTubeSavedCookieDialog)
        assertEquals(CoreCommonR.string.settings_youtube_login_success, dialogs.loginSuccessTitleRes)
        assertEquals(listOf(null, null, UiText.Literal("bili error"), null, null, null, UiText.Literal("youtube error"), null), messages)
        verify(youtubeVm).refreshAuthHealth()
    }

    @Test
    fun `saved credential logout closes only its own dialog`() {
        controller.actions.openNeteaseSavedCookieDialog()
        controller.actions.openBiliSavedCookieDialog()
        controller.actions.openYouTubeSavedCookieDialog()

        controller.actions.logoutNetease()
        controller.actions.logoutBili()
        controller.actions.logoutYouTube()

        assertFalse(dialogs.showNeteaseSavedCookieDialog)
        assertFalse(dialogs.showBiliSavedCookieDialog)
        assertFalse(dialogs.showYouTubeSavedCookieDialog)
        verify(neteaseVm).clearCookies()
        verify(biliVm).clearCookies()
        verify(youtubeVm).clearAuth()
    }

    @Test
    fun `event callback uses the latest inline message recipient`() {
        val replacementMessages = mutableListOf<UiText?>()
        latestMessageAction.value = { replacementMessages += it }

        controller.onYouTubeEvent(YouTubeAuthEvent.ShowSnack(UiText.Literal("updated")))

        assertTrue(messages.isEmpty())
        assertEquals(listOf(UiText.Literal("updated")), replacementMessages)
    }

    @Test
    fun `generic cookie parsing accepts semicolon and json formats`() {
        assertEquals(emptyMap<String, String>(), parseGenericCookieMap(""))
        assertEquals(emptyMap<String, String>(), parseGenericCookieMap("   "))
        assertEquals(
            mapOf("qqmusic_key" to "abc", "uin" to "123"),
            parseGenericCookieMap("qqmusic_key=abc; uin=123")
        )
        // 值里可以带 =，键值首尾空白会被去掉，重复键以后写为准
        assertEquals(
            mapOf("token" to "a=b=c", "uin" to "456"),
            parseGenericCookieMap(" token = a=b=c ; uin=123; uin=456;")
        )
        // 没有 =、键为空、值为空的片段全部跳过
        assertEquals(
            mapOf("ok" to "1"),
            parseGenericCookieMap("noequals; =orphan;  =blank-key; empty=; ok=1")
        )
        assertEquals(
            mapOf("qqmusic_key" to "abc", "uin" to "123"),
            parseGenericCookieMap("""{"qqmusic_key":"abc","uin":123}""")
        )
        assertEquals(emptyMap<String, String>(), parseGenericCookieMap("{}"))
        // JSON 解析失败返回空 map，不抛异常
        assertEquals(emptyMap<String, String>(), parseGenericCookieMap("{not-json"))
        // 控制器入口与纯解析函数口径一致
        assertEquals(
            mapOf("token" to "xyz"),
            controller.parseGenericCookie("token=xyz")
        )
    }

    @Test
    fun `generic cookie import requires a repository and required cookies`() {
        val repository = FakeGenericCookieRepository(requiredCookiesPresent = true)
        val importingController = controllerWithRepository(repository)

        // 解析为空时不触碰仓库
        assertFalse(importingController.importGenericCookies(SettingsAccountPlatform.QqMusic, ""))
        assertTrue(repository.mergedCookies.isEmpty())

        assertTrue(
            importingController.importGenericCookies(
                SettingsAccountPlatform.QqMusic,
                "qqmusic_key=abc; uin=123"
            )
        )
        assertEquals(
            listOf(mapOf("qqmusic_key" to "abc", "uin" to "123")),
            repository.mergedCookies
        )

        // 缺关键登录 cookie 时不写库
        val rejectingRepository = FakeGenericCookieRepository(requiredCookiesPresent = false)
        assertFalse(
            controllerWithRepository(rejectingRepository).importGenericCookies(
                SettingsAccountPlatform.Kugou,
                "unrelated=1"
            )
        )
        assertTrue(rejectingRepository.mergedCookies.isEmpty())

        // 非通用平台没有仓库，直接失败
        assertFalse(
            controllerWithRepository(null).importGenericCookies(
                SettingsAccountPlatform.Netease,
                "token=abc"
            )
        )
    }

    @Test
    fun `generic logout clears only the selected platform repository`() {
        val repository = FakeGenericCookieRepository(requiredCookiesPresent = true)
        val logoutController = controllerWithRepository(repository)
        dialogs.genericSavedPlatform = SettingsAccountPlatform.QqMusic

        logoutController.logoutGeneric(SettingsAccountPlatform.QqMusic)

        assertNull(dialogs.genericSavedPlatform)
        assertEquals(1, repository.clearCount)

        // 非通用平台没有仓库可清，但对话框照样关闭
        dialogs.genericSavedPlatform = SettingsAccountPlatform.Netease
        controllerWithRepository(null).logoutGeneric(SettingsAccountPlatform.Netease)
        assertNull(dialogs.genericSavedPlatform)
    }

    @Test
    fun `generic repository selection covers only generic platforms`() {
        fun select(platform: SettingsAccountPlatform): String? = selectGenericCookieRepository(
            platform,
            qqMusic = { "qq" },
            kugou = { "kugou" },
            kuwo = { "kuwo" },
            qishui = { "qishui" }
        )

        assertEquals("qq", select(SettingsAccountPlatform.QqMusic))
        assertEquals("kugou", select(SettingsAccountPlatform.Kugou))
        assertEquals("kuwo", select(SettingsAccountPlatform.Kuwo))
        assertEquals("qishui", select(SettingsAccountPlatform.Qishui))
        assertNull(select(SettingsAccountPlatform.Netease))
        assertNull(select(SettingsAccountPlatform.Bilibili))
        assertNull(select(SettingsAccountPlatform.YouTube))
    }

    private fun controllerWithRepository(
        repository: GenericCookieRepositoryPort?
    ): SettingsAccountAuthController = SettingsAccountAuthController(
        neteaseVm,
        biliVm,
        youtubeVm,
        dialogs,
        latestMessageAction,
        genericCookieRepository = { repository }
    )

    private class FakeGenericCookieRepository(
        private val requiredCookiesPresent: Boolean
    ) : GenericCookieRepositoryPort {
        val mergedCookies = mutableListOf<Map<String, String>>()
        var clearCount = 0

        override fun hasRequiredCookies(cookies: Map<String, String>): Boolean =
            requiredCookiesPresent

        override fun mergeCookies(cookies: Map<String, String>) {
            mergedCookies += cookies
        }

        override fun clear() {
            clearCount++
        }
    }
}
