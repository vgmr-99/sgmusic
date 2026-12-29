package moe.ouom.neriplayer.ui.screen.tab.settings.component.lyrics

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.data.model.settings.lyrics.LyricProviderEntry
import moe.ouom.neriplayer.data.model.settings.lyrics.LyricProviderOrder
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsDialog
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsSwitch
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsTextButton

/**
 * 歌词源顺序编辑弹窗：每行一个提供方，可上移/下移调整尝试顺序，可开关启停。
 * 每次操作立即通过 [onOrderChange] 持久化，弹窗保持打开以便连续调整。
 */
@Composable
internal fun SettingsLyricProviderOrderDialog(
    order: LyricProviderOrder,
    onOrderChange: (LyricProviderOrder) -> Unit,
    onDismissRequest: () -> Unit
) {
    MiuixSettingsDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(stringResource(CoreCommonR.string.settings_lyric_provider_order)) },
        text = {
            Column {
                Text(
                    text = stringResource(
                        CoreCommonR.string.settings_lyric_provider_order_hint
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                order.entries.forEachIndexed { index, entry ->
                    LyricProviderOrderRow(
                        entry = entry,
                        canMoveUp = index > 0,
                        canMoveDown = index < order.entries.lastIndex,
                        onMove = { delta -> onOrderChange(order.moved(entry.source, delta)) },
                        onEnabledChange = { enabled ->
                            onOrderChange(order.withEnabled(entry.source, enabled))
                        }
                    )
                }
            }
        },
        confirmButton = {
            MiuixSettingsTextButton(
                onClick = onDismissRequest,
                text = { Text(stringResource(CoreCommonR.string.action_close)) }
            )
        },
        dismissButton = {
            MiuixSettingsTextButton(
                onClick = { onOrderChange(LyricProviderOrder.DEFAULT) },
                enabled = !order.isDefault,
                text = { Text(stringResource(CoreCommonR.string.action_reset)) }
            )
        }
    )
}

@Composable
private fun LyricProviderOrderRow(
    entry: LyricProviderEntry,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMove: (Int) -> Unit,
    onEnabledChange: (Boolean) -> Unit
) {
    val label = stringResource(lyricSourcePreferenceLabel(entry.source))
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (entry.enabled) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = { onMove(-1) }, enabled = canMoveUp) {
            Icon(
                imageVector = Icons.Filled.KeyboardArrowUp,
                contentDescription = stringResource(
                    CoreCommonR.string.settings_lyric_provider_move_up,
                    label
                )
            )
        }
        IconButton(onClick = { onMove(1) }, enabled = canMoveDown) {
            Icon(
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = stringResource(
                    CoreCommonR.string.settings_lyric_provider_move_down,
                    label
                )
            )
        }
        Spacer(Modifier.width(4.dp))
        MiuixSettingsSwitch(
            checked = entry.enabled,
            onCheckedChange = onEnabledChange
        )
    }
}
