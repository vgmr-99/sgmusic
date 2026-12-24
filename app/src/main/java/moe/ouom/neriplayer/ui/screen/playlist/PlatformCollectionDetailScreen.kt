package moe.ouom.neriplayer.ui.screen.playlist

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import moe.ouom.neriplayer.data.playlist.favorite.FavoritePlaylistRepository
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import coil.compose.AsyncImage
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.platform.search.api.PlatformCollectionKind
import moe.ouom.neriplayer.ui.haptic.HapticIconButton
import moe.ouom.neriplayer.ui.i18n.asString
import moe.ouom.neriplayer.ui.navigation.LocalMiniPlayerHeight
import moe.ouom.neriplayer.ui.screen.tab.explore.ExploreSongRowActions
import moe.ouom.neriplayer.ui.screen.tab.explore.ExploreSongRowState
import moe.ouom.neriplayer.ui.screen.tab.explore.SongRow
import moe.ouom.neriplayer.ui.screen.tab.explore.openPlatformWebPage
import moe.ouom.neriplayer.ui.screen.tab.explore.toSongItem
import moe.ouom.neriplayer.ui.theme.neriRoundedShape
import moe.ouom.neriplayer.ui.viewmodel.playlist.PlatformCollectionDetailViewModel
import moe.ouom.neriplayer.util.media.offlineCachedImageRequest

/**
 * 平台（QQ音乐 / 酷狗 / 酷我）歌单 / 专辑详情页。
 *
 * 形态对齐网易云歌单 / 专辑页：封面 + 标题 + 曲目列表。
 * 平台没有按 id 取曲目的接口时（酷我专辑）会退回「标题 + 歌手」站内搜索，
 * 这时页面会明确标注结果不一定属于该专辑。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlatformCollectionDetailScreen(
    sourceTag: String,
    kind: PlatformCollectionKind,
    rawId: String,
    title: String,
    subtitle: String = "",
    coverUrl: String? = null,
    webUrl: String? = null,
    onBack: () -> Unit = {},
    onSongClick: (List<SongItem>, Int) -> Unit = { _, _ -> },
    onSongPlayPreservingQueue: (SongItem) -> Unit = {},
    offlineMode: Boolean = false
) {
    val context = LocalContext.current
    val viewModel: PlatformCollectionDetailViewModel = viewModel(
        key = "platform_collection_detail_view_model_${sourceTag}_${kind.name}_$rawId",
        factory = viewModelFactory {
            initializer {
                PlatformCollectionDetailViewModel(context.applicationContext as Application)
            }
        }
    )
    val ui by viewModel.uiState.collectAsState()
    val miniPlayerHeight = LocalMiniPlayerHeight.current
    val scope = rememberCoroutineScope()
    val favoriteRepo = remember(context) { FavoritePlaylistRepository.getInstance(context) }
    val favorites by favoriteRepo.favorites.collectAsStateWithLifecycle()
    val favoriteId = remember(sourceTag, kind, rawId) {
        platformCollectionFavoriteId(sourceTag, kind == PlatformCollectionKind.ALBUM, rawId)
    }
    val favoriteSource = remember(sourceTag, kind) {
        platformCollectionFavoriteSource(sourceTag, kind == PlatformCollectionKind.ALBUM)
    }
    val isFavorite = remember(favorites, favoriteId, favoriteSource) {
        favoriteRepo.isFavorite(favoriteId, favoriteSource)
    }
    // 收藏后曲目加载完成，同步刷新已保存的曲目，保证媒体库里点开能直接播放
    LaunchedEffect(isFavorite, ui.tracks, title, coverUrl, subtitle) {
        if (!isFavorite || ui.tracks.isEmpty()) return@LaunchedEffect
        favoriteRepo.updateFavoriteMeta(
            id = favoriteId,
            name = title,
            coverUrl = coverUrl,
            trackCount = ui.tracks.size,
            source = favoriteSource,
            playlistId = rawId,
            subtitle = subtitle.takeIf { it.isNotBlank() },
            songs = ui.tracks.map { it.toSongItem() }
        )
    }

    LaunchedEffect(sourceTag, kind, rawId, title, subtitle) {
        viewModel.start(
            sourceTag = sourceTag,
            kind = kind,
            rawId = rawId,
            title = title,
            artist = subtitle
        )
    }

    Surface(modifier = Modifier.fillMaxSize(), color = Color.Transparent) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                title = {
                    Text(
                        text = title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    HapticIconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(CoreCommonR.string.cd_back)
                        )
                    }
                },
                actions = {
                    HapticIconButton(onClick = {
                        scope.launch {
                            if (isFavorite) {
                                favoriteRepo.removeFavorite(favoriteId, favoriteSource)
                            } else {
                                favoriteRepo.addFavorite(
                                    id = favoriteId,
                                    name = title,
                                    coverUrl = coverUrl,
                                    trackCount = ui.tracks.size,
                                    source = favoriteSource,
                                    playlistId = rawId,
                                    subtitle = subtitle.takeIf { it.isNotBlank() },
                                    songs = ui.tracks.map { it.toSongItem() }
                                )
                            }
                        }
                    }) {
                        Icon(
                            imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                            contentDescription = if (isFavorite) {
                                stringResource(CoreCommonR.string.action_unfavorite)
                            } else {
                                stringResource(CoreCommonR.string.action_favorite_playlist)
                            }
                        )
                    }
                },
                windowInsets = WindowInsets.statusBars,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = 4.dp,
                    bottom = 16.dp + miniPlayerHeight
                ),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                item(key = "platform_collection_header") {
                    PlatformCollectionHeaderCard(
                        title = title,
                        subtitle = subtitle,
                        coverUrl = coverUrl,
                        offlineMode = offlineMode
                    )
                }

                if (ui.keywordFallback) {
                    item(key = "platform_collection_fallback_note") {
                        Text(
                            text = stringResource(
                                CoreCommonR.string.explore_platform_search_fallback_note
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                    }
                }

                val error = ui.error
                when {
                    ui.loading && ui.tracks.isEmpty() -> {
                        item(key = "platform_collection_loading") { PlatformCollectionLoadingBlock() }
                    }

                    error != null && ui.tracks.isEmpty() -> {
                        item(key = "platform_collection_error") {
                            PlatformCollectionErrorBlock(
                                message = error.asString(),
                                onRetry = viewModel::retry
                            )
                        }
                    }

                    ui.tracks.isEmpty() -> {
                        item(key = "platform_collection_empty") {
                            PlatformCollectionEmptyBlock(
                                message = stringResource(
                                    CoreCommonR.string.explore_platform_browse_tracks_empty
                                ),
                                webUrl = webUrl,
                                onOpenWeb = { url -> openPlatformWebPage(context, url) }
                            )
                        }
                    }

                    else -> {
                        val songs = ui.tracks.map { it.toSongItem() }
                        itemsIndexed(
                            items = ui.tracks,
                            key = { _, track -> "platform_collection_track_${track.id}" }
                        ) { index, track ->
                            val song = songs[index]
                            SongRow(
                                state = ExploreSongRowState(
                                    index = index + 1,
                                    song = song,
                                    isFavorite = false,
                                    favoriteActionEnabled = false,
                                    offlineMode = offlineMode
                                ),
                                actions = ExploreSongRowActions(
                                    onClick = { onSongClick(songs, index) },
                                    onPlayNow = { onSongPlayPreservingQueue(song) },
                                    onPlayNext = {},
                                    onAddToQueueEnd = {},
                                    onDownload = {},
                                    onToggleFavorite = {},
                                    onCopyInfo = {}
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlatformCollectionHeaderCard(
    title: String,
    subtitle: String,
    coverUrl: String?,
    offlineMode: Boolean
) {
    val context = LocalContext.current
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        shape = neriRoundedShape(24.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!coverUrl.isNullOrBlank()) {
                AsyncImage(
                    model = offlineCachedImageRequest(
                        context = context,
                        data = coverUrl,
                        offlineMode = offlineMode
                    ),
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(112.dp)
                        .clip(RoundedCornerShape(16.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(112.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                )
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun PlatformCollectionLoadingBlock() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp),
        contentAlignment = Alignment.Center
    ) { CircularProgressIndicator() }
}

@Composable
private fun PlatformCollectionErrorBlock(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error
        )
        FilledTonalButton(onClick = onRetry) {
            Text(stringResource(CoreCommonR.string.action_retry))
        }
    }
}

@Composable
private fun PlatformCollectionEmptyBlock(
    message: String,
    webUrl: String?,
    onOpenWeb: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (!webUrl.isNullOrBlank()) {
            Text(
                text = stringResource(CoreCommonR.string.explore_platform_browse_open_web),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onOpenWeb(webUrl) }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }
    }
}

/** 平台歌单/专辑收藏来源：与平台 channelId 对齐，媒体库按平台显示标签。 */
internal fun platformCollectionFavoriteSource(sourceTag: String, isAlbum: Boolean): String =
    "${sourceTag.trim().lowercase()}${if (isAlbum) "Album" else ""}"

/**
 * 平台歌单/专辑的稳定收藏 ID。平台 rawId 多数不是纯数字（QQ 歌单是数字、酷狗/汽水是长串），
 * 统一取 SHA-256 前 8 字节，避免与网易云 / B 站 / YouTube 的收藏 ID 冲突。
 */
internal fun platformCollectionFavoriteId(
    sourceTag: String,
    isAlbum: Boolean,
    rawId: String
): Long {
    val key = "${platformCollectionFavoriteSource(sourceTag, isAlbum)}:$rawId"
    val digest = java.security.MessageDigest.getInstance("SHA-256")
        .digest(key.toByteArray(Charsets.UTF_8))
        .take(8)
        .toByteArray()
    var id = 0L
    digest.forEach { byte -> id = (id shl 8) or (byte.toLong() and 0xff) }
    return if (id == 0L) 1L else id
}
