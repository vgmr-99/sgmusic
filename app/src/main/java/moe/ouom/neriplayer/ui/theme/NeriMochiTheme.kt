package moe.ouom.neriplayer.ui.theme

import androidx.compose.foundation.LocalIndication
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import ui.feice.mochi.anim.LocalMochiReduceMotion
import ui.feice.mochi.theme.MochiColorScheme
import ui.feice.mochi.theme.MochiHostTheme
import ui.feice.mochi.theme.defaultShapes
import ui.feice.mochi.theme.defaultTextStyles

/**
 * 把拾光当前的 Material 配色映射成 Mochi 的语义色板。
 * Mochi 组件（滑块、滚筒、任务卡片、分享面板等）只读自己的 LocalMochiColorScheme，
 * 这里保持单一事实来源：主题换色 / 明暗切换时 Mochi 控件跟着一起变。
 */
internal fun ColorScheme.toMochiColorScheme(isDark: Boolean): MochiColorScheme = MochiColorScheme(
    isDark = isDark,
    primary = primary,
    onPrimary = onPrimary,
    primaryContainer = primaryContainer,
    onPrimaryContainer = onPrimaryContainer,
    inversePrimary = inversePrimary,
    secondary = secondary,
    onSecondary = onSecondary,
    secondaryContainer = secondaryContainer,
    onSecondaryContainer = onSecondaryContainer,
    tertiary = tertiary,
    onTertiary = onTertiary,
    tertiaryContainer = tertiaryContainer,
    onTertiaryContainer = onTertiaryContainer,
    background = background,
    onBackground = onBackground,
    surface = surface,
    onSurface = onSurface,
    surfaceVariant = surfaceVariant,
    onSurfaceVariant = onSurfaceVariant,
    surfaceTint = surfaceTint,
    inverseSurface = inverseSurface,
    inverseOnSurface = inverseOnSurface,
    error = error,
    onError = onError,
    errorContainer = errorContainer,
    onErrorContainer = onErrorContainer,
    outline = outline,
    outlineVariant = outlineVariant,
    scrim = scrim,
    shadow = Color.Black,
    surfaceBright = surfaceBright,
    surfaceDim = surfaceDim,
    surfaceContainerLowest = surfaceContainerLowest,
    surfaceContainerLow = surfaceContainerLow,
    surfaceContainer = surfaceContainer,
    surfaceContainerHigh = surfaceContainerHigh,
    surfaceContainerHighest = surfaceContainerHighest
)

/**
 * 给整棵 UI 树提供 Mochi 主题（配色 / 字阶 / 形状 / 减弱动态效果）。
 *
 * 注意两点：
 * 1. MochiHostTheme 在未接管控件时会把 LocalIndication 换成 Mochi 按压指示；拾光已经有三套
 *    自己的按压反馈（Material / Clean / 玻璃），这里立刻恢复原指示，避免全站水波纹被替换。
 * 2. 减弱动态效果与 [NeriMotion.motionEnabled] 同源（系统动画缩放），Mochi 的变形、模糊替换、
 *    跑马灯在系统关闭动画时直接落到终态。
 */
@Composable
internal fun ProvideNeriMochiTheme(
    isDark: Boolean,
    content: @Composable () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val mochiColors = remember(colorScheme, isDark) { colorScheme.toMochiColorScheme(isDark) }
    val motionEnabled = NeriMotion.motionEnabled()
    val previousIndication = LocalIndication.current
    val textStyles = remember { defaultTextStyles() }
    val shapes = remember { defaultShapes() }
    MochiHostTheme(
        colors = mochiColors,
        textStyles = textStyles,
        shapes = shapes,
        contentColor = colorScheme.onSurface
    ) {
        CompositionLocalProvider(
            LocalIndication provides previousIndication,
            LocalMochiReduceMotion provides !motionEnabled,
            content = content
        )
    }
}
