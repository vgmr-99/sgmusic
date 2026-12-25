package moe.ouom.neriplayer.ui.screen.tab.settings.auth

import androidx.compose.runtime.Composable
import moe.ouom.neriplayer.ui.i18n.UiText
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CoroutineScope
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.platform.auth.GenericCookieAuthRepository
import moe.ouom.neriplayer.ui.viewmodel.auth.BiliAuthEvent
import moe.ouom.neriplayer.ui.viewmodel.auth.BiliAuthViewModel
import moe.ouom.neriplayer.ui.viewmodel.auth.YouTubeAuthEvent
import moe.ouom.neriplayer.ui.viewmodel.auth.YouTubeAuthViewModel
import moe.ouom.neriplayer.ui.viewmodel.debug.NeteaseAuthEvent
import moe.ouom.neriplayer.ui.viewmodel.debug.NeteaseAuthViewModel

internal class SettingsAuthDialogState(
    val biliTab: MutableIntState,
    val neteaseTab: MutableIntState,
    val youtubeTab: MutableIntState
) {
    var showNeteaseSheet by mutableStateOf(false)
    var showNeteaseSavedCookieDialog by mutableStateOf(false)
    var showNeteaseConfirmDialog by mutableStateOf(false)
    var confirmPhoneMasked by mutableStateOf<String?>(null)
    var showBiliSheet by mutableStateOf(false)
    var showBiliSavedCookieDialog by mutableStateOf(false)
    var showYouTubeSheet by mutableStateOf(false)
    var showYouTubeSavedCookieDialog by mutableStateOf(false)
    var loginSuccessTitleRes by mutableStateOf<Int?>(null)

    /** QQ / 酷狗 / 酷我共用的"管理已保存授权"确认对话框；null 表示关闭 */
    var genericSavedPlatform by mutableStateOf<SettingsAccountPlatform?>(null)

    /** QQ / 酷狗 / 酷我共用的登录 Sheet（网页登录 + Cookie 导入双 tab） */
    var showGenericSheet by mutableStateOf(false)
    var genericSheetPlatform by mutableStateOf<SettingsAccountPlatform?>(null)
}

/** 通用平台 cookie 仓库端口：控制器只依赖这三个动作，便于单测注入假仓库。 */
internal interface GenericCookieRepositoryPort {
    fun hasRequiredCookies(cookies: Map<String, String>): Boolean
    fun mergeCookies(cookies: Map<String, String>)
    fun clear()
}

private class GenericCookieAuthRepositoryPort(
    private val repository: GenericCookieAuthRepository
) : GenericCookieRepositoryPort {
    override fun hasRequiredCookies(cookies: Map<String, String>): Boolean =
        repository.hasRequiredCookies(cookies)

    override fun mergeCookies(cookies: Map<String, String>) {
        repository.mergeCookies(cookies)
    }

    override fun clear() {
        repository.clear()
    }
}

/**
 * 按平台挑选通用 cookie 仓库；非通用平台（网易云 / B站 / YouTube）返回 null。
 * 仓库以 supplier 形式传入，选中时才构造，避免无谓触碰 AppContainer 的懒加载仓库。
 */
internal fun <T> selectGenericCookieRepository(
    platform: SettingsAccountPlatform,
    qqMusic: () -> T,
    kugou: () -> T,
    kuwo: () -> T,
    qishui: () -> T
): T? = when (platform) {
    SettingsAccountPlatform.QqMusic -> qqMusic()
    SettingsAccountPlatform.Kugou -> kugou()
    SettingsAccountPlatform.Kuwo -> kuwo()
    SettingsAccountPlatform.Qishui -> qishui()
    else -> null
}

private fun appGenericCookieRepository(
    platform: SettingsAccountPlatform
): GenericCookieRepositoryPort? = selectGenericCookieRepository(
    platform,
    qqMusic = { GenericCookieAuthRepositoryPort(AppContainer.qqCookieRepo) },
    kugou = { GenericCookieAuthRepositoryPort(AppContainer.kugouCookieRepo) },
    kuwo = { GenericCookieAuthRepositoryPort(AppContainer.kuwoCookieRepo) },
    qishui = { GenericCookieAuthRepositoryPort(AppContainer.qishuiCookieRepo) }
)

/** 解析粘贴的 cookie（支持 JSON 与 k=v; 分号格式），解析失败返回空 map。 */
internal fun parseGenericCookieMap(raw: String): Map<String, String> {
    val text = raw.trim()
    if (text.isEmpty()) return emptyMap()
    return if (text.startsWith("{")) {
        parseJsonGenericCookieMap(text)
    } else {
        parseSemicolonGenericCookieMap(text)
    }
}

private fun parseJsonGenericCookieMap(text: String): Map<String, String> =
    runCatching {
        val obj = org.json.JSONObject(text)
        buildMap { for (key in obj.keys()) put(key, obj.optString(key)) }
    }.getOrDefault(emptyMap())

private fun parseSemicolonGenericCookieMap(text: String): Map<String, String> =
    buildMap {
        for (pair in text.split(";")) {
            val idx = pair.indexOf('=')
            if (idx <= 0) continue
            val key = pair.substring(0, idx).trim()
            val value = pair.substring(idx + 1).trim()
            if (key.isNotEmpty() && value.isNotEmpty()) put(key, value)
        }
    }

internal class SettingsAccountAuthController(
    val neteaseVm: NeteaseAuthViewModel,
    val biliVm: BiliAuthViewModel,
    val youtubeVm: YouTubeAuthViewModel,
    val dialogs: SettingsAuthDialogState,
    private val onInlineMessageChange: State<(UiText?) -> Unit>,
    private val genericCookieRepository: (
        SettingsAccountPlatform
    ) -> GenericCookieRepositoryPort? = ::appGenericCookieRepository
) {
    val actions = SettingsAccountAuthActions(this)

    fun onNeteaseEvent(event: NeteaseAuthEvent) {
        when (event) {
            is NeteaseAuthEvent.ShowSnack -> onInlineMessageChange.value(event.message)
            is NeteaseAuthEvent.AskConfirmSend -> {
                dialogs.confirmPhoneMasked = event.masked
                dialogs.showNeteaseConfirmDialog = true
            }
            NeteaseAuthEvent.LoginSuccess -> {
                dialogs.showNeteaseSavedCookieDialog = false
                dialogs.showNeteaseSheet = false
                dialogs.loginSuccessTitleRes = CoreCommonR.string.settings_netease_login_success
                onInlineMessageChange.value(null)
                neteaseVm.refreshAuthHealth()
            }
        }
    }

    fun onBiliEvent(event: BiliAuthEvent) {
        when (event) {
            is BiliAuthEvent.ShowSnack -> onInlineMessageChange.value(event.message)
            BiliAuthEvent.LoginSuccess -> {
                dialogs.showBiliSavedCookieDialog = false
                dialogs.showBiliSheet = false
                dialogs.loginSuccessTitleRes = CoreCommonR.string.settings_bili_login_success
                onInlineMessageChange.value(null)
                biliVm.refreshAuthHealth()
            }
        }
    }

    fun onYouTubeEvent(event: YouTubeAuthEvent) {
        when (event) {
            is YouTubeAuthEvent.ShowSnack -> onInlineMessageChange.value(event.message)
            YouTubeAuthEvent.LoginSuccess -> {
                dialogs.showYouTubeSavedCookieDialog = false
                dialogs.showYouTubeSheet = false
                dialogs.loginSuccessTitleRes = CoreCommonR.string.settings_youtube_login_success
                onInlineMessageChange.value(null)
                youtubeVm.refreshAuthHealth()
            }
        }
    }

    fun openBiliAtTab(tab: Int) {
        onInlineMessageChange.value(null)
        dialogs.biliTab.intValue = tab
        dialogs.showBiliSheet = true
    }

    fun openNeteaseAtTab(tab: Int) {
        onInlineMessageChange.value(null)
        dialogs.neteaseTab.intValue = tab
        dialogs.showNeteaseSheet = true
    }

    fun openYouTubeAtTab(tab: Int) {
        onInlineMessageChange.value(null)
        dialogs.youtubeTab.intValue = tab
        dialogs.showYouTubeSheet = true
    }

    fun openNeteaseSavedCookieDialog() {
        onInlineMessageChange.value(null)
        dialogs.showNeteaseSavedCookieDialog = true
    }

    fun openBiliSavedCookieDialog() {
        onInlineMessageChange.value(null)
        dialogs.showBiliSavedCookieDialog = true
    }

    fun openYouTubeSavedCookieDialog() {
        onInlineMessageChange.value(null)
        dialogs.showYouTubeSavedCookieDialog = true
    }

    fun openNeteaseSheet() = openNeteaseAtTab(0)
    fun openBiliSheet() = openBiliAtTab(0)
    fun openYouTubeSheet() = openYouTubeAtTab(0)

    /** QQ / 酷狗 / 酷我：由 UI 层注入的通用网页登录入口（拉起 GenericWebLoginActivity） */
    var genericLoginLauncher: ((SettingsAccountPlatform) -> Unit)? = null

    fun launchGenericLogin(platform: SettingsAccountPlatform) {
        genericLoginLauncher?.invoke(platform)
    }

    fun openGenericSheet(platform: SettingsAccountPlatform) {
        onInlineMessageChange.value(null)
        dialogs.genericSheetPlatform = platform
        dialogs.showGenericSheet = true
    }

    fun dismissGenericSheet() {
        dialogs.showGenericSheet = false
    }

    /** 解析粘贴的 cookie（支持 JSON 与 k=v; 分号格式），解析失败返回空 map */
    fun parseGenericCookie(raw: String): Map<String, String> =
        parseGenericCookieMap(raw)

    /** Cookie 导入：写库并返回是否成功（需包含该平台的有效登录凭证才算成功） */
    fun importGenericCookies(platform: SettingsAccountPlatform, raw: String): Boolean {
        val cookies = parseGenericCookie(raw)
        if (cookies.isEmpty()) return false
        val repo = genericCookieRepository(platform) ?: return false
        if (!repo.hasRequiredCookies(cookies)) return false
        repo.mergeCookies(cookies)
        return true
    }

    fun openGenericSavedDialog(platform: SettingsAccountPlatform) {
        onInlineMessageChange.value(null)
        dialogs.genericSavedPlatform = platform
    }

    fun dismissGenericSavedDialog() {
        dialogs.genericSavedPlatform = null
    }

    fun logoutGeneric(platform: SettingsAccountPlatform) {
        dialogs.genericSavedPlatform = null
        genericCookieRepository(platform)?.clear()
    }

    fun dismissNeteaseSheet() { dialogs.showNeteaseSheet = false }
    fun dismissBiliSheet() { dialogs.showBiliSheet = false }
    fun dismissYouTubeSheet() { dialogs.showYouTubeSheet = false }
    fun dismissNeteaseConfirmDialog() { dialogs.showNeteaseConfirmDialog = false }
    fun dismissNeteaseSavedCookieDialog() { dialogs.showNeteaseSavedCookieDialog = false }
    fun dismissBiliSavedCookieDialog() { dialogs.showBiliSavedCookieDialog = false }
    fun dismissYouTubeSavedCookieDialog() { dialogs.showYouTubeSavedCookieDialog = false }
    fun dismissLoginSuccess() { dialogs.loginSuccessTitleRes = null }

    fun logoutNetease() {
        dismissNeteaseSavedCookieDialog()
        neteaseVm.clearCookies()
    }

    fun logoutBili() {
        dismissBiliSavedCookieDialog()
        biliVm.clearCookies()
    }

    fun logoutYouTube() {
        dismissYouTubeSavedCookieDialog()
        youtubeVm.clearAuth()
    }
}

internal class SettingsAccountAuthActions(private val controller: SettingsAccountAuthController) {
    fun openPlatformLogin(platform: SettingsAccountPlatform) {
        when (platform) {
            SettingsAccountPlatform.Netease -> openNeteaseSheet()
            SettingsAccountPlatform.Bilibili -> openBiliSheet()
            SettingsAccountPlatform.YouTube -> openYouTubeSheet()
            SettingsAccountPlatform.QqMusic -> controller.openGenericSheet(platform)
            SettingsAccountPlatform.Kugou -> controller.openGenericSheet(platform)
            SettingsAccountPlatform.Kuwo -> controller.openGenericSheet(platform)
            SettingsAccountPlatform.Qishui -> controller.openGenericSheet(platform)
        }
    }

    fun openPlatformSavedAuthorization(platform: SettingsAccountPlatform) {
        when (platform) {
            SettingsAccountPlatform.Netease -> openNeteaseSavedCookieDialog()
            SettingsAccountPlatform.Bilibili -> openBiliSavedCookieDialog()
            SettingsAccountPlatform.YouTube -> openYouTubeSavedCookieDialog()
            SettingsAccountPlatform.QqMusic -> controller.openGenericSavedDialog(platform)
            SettingsAccountPlatform.Kugou -> controller.openGenericSavedDialog(platform)
            SettingsAccountPlatform.Kuwo -> controller.openGenericSavedDialog(platform)
            SettingsAccountPlatform.Qishui -> controller.openGenericSavedDialog(platform)
        }
    }

    val dismissNeteaseSheet: () -> Unit = controller::dismissNeteaseSheet
    val dismissNeteaseConfirmDialog: () -> Unit = controller::dismissNeteaseConfirmDialog
    val dismissNeteaseSavedCookieDialog: () -> Unit = controller::dismissNeteaseSavedCookieDialog
    val openNeteaseAtTab: (Int) -> Unit = controller::openNeteaseAtTab
    val openNeteaseSavedCookieDialog: () -> Unit = controller::openNeteaseSavedCookieDialog
    val openNeteaseSheet: () -> Unit = controller::openNeteaseSheet
    val logoutNetease: () -> Unit = controller::logoutNetease
    val dismissBiliSheet: () -> Unit = controller::dismissBiliSheet
    val dismissBiliSavedCookieDialog: () -> Unit = controller::dismissBiliSavedCookieDialog
    val openBiliAtTab: (Int) -> Unit = controller::openBiliAtTab
    val openBiliSheet: () -> Unit = controller::openBiliSheet
    val openBiliSavedCookieDialog: () -> Unit = controller::openBiliSavedCookieDialog
    val logoutBili: () -> Unit = controller::logoutBili
    val dismissYouTubeSheet: () -> Unit = controller::dismissYouTubeSheet
    val dismissYouTubeSavedCookieDialog: () -> Unit = controller::dismissYouTubeSavedCookieDialog
    val openYouTubeAtTab: (Int) -> Unit = controller::openYouTubeAtTab
    val openYouTubeSavedCookieDialog: () -> Unit = controller::openYouTubeSavedCookieDialog
    val openYouTubeSheet: () -> Unit = controller::openYouTubeSheet
    val logoutYouTube: () -> Unit = controller::logoutYouTube
    val dismissLoginSuccess: () -> Unit = controller::dismissLoginSuccess
}

private class SettingsAuthEventEffects(
    private val controller: SettingsAccountAuthController
) {
    val netease: suspend CoroutineScope.() -> Unit = {
        controller.neteaseVm.events.collect(controller::onNeteaseEvent)
    }
    val bili: suspend CoroutineScope.() -> Unit = {
        controller.biliVm.events.collect(controller::onBiliEvent)
    }
    val youtube: suspend CoroutineScope.() -> Unit = {
        controller.youtubeVm.events.collect(controller::onYouTubeEvent)
    }
}

@Composable
internal fun rememberSettingsAccountAuthController(
    onInlineMessageChange: (UiText?) -> Unit
): SettingsAccountAuthController {
    val neteaseVm: NeteaseAuthViewModel = viewModel()
    val biliVm: BiliAuthViewModel = viewModel()
    val youtubeVm: YouTubeAuthViewModel = viewModel()
    val biliTab = rememberSaveable { mutableIntStateOf(0) }
    val neteaseTab = rememberSaveable { mutableIntStateOf(0) }
    val youtubeTab = rememberSaveable { mutableIntStateOf(0) }
    val dialogState = remember { SettingsAuthDialogState(biliTab, neteaseTab, youtubeTab) }
    val latestInlineMessageChange = rememberUpdatedState(onInlineMessageChange)
    val controller = remember(neteaseVm, biliVm, youtubeVm, dialogState) {
        SettingsAccountAuthController(
            neteaseVm, biliVm, youtubeVm, dialogState, latestInlineMessageChange
        )
    }
    val effects = SettingsAuthEventEffects(controller)
    LaunchedEffect(neteaseVm, block = effects.netease)
    LaunchedEffect(biliVm, block = effects.bili)
    LaunchedEffect(youtubeVm, block = effects.youtube)
    return controller
}

@Composable
internal fun SettingsAccountAuthDialogs(
    controller: SettingsAccountAuthController,
    inlineMessage: UiText?,
    onInlineMessageChange: (UiText?) -> Unit
) {
    SettingsNeteaseAccountAuthDialogs(controller, inlineMessage, onInlineMessageChange)
    SettingsBiliAccountAuthDialogs(controller, inlineMessage, onInlineMessageChange)
    SettingsYouTubeAccountAuthDialogs(controller, inlineMessage, onInlineMessageChange)
    SettingsGenericAccountAuthDialogs(controller, onInlineMessageChange)
    SettingsAccountLoginSuccessDialog(controller)
}

@Composable
private fun SettingsNeteaseAccountAuthDialogs(
    controller: SettingsAccountAuthController,
    inlineMessage: UiText?,
    onInlineMessageChange: (UiText?) -> Unit
) {
    val dialogs = controller.dialogs
    SettingsNeteaseAuthDialogs(
        showSheet = dialogs.showNeteaseSheet,
        initialTab = dialogs.neteaseTab.intValue,
        onDismissSheet = controller.actions.dismissNeteaseSheet,
        inlineMsg = inlineMessage,
        onInlineMsgChange = onInlineMessageChange,
        showConfirmDialog = dialogs.showNeteaseConfirmDialog,
        confirmPhoneMasked = dialogs.confirmPhoneMasked,
        onDismissConfirmDialog = controller.actions.dismissNeteaseConfirmDialog,
        vm = controller.neteaseVm,
        showSavedCookieDialog = dialogs.showNeteaseSavedCookieDialog,
        onDismissSavedCookieDialog = controller.actions.dismissNeteaseSavedCookieDialog,
        onOpenSheetAtTab = controller.actions.openNeteaseAtTab,
        onLogout = controller.actions.logoutNetease,
        onBrowserLogin = null
    )
}

@Composable
private fun SettingsBiliAccountAuthDialogs(
    controller: SettingsAccountAuthController,
    inlineMessage: UiText?,
    onInlineMessageChange: (UiText?) -> Unit
) {
    val dialogs = controller.dialogs
    SettingsBiliAuthDialogs(
        showSheet = dialogs.showBiliSheet,
        initialTab = dialogs.biliTab.intValue,
        onDismissSheet = controller.actions.dismissBiliSheet,
        inlineMsg = inlineMessage,
        onInlineMsgChange = onInlineMessageChange,
        vm = controller.biliVm,
        showSavedCookieDialog = dialogs.showBiliSavedCookieDialog,
        onDismissSavedCookieDialog = controller.actions.dismissBiliSavedCookieDialog,
        onOpenSheetAtTab = controller.actions.openBiliAtTab,
        onLogout = controller.actions.logoutBili,
        onBrowserLogin = null
    )
}

@Composable
private fun SettingsYouTubeAccountAuthDialogs(
    controller: SettingsAccountAuthController,
    inlineMessage: UiText?,
    onInlineMessageChange: (UiText?) -> Unit
) {
    val dialogs = controller.dialogs
    SettingsYouTubeAuthDialogs(
        showSheet = dialogs.showYouTubeSheet,
        initialTab = dialogs.youtubeTab.intValue,
        onDismissSheet = controller.actions.dismissYouTubeSheet,
        inlineMsg = inlineMessage,
        onInlineMsgChange = onInlineMessageChange,
        vm = controller.youtubeVm,
        showSavedCookieDialog = dialogs.showYouTubeSavedCookieDialog,
        onDismissSavedCookieDialog = controller.actions.dismissYouTubeSavedCookieDialog,
        onOpenSheetAtTab = controller.actions.openYouTubeAtTab,
        onLogout = controller.actions.logoutYouTube
    )
}

@Composable
private fun SettingsAccountLoginSuccessDialog(controller: SettingsAccountAuthController) {
    val dialogs = controller.dialogs
    val loginTitleRes = dialogs.loginSuccessTitleRes
    if (loginTitleRes != null) {
        LoginSuccessDialog(
            title = stringResource(loginTitleRes),
            onDismiss = controller.actions.dismissLoginSuccess
        )
    }
}
