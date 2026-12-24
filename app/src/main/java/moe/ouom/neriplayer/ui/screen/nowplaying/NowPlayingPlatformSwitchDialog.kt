package moe.ouom.neriplayer.ui.screen.nowplaying

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import moe.ouom.neriplayer.R as AppR
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.data.local.media.displayArtist
import moe.ouom.neriplayer.data.local.media.displayName
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.ui.screen.tab.explore.sourceAccentColor
import moe.ouom.neriplayer.ui.viewmodel.NOW_PLAYING_SWITCH_PLATFORMS
import moe.ouom.neriplayer.ui.viewmodel.tab.SearchSource

internal fun platformSwitchLabel(context: Context, source: SearchSource): String = when (source) {
    SearchSource.NETEASE -> context.getString(AppR.string.platform_netease_short)
    SearchSource.QQ_MUSIC -> context.getString(CoreCommonR.string.explore_search_source_qq_music)
    SearchSource.KUGOU -> context.getString(CoreCommonR.string.explore_search_source_kugou)
    SearchSource.KUWO -> context.getString(CoreCommonR.string.explore_search_source_kuwo)
    SearchSource.QISHUI -> context.getString(CoreCommonR.string.explore_search_source_qishui)
    SearchSource.MIGU -> context.getString(CoreCommonR.string.explore_search_source_migu)
    SearchSource.YOUTUBE_MUSIC -> context.getString(CoreCommonR.string.explore_tab_youtube)
    SearchSource.BILIBILI -> "Bilibili"
    SearchSource.LINK_RECOGNITION -> context.getString(CoreCommonR.string.explore_tab_links)
}

@Composable
internal fun NowPlayingPlatformSwitchDialog(
    song: SongItem,
    currentPlatform: SearchSource?,
    switchingPlatform: SearchSource?,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onSelect: (SearchSource) -> Unit
) {
    val busy = switchingPlatform != null
    val context = LocalContext.current
    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
            tonalElevation = 6.dp,
            shadowElevation = 12.dp,
            modifier = Modifier
                .width(290.dp)
                .padding(horizontal = 8.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp)) {
                Text(
                    text = stringResource(CoreCommonR.string.nowplaying_switch_platform),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${song.displayName()} - ${song.displayArtist()}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(CoreCommonR.string.nowplaying_switch_platform_desc),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                NOW_PLAYING_SWITCH_PLATFORMS.forEach { source ->
                    val isCurrent = source == currentPlatform
                    val isSwitching = source == switchingPlatform
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = !busy && !isCurrent) { onSelect(source) }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(sourceAccentColor(source))
                        )
                        Text(
                            text = platformSwitchLabel(context, source),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isCurrent) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.weight(1f)
                        )
                        if (isSwitching) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        } else if (isCurrent) {
                            Text(
                                text = stringResource(CoreCommonR.string.nowplaying_switch_platform_current),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
                switchingPlatform?.let { platform ->
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(
                            CoreCommonR.string.nowplaying_switch_platform_searching,
                            platformSwitchLabel(context, platform)
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (!errorMessage.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(CoreCommonR.string.action_cancel))
                    }
                }
            }
        }
    }
}
