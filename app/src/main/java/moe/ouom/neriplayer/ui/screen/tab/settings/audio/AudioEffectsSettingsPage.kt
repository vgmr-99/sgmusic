package moe.ouom.neriplayer.ui.screen.tab.settings.audio

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.data.model.playback.PlaybackSoundState
import moe.ouom.neriplayer.data.model.playback.effects.AudioEffectsBuiltInPresets
import moe.ouom.neriplayer.data.model.playback.effects.AudioEffectsPreset
import moe.ouom.neriplayer.data.model.playback.effects.AudioEffectsPresetIds
import moe.ouom.neriplayer.data.model.playback.effects.AudioEffectsProfile
import moe.ouom.neriplayer.data.model.playback.effects.AudioEffectsRuntimeStats
import moe.ouom.neriplayer.data.model.playback.effects.AudioEffectsSettings
import moe.ouom.neriplayer.data.model.playback.effects.AudioEffectsSettingsCodec
import moe.ouom.neriplayer.data.model.playback.effects.AudioEffectsUserPreset
import moe.ouom.neriplayer.data.model.playback.effects.AudioOutputRoute
import moe.ouom.neriplayer.data.model.playback.effects.applyBuiltInPreset
import moe.ouom.neriplayer.data.model.playback.effects.applyUserPreset
import moe.ouom.neriplayer.data.model.playback.effects.deleteUserPreset
import moe.ouom.neriplayer.data.model.playback.effects.effective
import moe.ouom.neriplayer.data.model.playback.effects.profileFor
import moe.ouom.neriplayer.data.model.playback.effects.saveUserPreset
import moe.ouom.neriplayer.ui.component.common.CleanSegmentedTabs
import moe.ouom.neriplayer.ui.effect.glass.AdvancedGlassRole
import moe.ouom.neriplayer.ui.effect.glass.AdvancedGlassSurface
import moe.ouom.neriplayer.ui.feedback.AppFeedback
import moe.ouom.neriplayer.ui.screen.tab.settings.component.settingsItemClickable
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsButton
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsDialog
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsOutlinedButton
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsSegmentedTabs
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsTextButton
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsTextField
import moe.ouom.neriplayer.ui.screen.tab.settings.page.MiuixSettingsSectionCard
import moe.ouom.neriplayer.ui.theme.LocalHasCustomBackground
import moe.ouom.neriplayer.ui.theme.NeriDesign
import moe.ouom.neriplayer.ui.theme.NeriMotion
import kotlin.time.Duration.Companion.milliseconds
import moe.ouom.neriplayer.R as AppR

@Composable
internal fun AudioEffectsSettingsPage(usbExclusive: Boolean, modifier: Modifier = Modifier) {
    val settings by PlayerManager.audioEffectsSettingsFlow.collectAsStateWithLifecycle()
    val route by PlayerManager.audioOutputRouteFlow.collectAsStateWithLifecycle()
    val stats by PlayerManager.audioEffectsStatsFlow.collectAsStateWithLifecycle()
    val soundState by PlayerManager.playbackSoundStateFlow.collectAsStateWithLifecycle()
    val editor = remember(route) { AudioEffectsEditor(route) }
    val profile = settings.profileFor(route)
    var section by rememberSaveable { mutableStateOf(AudioEffectsSection.PRESETS) }
    var confirmReset by remember(route) { mutableStateOf<AudioEffectsSection?>(null) }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MiuixSettingsSectionCard { AudioEffectsOverview(settings, profile, route, stats, editor) }
        AudioEffectsSectionTabs(
            selected = section,
            isModified = { it.isModified(profile, settings, soundState) },
            onSelect = { section = it }
        )
        val sectionEnabled = section.isEnabled(profile, settings)
        CompositionLocalProvider(LocalAudioEffectsSectionEnabled provides sectionEnabled) {
            AudioEffectsSectionContent(section, settings, profile, route, soundState, usbExclusive, sectionEnabled, editor)
        }
        if (section.resettable) {
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.End) {
                AudioEffectsGlassButton(
                    text = stringResource(AppR.string.audio_effects_section_reset),
                    onClick = { confirmReset = section }
                )
            }
        }
    }
    confirmReset?.let { target ->
        val name = stringResource(target.labelRes)
        MiuixSettingsDialog(
            onDismissRequest = { confirmReset = null },
            title = { Text(stringResource(AppR.string.audio_effects_section_reset)) },
            text = { Text(stringResource(AppR.string.audio_effects_section_reset_confirm, name)) },
            confirmButton = {
                MiuixSettingsTextButton(onClick = {
                    editor.resetSection(target)
                    confirmReset = null
                }) {
                    Text(stringResource(CoreCommonR.string.action_confirm))
                }
            },
            dismissButton = {
                MiuixSettingsTextButton(onClick = { confirmReset = null }) {
                    Text(stringResource(CoreCommonR.string.action_cancel))
                }
            }
        )
    }
}

/**
 * 每个分区至少一张卡片，且第一张卡片总是紧贴在分区标签下方：
 * 分区开关放在第一张卡片的首行（用分隔线隔开），不再单独占一张卡片，
 * 这样切换分区时内容不会因为“有没有开关卡片”而上下跳动
 */
@Composable
private fun AudioEffectsSectionContent(
    section: AudioEffectsSection,
    settings: AudioEffectsSettings,
    profile: AudioEffectsProfile,
    route: AudioOutputRoute,
    soundState: PlaybackSoundState,
    usbExclusive: Boolean,
    sectionEnabled: Boolean,
    editor: AudioEffectsEditor
) {
    val sound = profile.sound
    val bodies: List<@Composable () -> Unit> = when (section) {
        AudioEffectsSection.PRESETS -> listOf({ AudioEffectsPresetCard(settings, profile, editor) })
        AudioEffectsSection.EQUALIZER -> listOf(
            { AudioEffectsEqualizerCard(sound, settings, editor) },
            { AudioEffectsCorrectionCard(sound, editor) }
        )
        AudioEffectsSection.TONE -> listOf(
            { AudioEffectsToneCard(sound, editor) },
            { AudioEffectsCharacterCard(sound, editor) }
        )
        AudioEffectsSection.SPACE -> listOf({ AudioEffectsSpaceCard(sound, editor) })
        AudioEffectsSection.DYNAMICS -> listOf({ AudioEffectsDynamicsCard(sound, editor) })
        AudioEffectsSection.SPEAKER -> listOf({ AudioEffectsSpeakerCard(settings, editor) })
        AudioEffectsSection.SPEED -> listOf(
            { AudioEffectsSpeedCard(soundState, settings, usbExclusive, editor) },
            { AudioEffectsPitchCard(soundState, settings, editor) }
        )
        AudioEffectsSection.ADVANCED -> listOf({ AudioEffectsAdvancedCard(settings, route, editor) })
    }
    bodies.forEachIndexed { index, body ->
        MiuixSettingsSectionCard {
            if (index == 0 && section.switchable) {
                Column {
                    AudioEffectsSectionSwitch(
                        section = section,
                        checked = sectionEnabled,
                        route = route,
                        speakerBlockedByMaster = settings.isSpeakerOptimizerBlockedByMaster(),
                        onCheckedChange = { enabled -> editor.setSectionEnabled(section, enabled, settings, soundState) }
                    )
                    AudioEffectsSectionDivider()
                    body()
                }
            } else {
                body()
            }
        }
    }
}

@Composable
private fun AudioEffectsSectionSwitch(
    section: AudioEffectsSection,
    checked: Boolean,
    route: AudioOutputRoute,
    speakerBlockedByMaster: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val description = when (section) {
        AudioEffectsSection.SPEED -> stringResource(AppR.string.audio_effects_section_switch_speed_desc)
        AudioEffectsSection.DYNAMICS -> stringResource(AppR.string.audio_effects_section_switch_dynamics_desc)
        AudioEffectsSection.SPEAKER -> when {
            checked && speakerBlockedByMaster -> stringResource(AppR.string.audio_effects_speaker_master_off)
            checked && route != AudioOutputRoute.SPEAKER -> stringResource(AppR.string.audio_effects_speaker_inactive)
            else -> stringResource(AppR.string.audio_effects_section_switch_desc)
        }
        else -> stringResource(AppR.string.audio_effects_section_switch_desc)
    }
    AudioEffectsSwitchRow(
        title = stringResource(section.switchTitleRes ?: section.labelRes),
        description = description,
        checked = checked,
        onCheckedChange = onCheckedChange
    )
}

private val SectionTabShape = RoundedCornerShape(24.dp)
private val GlassButtonShape = RoundedCornerShape(999.dp)

/** 分区标签接入高级模糊，样式与媒体库等页面的顶部标签一致 */
@Composable
private fun AudioEffectsSectionTabs(
    selected: AudioEffectsSection,
    isModified: (AudioEffectsSection) -> Boolean,
    onSelect: (AudioEffectsSection) -> Unit
) {
    if (NeriDesign.isClean) {
        val sections = AudioEffectsSection.entries
        CleanSegmentedTabs(
            labels = sections.map { stringResource(it.labelRes) },
            selectedIndex = selected.ordinal,
            onSelected = { index -> onSelect(sections[index]) },
            badged = { index -> isModified(sections[index]) }
        )
        return
    }
    val dotColor = MaterialTheme.colorScheme.primary
    AdvancedGlassSurface(
        role = AdvancedGlassRole.ScreenTopTab,
        modifier = Modifier
            .fillMaxWidth()
            .clip(SectionTabShape),
        shape = SectionTabShape,
        fallbackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
        tintColor = MaterialTheme.colorScheme.surfaceVariant
    ) {
        PrimaryScrollableTabRow(
            selectedTabIndex = selected.ordinal,
            edgePadding = 8.dp,
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.primary,
            divider = {},
            modifier = Modifier.fillMaxWidth()
        ) {
            AudioEffectsSection.entries.forEach { item ->
                Tab(
                    selected = item == selected,
                    onClick = { onSelect(item) },
                    selectedContentColor = MaterialTheme.colorScheme.primary,
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(item.labelRes))
                            if (isModified(item)) {
                                Box(
                                    Modifier
                                        .padding(start = 4.dp)
                                        .size(6.dp)
                                        .background(dotColor, CircleShape)
                                )
                            }
                        }
                    }
                )
            }
        }
    }
}

/** 胶囊按钮同样走高级模糊与进阶模糊；未开启模糊时退回半透明底色 */
@Composable
private fun AudioEffectsGlassButton(text: String, onClick: () -> Unit) {
    AdvancedGlassSurface(
        role = AdvancedGlassRole.SettingsSection,
        modifier = Modifier.clip(GlassButtonShape),
        shape = GlassButtonShape,
        fallbackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.32f),
        tintColor = MaterialTheme.colorScheme.surfaceContainerHighest
    ) {
        Row(
            modifier = Modifier
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                Icons.Outlined.RestartAlt,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Text(text = text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun AudioEffectsOverview(
    settings: AudioEffectsSettings,
    profile: AudioEffectsProfile,
    route: AudioOutputRoute,
    stats: AudioEffectsRuntimeStats,
    editor: AudioEffectsEditor
) {
    val routeLabel = stringResource(route.labelRes())
    // 输出设备与处理状态合成一行灰色说明，不再用主题色，避免关闭时看起来像警告或链接
    val routeText = if (settings.perOutputEnabled) {
        stringResource(AppR.string.audio_effects_editing_route, routeLabel)
    } else {
        stringResource(AppR.string.audio_effects_route_format, routeLabel)
    }
    val statusText = when (val status = resolveAudioEffectsStatus(stats)) {
        is AudioEffectsStatus.Processing -> if (status.sampleRateKhz != null) {
            stringResource(AppR.string.audio_effects_status_active_rate, status.sampleRateKhz, status.cpuLoad)
        } else {
            stringResource(AppR.string.audio_effects_status_active, status.cpuLoad)
        }
        is AudioEffectsStatus.Bypassed -> stringResource(status.messageRes)
    }
    AudioEffectsSwitchRow(
        title = stringResource(AppR.string.audio_effects_master),
        description = "$routeText · $statusText",
        checked = profile.enabled,
        onCheckedChange = { enabled -> editor.profile { it.copy(enabled = enabled) } }
    )
    if (stats.active) {
        AudioEffectsLimiterLine(stats = stats, limiterEnabled = profile.sound.effective().limiterEnabled)
    }
}

private const val LIMITER_NOTICE_HOLD_MS = 4_000L

/**
 * 防破音状态常驻一行且只占一行：压限提示每秒都可能出现或消失，
 * 如果按需插入会让整页高度来回变化、窗口上下抖动
 */
@Composable
private fun AudioEffectsLimiterLine(stats: AudioEffectsRuntimeStats, limiterEnabled: Boolean) {
    var heldReductionDb by remember { mutableFloatStateOf(0f) }
    val limiting = shouldShowLimiterNotice(stats)
    LaunchedEffect(limiting, stats.limiterReductionDb) {
        if (limiting) heldReductionDb = stats.limiterReductionDb
    }
    LaunchedEffect(limiting) {
        if (!limiting) {
            delay(LIMITER_NOTICE_HOLD_MS.milliseconds)
            heldReductionDb = 0f
        }
    }
    val text = when {
        !limiterEnabled -> stringResource(AppR.string.audio_effects_status_limiter_off)
        heldReductionDb > 0f -> stringResource(AppR.string.audio_effects_status_limiter, formatSignedDb(-heldReductionDb))
        else -> stringResource(AppR.string.audio_effects_status_limiter_idle)
    }
    Text(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp),
        style = MaterialTheme.typography.bodySmall,
        color = if (heldReductionDb > 0f) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
internal fun AudioEffectsPresetCard(
    settings: AudioEffectsSettings,
    profile: AudioEffectsProfile,
    editor: AudioEffectsEditor
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    var tabIndex by remember { mutableIntStateOf(0) }
    var showSave by remember { mutableStateOf(false) }
    var showImport by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<AudioEffectsUserPreset?>(null) }
    val currentName = when {
        !profile.enabled -> stringResource(AppR.string.audio_effects_off)
        else -> settings.userPresetName(profile.presetId)
            ?: stringResource(audioEffectsPresetNameRes(profile.presetId) ?: AppR.string.audio_effects_preset_custom)
    }
    AudioEffectsCardHeader(
        title = stringResource(AppR.string.audio_effects_presets_title),
        description = stringResource(AppR.string.audio_effects_presets_desc),
        trailing = {
            Text(
                text = stringResource(AppR.string.audio_effects_current_preset, currentName),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
        }
    )
    MiuixSettingsSegmentedTabs(
        labels = AudioEffectsPresetTabs.map { stringResource(it.tabLabelRes()) },
        selectedIndex = tabIndex,
        onSelectedIndexChange = { tabIndex = it },
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
    )
    val category = AudioEffectsPresetTabs[tabIndex]
    if (category != null) {
        PresetGrid(
            presets = AudioEffectsBuiltInPresets.filter { it.category == category },
            selectedId = profile.presetId.takeIf { profile.enabled },
            onApply = { preset -> editor.profile { it.applyBuiltInPreset(preset) } }
        )
    } else {
        UserPresetList(
            presets = settings.userPresets,
            selectedId = profile.presetId.takeIf { profile.enabled },
            onApply = { preset -> editor.profile { it.applyUserPreset(preset) } },
            onShare = { preset -> copyPresetCode(context, preset) },
            onDelete = { deleting = it }
        )
    }
    // 保存是主操作放右侧并填充主色，导入降为次按钮；两者等宽，左右边缘与卡片内容对齐
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MiuixSettingsOutlinedButton(onClick = { showImport = true }, modifier = Modifier.weight(1f)) {
            Text(stringResource(AppR.string.audio_effects_import_preset), maxLines = 1)
        }
        MiuixSettingsButton(onClick = { showSave = true }, modifier = Modifier.weight(1f)) {
            Text(stringResource(AppR.string.audio_effects_save_preset), maxLines = 1)
        }
    }
    if (showSave) {
        SavePresetDialog(
            onDismiss = { showSave = false },
            onSave = { name ->
                val id = newUserPresetId(System.currentTimeMillis())
                editor.settings { it.saveUserPreset(id, name, profile.sound) }
                editor.profile { it.copy(presetId = id) }
                AppFeedback.showToast(context = context, message = resources.getString(AppR.string.audio_effects_preset_saved, name.trim()))
                showSave = false
            }
        )
    }
    if (showImport) {
        ImportPresetDialog(
            onDismiss = { showImport = false },
            onImport = { code ->
                val imported = AudioEffectsSettingsCodec.decodeUserPresetOrNull(code)
                if (imported == null) {
                    AppFeedback.showToast(context = context, message = resources.getString(AppR.string.audio_effects_import_failed))
                } else {
                    val id = newUserPresetId(System.currentTimeMillis())
                    editor.settings { it.saveUserPreset(id, imported.name, imported.sound) }
                    editor.profile { it.applyUserPreset(imported.copy(id = id)) }
                    AppFeedback.showToast(context = context, message = resources.getString(AppR.string.audio_effects_preset_saved, imported.name))
                    showImport = false
                }
            }
        )
    }
    deleting?.let { preset ->
        MiuixSettingsDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(AppR.string.audio_effects_delete_preset)) },
            text = { Text(stringResource(AppR.string.audio_effects_delete_preset_confirm, preset.name)) },
            confirmButton = {
                MiuixSettingsTextButton(onClick = {
                    editor.settings { it.deleteUserPreset(preset.id) }
                    deleting = null
                }) {
                    Text(stringResource(CoreCommonR.string.action_confirm))
                }
            },
            dismissButton = {
                MiuixSettingsTextButton(onClick = { deleting = null }) {
                    Text(stringResource(CoreCommonR.string.action_cancel))
                }
            }
        )
    }
}

internal const val PRESET_GRID_COLUMNS = 3
private val PresetGridSpacing = 8.dp
private val PresetTileShape = RoundedCornerShape(14.dp)
/** 描述固定占三行（12sp 正文，每行 16sp）：每块磁贴等高，文字多的不会把整行撑高 */
private const val PRESET_DESCRIPTION_LINES = 3
private val PresetDescriptionLineHeight = 16.sp
private val PresetDescriptionSlot = PresetDescriptionLineHeight * PRESET_DESCRIPTION_LINES
/** 名称槽位略高于标签行高，给中文字形留出余量 */
private val PresetNameSlot = 21.sp

/**
 * 预设改成固定三列的等宽网格：每行三块，宽度、高度、列位置全部一致；
 * 最后一行不满三块时补空位，保证已有的块仍然与上面的列对齐
 */
@Composable
private fun PresetGrid(
    presets: List<AudioEffectsPreset>,
    selectedId: String?,
    onApply: (AudioEffectsPreset) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(PresetGridSpacing)
    ) {
        presets.chunked(PRESET_GRID_COLUMNS).forEach { rowPresets ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PresetGridSpacing)
            ) {
                rowPresets.forEach { preset ->
                    PresetTile(
                        name = stringResource(audioEffectsPresetNameRes(preset.id) ?: AppR.string.audio_effects_preset_custom),
                        description = audioEffectsPresetDescRes(preset.id)?.let { stringResource(it) }.orEmpty(),
                        selected = preset.id == selectedId,
                        onClick = { onApply(preset) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag(PRESET_TILE_TAG_PREFIX + preset.id)
                    )
                }
                repeat(PRESET_GRID_COLUMNS - rowPresets.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** 名称 + 一句描述 + 右上角勾选标记；选中时描边主题色并轻微着色 */
@Composable
private fun PresetTile(
    name: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    // 名称行与描述区各占一个固定高度的槽位（随系统字号缩放）。
    // 不同文字会用到来路不同的字体，单行高度可能差几个像素；槽位固定后磁贴高度不再受文字影响
    val nameSlot = with(density) { PresetNameSlot.toDp() }
    val descriptionSlot = with(density) { PresetDescriptionSlot.toDp() }
    val restFill = if (LocalHasCustomBackground.current) {
        colors.surfaceContainerHighest.copy(alpha = 0.55f)
    } else {
        colors.onSurface.copy(alpha = 0.06f)
    }
    val fill by animateColorAsState(
        targetValue = if (selected) colors.primary.copy(alpha = 0.12f) else restFill,
        animationSpec = NeriMotion.smooth(),
        label = "audio_effects_preset_tile_fill"
    )
    val border by animateColorAsState(
        targetValue = if (selected) colors.primary else Color.Transparent,
        animationSpec = NeriMotion.smooth(),
        label = "audio_effects_preset_tile_border"
    )
    val nameColor by animateColorAsState(
        targetValue = if (selected) colors.primary else colors.onSurface,
        animationSpec = NeriMotion.smooth(),
        label = "audio_effects_preset_tile_name"
    )
    // 勾选标记始终占位，只做淡入淡出，切换预设时名称不会被挤动
    val checkAlpha by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = NeriMotion.snappy(),
        label = "audio_effects_preset_tile_check"
    )
    Column(
        modifier = modifier
            .clip(PresetTileShape)
            .background(fill)
            .border(1.dp, border, PresetTileShape)
            .semantics {
                role = Role.RadioButton
                this.selected = selected
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = name,
                style = MaterialTheme.typography.labelLarge,
                color = nameColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .height(nameSlot)
            )
            Box(
                modifier = Modifier
                    .padding(start = 4.dp)
                    .size(16.dp)
                    .graphicsLayer { alpha = checkAlpha }
                    .background(colors.primary, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = colors.onPrimary,
                    modifier = Modifier.size(12.dp)
                )
            }
        }
        if (description.isNotEmpty()) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                minLines = PRESET_DESCRIPTION_LINES,
                maxLines = PRESET_DESCRIPTION_LINES,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.height(descriptionSlot)
            )
        } else {
            Spacer(Modifier.height(descriptionSlot))
        }
    }
}

internal const val PRESET_TILE_TAG_PREFIX = "audio_effects_preset_tile_"

@Composable
private fun UserPresetList(
    presets: List<AudioEffectsUserPreset>,
    selectedId: String?,
    onApply: (AudioEffectsUserPreset) -> Unit,
    onShare: (AudioEffectsUserPreset) -> Unit,
    onDelete: (AudioEffectsUserPreset) -> Unit
) {
    if (presets.isEmpty()) {
        AudioEffectsNote(stringResource(AppR.string.audio_effects_user_presets_empty))
        return
    }
    presets.forEach { preset ->
        val selected = preset.id == selectedId
        ListItem(
            modifier = Modifier.settingsItemClickable { onApply(preset) },
            leadingContent = {
                // 与内置预设的勾选标记保持同一套语言：选中即打勾
                Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                    if (selected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            },
            headlineContent = {
                Text(
                    text = preset.name,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                )
            },
            trailingContent = {
                Row {
                    IconButton(onClick = { onShare(preset) }) {
                        Icon(Icons.Outlined.Share, contentDescription = stringResource(AppR.string.audio_effects_share_preset))
                    }
                    IconButton(onClick = { onDelete(preset) }) {
                        Icon(Icons.Outlined.Delete, contentDescription = stringResource(AppR.string.audio_effects_delete_preset))
                    }
                }
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
        )
    }
}

@Composable
private fun SavePresetDialog(onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    MiuixSettingsDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(AppR.string.audio_effects_save_preset)) },
        text = {
            MiuixSettingsTextField(
                value = name,
                onValueChange = { name = it.take(24) },
                singleLine = true,
                label = { Text(stringResource(AppR.string.audio_effects_save_preset_name)) },
                placeholder = { Text(stringResource(AppR.string.audio_effects_save_preset_hint)) }
            )
        },
        confirmButton = {
            MiuixSettingsTextButton(onClick = { onSave(name) }, enabled = name.isNotBlank()) {
                Text(stringResource(CoreCommonR.string.action_confirm))
            }
        },
        dismissButton = {
            MiuixSettingsTextButton(onClick = onDismiss) {
                Text(stringResource(CoreCommonR.string.action_cancel))
            }
        }
    )
}

@Composable
private fun ImportPresetDialog(onDismiss: () -> Unit, onImport: (String) -> Unit) {
    var code by remember { mutableStateOf("") }
    MiuixSettingsDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(AppR.string.audio_effects_import_preset)) },
        text = {
            MiuixSettingsTextField(
                value = code,
                onValueChange = { code = it },
                minLines = 3,
                maxLines = 8,
                placeholder = { Text(stringResource(AppR.string.audio_effects_import_preset_hint)) }
            )
        },
        confirmButton = {
            MiuixSettingsTextButton(onClick = { onImport(code) }, enabled = code.isNotBlank()) {
                Text(stringResource(CoreCommonR.string.action_confirm))
            }
        },
        dismissButton = {
            MiuixSettingsTextButton(onClick = onDismiss) {
                Text(stringResource(CoreCommonR.string.action_cancel))
            }
        }
    )
}

private fun copyPresetCode(context: Context, preset: AudioEffectsUserPreset) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(preset.name, AudioEffectsSettingsCodec.encodeUserPreset(preset)))
    AppFeedback.showToast(context = context, message = context.getString(AppR.string.audio_effects_share_copied))
}
