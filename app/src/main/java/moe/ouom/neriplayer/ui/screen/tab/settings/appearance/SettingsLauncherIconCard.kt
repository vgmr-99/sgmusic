package moe.ouom.neriplayer.ui.screen.tab.settings.appearance

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.R as AppR
import moe.ouom.neriplayer.activity.LauncherIconOption
import moe.ouom.neriplayer.activity.LauncherIconSwitcher
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.ui.screen.tab.settings.page.MiuixSettingsSectionCard
import moe.ouom.neriplayer.ui.screen.tab.settings.page.MiuixSettingsSectionIntro
import moe.ouom.neriplayer.ui.screen.tab.settings.page.settingsHighlightTarget

/**
 * 「启动图标」设置卡片：默认 + 8 种底色，预览为前景图叠在对应底色上，
 * 与桌面自适应图标的实际构成一致。切换在 IO 线程执行，成功后才更新选中态。
 */
@Composable
internal fun SettingsLauncherIconCard(
    highlightTargetId: String?,
    highlightPulse: Int,
    onHighlightFinished: (() -> Unit)?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(LauncherIconSwitcher.current(context)) }
    var applying by remember { mutableStateOf(false) }
    var applyFailed by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth().background(Color.Transparent),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        MiuixSettingsSectionCard(
            modifier = Modifier.settingsHighlightTarget(
                targetId = "manual:launcher_icon",
                highlightTargetId = highlightTargetId,
                highlightPulse = highlightPulse,
                onHighlightFinished = onHighlightFinished
            )
        ) {
            MiuixSettingsSectionIntro(
                title = stringResource(CoreCommonR.string.settings_launcher_icon),
                description = stringResource(CoreCommonR.string.settings_launcher_icon_desc)
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                LauncherIconOption.entries.chunked(3).forEach { rowOptions ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowOptions.forEach { option ->
                            LauncherIconOptionCell(
                                option = option,
                                selected = option == selected,
                                enabled = !applying,
                                onClick = {
                                    if (option != selected && !applying) {
                                        applying = true
                                        applyFailed = false
                                        scope.launch {
                                            val applied = withContext(Dispatchers.IO) {
                                                LauncherIconSwitcher.apply(context, option)
                                            }
                                            if (applied) {
                                                selected = option
                                            } else {
                                                applyFailed = true
                                            }
                                            applying = false
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
            Text(
                text = stringResource(CoreCommonR.string.settings_launcher_icon_delay_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 12.dp)
            )
            if (applyFailed) {
                Text(
                    text = stringResource(CoreCommonR.string.settings_launcher_icon_apply_failed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
                )
            }
        }
    }
}

@Composable
private fun LauncherIconOptionCell(
    option: LauncherIconOption,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val previewShape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick
            )
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(previewShape)
                .background(launcherIconPreviewBackground(option))
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    },
                    shape = previewShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(AppR.drawable.ic_launcher_foreground_sg),
                contentDescription = null,
                modifier = Modifier.fillMaxSize()
            )
        }
        Text(
            text = stringResource(launcherIconLabelRes(option)),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        RadioButton(selected = selected, onClick = null, enabled = enabled)
    }
}

private fun launcherIconLabelRes(option: LauncherIconOption): Int = when (option) {
    LauncherIconOption.DEFAULT -> CoreCommonR.string.settings_launcher_icon_default
    LauncherIconOption.CREAM -> CoreCommonR.string.settings_launcher_icon_cream
    LauncherIconOption.LEMON -> CoreCommonR.string.settings_launcher_icon_lemon
    LauncherIconOption.MINT -> CoreCommonR.string.settings_launcher_icon_mint
    LauncherIconOption.SKY -> CoreCommonR.string.settings_launcher_icon_sky
    LauncherIconOption.LAVENDER -> CoreCommonR.string.settings_launcher_icon_lavender
    LauncherIconOption.PINK -> CoreCommonR.string.settings_launcher_icon_pink
    LauncherIconOption.PEACH -> CoreCommonR.string.settings_launcher_icon_peach
    LauncherIconOption.SAGE -> CoreCommonR.string.settings_launcher_icon_sage
}

@Composable
private fun launcherIconPreviewBackground(option: LauncherIconOption): Color = when (option) {
    LauncherIconOption.DEFAULT -> Color.White
    LauncherIconOption.CREAM -> colorResource(AppR.color.launcher_icon_cream)
    LauncherIconOption.LEMON -> colorResource(AppR.color.launcher_icon_lemon)
    LauncherIconOption.MINT -> colorResource(AppR.color.launcher_icon_mint)
    LauncherIconOption.SKY -> colorResource(AppR.color.launcher_icon_sky)
    LauncherIconOption.LAVENDER -> colorResource(AppR.color.launcher_icon_lavender)
    LauncherIconOption.PINK -> colorResource(AppR.color.launcher_icon_pink)
    LauncherIconOption.PEACH -> colorResource(AppR.color.launcher_icon_peach)
    LauncherIconOption.SAGE -> colorResource(AppR.color.launcher_icon_sage)
}
