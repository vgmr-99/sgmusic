package moe.ouom.neriplayer.ui.screen.tab.settings.audio

import moe.ouom.neriplayer.ui.component.common.NeriChoiceChip
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.data.model.playback.MAX_PLAYBACK_PITCH
import moe.ouom.neriplayer.data.model.playback.MIN_PLAYBACK_PITCH
import moe.ouom.neriplayer.data.model.playback.PlaybackSoundState
import moe.ouom.neriplayer.data.model.playback.effects.AUDIO_EFFECTS_LOUDNESS_MAX_GAIN_DB
import moe.ouom.neriplayer.data.model.playback.effects.AUDIO_EFFECTS_LOUDNESS_TARGET_MAX_LUFS
import moe.ouom.neriplayer.data.model.playback.effects.AUDIO_EFFECTS_LOUDNESS_TARGET_MIN_LUFS
import moe.ouom.neriplayer.data.model.playback.effects.AudioEffectsPowerMode
import moe.ouom.neriplayer.data.model.playback.effects.AudioEffectsProfile
import moe.ouom.neriplayer.data.model.playback.effects.AudioEffectsSettings
import moe.ouom.neriplayer.data.model.playback.effects.AudioOutputRoute
import moe.ouom.neriplayer.data.model.playback.effects.SpeakerSize
import moe.ouom.neriplayer.data.model.playback.effects.effectiveProtectionHz
import moe.ouom.neriplayer.data.model.playback.effects.profileFor
import moe.ouom.neriplayer.data.model.playback.pitchToSemitoneOffset
import moe.ouom.neriplayer.data.model.playback.semitoneOffsetToPitch
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsDialog
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsOutlinedButton
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsSegmentedTabs
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsSlider
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsTextButton
import moe.ouom.neriplayer.R as AppR

internal val SpeedQuickValues = listOf(0.5f, 0.75f, 0.85f, 0.95f, 1f, 1.05f, 1.1f, 1.25f, 1.5f, 2f)
internal val PitchQuickSemitones = listOf(-3f, -1f, 0f, 1f, 3f)
internal const val MIN_SPEED_SLIDER = 0.25f
internal const val MAX_SPEED_SLIDER = 3f

@Composable
internal fun AudioEffectsSpeakerCard(settings: AudioEffectsSettings, editor: AudioEffectsEditor) {
    val speaker = settings.speaker
    val active = LocalAudioEffectsSectionEnabled.current
    AudioEffectsCardIntro(
        title = stringResource(AppR.string.audio_effects_speaker_title),
        description = stringResource(AppR.string.audio_effects_speaker_desc)
    )
    val sizes = SpeakerSize.entries
    AudioEffectsNote(stringResource(AppR.string.audio_effects_speaker_size))
    MiuixSettingsSegmentedTabs(
        labels = sizes.map { stringResource(it.labelRes()) },
        selectedIndex = sizes.indexOf(SpeakerSize.fromStorageValue(speaker.size)),
        onSelectedIndexChange = { index -> if (active) editor.speaker { it.copy(size = sizes[index].storageValue) } },
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
    )
    AudioEffectsSliderRow(
        title = stringResource(AppR.string.audio_effects_speaker_bass),
        description = stringResource(AppR.string.audio_effects_speaker_bass_desc),
        value = speaker.bassHarmonics,
        valueRange = 0f..1f,
        step = 0.05f,
        formatValue = ::formatPercent,
        input = AudioEffectsInputs.Percent,
        onValueChange = { value -> editor.speaker { it.copy(bassHarmonics = value) } }
    )
    AudioEffectsSliderRow(
        title = stringResource(AppR.string.audio_effects_speaker_loudness),
        description = stringResource(AppR.string.audio_effects_speaker_loudness_desc),
        value = speaker.loudness,
        valueRange = 0f..1f,
        step = 0.05f,
        formatValue = ::formatPercent,
        input = AudioEffectsInputs.Percent,
        onValueChange = { value -> editor.speaker { it.copy(loudness = value) } }
    )
    AudioEffectsSliderRow(
        title = stringResource(AppR.string.audio_effects_speaker_clarity),
        value = speaker.clarity,
        valueRange = 0f..1f,
        step = 0.05f,
        formatValue = ::formatPercent,
        input = AudioEffectsInputs.Percent,
        onValueChange = { value -> editor.speaker { it.copy(clarity = value) } }
    )
    AudioEffectsSliderRow(
        title = stringResource(AppR.string.audio_effects_speaker_expand),
        value = speaker.stereoExpand,
        valueRange = 0f..1f,
        step = 0.05f,
        formatValue = ::formatPercent,
        input = AudioEffectsInputs.Percent,
        onValueChange = { value -> editor.speaker { it.copy(stereoExpand = value) } }
    )
    val auto = stringResource(AppR.string.audio_effects_auto)
    AudioEffectsSliderRow(
        title = stringResource(AppR.string.audio_effects_speaker_protection),
        description = stringResource(AppR.string.audio_effects_speaker_protection_desc),
        value = if (speaker.protectionHz >= 40f) speaker.protectionHz else 0f,
        valueRange = 0f..400f,
        step = 10f,
        formatValue = { value ->
            if (value < 40f) "$auto · ${formatFrequency(speaker.copy(protectionHz = 0f).effectiveProtectionHz())}"
            else formatFrequency(value)
        },
        input = AudioEffectsInputs.Hz,
        onValueChange = { value -> editor.speaker { it.copy(protectionHz = if (value < 40f) 0f else value) } }
    )
}

private const val QUICK_GRID_COLUMNS = 5
private val QuickCellSpacing = 6.dp

/**
 * 倍速与音调共用的调节块：标题、居中大号读数、滑杆、两端范围、五列快捷档位。
 * 点读数可输入精确数值；拖动只在松手后提交一次，因为每次变化都会让音频管线重建
 */
@Composable
private fun PlaybackDialBlock(
    title: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    step: Float,
    formatReadout: (Float) -> String,
    formatLabel: (Float) -> String,
    input: AudioEffectsValueInput,
    enabled: Boolean,
    quickValues: List<Float>,
    isQuickSelected: (Float) -> Boolean,
    onValueChange: (Float) -> Unit
) {
    var dragging by remember { mutableFloatStateOf(Float.NaN) }
    var editing by remember { mutableStateOf(false) }
    val shown = if (dragging.isNaN()) value else dragging
    // 播放器状态追上松手值之后，读数重新跟随真实值
    LaunchedEffect(value) { dragging = Float.NaN }
    val colors = MaterialTheme.colorScheme
    val editLabel = stringResource(AppR.string.audio_effects_input_edit)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = colors.onSurfaceVariant
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = formatReadout(shown),
                style = MaterialTheme.typography.headlineMedium,
                color = if (enabled) colors.primary else colors.onSurface.copy(alpha = 0.38f),
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (enabled) colors.primary.copy(alpha = 0.1f) else Color.Transparent)
                    .clickable(enabled = enabled, onClickLabel = editLabel, role = Role.Button) { editing = true }
                    .padding(horizontal = 22.dp, vertical = 6.dp)
            )
        }
        MiuixSettingsSlider(
            value = shown.coerceIn(valueRange),
            onValueChange = { raw -> dragging = if (step > 0f) snapToStep(raw, step) else raw },
            valueRange = valueRange,
            enabled = enabled,
            onValueChangeFinished = {
                val released = dragging
                if (!released.isNaN()) onValueChange(released)
            }
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = formatLabel(valueRange.start),
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant
            )
            Text(
                text = formatLabel(valueRange.endInclusive),
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant
            )
        }
        QuickGrid(
            values = quickValues,
            selected = isQuickSelected,
            label = formatLabel,
            enabled = enabled,
            onClick = onValueChange
        )
    }
    if (editing) {
        AudioEffectsValueInputDialog(
            title = title,
            value = shown,
            valueRange = valueRange,
            input = input,
            onDismiss = { editing = false },
            onConfirm = { typed ->
                editing = false
                onValueChange(typed)
            }
        )
    }
}

/**
 * 快捷档位固定每行五个、全部等宽，不再按文字长度自动换行，
 * 所以每一行的格子和上下行都对齐，行末不会长短不齐
 */
@Composable
private fun QuickGrid(
    values: List<Float>,
    selected: (Float) -> Boolean,
    label: (Float) -> String,
    enabled: Boolean,
    onClick: (Float) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
        verticalArrangement = Arrangement.spacedBy(QuickCellSpacing)
    ) {
        values.chunked(QUICK_GRID_COLUMNS).forEach { rowValues ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(QuickCellSpacing)
            ) {
                rowValues.forEach { value ->
                    NeriChoiceChip(
                        selected = selected(value),
                        onClick = { onClick(value) },
                        enabled = enabled,
                        label = label(value),
                        modifier = Modifier.weight(1f),
                        compact = true
                    )
                }
                // 最后一行不满五个时补空位，已有格子仍与上面的列对齐
                repeat(QUICK_GRID_COLUMNS - rowValues.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
internal fun AudioEffectsSpeedCard(
    soundState: PlaybackSoundState,
    settings: AudioEffectsSettings,
    usbExclusive: Boolean,
    editor: AudioEffectsEditor
) {
    val linked = settings.speedPitchLinked
    val active = LocalAudioEffectsSectionEnabled.current
    val shownSpeed = if (settings.speedEnabled) soundState.speed else settings.storedSpeed
    val applySpeed: (Float) -> Unit = { speed ->
        if (linked) {
            PlayerManager.setPlaybackSpeedAndPitch(speed, speed.coerceIn(MIN_PLAYBACK_PITCH, MAX_PLAYBACK_PITCH))
        } else {
            PlayerManager.setPlaybackSpeed(speed)
        }
    }
    if (usbExclusive) AudioEffectsNote(stringResource(AppR.string.audio_effects_speed_usb_note))
    PlaybackDialBlock(
        title = stringResource(AppR.string.audio_effects_speed),
        value = shownSpeed,
        valueRange = MIN_SPEED_SLIDER..MAX_SPEED_SLIDER,
        step = 0.05f,
        formatReadout = ::formatSpeedShort,
        formatLabel = ::formatSpeedShort,
        input = AudioEffectsInputs.Multiplier,
        enabled = active,
        quickValues = SpeedQuickValues,
        isQuickSelected = { abs(it - shownSpeed) < 0.001f },
        onValueChange = applySpeed
    )
}

/**
 * 音调单独一张卡，和倍速用同一套读数布局。
 * 变调跟随时只是变灰而不隐藏档位，开关切换时卡片高度不会跳变
 */
@Composable
internal fun AudioEffectsPitchCard(
    soundState: PlaybackSoundState,
    settings: AudioEffectsSettings,
    editor: AudioEffectsEditor
) {
    val linked = settings.speedPitchLinked
    val active = LocalAudioEffectsSectionEnabled.current
    val shownSpeed = if (settings.speedEnabled) soundState.speed else settings.storedSpeed
    val shownPitch = if (settings.speedEnabled) soundState.pitch else settings.storedPitch
    val semitones = pitchToSemitoneOffset(shownPitch)
    val resources = LocalResources.current
    PlaybackDialBlock(
        title = stringResource(AppR.string.audio_effects_pitch),
        value = semitones,
        valueRange = -12f..12f,
        step = 0.5f,
        formatReadout = { resources.getString(AppR.string.audio_effects_pitch_semitones, formatSemitonesShort(it)) },
        formatLabel = ::formatSemitonesShort,
        input = AudioEffectsInputs.Semitones,
        enabled = active && !linked,
        quickValues = PitchQuickSemitones,
        isQuickSelected = { abs(it - semitones) < 0.25f },
        onValueChange = { value -> PlayerManager.setPlaybackPitch(semitoneOffsetToPitch(value)) }
    )
    AudioEffectsSectionDivider()
    AudioEffectsSwitchRow(
        title = stringResource(AppR.string.audio_effects_speed_pitch_linked),
        description = stringResource(AppR.string.audio_effects_speed_pitch_linked_desc),
        checked = linked,
        onCheckedChange = { enabled ->
            editor.settings { it.copy(speedPitchLinked = enabled) }
            val pitch = if (enabled) shownSpeed.coerceIn(MIN_PLAYBACK_PITCH, MAX_PLAYBACK_PITCH) else 1f
            PlayerManager.setPlaybackPitch(pitch)
        }
    )
    if (linked) AudioEffectsNote(stringResource(AppR.string.audio_effects_speed_pitch_linked_note))
}

@Composable
internal fun AudioEffectsAdvancedCard(settings: AudioEffectsSettings, route: AudioOutputRoute, editor: AudioEffectsEditor) {
    var confirmReset by remember(route) { mutableStateOf(false) }
    val modes = AudioEffectsPowerMode.entries
    val mode = AudioEffectsPowerMode.fromStorageValue(settings.powerMode)
    AudioEffectsCardIntro(
        title = stringResource(AppR.string.audio_effects_advanced_title),
        description = stringResource(AppR.string.audio_effects_power_note)
    )
    AudioEffectsNote(stringResource(AppR.string.audio_effects_power_mode))
    MiuixSettingsSegmentedTabs(
        labels = modes.map { stringResource(it.labelRes()) },
        selectedIndex = modes.indexOf(mode),
        onSelectedIndexChange = { index -> editor.settings { it.copy(powerMode = modes[index].storageValue) } },
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
    )
    AudioEffectsNote(stringResource(mode.descriptionRes()))
    AudioEffectsSwitchRow(
        title = stringResource(AppR.string.audio_effects_per_output),
        description = stringResource(AppR.string.audio_effects_per_output_desc),
        checked = settings.perOutputEnabled,
        onCheckedChange = { enabled -> editor.settings { it.withPerOutput(enabled, route) } }
    )
    AudioEffectsSwitchRow(
        title = stringResource(AppR.string.audio_effects_usb_apply),
        description = stringResource(AppR.string.audio_effects_usb_apply_desc),
        checked = settings.applyInUsbExclusive,
        onCheckedChange = { enabled -> editor.settings { it.copy(applyInUsbExclusive = enabled) } }
    )
    AudioEffectsSwitchRow(
        title = stringResource(AppR.string.audio_effects_loudness_normalization),
        description = stringResource(AppR.string.audio_effects_loudness_normalization_desc),
        checked = settings.loudnessNormalization.enabled,
        onCheckedChange = { enabled ->
            editor.settings { it.copy(loudnessNormalization = it.loudnessNormalization.copy(enabled = enabled)) }
        }
    )
    if (settings.loudnessNormalization.enabled) {
        if (!settings.profileFor(route).enabled) {
            AudioEffectsNote(stringResource(AppR.string.audio_effects_loudness_master_off))
        }
        Column {
            AudioEffectsSliderRow(
                title = stringResource(AppR.string.audio_effects_loudness_target),
                value = settings.loudnessNormalization.targetLufs,
                valueRange = AUDIO_EFFECTS_LOUDNESS_TARGET_MIN_LUFS..AUDIO_EFFECTS_LOUDNESS_TARGET_MAX_LUFS,
                step = 1f,
                formatValue = ::formatLufs,
                input = AudioEffectsInputs.Lufs,
                onValueChange = { value ->
                    editor.settings {
                        it.copy(loudnessNormalization = it.loudnessNormalization.copy(targetLufs = value))
                    }
                }
            )
            AudioEffectsSliderRow(
                title = stringResource(AppR.string.audio_effects_loudness_max_gain),
                description = stringResource(AppR.string.audio_effects_loudness_max_gain_desc),
                value = settings.loudnessNormalization.maxGainDb,
                valueRange = 0f..AUDIO_EFFECTS_LOUDNESS_MAX_GAIN_DB,
                step = 1f,
                formatValue = ::formatSignedDb,
                input = AudioEffectsInputs.Db,
                onValueChange = { value ->
                    editor.settings {
                        it.copy(loudnessNormalization = it.loudnessNormalization.copy(maxGainDb = value))
                    }
                }
            )
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.End
    ) {
        MiuixSettingsOutlinedButton(onClick = { confirmReset = true }) {
            Text(stringResource(AppR.string.audio_effects_reset_all))
        }
    }
    if (confirmReset) {
        MiuixSettingsDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(stringResource(AppR.string.audio_effects_reset_all)) },
            text = { Text(stringResource(AppR.string.audio_effects_reset_all_confirm)) },
            confirmButton = {
                MiuixSettingsTextButton(onClick = {
                    editor.profile { AudioEffectsProfile() }
                    confirmReset = false
                }) {
                    Text(stringResource(CoreCommonR.string.action_confirm))
                }
            },
            dismissButton = {
                MiuixSettingsTextButton(onClick = { confirmReset = false }) {
                    Text(stringResource(CoreCommonR.string.action_cancel))
                }
            }
        )
    }
}

/** 首次开启分设备保存时，用当前声音作为当前设备的起点，避免一开就变回原声 */
internal fun AudioEffectsSettings.withPerOutput(enabled: Boolean, route: AudioOutputRoute): AudioEffectsSettings {
    if (!enabled) return copy(perOutputEnabled = false)
    val seeded = if (outputProfiles.containsKey(route.storageValue)) {
        outputProfiles
    } else {
        outputProfiles + (route.storageValue to main)
    }
    return copy(perOutputEnabled = true, outputProfiles = seeded)
}
