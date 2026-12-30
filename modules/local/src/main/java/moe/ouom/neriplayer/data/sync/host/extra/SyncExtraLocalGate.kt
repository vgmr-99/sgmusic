package moe.ouom.neriplayer.data.sync.host.extra

import androidx.datastore.preferences.core.Preferences
import moe.ouom.neriplayer.data.model.sync.SyncData
import moe.ouom.neriplayer.data.model.sync.SyncLxScriptSnapshot
import moe.ouom.neriplayer.data.model.sync.SyncSettingsSnapshot

/**
 * 同步扩展（设置偏好/LX 脚本）的开关门控纯逻辑：
 * 开关读不到（null）或关闭时跳过并视为成功，开启才真正应用。
 */
internal suspend fun applySyncExtraIfEnabled(
    enabled: Boolean?,
    apply: suspend () -> Boolean
): Boolean = if (enabled == true) apply() else true

/** 先后两步都成功才算成功；第一步失败时不执行第二步。 */
internal fun syncExtraBoth(first: Boolean, second: () -> Boolean): Boolean =
    first && second()

/**
 * 把设置/LX 快照挂到核心同步数据上。读不到偏好时原样返回；
 * 设置同步默认开启、LX 脚本同步默认关闭，与既有行为一致。
 */
internal suspend fun withSyncExtraSnapshots(
    core: SyncData,
    prefs: Preferences?,
    settingsKey: Preferences.Key<Boolean>,
    lxKey: Preferences.Key<Boolean>,
    buildSettings: suspend (Boolean) -> SyncSettingsSnapshot?,
    buildLx: suspend (Boolean) -> SyncLxScriptSnapshot?
): SyncData {
    if (prefs == null) return core
    return core.copy(
        settingsPreferences = buildSettings(prefs[settingsKey] ?: true),
        lxScripts = buildLx(prefs[lxKey] ?: false)
    )
}
