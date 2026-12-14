package moe.ouom.neriplayer.ui.screen.tab.settings.about

import android.content.Context
import android.content.ClipData
import android.content.ClipboardManager
import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.R as AppR

/** 连击「关于」卡片三次开启开发者模式（原版本号连击 7 次入口已移除） */
internal class SettingsAboutCardTapOwner(
    private val tapCount: MutableIntState,
    private val devModeEnabled: Boolean,
    private val onEnableDevMode: () -> Unit,
    private val onMessage: (Int) -> Unit
) {
    companion object {
        const val REQUIRED_TAPS = 3
    }

    fun onAboutCardClick() {
        if (devModeEnabled) {
            onMessage(AppR.string.debug_mode_enabled)
            return
        }
        val nextCount = tapCount.intValue + 1
        if (nextCount < REQUIRED_TAPS) {
            tapCount.intValue = nextCount
            return
        }
        tapCount.intValue = 0
        onEnableDevMode()
        onMessage(AppR.string.debug_mode_opened)
    }
}

private class SettingsAboutPageActions(
    private val context: Context,
    private val resources: Resources,
    tapCount: MutableIntState,
    devModeEnabled: Boolean,
    onDevModeChange: (Boolean) -> Unit,
    private val onInlineMessageChange: (String) -> Unit,
    private val onShowMessage: (String) -> Unit
) {
    private val cardTap = SettingsAboutCardTapOwner(
        tapCount = tapCount,
        devModeEnabled = devModeEnabled,
        onEnableDevMode = { onDevModeChange(true) },
        onMessage = { messageRes -> onInlineMessageChange(resources.getString(messageRes)) }
    )

    fun onAboutCardClick() = cardTap.onAboutCardClick()

    fun onCopyValue(value: String) {
        context.getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText("settings_build_value", value))
        val copiedMessage = resources.getString(CoreCommonR.string.toast_copied)
        onInlineMessageChange(copiedMessage)
        onShowMessage(copiedMessage)
    }

}

@Composable
internal fun SettingsAboutPageContent(
    devModeEnabled: Boolean,
    onDevModeChange: (Boolean) -> Unit,
    onInlineMessageChange: (String) -> Unit,
    onShowMessage: (String) -> Unit,
    onOpenStandaloneAbout: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val tapCount = remember { mutableIntStateOf(0) }
    val actions = SettingsAboutPageActions(
        context = context,
        resources = resources,
        tapCount = tapCount,
        devModeEnabled = devModeEnabled,
        onDevModeChange = onDevModeChange,
        onInlineMessageChange = onInlineMessageChange,
        onShowMessage = onShowMessage
    )
    val disclaimerState = remember { mutableStateOf(false) }
    SettingsAboutContent(
        devModeEnabled = devModeEnabled,
        onAboutCardClick = actions::onAboutCardClick,
        onCopyValue = actions::onCopyValue,
        onOpenDisclaimer = { disclaimerState.value = true },
        onOpenStandaloneAbout = onOpenStandaloneAbout
    )
    if (disclaimerState.value) {
        SettingsDisclaimerDialog(onDismiss = { disclaimerState.value = false })
    }
}
