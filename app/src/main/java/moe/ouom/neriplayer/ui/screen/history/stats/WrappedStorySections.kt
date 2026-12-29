package moe.ouom.neriplayer.ui.screen.history.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import moe.ouom.neriplayer.data.local.media.displayCoverUrl
import moe.ouom.neriplayer.data.stats.toPlaybackStatsSongItem
import moe.ouom.neriplayer.ui.theme.neriRoundedShape
import moe.ouom.neriplayer.util.media.offlineCachedImageRequest
import moe.ouom.neriplayer.R as AppR

private const val AlbumWallColumns = 3
private const val AlbumWallSizePx = 256

/**
 * 听歌总结的关键词叙事卡片：把最爱艺人、最常循环歌曲、最爱专辑串成一段叙述。
 * 数据来自已有的排行结果，不新增统计存储。
 */
@Composable
internal fun WrappedStoryCard(state: WrappedState, modifier: Modifier = Modifier) {
    val topArtist = state.artists.firstOrNull() ?: return
    val topTrack = state.tracks.firstOrNull()
    val topAlbum = state.albums.firstOrNull()
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = neriRoundedShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        )
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.size(8.dp))
                Text(
                    text = stringResource(AppR.string.wrapped_story_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            WrappedStoryRow(
                icon = Icons.Filled.Person,
                label = stringResource(AppR.string.wrapped_story_artist_label),
                title = topArtist.name,
                trailing = stringResource(AppR.string.wrapped_artist_play_count, topArtist.playCount)
            )
            topTrack?.let { track ->
                WrappedStoryRow(
                    icon = Icons.Filled.MusicNote,
                    label = stringResource(AppR.string.wrapped_story_track_label),
                    title = track.name,
                    subtitle = track.artist.trim().ifEmpty { UnknownArtistName },
                    trailing = stringResource(AppR.string.wrapped_artist_play_count, track.playCount)
                )
            }
            topAlbum?.let { album ->
                WrappedStoryRow(
                    icon = Icons.Filled.Album,
                    label = stringResource(AppR.string.wrapped_story_album_label),
                    title = album.name,
                    subtitle = album.artist,
                    trailing = stringResource(AppR.string.wrapped_album_play_count, album.playCount)
                )
            }
        }
    }
}

@Composable
private fun WrappedStoryRow(
    icon: ImageVector,
    label: String,
    title: String,
    trailing: String,
    subtitle: String? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .background(
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(12.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Text(
            text = trailing,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

/** 专辑墙：把最爱专辑排成错落的三列瀑布流封面。 */
@Composable
internal fun WrappedAlbumWallSection(
    albums: List<WrappedAlbum>,
    modifier: Modifier = Modifier
) {
    val visible = albums.take(WrappedAlbumWallLimit)
    if (visible.isEmpty()) return
    val columns = remember(visible) {
        List(AlbumWallColumns) { ArrayList<WrappedAlbum>() }.also { buckets ->
            visible.forEachIndexed { index, album -> buckets[index % AlbumWallColumns].add(album) }
        }
    }
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(AppR.string.wrapped_album_wall),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = stringResource(AppR.string.wrapped_album_wall_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp)
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            columns.forEachIndexed { columnIndex, columnAlbums ->
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    columnAlbums.forEachIndexed { rowIndex, album ->
                        val tall = (rowIndex + columnIndex) % 2 == 0
                        WrappedAlbumTile(
                            album = album,
                            coverHeight = if (tall) 132.dp else 100.dp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WrappedAlbumTile(album: WrappedAlbum, coverHeight: Dp) {
    val context = LocalContext.current
    val coverUrl = album.coverTrack.toPlaybackStatsSongItem().displayCoverUrl()
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = neriRoundedShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(coverHeight)
            ) {
                AsyncImage(
                    model = offlineCachedImageRequest(
                        context = context,
                        data = coverUrl,
                        sizePx = AlbumWallSizePx,
                        allowHardware = false
                    ),
                    contentDescription = album.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.58f))
                            )
                        )
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = stringResource(AppR.string.wrapped_album_play_count, album.playCount),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        maxLines = 1
                    )
                }
            }
            Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                Text(
                    text = album.name,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = album.artist,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
