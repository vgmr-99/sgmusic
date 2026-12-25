package moe.ouom.neriplayer.ui.screen.nowplaying.cover

import moe.ouom.neriplayer.core.player.audio.icon

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.ui.component.playback.NowPlayingActionBarShape
import moe.ouom.neriplayer.ui.component.playback.requiresSurface
import moe.ouom.neriplayer.ui.component.playback.usesGlassSurface
import moe.ouom.neriplayer.ui.component.playback.usesLabels
import moe.ouom.neriplayer.ui.haptic.HapticIconButton
import moe.ouom.neriplayer.ui.screen.nowplaying.LocalNowPlayingLyricsBoundsTransform
import moe.ouom.neriplayer.ui.screen.nowplaying.PlaybackActionToolbarLayout
import moe.ouom.neriplayer.ui.screen.nowplaying.rememberAudioDeviceInfo
import moe.ouom.neriplayer.ui.screen.nowplaying.resolvePlaybackActionToolbarLayout

internal data class NowPlayingCoverToolbarLayoutSpec(
    val wideLandscape: Boolean,
    val compactPortrait: Boolean,
    val docked: Boolean,
    val iconSize: Dp,
    val minimumTouchTarget: Dp,
    val compactHeight: Boolean = false,
    val lyricsAdjustBehavior: Boolean = wideLandscape
)

internal fun resolveNowPlayingCoverToolbarLayoutSpec(
    wideLandscape: Boolean,
    compactPortrait: Boolean,
    dockEnabled: Boolean,
    iconSize: Dp,
    minimumTouchTarget: Dp,
    compactHeight: Boolean,
    lyricsAdjustBehavior: Boolean = wideLandscape
): NowPlayingCoverToolbarLayoutSpec = NowPlayingCoverToolbarLayoutSpec(
    wideLandscape = wideLandscape,
    compactPortrait = compactPortrait,
    // 短横屏把高度留给封面和歌词，不使用增加留白的装饰底座
    docked = dockEnabled && !compactHeight,
    iconSize = iconSize,
    minimumTouchTarget = minimumTouchTarget,
    compactHeight = compactHeight,
    lyricsAdjustBehavior = lyricsAdjustBehavior
)

internal data class NowPlayingCoverToolbarStatus(
    val sleepTimerActive: Boolean,
    val lyricsAvailable: Boolean,
    val lyricsShowing: Boolean,
    val activeColor: Color
)

internal data class NowPlayingCoverToolbarActions(
    val onQueue: () -> Unit,
    val onSleepTimer: () -> Unit,
    val onVolume: () -> Unit,
    val onLyrics: () -> Unit,
    val onAddToPlaylist: () -> Unit
)

/**
 * 单个功能键的装饰规格。
 *
 * @param label 非空时在图标下方显示文字（"带文字"形态）
 * @param shape 背景形状，null 表示不绘制背景
 * @param color 背景色
 */
internal data class NowPlayingToolbarItemDecoration(
    val label: String? = null,
    val shape: Shape? = null,
    val color: Color = Color.Transparent
)

internal fun resolveNowPlayingLyricsToolbarAction(
    lyricsAdjustBehavior: Boolean,
    onAdjust: () -> Unit,
    onSwitchPage: () -> Unit
): () -> Unit = if (lyricsAdjustBehavior) onAdjust else onSwitchPage

internal fun shouldAdjustNowPlayingLyricsBehavior(
    isLandscape: Boolean,
    phoneLandscape: Boolean
): Boolean = isLandscape && !phoneLandscape

internal fun nowPlayingLyricsToolbarIcon(lyricsAdjustBehavior: Boolean): ImageVector =
    if (lyricsAdjustBehavior) Icons.Outlined.Tune else Icons.Outlined.LibraryMusic

internal fun nowPlayingLyricsToolbarDescription(
    lyricsAdjustBehavior: Boolean,
    pageSwitchDescription: Int = CoreCommonR.string.lyrics_title
): Int = if (lyricsAdjustBehavior) CoreCommonR.string.lyrics_adjust_behavior else pageSwitchDescription

internal fun toolbarWidthFraction(spec: NowPlayingCoverToolbarLayoutSpec): Float =
    if (spec.wideLandscape && !spec.compactHeight) 0.9f else 1f

private fun toolbarHorizontalInset(spec: NowPlayingCoverToolbarLayoutSpec): Dp =
    if (spec.wideLandscape) 0.dp else toolbarPortraitHorizontalInset(spec.compactPortrait)

private fun toolbarPortraitHorizontalInset(compactPortrait: Boolean): Dp =
    if (compactPortrait) 4.dp else 16.dp

private fun toolbarVerticalInset(wideLandscape: Boolean): Dp = if (wideLandscape) 0.dp else 8.dp

/** 竖屏工具栏避开导航栏；宽横屏由外层布局处理，不再叠加 insets。 */
internal fun Modifier.toolbarNavigationBarsPadding(
    wideLandscape: Boolean,
    navigationBarsPadding: Modifier
): Modifier = if (wideLandscape) this else then(navigationBarsPadding)

private fun toolbarBottomInset(spec: NowPlayingCoverToolbarLayoutSpec): Dp =
    if (spec.wideLandscape) 0.dp else toolbarPortraitBottomInset(spec.docked)

private fun toolbarPortraitBottomInset(docked: Boolean): Dp = if (docked) 2.dp else 0.dp

internal fun toolbarPreferredPadding(spec: NowPlayingCoverToolbarLayoutSpec): Dp =
    if (spec.compactPortrait || spec.compactHeight) 0.dp else toolbarExpandedPreferredPadding(spec)

private fun toolbarExpandedPreferredPadding(spec: NowPlayingCoverToolbarLayoutSpec): Dp =
    if (spec.docked || spec.wideLandscape) 18.dp else 6.dp

internal fun toolbarRowVerticalPadding(spec: NowPlayingCoverToolbarLayoutSpec): Dp =
    if (spec.compactHeight) 0.dp else if (spec.docked || spec.wideLandscape) 12.dp else 8.dp

internal fun toolbarRowArrangement(
    layout: PlaybackActionToolbarLayout,
    spec: NowPlayingCoverToolbarLayoutSpec
): Arrangement.Horizontal = if (layout.useEqualWidthSlots) Arrangement.Start
else toolbarSpacedArrangement(spec)

private fun toolbarSpacedArrangement(spec: NowPlayingCoverToolbarLayoutSpec): Arrangement.Horizontal =
    if (spec.wideLandscape || spec.docked) Arrangement.SpaceEvenly else Arrangement.SpaceBetween

private fun Modifier.toolbarActionModifier(
    equalWidthSlots: Boolean,
    rowScope: RowScope
): Modifier = with(rowScope) {
    if (equalWidthSlots) this@toolbarActionModifier.weight(1f) else this@toolbarActionModifier
}

private fun toolbarActiveTint(active: Boolean, activeColor: Color, normalColor: Color): Color =
    if (active) activeColor else normalColor

private fun toolbarLyricsTint(
    available: Boolean,
    showing: Boolean,
    activeColor: Color,
    normalColor: Color
): Color =
    if (available) toolbarActiveTint(showing, activeColor, normalColor)
    else normalColor.copy(alpha = 0.38f)

/**
 * 解析工具栏实际采用的容器形态。
 *
 * 「悬浮底座」与「分段」两种形态需要外层底座；用户把底座设置关掉时降级为纯图标，
 * 保证既有的底座开关仍然有效。
 */
internal fun resolveNowPlayingActionBarShape(
    style: NowPlayingActionBarShape,
    dockEnabled: Boolean
): NowPlayingActionBarShape = when {
    !dockEnabled && style == NowPlayingActionBarShape.DOCK -> NowPlayingActionBarShape.PLAIN
    else -> style
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun NowPlayingCoverActionToolbar(
    spec: NowPlayingCoverToolbarLayoutSpec,
    status: NowPlayingCoverToolbarStatus,
    actions: NowPlayingCoverToolbarActions,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    barStyle: NowPlayingActionBarShape = NowPlayingActionBarShape.DOCK
) {
    Column(
        modifier = Modifier
            .fillMaxWidth(toolbarWidthFraction(spec))
            .toolbarNavigationBarsPadding(
                spec.wideLandscape,
                Modifier.windowInsetsPadding(WindowInsets.navigationBars)
            )
            .padding(
                horizontal = toolbarHorizontalInset(spec),
                vertical = toolbarVerticalInset(spec.wideLandscape)
            )
            .padding(bottom = toolbarBottomInset(spec)),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        NowPlayingCoverToolbarDock(
            spec, status, actions, sharedTransitionScope, animatedVisibilityScope, barStyle
        )
    }
}

/** 工具栏底座的形状与配色规格（玻璃条更透，靠亮描边撑出轮廓）。 */
internal data class NowPlayingCoverToolbarDockSpec(
    val shape: Shape,
    val surfaceColor: Color,
    val borderColor: Color
)

internal fun resolveNowPlayingCoverToolbarDockSpec(
    glass: Boolean,
    surfaceColor: Color,
    outlineColor: Color
): NowPlayingCoverToolbarDockSpec = if (glass) {
    NowPlayingCoverToolbarDockSpec(
        shape = RoundedCornerShape(percent = 50),
        surfaceColor = surfaceColor.copy(alpha = 0.18f),
        borderColor = Color.White.copy(alpha = 0.22f)
    )
} else {
    NowPlayingCoverToolbarDockSpec(
        shape = RoundedCornerShape(30.dp),
        surfaceColor = surfaceColor.copy(alpha = 0.40f),
        borderColor = outlineColor.copy(alpha = 0.12f)
    )
}

/** 歌词键是否处于激活态：歌词可用且正在展示时才高亮。 */
internal fun nowPlayingLyricsToolbarActive(
    lyricsAvailable: Boolean,
    lyricsShowing: Boolean
): Boolean = lyricsAvailable && lyricsShowing

/** 功能键装饰背景：有形状时才叠加背景色，无装饰时保持原 Modifier。 */
internal fun Modifier.toolbarDecorationBackground(
    decoration: NowPlayingToolbarItemDecoration
): Modifier = if (decoration.shape != null) {
    background(decoration.color, decoration.shape)
} else {
    this
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun NowPlayingCoverToolbarDock(
    spec: NowPlayingCoverToolbarLayoutSpec,
    status: NowPlayingCoverToolbarStatus,
    actions: NowPlayingCoverToolbarActions,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    barStyle: NowPlayingActionBarShape
) {
    val effectiveStyle = resolveNowPlayingActionBarShape(barStyle, spec.docked)
    if (!effectiveStyle.requiresSurface()) {
        NowPlayingCoverToolbarContent(
            spec, status, actions, sharedTransitionScope, animatedVisibilityScope, effectiveStyle
        )
        return
    }
    val dockSpec = resolveNowPlayingCoverToolbarDockSpec(
        glass = effectiveStyle.usesGlassSurface(),
        surfaceColor = MaterialTheme.colorScheme.surface,
        outlineColor = MaterialTheme.colorScheme.outlineVariant
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = dockSpec.shape,
        color = dockSpec.surfaceColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = BorderStroke(width = 1.dp, color = dockSpec.borderColor)
    ) {
        NowPlayingCoverToolbarContent(
            spec, status, actions, sharedTransitionScope, animatedVisibilityScope, effectiveStyle
        )
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun NowPlayingCoverToolbarContent(
    spec: NowPlayingCoverToolbarLayoutSpec,
    status: NowPlayingCoverToolbarStatus,
    actions: NowPlayingCoverToolbarActions,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    barStyle: NowPlayingActionBarShape
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val layout =
            resolvePlaybackActionToolbarLayout(
                availableWidth = maxWidth,
                preferredHorizontalPadding = toolbarPreferredPadding(spec),
                defaultIconSize = spec.iconSize,
                preferredMinimumTouchTarget = spec.minimumTouchTarget
            )
        CompositionLocalProvider(
            LocalMinimumInteractiveComponentSize provides layout.minimumInteractiveComponentSize
        ) {
            NowPlayingCoverToolbarRow(
                spec, layout, status, actions, sharedTransitionScope, animatedVisibilityScope, barStyle
            )
        }
    }
}

/** 功能键的装饰分派：不同形态给单项不同的背景与标签。 */
internal fun resolveNowPlayingToolbarDecoration(
    style: NowPlayingActionBarShape,
    label: String,
    active: Boolean,
    accentColor: Color,
    neutralSurfaceColor: Color
): NowPlayingToolbarItemDecoration = when (style) {
    NowPlayingActionBarShape.LABEL -> NowPlayingToolbarItemDecoration(label = label)

    NowPlayingActionBarShape.GLASS -> NowPlayingToolbarItemDecoration(
        // 玻璃条里激活项用一枚圆形高亮玻璃块托住
        shape = if (active) CircleShape else null,
        color = if (active) Color.White.copy(alpha = 0.20f) else Color.Transparent
    )

    else -> NowPlayingToolbarItemDecoration()
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun NowPlayingCoverToolbarRow(
    spec: NowPlayingCoverToolbarLayoutSpec,
    layout: PlaybackActionToolbarLayout,
    status: NowPlayingCoverToolbarStatus,
    actions: NowPlayingCoverToolbarActions,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    barStyle: NowPlayingActionBarShape
) {
    val accentColor = status.activeColor
    val neutralSurfaceColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.32f)

    Row(
        modifier = Modifier.fillMaxWidth().padding(
            horizontal = layout.horizontalPadding,
            vertical = toolbarRowVerticalPadding(spec)
        ),
        horizontalArrangement = toolbarRowArrangement(layout, spec),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val buttonModifier = Modifier.toolbarActionModifier(layout.useEqualWidthSlots, this)
        NowPlayingCoverToolbarButton(
            "btn_queue", Icons.AutoMirrored.Outlined.QueueMusic, stringResource(CoreCommonR.string.playlist_queue),
            layout.iconSize, buttonModifier, sharedTransitionScope, animatedVisibilityScope,
            actions.onQueue, LocalContentColor.current,
            resolveNowPlayingToolbarDecoration(
                barStyle, stringResource(CoreCommonR.string.nowplaying_action_label_queue),
                false, accentColor, neutralSurfaceColor
            )
        )
        NowPlayingCoverToolbarButton(
            "btn_timer", Icons.Outlined.Timer, stringResource(CoreCommonR.string.sleep_timer_short),
            layout.iconSize, buttonModifier, sharedTransitionScope, animatedVisibilityScope,
            actions.onSleepTimer,
            toolbarActiveTint(
                status.sleepTimerActive, status.activeColor, LocalContentColor.current
            ),
            resolveNowPlayingToolbarDecoration(
                barStyle, stringResource(CoreCommonR.string.nowplaying_action_label_timer),
                status.sleepTimerActive, accentColor, neutralSurfaceColor
            )
        )
        val audioDevice = rememberAudioDeviceInfo()
        NowPlayingCoverToolbarButton(
            "btn_volume", audioDevice.second, audioDevice.first,
            layout.iconSize, buttonModifier, sharedTransitionScope, animatedVisibilityScope,
            actions.onVolume, LocalContentColor.current,
            resolveNowPlayingToolbarDecoration(
                barStyle, stringResource(CoreCommonR.string.nowplaying_action_label_volume),
                false, accentColor, neutralSurfaceColor
            )
        )
        NowPlayingCoverLyricsButton(
            status, layout.iconSize, buttonModifier, sharedTransitionScope,
            animatedVisibilityScope, actions.onLyrics, spec.lyricsAdjustBehavior,
            barStyle, accentColor, neutralSurfaceColor
        )
        NowPlayingCoverToolbarButton(
            "btn_add", Icons.AutoMirrored.Outlined.PlaylistAdd, stringResource(CoreCommonR.string.playlist_add_to),
            layout.iconSize, buttonModifier, sharedTransitionScope, animatedVisibilityScope,
            actions.onAddToPlaylist, LocalContentColor.current,
            resolveNowPlayingToolbarDecoration(
                barStyle, stringResource(CoreCommonR.string.nowplaying_action_label_add),
                false, accentColor, neutralSurfaceColor
            )
        )
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun NowPlayingCoverToolbarButton(
    sharedKey: String,
    icon: ImageVector,
    contentDescription: String,
    iconSize: Dp,
    modifier: Modifier,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onClick: () -> Unit,
    tint: Color,
    decoration: NowPlayingToolbarItemDecoration
) {
    with(sharedTransitionScope) {
        // 带文字形态整项含中文标签，不进共享过渡图层：文字在共享图层里按动画包围盒逐帧缩放重绘会明显卡顿；
        // 无标签形态（悬浮底座 / 液态玻璃）继续让图标飞行。
        val sharedModifier = if (decoration.label == null) {
            Modifier.sharedBounds(
                rememberSharedContentState(key = sharedKey),
                boundsTransform = LocalNowPlayingLyricsBoundsTransform.current,
                animatedVisibilityScope = animatedVisibilityScope,
                enter = EnterTransition.None,
                exit = ExitTransition.None
            ).zIndex(1f)
        } else {
            Modifier
        }
        HapticIconButton(
            onClick = onClick,
            modifier = modifier
                .toolbarDecorationBackground(decoration)
                .then(sharedModifier)
        ) {
            // 标签放在按钮内容里（与歌词页工具栏同一套结构）：槽位权重作用在按钮上。
            // 之前标签在按钮外，权重会落进 Column 里的按钮，按钮被拉高、标签被挤到最底部。
            NowPlayingCoverToolbarItemContent(label = decoration.label) {
                Icon(
                    icon,
                    contentDescription = contentDescription,
                    tint = tint,
                    modifier = Modifier.size(iconSize)
                )
            }
        }
    }
}

/** 功能键内容：需要时在图标下方补一行小字标签。 */
@Composable
private fun NowPlayingCoverToolbarItemContent(
    label: String?,
    icon: @Composable () -> Unit
) {
    if (label == null) {
        icon()
        return
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        icon()
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun NowPlayingCoverLyricsButton(
    status: NowPlayingCoverToolbarStatus,
    iconSize: Dp,
    modifier: Modifier,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onClick: () -> Unit,
    lyricsAdjustBehavior: Boolean,
    barStyle: NowPlayingActionBarShape,
    accentColor: Color,
    neutralSurfaceColor: Color
) {
    with(sharedTransitionScope) {
        val active = nowPlayingLyricsToolbarActive(
            status.lyricsAvailable,
            status.lyricsShowing
        )
        val decoration = resolveNowPlayingToolbarDecoration(
            barStyle, stringResource(CoreCommonR.string.nowplaying_action_label_lyrics),
            active, accentColor, neutralSurfaceColor
        )
        // 带文字形态不进共享过渡图层（原因同 NowPlayingCoverToolbarButton）
        val sharedModifier = if (decoration.label == null) {
            Modifier.sharedBounds(
                rememberSharedContentState(key = "btn_lyrics"),
                boundsTransform = LocalNowPlayingLyricsBoundsTransform.current,
                animatedVisibilityScope = animatedVisibilityScope,
                enter = EnterTransition.None,
                exit = ExitTransition.None
            ).zIndex(1f)
        } else {
            Modifier
        }
        HapticIconButton(
            onClick = onClick,
            enabled = status.lyricsAvailable,
            modifier = modifier
                .toolbarDecorationBackground(decoration)
                .testTag("nowPlayingLyricsAction")
                .then(sharedModifier)
        ) {
            NowPlayingCoverToolbarItemContent(label = decoration.label) {
                AnimatedContent(targetState = status.lyricsShowing, label = "lyrics_icon") { showing ->
                    Icon(
                        imageVector = nowPlayingLyricsToolbarIcon(lyricsAdjustBehavior),
                        contentDescription = stringResource(nowPlayingLyricsToolbarDescription(lyricsAdjustBehavior)),
                        tint = toolbarLyricsTint(
                            status.lyricsAvailable, showing, accentColor, LocalContentColor.current
                        ),
                        modifier = Modifier.size(iconSize)
                    )
                }
            }
        }
    }
}
