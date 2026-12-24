package moe.ouom.neriplayer.data.settings.appearance

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import moe.ouom.neriplayer.data.model.settings.appearance.UiStyle
import moe.ouom.neriplayer.data.settings.SettingsKeys
import moe.ouom.neriplayer.data.settings.dataStore

private val PREVIEW_THEME_PROMPT_ANSWERED = booleanPreferencesKey("preview_theme_prompt_answered")

class PreviewThemePromptRepository(
    private val dataStore: DataStore<Preferences>,
    private val onUiStyleChanged: (UiStyle) -> Unit = {}
) {
    constructor(context: Context) : this(
        dataStore = context.applicationContext.dataStore,
        onUiStyleChanged = context.applicationContext.let { appContext ->
            { style -> persistThemeUiStyle(appContext, style) }
        }
    )

    /**
     * 只邀请存量 Material 用户试用 Clean 预览主题：已答过、或当前已是 Clean
     * （含新安装无存储值、按默认 Clean）都不弹窗；Clean 时顺手标记已答，
     * 之后切回 Material 也不再询问。
     */
    val shouldPromptFlow: Flow<Boolean> = dataStore.data.map { preferences ->
        when {
            preferences[PREVIEW_THEME_PROMPT_ANSWERED] == true -> false
            UiStyle.fromStorage(preferences[SettingsKeys.UI_STYLE]) == UiStyle.Clean -> {
                dataStore.edit { it[PREVIEW_THEME_PROMPT_ANSWERED] = true }
                false
            }
            else -> true
        }
    }.distinctUntilChanged()

    suspend fun answer(enable: Boolean) {
        dataStore.edit { preferences ->
            preferences[PREVIEW_THEME_PROMPT_ANSWERED] = true
            if (enable) preferences[SettingsKeys.UI_STYLE] = UiStyle.Clean.storageValue
        }
        if (enable) onUiStyleChanged(UiStyle.Clean)
    }
}
