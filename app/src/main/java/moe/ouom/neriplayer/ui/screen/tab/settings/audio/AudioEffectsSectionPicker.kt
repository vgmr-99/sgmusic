package moe.ouom.neriplayer.ui.screen.tab.settings.audio

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.SurroundSound
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VolumeDown
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import moe.ouom.neriplayer.ui.component.overlay.DensityScaledModalBottomSheet
import moe.ouom.neriplayer.ui.theme.NeriDesign
import moe.ouom.neriplayer.ui.theme.NeriMotion
import moe.ouom.neriplayer.R as AppR

internal val AudioEffectsSection.icon: ImageVector
    get() = when (this) {
        AudioEffectsSection.PRESETS -> Icons.Outlined.GraphicEq
        AudioEffectsSection.EQUALIZER -> Icons.Outlined.Equalizer
        AudioEffectsSection.TONE -> Icons.Outlined.Tune
        AudioEffectsSection.SPACE -> Icons.Outlined.SurroundSound
        AudioEffectsSection.DYNAMICS -> Icons.Outlined.AutoAwesome
        AudioEffectsSection.SPEAKER -> Icons.Outlined.VolumeDown
        AudioEffectsSection.SPEED -> Icons.Outlined.Speed
        AudioEffectsSection.ADVANCED -> Icons.Outlined.Settings
    }

internal const val SECTION_TRIGGER_TAG = "audio_effects_section_trigger"
internal const val SECTION_OPTION_TAG_PREFIX = "audio_effects_section_option_"

/** 分区选择器的展开状态，由页面持有，供头部行与弹层联动 */
internal class SectionPickerState {
    var expanded by mutableStateOf(false)
}

@Composable
internal fun rememberSectionPickerState(): SectionPickerState = remember { SectionPickerState() }

/**
 * 分区选择器的头部行：作为内容卡片首行渲染，左侧图标+当前分区名，右侧「切换分区 ▾」按钮。
 * 整行可点击展开 4×2 图标网格弹层；不再显示修改提示圆点。
 */
@Composable
internal fun SectionPickerHeader(
    state: SectionPickerState,
    selected: AudioEffectsSection,
    onSelect: (AudioEffectsSection) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val arrowRotation by animateFloatAsState(
        targetValue = if (state.expanded) 180f else 0f,
        animationSpec = NeriMotion.snappy(),
        label = "section_picker_arrow"
    )
    val label = stringResource(AppR.string.audio_effects_section_picker)
    val current = stringResource(selected.labelRes)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                role = Role.DropdownList
                contentDescription = label
                stateDescription = current
            }
            .clickable { state.expanded = true }
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag(SECTION_TRIGGER_TAG),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = selected.icon,
            contentDescription = null,
            tint = colors.primary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = current,
            style = MaterialTheme.typography.titleSmall,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(colors.primary.copy(alpha = 0.1f))
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = stringResource(AppR.string.audio_effects_section_picker_action),
                style = MaterialTheme.typography.labelLarge,
                color = colors.primary,
                maxLines = 1
            )
            Icon(
                imageVector = Icons.Outlined.KeyboardArrowDown,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier
                    .size(16.dp)
                    .rotate(arrowRotation)
            )
        }
    }
}

/** 弹层由页面顶层渲染，避免被卡片裁剪 */
@Composable
internal fun SectionPickerSheet(
    state: SectionPickerState,
    selected: AudioEffectsSection,
    onSelect: (AudioEffectsSection) -> Unit
) {
    if (!state.expanded) return
    SectionPickerSheetContent(
        selected = selected,
        onSelect = { section ->
            state.expanded = false
            if (section != selected) onSelect(section)
        },
        onDismiss = { state.expanded = false }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SectionPickerSheetContent(
    selected: AudioEffectsSection,
    onSelect: (AudioEffectsSection) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    DensityScaledModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = stringResource(AppR.string.audio_effects_section_picker_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 14.dp)
            )
            val sections = AudioEffectsSection.entries
            sections.chunked(SECTION_GRID_COLUMNS).forEachIndexed { row, rowSections ->
                if (row > 0) Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    rowSections.forEachIndexed { column, section ->
                        val index = row * SECTION_GRID_COLUMNS + column
                        SectionOption(
                            section = section,
                            selected = section == selected,
                            animationDelay = index * SECTION_STAGGER_MS,
                            onClick = { onSelect(section) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag(SECTION_OPTION_TAG_PREFIX + section.name)
                        )
                    }
                    repeat(SECTION_GRID_COLUMNS - rowSections.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

private const val SECTION_GRID_COLUMNS = 4
private const val SECTION_STAGGER_MS = 26

@Composable
private fun SectionOption(
    section: AudioEffectsSection,
    selected: Boolean,
    animationDelay: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(animationDelay.toLong())
        visible = true
    }
    val enterAlpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(NeriMotion.DurationNormal, easing = NeriMotion.EmphasizedDecelerate),
        label = "section_option_alpha"
    )
    val enterScale by animateFloatAsState(
        targetValue = if (visible) 1f else 0.88f,
        animationSpec = NeriMotion.interactive(),
        label = "section_option_scale"
    )
    val fill by animateColorAsState(
        targetValue = if (selected) colors.primary else colors.surfaceContainerHighest,
        animationSpec = NeriMotion.smooth(),
        label = "section_option_fill"
    )
    val content by animateColorAsState(
        targetValue = if (selected) colors.onPrimary else colors.onSurfaceVariant,
        animationSpec = NeriMotion.smooth(),
        label = "section_option_content"
    )
    val shape = RoundedCornerShape(if (NeriDesign.isClean) 16.dp else 14.dp)
    val label = stringResource(section.labelRes)
    Column(
        modifier = modifier
            .graphicsLayer {
                alpha = enterAlpha
                scaleX = enterScale
                scaleY = enterScale
            }
            .clip(shape)
            .background(fill)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = label
                stateDescription = if (selected) "selected" else ""
            }
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = section.icon,
            contentDescription = null,
            tint = content,
            modifier = Modifier.size(24.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
