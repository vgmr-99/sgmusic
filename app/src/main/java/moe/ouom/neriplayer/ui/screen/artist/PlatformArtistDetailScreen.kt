package moe.ouom.neriplayer.ui.screen.artist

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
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
import moe.ouom.neriplayer.platform.search.api.PlatformSearchResult
import moe.ouom.neriplayer.ui.component.common.CleanSegmentedTabs
import moe.ouom.neriplayer.ui.effect.glass.AdvancedGlassRole
import moe.ouom.neriplayer.ui.effect.glass.AdvancedGlassSurface
import moe.ouom.neriplayer.ui.haptic.HapticIconButton
import moe.ouom.neriplayer.ui.i18n.asString
import moe.ouom.neriplayer.ui.navigation.LocalMiniPlayerHeight
import moe.ouom.neriplayer.ui.screen.tab.explore.ExploreSongRowActions
import moe.ouom.neriplayer.ui.screen.tab.explore.ExploreSongRowState
import moe.ouom.neriplayer.ui.screen.tab.explore.SongRow
import moe.ouom.neriplayer.ui.screen.tab.explore.toSongItem
import moe.ouom.neriplayer.ui.theme.NeriDesign
import moe.ouom.neriplayer.ui.theme.neriRoundedShape
import moe.ouom.neriplayer.ui.viewmodel.artist.PlatformArtistDetailViewModel
import moe.ouom.neriplayer.util.media.offlineCachedImageRequest

/**
 * 平台（QQ音乐 / 酷狗 / 酷我）歌手详情页。
 *
 * 形态对齐网易云歌手页：头图 + 名字 + 歌曲 / 专辑两个 Tab + 「加载更多」。
 * 平台没有开放歌手专辑接口时只显示歌曲（酷我）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlatformArtistDetailScreen(
    sourceTag: String,
    rawId: String,
    artistName: String,
    coverUrl: String? = null,
    onBack: () -> Unit = {},
    onSongClick: (List<SongItem>, Int) -> Unit = { _, _ -> },
    onSongPlayPreservingQueue: (SongItem) -> Unit = {},
    onAlbumClick: (PlatformSearchResult) -> Unit = {},
    offlineMode: Boolean = false
) {
    val context = LocalContext.current
    val viewModel: PlatformArtistDetailViewModel = viewModel(
        key = "platform_artist_detail_view_model_${sourceTag}_$rawId",
        factory = viewModelFactory {
            initializer {
                PlatformArtistDetailViewModel(context.applicationContext as Application)
            }
        }
    )
    val ui by viewModel.uiState.collectAsState()
    var selectedTab by rememberSaveable(sourceTag, rawId) { mutableIntStateOf(0) }
    val songsListState = rememberSaveable(sourceTag, rawId, saver = LazyListState.Saver) {
        LazyListState(firstVisibleItemIndex = 0, firstVisibleItemScrollOffset = 0)
    }
    val albumsListState = rememberSaveable(sourceTag, rawId, saver = LazyListState.Saver) {
        LazyListState(firstVisibleItemIndex = 0, firstVisibleItemScrollOffset = 0)
    }
    val showAlbums = ui.supportsAlbums && selectedTab == 1
    val listState = if (showAlbums) albumsListState else songsListState
    val miniPlayerHeight = LocalMiniPlayerHeight.current

    LaunchedEffect(sourceTag, rawId, artistName) {
        viewModel.start(sourceTag, rawId, artistName)
    }

    Surface(modifier = Modifier.fillMaxSize(), color = Color.Transparent) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                title = {
                    Text(
                        text = artistName,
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
                windowInsets = WindowInsets.statusBars,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
            )

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = 4.dp,
                    bottom = 16.dp + miniPlayerHeight
                ),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                item(key = "platform_artist_header") {
                    PlatformArtistHeaderCard(
                        artistName = artistName,
                        coverUrl = coverUrl,
                        offlineMode = offlineMode
                    )
                }

                if (ui.supportsAlbums) {
                    item(key = "platform_artist_tabs") {
                        PlatformArtistWorkTabs(
                            selectedTab = selectedTab,
                            onTabSelected = { selectedTab = it }
                        )
                    }
                }

                val error = ui.error
                when {
                    ui.loading && ui.songs.isEmpty() && ui.albums.isEmpty() -> {
                        item(key = "platform_artist_loading") { PlatformArtistLoadingBlock() }
                    }

                    error != null && ui.songs.isEmpty() && ui.albums.isEmpty() -> {
                        item(key = "platform_artist_error") {
                            PlatformArtistErrorBlock(
                                message = error.asString(),
                                onRetry = viewModel::retry
                            )
                        }
                    }

                    showAlbums -> {
                        if (ui.albums.isEmpty()) {
                            item(key = "platform_artist_albums_empty") {
                                PlatformArtistEmptyBlock(
                                    text = stringResource(CoreCommonR.string.artist_albums_empty)
                                )
                            }
                        } else {
                            itemsIndexed(
                                items = ui.albums,
                                key = { _, album -> "platform_artist_album_${album.id}" }
                            ) { _, album ->
                                PlatformArtistAlbumRow(
                                    album = album,
                                    offlineMode = offlineMode,
                                    onClick = { onAlbumClick(album) }
                                )
                            }
                        }
                        if (ui.albumsHasMore) {
                            item(key = "platform_artist_albums_more") {
                                PlatformArtistLoadMoreButton(
                                    loading = ui.albumsLoadingMore,
                                    onClick = viewModel::loadMoreAlbums
                                )
                            }
                        }
                    }

                    else -> {
                        if (ui.songs.isEmpty()) {
                            item(key = "platform_artist_songs_empty") {
                                PlatformArtistEmptyBlock(
                                    text = stringResource(CoreCommonR.string.artist_songs_empty)
                                )
                            }
                        } else {
                            val songs = ui.songs.map { it.toSongItem() }
                            itemsIndexed(
                                items = ui.songs,
                                key = { _, track -> "platform_artist_song_${track.id}" }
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
                        if (ui.songsHasMore) {
                            item(key = "platform_artist_songs_more") {
                                PlatformArtistLoadMoreButton(
                                    loading = ui.songsLoadingMore,
                                    onClick = viewModel::loadMoreSongs
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlatformArtistHeaderCard(
    artistName: String,
    coverUrl: String?,
    offlineMode: Boolean
) {
    val context = LocalContext.current
    val heroHeight = 200.dp
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        shape = neriRoundedShape(28.dp)
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            if (!coverUrl.isNullOrBlank()) {
                AsyncImage(
                    model = offlineCachedImageRequest(
                        context = context,
                        data = coverUrl,
                        offlineMode = offlineMode
                    ),
                    contentDescription = artistName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(heroHeight)
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(heroHeight)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(heroHeight)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.55f)
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(20.dp)
            ) {
                Text(
                    text = artistName,
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlatformArtistWorkTabs(
    selectedTab: Int,
    onTabSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (NeriDesign.isClean) {
        CleanSegmentedTabs(
            labels = listOf(
                stringResource(CoreCommonR.string.artist_tab_songs),
                stringResource(CoreCommonR.string.artist_tab_albums)
            ),
            selectedIndex = selectedTab,
            onSelected = onTabSelected,
            modifier = modifier.fillMaxWidth().padding(vertical = 8.dp)
        )
        return
    }
    Surface(
        modifier = modifier.fillMaxWidth().padding(vertical = 8.dp),
        shape = neriRoundedShape(24.dp),
        color = Color.Transparent
    ) {
        AdvancedGlassSurface(
            role = AdvancedGlassRole.ScreenTopTab,
            modifier = Modifier.fillMaxWidth(),
            shape = neriRoundedShape(24.dp),
            fallbackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
            tintColor = MaterialTheme.colorScheme.surfaceVariant
        ) {
            PrimaryTabRow(
                selectedTabIndex = selectedTab,
                containerColor = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.primary
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { onTabSelected(0) },
                    text = { Text(stringResource(CoreCommonR.string.artist_tab_songs)) },
                    icon = { Icon(Icons.Outlined.MusicNote, contentDescription = null) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { onTabSelected(1) },
                    text = { Text(stringResource(CoreCommonR.string.artist_tab_albums)) },
                    icon = { Icon(Icons.Outlined.LibraryMusic, contentDescription = null) }
                )
            }
        }
    }
}

@Composable
private fun PlatformArtistAlbumRow(
    album: PlatformSearchResult,
    offlineMode: Boolean,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val publishTime = album.extras["publicTime"].orEmpty()
    val subtitle = listOf(album.subtitle, publishTime)
        .filter { it.isNotBlank() }
        .joinToString(" · ")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(neriRoundedShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!album.coverUrl.isNullOrBlank()) {
            AsyncImage(
                model = offlineCachedImageRequest(
                    context = context,
                    data = album.coverUrl,
                    offlineMode = offlineMode
                ),
                contentDescription = album.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(10.dp))
            )
        } else {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = album.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun PlatformArtistLoadingBlock() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp),
        contentAlignment = Alignment.Center
    ) { CircularProgressIndicator() }
}

@Composable
private fun PlatformArtistErrorBlock(message: String, onRetry: () -> Unit) {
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
private fun PlatformArtistEmptyBlock(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PlatformArtistLoadMoreButton(loading: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        FilledTonalButton(onClick = onClick, enabled = !loading) {
            if (loading) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(stringResource(CoreCommonR.string.artist_load_more))
        }
    }
}
