package moe.ouom.neriplayer.ui.screen.tab.library

/*
 * NeriPlayer - A unified Android player for streaming music and videos from multiple online platforms.
 * Copyright (C) 2025-2025 NeriPlayer developers
 * https://github.com/cwuom/NeriPlayer
 *
 * This software is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 3 of the License, or
 * (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this software.
 * If not, see <https://www.gnu.org/licenses/>.
 *
 * File: moe.ouom.neriplayer.ui.screen.tab.library/LibraryScreen
 * Created: 2025/8/8
 */

import androidx.compose.runtime.CompositionLocalProvider
import moe.ouom.neriplayer.ui.theme.neriRoundedShape
import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PlaylistAdd
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarState
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.platform.youtube.config.YouTubeFeatureGate
import moe.ouom.neriplayer.data.model.stats.PlaybackStatsPeriod
import moe.ouom.neriplayer.data.stats.PlaybackStatsHotPlaylistPreview
import moe.ouom.neriplayer.data.stats.PlaybackStatsRepository
import moe.ouom.neriplayer.data.stats.hotPlaybackStatsQuery
import moe.ouom.neriplayer.ui.screen.history.stats.StatsQueryDay
import moe.ouom.neriplayer.ui.screen.history.stats.rememberStatsQueryDay
import moe.ouom.neriplayer.data.model.playlist.LocalArtistSummary
import moe.ouom.neriplayer.data.model.playlist.LocalPlaylist
import moe.ouom.neriplayer.data.local.playlist.LocalPlaylistRepository
import moe.ouom.neriplayer.ui.component.playlist.showPlaylistDeleteResultGlobally
import moe.ouom.neriplayer.ui.util.shouldAllowCollapsingTopAppBar
import moe.ouom.neriplayer.data.model.NeteaseArtistSummary
import moe.ouom.neriplayer.data.model.BiliUploaderSummary
import moe.ouom.neriplayer.data.model.youtube.music.YouTubeMusicCreatorSummary
import moe.ouom.neriplayer.ui.viewmodel.tab.AlbumSummary
import moe.ouom.neriplayer.ui.viewmodel.tab.BiliPlaylist
import moe.ouom.neriplayer.ui.viewmodel.tab.LibraryViewModel
import moe.ouom.neriplayer.ui.viewmodel.tab.PlaylistSummary
import moe.ouom.neriplayer.ui.viewmodel.tab.PlaylistLinkImporter
import moe.ouom.neriplayer.ui.viewmodel.tab.YouTubeMusicPlaylist
import moe.ouom.neriplayer.ui.haptic.HapticIconButton
import moe.ouom.neriplayer.ui.util.currentWindowWidthDp
import moe.ouom.neriplayer.R as AppR

enum class LibraryTab(val labelResId: Int) {
    LOCAL(CoreCommonR.string.library_tab_local),
    FAVORITE(CoreCommonR.string.library_tab_favorite),
    YTMUSIC(CoreCommonR.string.library_tab_youtube_music),
    NETEASE(CoreCommonR.string.library_tab_netease),
    NETEASEALBUM(CoreCommonR.string.library_tab_netease_album),
    BILI(CoreCommonR.string.library_tab_bilibili),
    QQMUSIC(CoreCommonR.string.library_tab_qqmusic),
    KUGOU(CoreCommonR.string.library_tab_kugou),
    QISHUI(CoreCommonR.string.library_tab_qishui)
}

internal const val NETEASE_CATEGORY_PLAYLIST = 0
internal const val NETEASE_CATEGORY_ALBUM = 1
internal const val FAVORITE_CATEGORY_PLAYLIST = 0
internal const val FAVORITE_CATEGORY_ARTIST = 1
internal const val FAVORITE_CATEGORY_HOT = 2
internal const val LOCAL_CATEGORY_PLAYLIST = 0
internal const val LOCAL_CATEGORY_ARTIST = 1
internal const val LIBRARY_UI_PREFS = "library_ui_preferences"
internal const val KEY_LOCAL_ARTIST_SORT_MODE = "local_artist_sort_mode"
internal const val KEY_SELECTED_PLATFORM = "library_selected_platform"
internal val LibraryPrimaryTabShape = RoundedCornerShape(20.dp)
internal val LibrarySearchFieldShape = RoundedCornerShape(16.dp)

internal val HotPlaylistPeriods = listOf(
    PlaybackStatsPeriod.WEEK,
    PlaybackStatsPeriod.MONTH
)

internal fun hotPlaylistTitleResId(period: PlaybackStatsPeriod): Int = when (period) {
    PlaybackStatsPeriod.MONTH -> CoreCommonR.string.library_hot_playlist_month
    else -> CoreCommonR.string.library_hot_playlist_week
}

internal enum class LocalArtistSortMode {
    SONG_COUNT,
    RECENT_ADDED,
    NAME
}

internal fun resolveLocalArtistSortMode(storageValue: String?): LocalArtistSortMode {
    return LocalArtistSortMode.entries.firstOrNull { it.name == storageValue }
        ?: LocalArtistSortMode.SONG_COUNT
}

internal fun localArtistSortModeStorageValue(sortMode: LocalArtistSortMode): String {
    return sortMode.name
}

internal fun readLocalArtistSortMode(context: Context): LocalArtistSortMode {
    val prefs = context.getSharedPreferences(LIBRARY_UI_PREFS, Context.MODE_PRIVATE)
    return resolveLocalArtistSortMode(prefs.getString(KEY_LOCAL_ARTIST_SORT_MODE, null))
}

internal fun persistLocalArtistSortMode(context: Context, sortMode: LocalArtistSortMode) {
    context.getSharedPreferences(LIBRARY_UI_PREFS, Context.MODE_PRIVATE)
        .edit {
            putString(KEY_LOCAL_ARTIST_SORT_MODE, localArtistSortModeStorageValue(sortMode))
        }
}

@Composable
internal fun rememberHotPlaylists(
    retry: Int = 0,
    queryDay: StatsQueryDay = rememberStatsQueryDay().value,
    repository: PlaybackStatsRepository? = null
): Result<List<PlaybackStatsHotPlaylistPreview>>? {
    val hotPlaylists by produceState<Result<List<PlaybackStatsHotPlaylistPreview>>?>(
        initialValue = null, key1 = retry, key2 = queryDay.key, key3 = repository
    ) {
        value = null
        val statsRepository = repository ?: withContext(Dispatchers.IO) { AppContainer.playbackStatsRepo }
        statsRepository.revisionFlow.catch { error ->
            if (error is CancellationException) throw error
            value = Result.failure(error)
        }.collectLatest {
            value = try {
                Result.success(HotPlaylistPeriods.map { period ->
                    val query = hotPlaybackStatsQuery(period, queryDay.nowMillis)
                    PlaybackStatsHotPlaylistPreview(period, statsRepository.readPage(query, pageSize = 4).tracks, statsRepository.readSummary(query))
                })
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                Result.failure(error)
            }
        }
    }
    return hotPlaylists
}

internal val LIBRARY_FIXED_TABS: List<LibraryTab> = listOf(
    LibraryTab.LOCAL,
    LibraryTab.FAVORITE
)

internal fun libraryFixedTabs(): List<LibraryTab> = LIBRARY_FIXED_TABS

internal fun libraryPlatformTabs(
    isInternational: Boolean,
    youtubeEnabled: Boolean = true
): List<LibraryTab> {
    val ordered = if (isInternational) {
        listOf(
            LibraryTab.YTMUSIC,
            LibraryTab.NETEASE,
            LibraryTab.QQMUSIC,
            LibraryTab.KUGOU,
            LibraryTab.QISHUI,
            LibraryTab.BILI
        )
    } else {
        listOf(
            LibraryTab.NETEASE,
            LibraryTab.QQMUSIC,
            LibraryTab.KUGOU,
            LibraryTab.QISHUI,
            LibraryTab.BILI,
            LibraryTab.YTMUSIC
        )
    }
    return if (youtubeEnabled) ordered else ordered - LibraryTab.YTMUSIC
}

internal fun LibraryTab.asVisibleLibraryTab(): LibraryTab {
    return if (this == LibraryTab.NETEASEALBUM) LibraryTab.NETEASE else this
}

internal fun LibraryTab.isPlatformTab(): Boolean =
    asVisibleLibraryTab() !in LIBRARY_FIXED_TABS

internal fun resolveSelectedPlatform(
    storedValue: String?,
    available: List<LibraryTab>,
    preferred: LibraryTab? = null
): LibraryTab {
    preferred?.asVisibleLibraryTab()?.let { tab ->
        if (tab in available) return tab
    }
    storedValue?.let { name ->
        available.firstOrNull { it.name == name }?.let { return it }
    }
    return available.firstOrNull() ?: LibraryTab.NETEASE
}

internal fun readSelectedPlatformName(context: Context): String? =
    context.getSharedPreferences(LIBRARY_UI_PREFS, Context.MODE_PRIVATE)
        .getString(KEY_SELECTED_PLATFORM, null)

internal fun persistSelectedPlatform(context: Context, tab: LibraryTab) {
    context.getSharedPreferences(LIBRARY_UI_PREFS, Context.MODE_PRIVATE)
        .edit { putString(KEY_SELECTED_PLATFORM, tab.name) }
}

internal fun LibraryTab?.isRefreshable(): Boolean {
    return when (this?.asVisibleLibraryTab()) {
        LibraryTab.BILI,
        LibraryTab.YTMUSIC,
        LibraryTab.NETEASE -> true
        else -> false
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    initialTab: LibraryTab = LibraryTab.LOCAL,
    onTabChange: (LibraryTab) -> Unit = {},
    localListState: LazyListState,
    favoriteListState: LazyListState,
    neteaseAlbumState: LazyListState,
    neteaseListState: LazyListState,
    youtubeMusicListState: LazyListState,
    biliListState: LazyListState,
    qqMusicListState: LazyListState,
    kugouMusicListState: LazyListState,
    qishuiMusicListState: LazyListState,
    topAppBarState: TopAppBarState,
    onLocalPlaylistClick: (LocalPlaylist) -> Unit = {},
    onLocalArtistClick: (LocalArtistSummary) -> Unit = {},
    onHotPlaylistClick: (PlaybackStatsPeriod) -> Unit = {},
    onNeteasePlaylistClick: (PlaylistSummary) -> Unit = {},
    onNeteaseAlbumClick: (AlbumSummary) -> Unit = {},
    onNeteaseArtistClick: (NeteaseArtistSummary) -> Unit = {},
    onBiliUploaderClick: (BiliUploaderSummary) -> Unit = {},
    onYouTubeMusicCreatorClick: (YouTubeMusicCreatorSummary) -> Unit = {},
    onYouTubeMusicPlaylistClick: (YouTubeMusicPlaylist) -> Unit = {},
    onBiliPlaylistClick: (BiliPlaylist) -> Unit = {},
    onQQMusicPlaylistClick: (playlistId: String, playlistName: String) -> Unit = { _, _ -> },
    onOpenRecent: () -> Unit = {},
    onOpenStats: () -> Unit = {},
    onOpenWrapped: () -> Unit = {},
    offlineMode: Boolean = false
) {
    val vm: LibraryViewModel = viewModel()
    val ui by vm.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val defaultPlaylistName = stringResource(CoreCommonR.string.library_create_playlist_default)
    val localPlaylistRepo = remember(context) {
        LocalPlaylistRepository.getInstance(context)
    }
    val isInternational by AppContainer.settingsRepo.internationalizationEnabledFlow
        .collectAsStateWithLifecycle(initialValue = false)
    val youtubeEnabled by AppContainer.settingsRepo.youtubeEnabledFlow
        .collectAsStateWithLifecycle(initialValue = YouTubeFeatureGate.isEnabled())
    val fixedTabs = remember { libraryFixedTabs() }
    val platformTabs = remember(isInternational, youtubeEnabled) {
        libraryPlatformTabs(isInternational, youtubeEnabled)
    }
    val platformPageIndex = fixedTabs.size
    var selectedPlatform by rememberSaveable {
        mutableStateOf(
            resolveSelectedPlatform(
                storedValue = readSelectedPlatformName(context),
                available = platformTabs,
                preferred = initialTab.takeIf { it.isPlatformTab() }
            )
        )
    }
    val initialPage = remember(initialTab, fixedTabs) {
        val target = initialTab.asVisibleLibraryTab()
        if (target in fixedTabs) fixedTabs.indexOf(target) else platformPageIndex
    }

    val pagerState = rememberPagerState(
        initialPage = initialPage,
        pageCount = { fixedTabs.size + 1 }
    )
    val currentSource: LibraryTab? = if (pagerState.currentPage == platformPageIndex) {
        selectedPlatform
    } else {
        fixedTabs.getOrNull(pagerState.currentPage)
    }

    LaunchedEffect(platformTabs) {
        if (selectedPlatform !in platformTabs) {
            selectedPlatform = resolveSelectedPlatform(
                storedValue = selectedPlatform.name,
                available = platformTabs
            )
        }
    }
    LaunchedEffect(selectedPlatform) {
        persistSelectedPlatform(context, selectedPlatform)
    }
    var selectedNeteaseCategory by rememberSaveable {
        mutableIntStateOf(NETEASE_CATEGORY_PLAYLIST)
    }
    val pullGate = remember { LibraryPullGate() }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
        state = topAppBarState,
        // follow the finger and stay put; a release snap reads as an unwanted bounce
        snapAnimationSpec = null,
        canScroll = {
            // an active pull owns the upward drag so it can be pushed back and cancelled
            if (pullGate.pulling) return@exitUntilCollapsedScrollBehavior false
            when (currentSource) {
                LibraryTab.LOCAL -> shouldAllowCollapsingTopAppBar(
                    localListState.canScrollForward,
                    localListState.canScrollBackward,
                    topAppBarState.collapsedFraction
                )
                LibraryTab.FAVORITE -> shouldAllowCollapsingTopAppBar(
                    favoriteListState.canScrollForward,
                    favoriteListState.canScrollBackward,
                    topAppBarState.collapsedFraction
                )
                LibraryTab.NETEASE,
                LibraryTab.NETEASEALBUM -> {
                    val activeListState = if (
                        selectedNeteaseCategory == NETEASE_CATEGORY_ALBUM
                    ) {
                        neteaseAlbumState
                    } else {
                        neteaseListState
                    }
                    shouldAllowCollapsingTopAppBar(
                        activeListState.canScrollForward,
                        activeListState.canScrollBackward,
                        topAppBarState.collapsedFraction
                    )
                }
                LibraryTab.YTMUSIC -> shouldAllowCollapsingTopAppBar(
                    youtubeMusicListState.canScrollForward,
                    youtubeMusicListState.canScrollBackward,
                    topAppBarState.collapsedFraction
                )
                LibraryTab.BILI -> shouldAllowCollapsingTopAppBar(
                    biliListState.canScrollForward,
                    biliListState.canScrollBackward,
                    topAppBarState.collapsedFraction
                )
                LibraryTab.QQMUSIC -> shouldAllowCollapsingTopAppBar(
                    qqMusicListState.canScrollForward,
                    qqMusicListState.canScrollBackward,
                    topAppBarState.collapsedFraction
                )
                LibraryTab.KUGOU -> shouldAllowCollapsingTopAppBar(
                    kugouMusicListState.canScrollForward,
                    kugouMusicListState.canScrollBackward,
                    topAppBarState.collapsedFraction
                )
                LibraryTab.QISHUI -> shouldAllowCollapsingTopAppBar(
                    qishuiMusicListState.canScrollForward,
                    qishuiMusicListState.canScrollBackward,
                    topAppBarState.collapsedFraction
                )
                null -> shouldAllowCollapsingTopAppBar(
                    canScrollForward = false,
                    canScrollBackward = false,
                    collapsedFraction = topAppBarState.collapsedFraction
                )
            }
        }
    )
    val scope = rememberCoroutineScope()
    var showPlaylistImport by rememberSaveable { mutableStateOf(false) }
    val importer = remember(context) { PlaylistLinkImporter(context.applicationContext as android.app.Application) }
    val windowWidthDp = currentWindowWidthDp()
    val isTabletLayout = windowWidthDp >= 720.dp
    val pageHorizontalPadding = if (isTabletLayout) 28.dp else 0.dp

    LaunchedEffect(initialTab, platformTabs, fixedTabs) {
        val target = initialTab.asVisibleLibraryTab()
        val targetPage = when {
            target in fixedTabs -> fixedTabs.indexOf(target)
            target in platformTabs -> {
                if (selectedPlatform != target) selectedPlatform = target
                platformPageIndex
            }
            else -> 0
        }
        if (pagerState.currentPage != targetPage) {
            pagerState.scrollToPage(targetPage)
        }
    }

    LaunchedEffect(pagerState.currentPage, selectedPlatform, fixedTabs, platformTabs, initialTab) {
        val currentTab = if (pagerState.currentPage == platformPageIndex) {
            selectedPlatform
        } else {
            fixedTabs.getOrNull(pagerState.currentPage) ?: return@LaunchedEffect
        }
        if (currentTab != initialTab) {
            onTabChange(currentTab)
        }
    }

    CompositionLocalProvider(LocalLibraryPullGate provides pullGate) {
    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        TopAppBar(
            title = { Text(stringResource(CoreCommonR.string.library_title)) },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                scrolledContainerColor = Color.Transparent
            ),
            actions = {
                HapticIconButton(onClick = { showPlaylistImport = true }) {
                    Icon(
                        Icons.Outlined.PlaylistAdd,
                        contentDescription = stringResource(CoreCommonR.string.link_playlist_import_title)
                    )
                }
                HapticIconButton(onClick = onOpenStats) {
                    Icon(
                        Icons.Filled.BarChart,
                        contentDescription = stringResource(AppR.string.stats_title)
                    )
                }
                HapticIconButton(onClick = onOpenWrapped) {
                    Icon(
                        Icons.Filled.AutoAwesome,
                        contentDescription = stringResource(AppR.string.wrapped_title)
                    )
                }
                HapticIconButton(onClick = onOpenRecent) {
                    Icon(
                        Icons.Outlined.History,
                        contentDescription = stringResource(CoreCommonR.string.library_recent_played)
                    )
                }
            }
        )

        Card(
            shape = neriRoundedShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0f)
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            modifier = Modifier
                .padding(horizontal = pageHorizontalPadding, vertical = 12.dp)
                .widthIn(max = 1180.dp)
                .fillMaxWidth()
                .weight(1f)
        ) {
            Column(Modifier.fillMaxSize()) {
                val platformActive = pagerState.currentPage == platformPageIndex
                LibraryMainTabs(
                    fixedTabs = fixedTabs,
                    platformTabs = platformTabs,
                    selectedPlatform = selectedPlatform,
                    platformActive = platformActive,
                    fixedSelectedIndex = if (platformActive) -1 else pagerState.currentPage,
                    onFixedSelected = { index ->
                        scope.launch {
                            pagerState.animateScrollToPage(index)
                        }
                    },
                    onPlatformSelected = { tab ->
                        selectedPlatform = tab
                        scope.launch {
                            pagerState.animateScrollToPage(platformPageIndex)
                        }
                    }
                )

                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    pageSpacing = 0.dp
                ) { page ->
                    val pageTab = if (page == platformPageIndex) {
                        selectedPlatform
                    } else {
                        fixedTabs.getOrNull(page)
                    }
                    when (pageTab) {
                        LibraryTab.LOCAL -> LocalPlaylistList(
                            playlists = ui.localPlaylists,
                            listState = localListState,
                            onCreate = { name ->
                                val finalName = name.trim().ifBlank { defaultPlaylistName }
                                vm.createLocalPlaylist(finalName)
                            },
                            onClick = onLocalPlaylistClick,
                            onArtistClick = onLocalArtistClick,
                            onRename = { playlistId, newName ->
                                vm.renameLocalPlaylist(playlistId, newName)
                            },
                            onDelete = { playlistIds ->
                                vm.deleteLocalPlaylists(playlistIds) { result ->
                                    showPlaylistDeleteResultGlobally(
                                        context = context,
                                        repository = localPlaylistRepo,
                                        result = result
                                    )
                                }
                            },
                            onReorder = { order ->
                                vm.reorderLocalPlaylists(order)
                            },
                            offlineMode = offlineMode
                        )

                        LibraryTab.FAVORITE -> FavoritePlaylistList(
                            listState = favoriteListState,
                            onHotPlaylistClick = onHotPlaylistClick,
                            onNeteasePlaylistClick = onNeteasePlaylistClick,
                            onNeteaseAlbumClick = onNeteaseAlbumClick,
                            onNeteaseArtistClick = onNeteaseArtistClick,
                            onBiliPlaylistClick = onBiliPlaylistClick,
                            onYouTubeMusicPlaylistClick = onYouTubeMusicPlaylistClick,
                            onYouTubeMusicCreatorClick = onYouTubeMusicCreatorClick,
                            onBiliUploaderClick = onBiliUploaderClick,
                            offlineMode = offlineMode
                        )

                        LibraryTab.NETEASE,
                        LibraryTab.NETEASEALBUM -> LibraryPullToRefresh(
                            refreshing = ui.neteaseRefreshing,
                            enabled = !offlineMode && topAppBarState.collapsedFraction <= 0.01f,
                            onRefresh = vm::refreshNeteaseLibrary
                        ) { NeteaseLibraryList(
                            playlists = ui.neteasePlaylists,
                            albums = ui.neteaseAlbums,
                            playlistListState = neteaseListState,
                            albumListState = neteaseAlbumState,
                            selectedCategory = selectedNeteaseCategory,
                            onCategoryChange = { selectedNeteaseCategory = it },
                            onPlaylistClick = onNeteasePlaylistClick,
                            onAlbumClick = onNeteaseAlbumClick,
                            offlineMode = offlineMode
                        ) }

                        LibraryTab.YTMUSIC -> LibraryPullToRefresh(
                            refreshing = ui.youtubeMusicRefreshing,
                            enabled = !offlineMode && topAppBarState.collapsedFraction <= 0.01f,
                            onRefresh = vm::refreshYouTubeMusicPlaylists
                        ) { YouTubeMusicPlaylistList(
                            playlists = ui.youtubeMusicPlaylists,
                            error = ui.youtubeMusicError,
                            listState = youtubeMusicListState,
                            onClick = onYouTubeMusicPlaylistClick,
                            onRetry = { vm.refreshYouTubeMusicPlaylists() },
                            offlineMode = offlineMode
                        ) }

                        LibraryTab.BILI -> LibraryPullToRefresh(
                            refreshing = ui.biliRefreshing,
                            enabled = !offlineMode && topAppBarState.collapsedFraction <= 0.01f,
                            onRefresh = vm::refreshBilibili
                        ) { BiliPlaylistList(
                            playlists = ui.biliPlaylists,
                            error = ui.biliError,
                            listState = biliListState,
                            onClick = onBiliPlaylistClick,
                            offlineMode = offlineMode
                        ) }

                        LibraryTab.QQMUSIC -> QqMusicPlaylistList(
                            listState = qqMusicListState,
                            platform = LibraryTab.QQMUSIC,
                            onPlaylistClick = onQQMusicPlaylistClick
                        )

                        LibraryTab.KUGOU -> QqMusicPlaylistList(
                            listState = kugouMusicListState,
                            platform = LibraryTab.KUGOU,
                            onPlaylistClick = onQQMusicPlaylistClick
                        )

                        LibraryTab.QISHUI -> QqMusicPlaylistList(
                            listState = qishuiMusicListState,
                            platform = LibraryTab.QISHUI,
                            onPlaylistClick = onQQMusicPlaylistClick
                        )

                        null -> Unit
                    }
                }
            }
        }
    }

    if (showPlaylistImport) {
        PlaylistImportDialog(
            onDismiss = { showPlaylistImport = false },
            onImport = { input ->
                when (val parsed = importer.import(input)) {
                    is PlaylistLinkImporter.ImportResult.Success -> {
                        val playlist = parsed.playlist
                        localPlaylistRepo.createPlaylistWithSongs(playlist.name, playlist.songs)
                        playlist.songs.size
                    }
                    is PlaylistLinkImporter.ImportResult.Failure -> error(parsed.message)
                }
            },
            onImported = { count ->
                showPlaylistImport = false
                // 导入后切到本地→歌单分类，让用户立刻看到结果
                scope.launch { pagerState.animateScrollToPage(fixedTabs.indexOf(LibraryTab.LOCAL)) }
                android.widget.Toast.makeText(
                    context,
                    context.getString(CoreCommonR.string.link_playlist_import_success, count),
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
        )
    }
    }
}
