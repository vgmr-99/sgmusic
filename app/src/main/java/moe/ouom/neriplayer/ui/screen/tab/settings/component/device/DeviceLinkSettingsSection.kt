package moe.ouom.neriplayer.ui.screen.tab.settings.component.device

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.core.device.DeviceLinkManager
import moe.ouom.neriplayer.core.device.DeviceLinkProtocol
import moe.ouom.neriplayer.ui.screen.tab.settings.component.settingsItemClickable
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsOutlinedButton
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsSlider
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsSwitch
import moe.ouom.neriplayer.ui.screen.tab.settings.miuix.MiuixSettingsTextField
import moe.ouom.neriplayer.ui.screen.tab.settings.page.MiuixSettingsSectionIntro

/**
 * 设备关联 MVP：同一局域网内一台开启「可被遥控」显示配对码，
 * 另一台发现并输入配对码后遥控播放、同步播放偏好开关。
 * 只在开启期间运行，不做后台常驻。
 */
@Composable
internal fun DeviceLinkSettingsSection() {
    val context = LocalContext.current
    val state by DeviceLinkManager.state.collectAsState()
    var pairingCodeInput by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(context) { DeviceLinkManager.refreshPaired(context) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MiuixSettingsSectionIntro(
            title = stringResource(CoreCommonR.string.settings_device_link),
            description = stringResource(CoreCommonR.string.settings_device_link_desc)
        )

        ListItem(
            headlineContent = {
                Text(stringResource(CoreCommonR.string.settings_device_link_server))
            },
            supportingContent = {
                Text(
                    when {
                        state.pairingCode != null -> stringResource(
                            CoreCommonR.string.settings_device_link_pairing_code,
                            state.pairingCode.orEmpty()
                        )
                        state.serverEnabled -> stringResource(
                            CoreCommonR.string.settings_device_link_server_on
                        )
                        else -> stringResource(
                            CoreCommonR.string.settings_device_link_server_desc
                        )
                    }
                )
            },
            trailingContent = {
                MiuixSettingsSwitch(
                    checked = state.serverEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled) {
                            DeviceLinkManager.startServer(context)
                        } else {
                            DeviceLinkManager.stopServer()
                        }
                    }
                )
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
        )

        state.pairedPeerName?.let { peer ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(
                        CoreCommonR.string.settings_device_link_paired, peer
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
                MiuixSettingsOutlinedButton(
                    onClick = { DeviceLinkManager.unpair(context) }
                ) {
                    Text(stringResource(CoreCommonR.string.settings_device_link_unpair))
                }
            }
        }

        MiuixSettingsOutlinedButton(
            onClick = { DeviceLinkManager.discover(context) },
            enabled = !state.discovering
        ) {
            Text(
                stringResource(
                    if (state.discovering) {
                        CoreCommonR.string.settings_device_link_discovering
                    } else {
                        CoreCommonR.string.settings_device_link_discover
                    }
                )
            )
        }

        if (state.discovered.isNotEmpty()) {
            MiuixSettingsTextField(
                value = pairingCodeInput,
                onValueChange = { input ->
                    pairingCodeInput = input.filter { it.isDigit() }
                        .take(DeviceLinkProtocol.PAIRING_CODE_LENGTH)
                },
                modifier = Modifier.fillMaxWidth(),
                label = {
                    Text(
                        stringResource(
                            CoreCommonR.string.settings_device_link_code_hint
                        )
                    )
                },
                singleLine = true
            )
            state.discovered.forEach { device ->
                ListItem(
                    headlineContent = { Text(device.name) },
                    supportingContent = { Text(device.host) },
                    trailingContent = {
                        Text(
                            text = stringResource(
                                CoreCommonR.string.settings_device_link_connect
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    },
                    modifier = Modifier.settingsItemClickable {
                        DeviceLinkManager.connect(
                            context, device, pairingCodeInput.ifBlank { null }
                        )
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                )
            }
        }

        state.connectedName?.let { name ->
            Text(
                text = stringResource(
                    CoreCommonR.string.settings_device_link_connected, name
                ),
                style = MaterialTheme.typography.bodyMedium
            )
            state.remoteState?.let { remote ->
                Text(
                    text = listOf(remote.title, remote.artist)
                        .filter { it.isNotBlank() }.joinToString(" - ")
                        .ifBlank {
                            stringResource(
                                CoreCommonR.string.settings_device_link_no_track
                            )
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MiuixSettingsOutlinedButton(
                        onClick = {
                            DeviceLinkManager.sendCommand(
                                DeviceLinkProtocol.Command.PREVIOUS
                            )
                        }
                    ) {
                        Text(
                            stringResource(
                                CoreCommonR.string.settings_device_link_previous
                            )
                        )
                    }
                    MiuixSettingsOutlinedButton(
                        onClick = {
                            DeviceLinkManager.sendCommand(
                                DeviceLinkProtocol.Command.TOGGLE
                            )
                        }
                    ) {
                        Text(
                            stringResource(
                                if (remote.isPlaying) {
                                    CoreCommonR.string.settings_device_link_pause
                                } else {
                                    CoreCommonR.string.settings_device_link_play
                                }
                            )
                        )
                    }
                    MiuixSettingsOutlinedButton(
                        onClick = {
                            DeviceLinkManager.sendCommand(
                                DeviceLinkProtocol.Command.NEXT
                            )
                        }
                    ) {
                        Text(
                            stringResource(
                                CoreCommonR.string.settings_device_link_next
                            )
                        )
                    }
                }
                var volumeDraft by rememberSaveable(remote.volumePercent) {
                    mutableStateOf(remote.volumePercent.toFloat())
                }
                MiuixSettingsSlider(
                    value = volumeDraft,
                    onValueChange = { volumeDraft = it },
                    onValueChangeFinished = {
                        DeviceLinkManager.sendVolume(volumeDraft.toInt())
                    },
                    valueRange = 0f..100f,
                    steps = 0
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MiuixSettingsOutlinedButton(
                        onClick = {
                            DeviceLinkManager.sendCommand(
                                DeviceLinkProtocol.Command.VOLUME_DOWN
                            )
                        }
                    ) {
                        Text(
                            stringResource(
                                CoreCommonR.string.settings_device_link_volume_down
                            )
                        )
                    }
                    MiuixSettingsOutlinedButton(
                        onClick = {
                            DeviceLinkManager.sendCommand(
                                DeviceLinkProtocol.Command.VOLUME_UP
                            )
                        }
                    ) {
                        Text(
                            stringResource(
                                CoreCommonR.string.settings_device_link_volume_up
                            )
                        )
                    }
                    MiuixSettingsOutlinedButton(
                        onClick = { DeviceLinkManager.syncSettingsToPeer(context) }
                    ) {
                        Text(
                            stringResource(
                                CoreCommonR.string.settings_device_link_sync_settings
                            )
                        )
                    }
                    MiuixSettingsOutlinedButton(
                        onClick = { DeviceLinkManager.disconnectClient() }
                    ) {
                        Text(
                            stringResource(
                                CoreCommonR.string.settings_device_link_disconnect
                            )
                        )
                    }
                }
            }
        }

        state.error?.let { error ->
            Text(
                text = stringResource(
                    when (error) {
                        "bad_code" -> CoreCommonR.string.settings_device_link_error_code
                        "bad_token" -> CoreCommonR.string.settings_device_link_error_token
                        else -> CoreCommonR.string.settings_device_link_error_connect
                    }
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}
