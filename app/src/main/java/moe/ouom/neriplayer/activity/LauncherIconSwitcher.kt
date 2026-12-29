package moe.ouom.neriplayer.activity

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import java.util.Locale
import moe.ouom.neriplayer.common.logging.NPLogger

/**
 * 可选的启动图标。每个选项对应 Manifest 里一个指向 MainActivity 的 activity-alias，
 * 同一时刻只启用一个；默认选项在 Manifest 中启用，其余默认禁用。
 */
internal enum class LauncherIconOption(
    val aliasClassName: String,
    val manifestEnabled: Boolean
) {
    DEFAULT("moe.ouom.neriplayer.activity.LauncherIconDefaultAlias", manifestEnabled = true),
    CREAM("moe.ouom.neriplayer.activity.LauncherIconCreamAlias", manifestEnabled = false),
    LEMON("moe.ouom.neriplayer.activity.LauncherIconLemonAlias", manifestEnabled = false),
    MINT("moe.ouom.neriplayer.activity.LauncherIconMintAlias", manifestEnabled = false),
    SKY("moe.ouom.neriplayer.activity.LauncherIconSkyAlias", manifestEnabled = false),
    LAVENDER("moe.ouom.neriplayer.activity.LauncherIconLavenderAlias", manifestEnabled = false),
    PINK("moe.ouom.neriplayer.activity.LauncherIconPinkAlias", manifestEnabled = false),
    PEACH("moe.ouom.neriplayer.activity.LauncherIconPeachAlias", manifestEnabled = false),
    SAGE("moe.ouom.neriplayer.activity.LauncherIconSageAlias", manifestEnabled = false);

    val prefValue: String
        get() = name.lowercase(Locale.ROOT)

    companion object {
        fun fromPrefValue(value: String?): LauncherIconOption? =
            entries.firstOrNull { it.prefValue == value }
    }
}

internal object LauncherIconSwitcher {

    private const val TAG = "LauncherIconSwitcher"
    internal const val PREFS_NAME = "launcher_icon"
    internal const val PREF_KEY = "launcher_icon"

    /**
     * 当前生效的图标以 PackageManager 的组件状态为准：显式 ENABLED，或未被改动
     * （DEFAULT）且 Manifest 里默认启用。查不到启用项或查询失败时退回上次保存的
     * 选择，再退回默认图标。
     */
    fun current(context: Context): LauncherIconOption {
        val appContext = context.applicationContext
        return runCatching {
            val packageManager = appContext.packageManager
            LauncherIconOption.entries.firstOrNull { option ->
                isEnabled(packageManager, appContext.packageName, option)
            } ?: storedOption(appContext) ?: LauncherIconOption.DEFAULT
        }.getOrElse { error ->
            NPLogger.e(TAG, "Failed to read launcher icon state", error)
            runCatching { storedOption(appContext) }.getOrNull() ?: LauncherIconOption.DEFAULT
        }
    }

    /**
     * 先启用新别名、再禁用其余别名，避免桌面上出现没有入口的空窗；
     * 全部成功后才保存选择。DONT_KILL_APP 保证切换时不杀掉正在播放的进程。
     */
    fun apply(context: Context, option: LauncherIconOption): Boolean {
        val appContext = context.applicationContext
        return runCatching {
            val packageManager = appContext.packageManager
            packageManager.setComponentEnabledSetting(
                component(appContext.packageName, option),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
            LauncherIconOption.entries
                .filter { it != option }
                .forEach { other ->
                    packageManager.setComponentEnabledSetting(
                        component(appContext.packageName, other),
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP
                    )
                }
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(PREF_KEY, option.prefValue)
                .apply()
            NPLogger.i(TAG, "Launcher icon switched to ${option.prefValue}")
            true
        }.getOrElse { error ->
            NPLogger.e(TAG, "Failed to switch launcher icon to ${option.prefValue}", error)
            false
        }
    }

    private fun isEnabled(
        packageManager: PackageManager,
        packageName: String,
        option: LauncherIconOption
    ): Boolean {
        return when (packageManager.getComponentEnabledSetting(component(packageName, option))) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> option.manifestEnabled
            else -> false
        }
    }

    private fun storedOption(context: Context): LauncherIconOption? {
        val value = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(PREF_KEY, null)
        return LauncherIconOption.fromPrefValue(value)
    }

    private fun component(packageName: String, option: LauncherIconOption): ComponentName =
        ComponentName(packageName, option.aliasClassName)
}
