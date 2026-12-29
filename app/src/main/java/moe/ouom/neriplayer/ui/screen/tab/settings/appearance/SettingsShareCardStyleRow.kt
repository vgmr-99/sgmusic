package moe.ouom.neriplayer.ui.screen.tab.settings.appearance

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.data.model.settings.appearance.ShareCardStyle
import moe.ouom.neriplayer.ui.screen.tab.settings.component.settingsItemClickable
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsChoiceRow
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsDialog
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsTextButton
import moe.ouom.neriplayer.ui.screen.tab.settings.page.MiuixSettingsSectionIntro
import moe.ouom.neriplayer.ui.screen.tab.settings.page.settingsHighlightTarget

/**
 * 「分享卡片」设置卡片：统一管理歌词、歌曲与听歌总结分享卡片的配色、圆角与引导文案。
 */
@Composable
internal fun SettingsShareCardStyleCard(
    highlightTargetId: String?,
    highlightPulse: Int,
    onHighlightFinished: (() -> Unit)?
) {
    val repo = AppContainer.settingsRepo
    val scope = rememberCoroutineScope()
    var showDialog by remember { mutableStateOf(false) }
    val style by repo.shareCardStyleFlow.collectAsStateWithLifecycle(
        initialValue = ShareCardStyle.COVER
    )

    MiuixSettingsSectionIntro(
        title = stringResource(CoreCommonR.string.settings_share_card_section),
        description = stringResource(CoreCommonR.string.settings_share_card_section_desc)
    )
    ListItem(
        modifier = Modifier
            .settingsHighlightTarget(
                targetId = "setting:share_card_style",
                highlightTargetId = highlightTargetId,
                highlightPulse = highlightPulse,
                onHighlightFinished = onHighlightFinished
            )
            .settingsItemClickable(onClick = { showDialog = true }),
        leadingContent = {
            Icon(
                imageVector = Icons.Outlined.Palette,
                contentDescription = stringResource(CoreCommonR.string.settings_share_card_style),
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onSurface
            )
        },
        headlineContent = {
            Text(stringResource(CoreCommonR.string.settings_share_card_style))
        },
        supportingContent = {
            Text(
                text = stringResource(shareCardStyleDescriptionRes(style)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        trailingContent = {
            Text(
                text = stringResource(shareCardStyleLabelRes(style)),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
    )

    if (showDialog) {
        ShareCardStyleDialog(
            selectedStyle = style,
            onDismiss = { showDialog = false },
            onSelect = { selected ->
                scope.launch { repo.setShareCardStyle(selected) }
                showDialog = false
            }
        )
    }
}

@Composable
private fun ShareCardStyleDialog(
    selectedStyle: ShareCardStyle,
    onDismiss: () -> Unit,
    onSelect: (ShareCardStyle) -> Unit
) {
    MiuixSettingsDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(CoreCommonR.string.settings_share_card_style)) },
        text = {
            Column {
                ShareCardStyle.entries.forEach { style ->
                    MiuixSettingsChoiceRow(
                        title = stringResource(shareCardStyleLabelRes(style)),
                        subtitle = stringResource(shareCardStyleDescriptionRes(style)),
                        selected = style == selectedStyle,
                        onClick = { onSelect(style) }
                    )
                }
            }
        },
        confirmButton = {
            MiuixSettingsTextButton(
                onClick = onDismiss,
                text = { Text(stringResource(CoreCommonR.string.action_close)) }
            )
        }
    )
}

internal fun shareCardStyleLabelRes(style: ShareCardStyle): Int = when (style) {
    ShareCardStyle.COVER -> CoreCommonR.string.share_card_style_cover
    ShareCardStyle.MIDNIGHT -> CoreCommonR.string.share_card_style_midnight
    ShareCardStyle.PAPER -> CoreCommonR.string.share_card_style_paper
    ShareCardStyle.SUNSET -> CoreCommonR.string.share_card_style_sunset
}

internal fun shareCardStyleDescriptionRes(style: ShareCardStyle): Int = when (style) {
    ShareCardStyle.COVER -> CoreCommonR.string.share_card_style_cover_desc
    ShareCardStyle.MIDNIGHT -> CoreCommonR.string.share_card_style_midnight_desc
    ShareCardStyle.PAPER -> CoreCommonR.string.share_card_style_paper_desc
    ShareCardStyle.SUNSET -> CoreCommonR.string.share_card_style_sunset_desc
}
