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
 * File: moe.ouom.neriplayer.ui.screen.tab.library/LibraryScreenFavoriteContent
 * Created: 2025/8/8
 */

import androidx.compose.ui.graphics.Shape
import moe.ouom.neriplayer.ui.theme.neriRoundedShape
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Favorite
import moe.ouom.neriplayer.ui.component.overlay.DensityScaledAlertDialog as AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.data.playlist.favorite.FAVORITE_SOURCE_NETEASE_ARTIST
import moe.ouom.neriplayer.data.playlist.favorite.FAVORITE_SOURCE_BILI_ARTIST
import moe.ouom.neriplayer.data.playlist.favorite.FAVORITE_SOURCE_YOUTUBE_ARTIST
import moe.ouom.neriplayer.data.playlist.favorite.isArtistFavoriteSource
import moe.ouom.neriplayer.data.model.playlist.FavoritePlaylist
import moe.ouom.neriplayer.data.playlist.favorite.FavoritePlaylistRepository
import moe.ouom.neriplayer.ui.viewmodel.tab.toBiliPlaylist
import moe.ouom.neriplayer.ui.navigation.LocalMiniPlayerHeight
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.NeteaseArtistSummary
import moe.ouom.neriplayer.data.model.BiliUploaderSummary
import moe.ouom.neriplayer.data.model.youtube.music.YouTubeMusicCreatorSummary
import moe.ouom.neriplayer.ui.viewmodel.tab.AlbumSummary
import moe.ouom.neriplayer.ui.viewmodel.tab.BiliPlaylist
import moe.ouom.neriplayer.ui.viewmodel.tab.PlaylistSummary
import moe.ouom.neriplayer.ui.viewmodel.tab.YouTubeMusicPlaylist
import moe.ouom.neriplayer.ui.haptic.HapticIconButton
import moe.ouom.neriplayer.ui.haptic.HapticTextButton
import moe.ouom.neriplayer.util.media.offlineCachedImageRequest
import org.burnoutcrew.reorderable.ItemPosition
import org.burnoutcrew.reorderable.ReorderableItem
import org.burnoutcrew.reorderable.detectReorder
import org.burnoutcrew.reorderable.rememberReorderableLazyListState
import org.burnoutcrew.reorderable.reorderable
import moe.ouom.neriplayer.R as AppR
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.text.style.TextOverflow
import moe.ouom.neriplayer.core.di.AppContainer

/**
 * 收藏歌单里可直接打开账号歌单详情页的渠道（与账号歌单详情页支持范围一致）。
 * 其他来源（如酷我平台收藏、专辑收藏）继续走“直接播放收藏曲目”的兜底。
 */
private val AccountPlaylistFavoriteChannels = setOf("qq", "kugou", "qishui", "qs")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun FavoritePlaylistList(
    listState: LazyListState,
    onNeteasePlaylistClick: (PlaylistSummary) -> Unit,
    onNeteaseAlbumClick: (AlbumSummary) -> Unit,
    onNeteaseArtistClick: (NeteaseArtistSummary) -> Unit,
    onBiliPlaylistClick: (BiliPlaylist) -> Unit,
    onYouTubeMusicPlaylistClick: (YouTubeMusicPlaylist) -> Unit,
    onBiliUploaderClick: (BiliUploaderSummary) -> Unit,
    onYouTubeMusicCreatorClick: (YouTubeMusicCreatorSummary) -> Unit,
    onPlayFavoriteSongs: (List<SongItem>, String) -> Unit = { _, _ -> },
    onAccountPlaylistClick: (rawId: String, playlistName: String) -> Unit = { _, _ -> },
    offlineMode: Boolean
) {
    val context = LocalContext.current
    val favoriteRepo = remember(context) { FavoritePlaylistRepository.getInstance(context) }
    val favorites by favoriteRepo.favorites.collectAsStateWithLifecycle()
    val miniPlayerHeight = LocalMiniPlayerHeight.current
    val scope = rememberCoroutineScope()
    var sortMode by rememberSaveable { mutableStateOf(false) }
    var selectedFavoriteCategory by rememberSaveable {
        mutableIntStateOf(FAVORITE_CATEGORY_PLAYLIST)
    }
    val activeFavoriteCategory =
        if (selectedFavoriteCategory == FAVORITE_CATEGORY_ARTIST) {
            FAVORITE_CATEGORY_ARTIST
        } else {
            FAVORITE_CATEGORY_PLAYLIST
        }
    var favoriteSearchQuery by rememberSaveable { mutableStateOf("") }
    var selectedKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showDeleteSelectedConfirm by rememberSaveable { mutableStateOf(false) }
    val reorderableFavorites = remember { mutableStateListOf<FavoritePlaylist>() }
    val playlistFavorites = remember(favorites) {
        favorites.filterNot { isArtistFavoriteSource(it.source) }
    }
    val artistFavorites = remember(favorites) {
        favorites.filter { isArtistFavoriteSource(it.source) }
    }
    val visibleFavorites = remember(playlistFavorites, artistFavorites, activeFavoriteCategory) {
        when (activeFavoriteCategory) {
            FAVORITE_CATEGORY_ARTIST -> artistFavorites
            else -> playlistFavorites
        }
    }

    fun favoriteKey(favorite: FavoritePlaylist): String {
        return "${favorite.source}:${favorite.id}"
    }

    fun exitEditMode() {
        sortMode = false
        selectedKeys = emptySet()
        showDeleteSelectedConfirm = false
    }

    fun toggleSelection(key: String) {
        selectedKeys = if (selectedKeys.contains(key)) {
            selectedKeys - key
        } else {
            selectedKeys + key
        }
    }

    BackHandler(enabled = sortMode) { exitEditMode() }

    LaunchedEffect(visibleFavorites) {
        reorderableFavorites.clear()
        reorderableFavorites.addAll(visibleFavorites)
        val validKeys = visibleFavorites.map(::favoriteKey).toSet()
        selectedKeys = selectedKeys.intersect(validKeys)
        if (sortMode && visibleFavorites.isEmpty()) {
            exitEditMode()
        }
    }

    LaunchedEffect(sortMode, visibleFavorites) {
        if (sortMode && visibleFavorites.isNotEmpty()) {
            listState.scrollToItem(0)
        }
    }

    val reorderState = rememberReorderableLazyListState(
        listState = listState,
        onMove = { from: ItemPosition, to: ItemPosition ->
            if (!sortMode) return@rememberReorderableLazyListState
            val fromKey = from.key as? String ?: return@rememberReorderableLazyListState
            val toKey = to.key as? String ?: return@rememberReorderableLazyListState
            val fromIndex = reorderableFavorites.indexOfFirst { favoriteKey(it) == fromKey }
            val toIndex = reorderableFavorites.indexOfFirst { favoriteKey(it) == toKey }
            if (fromIndex != -1 && toIndex != -1 && fromIndex != toIndex) {
                reorderableFavorites.add(toIndex, reorderableFavorites.removeAt(fromIndex))
            }
        },
        canDragOver = { _, over -> sortMode && over.key is String },
        onDragEnd = { _, _ ->
            if (sortMode) {
                scope.launch {
                    favoriteRepo.reorderFavorites(
                        reorderableFavorites.map { "${it.source}:${it.id}" }
                    )
                }
            }
        }
    )

    val cardShape = neriRoundedShape(12.dp)
    LazyColumn(
        state = reorderState.listState,
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 8.dp + miniPlayerHeight),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxSize()
            .reorderable(reorderState)
    ) {
        val displayedFavorites = filterFavoritePlaylists(reorderableFavorites, favoriteSearchQuery)
        item(key = "favorite_category_tabs") {
            LibrarySecondaryTabs(
                labels = listOf(
                    stringResource(CoreCommonR.string.library_favorite_tab_playlists),
                    stringResource(CoreCommonR.string.library_favorite_tab_artists)
                ),
                selectedIndex = activeFavoriteCategory,
                onSelected = { index ->
                    if (activeFavoriteCategory != index) {
                        selectedFavoriteCategory = index
                        exitEditMode()
                    }
                }
            )
        }
        if (!sortMode) {
            item(key = "favorite_search") {
                LibraryInlineSearchField(
                    query = favoriteSearchQuery,
                    onQueryChange = { favoriteSearchQuery = it },
                    placeholderResId = CoreCommonR.string.library_favorite_search_hint
                )
            }
        }
        if (sortMode) {
            item(key = "favorite_sort_mode_header") {
                val allSelected =
                    selectedKeys.size == displayedFavorites.size && displayedFavorites.isNotEmpty()
                Card(
                    shape = cardShape,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.25f)
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                    modifier = Modifier
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .clip(cardShape)
                ) {
                    ListItem(
                        headlineContent = {
                            Text(
                                pluralStringResource(
                                    AppR.plurals.common_selected_count,
                                    selectedKeys.size,
                                    selectedKeys.size
                                )
                            )
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = {
                            HapticIconButton(onClick = { exitEditMode() }) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = stringResource(CoreCommonR.string.action_exit_multi_select)
                                )
                            }
                        },
                        trailingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                HapticTextButton(
                                    onClick = {
                                        selectedKeys = if (allSelected) {
                                            emptySet()
                                        } else {
                                            displayedFavorites.map(::favoriteKey).toSet()
                                        }
                                    }
                                ) {
                                    Text(
                                        if (allSelected) {
                                            stringResource(CoreCommonR.string.action_deselect_all)
                                        } else {
                                            stringResource(CoreCommonR.string.action_select_all)
                                        }
                                    )
                                }

                                Spacer(modifier = Modifier.width(8.dp))

                                HapticTextButton(
                                    enabled = selectedKeys.isNotEmpty(),
                                    onClick = { showDeleteSelectedConfirm = true }
                                ) {
                                    Text(stringResource(CoreCommonR.string.common_delete_selected))
                                }
                            }
                        }
                    )
                }
            }
        }
        if (displayedFavorites.isEmpty()) {
            item {
                Card(
                    shape = cardShape,
                    colors = CardDefaults.cardColors(
                        containerColor = Color.Transparent
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                    modifier = Modifier
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .clip(cardShape)
                ) {
                    val isArtistCategory = activeFavoriteCategory == FAVORITE_CATEGORY_ARTIST
                    val isSearchEmpty = favoriteSearchQuery.isNotBlank() && visibleFavorites.isNotEmpty()
                    ListItem(
                        headlineContent = {
                            Text(
                                stringResource(
                                    if (isSearchEmpty) {
                                        CoreCommonR.string.library_favorite_search_empty
                                    } else if (isArtistCategory) {
                                        CoreCommonR.string.library_no_favorite_artist
                                    } else {
                                        CoreCommonR.string.playlist_no_favorite
                                    }
                                )
                            )
                        },
                        supportingContent = {
                            Text(
                                stringResource(
                                    if (isSearchEmpty) {
                                        CoreCommonR.string.library_favorite_search_empty_hint
                                    } else if (isArtistCategory) {
                                        CoreCommonR.string.library_favorite_artist_hint
                                    } else {
                                        CoreCommonR.string.playlist_favorite_hint
                                    }
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        colors = ListItemDefaults.colors(
                            containerColor = Color.Transparent
                        ),
                        leadingContent = {
                            Icon(
                                imageVector = if (isArtistCategory) {
                                    Icons.Filled.AccountCircle
                                } else {
                                    Icons.AutoMirrored.Filled.QueueMusic
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(56.dp)
                            )
                        }
                    )
                }
            }
        } else {
            items(
                items = displayedFavorites,
                key = { favoriteKey(it) }
            ) { favorite ->
                val itemKey = favoriteKey(favorite)
                val isSelected = sortMode && selectedKeys.contains(itemKey)
                ReorderableItem(state = reorderState, key = itemKey) {
                    Card(
                        shape = cardShape,
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.28f)
                            } else if (sortMode) {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.12f)
                            } else {
                                Color.Transparent
                            }
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                        modifier = Modifier
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .animateItem()
                            .clip(cardShape)
                            .combinedClickable(
                                onClick = {
                                    if (sortMode) {
                                        toggleSelection(itemKey)
                                        return@combinedClickable
                                    }
                                    when (favorite.source) {
                                        "netease" -> {
                                            onNeteasePlaylistClick(
                                                PlaylistSummary(
                                                    id = favorite.id,
                                                    name = favorite.name,
                                                    picUrl = favorite.coverUrl ?: "",
                                                    playCount = 0,
                                                    trackCount = favorite.trackCount
                                                )
                                            )
                                        }
                                        "neteaseAlbum" -> {
                                            onNeteaseAlbumClick(
                                                AlbumSummary(
                                                    id = favorite.id,
                                                    name = favorite.name,
                                                    picUrl = favorite.coverUrl.orEmpty(),
                                                    size = favorite.trackCount
                                                )
                                            )
                                        }
                                        FAVORITE_SOURCE_NETEASE_ARTIST -> {
                                            onNeteaseArtistClick(
                                                NeteaseArtistSummary(
                                                    id = favorite.id,
                                                    name = favorite.name
                                                )
                                            )
                                        }
                                        FAVORITE_SOURCE_BILI_ARTIST -> {
                                            favorite.toFavoriteBiliUploader()?.let(onBiliUploaderClick)
                                        }
                                        FAVORITE_SOURCE_YOUTUBE_ARTIST -> {
                                            favorite.toFavoriteYouTubeCreator()?.let(onYouTubeMusicCreatorClick)
                                        }
                                        "youtubeMusic" -> {
                                            val resolvedBrowseId = favorite.browseId
                                                ?.takeIf { it.isNotBlank() }
                                                ?: favorite.playlistId
                                                    ?.takeIf { it.isNotBlank() }
                                                    ?.let { "VL$it" }
                                            val resolvedPlaylistId = favorite.playlistId
                                                ?.takeIf { it.isNotBlank() }
                                                ?: resolvedBrowseId?.removePrefix("VL")
                                            if (
                                                !resolvedBrowseId.isNullOrBlank() &&
                                                !resolvedPlaylistId.isNullOrBlank()
                                            ) {
                                                onYouTubeMusicPlaylistClick(
                                                    YouTubeMusicPlaylist(
                                                        browseId = resolvedBrowseId,
                                                        playlistId = resolvedPlaylistId,
                                                        title = favorite.name,
                                                        subtitle = favorite.subtitle.orEmpty(),
                                                        coverUrl = favorite.coverUrl.orEmpty(),
                                                        trackCount = favorite.trackCount
                                                    )
                                                )
                                            }
                                        }
                                        "bili" -> {
                                            onBiliPlaylistClick(favorite.toBiliPlaylist())
                                        }
                                        else -> {
                                            // QQ / 酷狗 / 汽水等平台歌单收藏：优先打开歌单详情页；
                                            // 老收藏缺少 playlistId 或渠道不支持详情页时，退回直接播放收藏时保存的曲目。
                                            val channelId = favorite.source.trim().lowercase()
                                            val savedPlaylistId = favorite.playlistId?.takeIf { it.isNotBlank() }
                                            if (savedPlaylistId != null && channelId in AccountPlaylistFavoriteChannels) {
                                                onAccountPlaylistClick("$channelId:$savedPlaylistId", favorite.name)
                                            } else if (favorite.songs.isNotEmpty()) {
                                                onPlayFavoriteSongs(favorite.songs, favorite.name)
                                            }
                                        }
                                    }
                                },
                                onLongClick = {
                                    if (!sortMode) sortMode = true
                                    toggleSelection(itemKey)
                                }
                            )
                    ) {
                        ListItem(
                            headlineContent = { Text(favorite.name) },
                            supportingContent = {
                                Text(
                                    if (isArtistFavoriteSource(favorite.source)) {
                                        favorite.subtitle?.takeIf { it.isNotBlank() }
                                            ?: favoriteSourceLabel(favorite.source)
                                    } else stringResource(
                                        CoreCommonR.string.library_favorite_source_format,
                                        favorite.trackCount,
                                        favoriteSourceLabel(favorite.source)
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            colors = ListItemDefaults.colors(
                                containerColor = Color.Transparent
                            ),
                            leadingContent = {
                                if (!favorite.coverUrl.isNullOrEmpty()) {
                                    AsyncImage(
                                        model = offlineCachedImageRequest(
                                            context = context,
                                            data = favorite.coverUrl,
                                            sizePx = 192,
                                            allowHardware = false,
                                            offlineMode = offlineMode
                                        ),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(56.dp)
                                            .clip(
                                                if (isArtistFavoriteSource(favorite.source)) CircleShape
                                                else neriRoundedShape(8.dp)
                                            )
                                    )
                                } else {
                                    Icon(
                                        imageVector = when (favorite.source) {
                                            FAVORITE_SOURCE_NETEASE_ARTIST,
                                            FAVORITE_SOURCE_BILI_ARTIST,
                                            FAVORITE_SOURCE_YOUTUBE_ARTIST -> Icons.Filled.AccountCircle
                                            "neteaseAlbum" -> Icons.Filled.Album
                                            else -> Icons.AutoMirrored.Filled.QueueMusic
                                        },
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(56.dp)
                                    )
                                }
                            },
                            trailingContent = {
                                if (sortMode) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(
                                            checked = isSelected,
                                            onCheckedChange = { toggleSelection(itemKey) }
                                        )
                                        Box(
                                            modifier = Modifier
                                                .detectReorder(reorderState)
                                                .padding(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.DragHandle,
                                                contentDescription = stringResource(CoreCommonR.string.common_drag_handle),
                                                modifier = Modifier.size(24.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    if (showDeleteSelectedConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteSelectedConfirm = false },
            title = { Text(stringResource(AppR.string.dialog_confirm_delete)) },
            text = {
                Text(
                    pluralStringResource(
                        AppR.plurals.library_delete_selected_confirm,
                        selectedKeys.size,
                        selectedKeys.size
                    )
                )
            },
            confirmButton = {
                HapticTextButton(
                    onClick = {
                        val targets = reorderableFavorites.filter { favoriteKey(it) in selectedKeys }
                        scope.launch {
                            targets.forEach { favoriteRepo.removeFavorite(it.id, it.source) }
                            exitEditMode()
                        }
                    }
                ) {
                    Text(stringResource(CoreCommonR.string.action_delete))
                }
            },
            dismissButton = {
                HapticTextButton(onClick = { showDeleteSelectedConfirm = false }) {
                    Text(stringResource(CoreCommonR.string.action_cancel))
                }
            }
        )
    }
}

@Composable
internal fun favoriteSourceLabel(source: String): String {
    return when (source) {
        "youtubeMusic" -> "YouTube"
        "neteaseAlbum" -> stringResource(AppR.string.media_favorite_netease_album)
        "netease" -> "Netease"
        "bili" -> "Bilibili"
        "qq" -> "QQ音乐"
        "kugou" -> "酷狗音乐"
        "kw" -> "酷我音乐"
        "qishui" -> "汽水音乐"
        "mg" -> "咪咕音乐"
        "qqAlbum" -> "QQ音乐专辑"
        "kugouAlbum" -> "酷狗音乐专辑"
        "kwAlbum" -> "酷我音乐专辑"
        "qishuiAlbum" -> "汽水音乐专辑"
        "mgAlbum" -> "咪咕音乐专辑"
        FAVORITE_SOURCE_NETEASE_ARTIST -> stringResource(CoreCommonR.string.library_favorite_source_artist)
        FAVORITE_SOURCE_BILI_ARTIST -> stringResource(CoreCommonR.string.library_artist_platform_bili)
        FAVORITE_SOURCE_YOUTUBE_ARTIST -> "YouTube"
        else -> source
    }
}

@Composable
internal fun QqMusicPlaylistList(
    listState: LazyListState,
    platform: LibraryTab = LibraryTab.QQMUSIC,
    onPlaylistClick: (playlistId: String, playlistName: String) -> Unit = { _, _ -> }
) {
    val miniPlayerHeight = LocalMiniPlayerHeight.current
    val cardShape = neriRoundedShape(12.dp)
    val visiblePlatform = platform.asVisibleLibraryTab()
    val isQq = visiblePlatform == LibraryTab.QQMUSIC
    val isQishui = visiblePlatform == LibraryTab.QISHUI
    val channel = when {
        isQq -> "qq"
        isQishui -> "qishui"
        else -> "kugou"
    }
    val platformLabel = when {
        isQq -> "QQ 音乐"
        isQishui -> "汽水音乐"
        else -> "酷狗音乐"
    }

    val qqBundle by AppContainer.qqCookieRepo.bundleFlow.collectAsStateWithLifecycle(
        initialValue = AppContainer.qqCookieRepo.getBundleOnce()
    )
    val kugouBundle by AppContainer.kugouCookieRepo.bundleFlow.collectAsStateWithLifecycle(
        initialValue = AppContainer.kugouCookieRepo.getBundleOnce()
    )
    val qishuiBundle by AppContainer.qishuiCookieRepo.bundleFlow.collectAsStateWithLifecycle(
        initialValue = AppContainer.qishuiCookieRepo.getBundleOnce()
    )
    val qqHasAuth = AppContainer.qqCookieRepo.hasRequiredCookies(qqBundle.cookies)
    val kugouHasAuth = AppContainer.kugouCookieRepo.hasRequiredCookies(kugouBundle.cookies)
    val qishuiHasAuth = AppContainer.qishuiCookieRepo.hasRequiredCookies(qishuiBundle.cookies)
    val hasAuth = when {
        isQq -> qqHasAuth
        isQishui -> qishuiHasAuth
        else -> kugouHasAuth
    }

    var playlists by remember(platform) {
        mutableStateOf<List<moe.ouom.neriplayer.platform.account.AccountPlaylistApi.AccountPlaylist>?>(null)
    }
    var profileItems by remember(platform) {
        mutableStateOf<List<moe.ouom.neriplayer.platform.account.AccountPlaylistApi.AccountProfileItem>>(emptyList())
    }
    var loading by remember(platform) { mutableStateOf(true) }
    var credentialExpired by remember(platform) { mutableStateOf(false) }
    var errorHint by remember(platform) { mutableStateOf<String?>(null) }

    LaunchedEffect(platform, hasAuth) {
        if (!hasAuth) {
            playlists = emptyList()
            profileItems = emptyList()
            credentialExpired = false
            errorHint = null
            loading = false
            return@LaunchedEffect
        }
        loading = true
        credentialExpired = false
        errorHint = null
        val api = AppContainer.accountPlaylistApi
        val playlistResult = runCatching {
            when {
                isQq -> api.qqUserPlaylists()
                isQishui -> api.qishuiUserPlaylists()
                else -> api.kugouUserPlaylists()
            }
        }.onFailure {
            moe.ouom.neriplayer.common.logging.NPLogger.w("NERI-AccountPlaylist", "load playlists failed: ${it.message}")
        }.getOrNull()
        playlists = playlistResult
        profileItems = runCatching {
            when {
                isQq -> api.qqProfileItems()
                isQishui -> api.qishuiProfileItems()
                else -> api.kugouProfileItems()
            }
        }.onFailure {
            moe.ouom.neriplayer.common.logging.NPLogger.w("NERI-AccountPlaylist", "load profile failed: ${it.message}")
        }.getOrNull().orEmpty()
        // 有登录态但歌单拉取明确失败（null）时，区分凭证过期 / 设备不匹配 / 风控验证等具体原因
        credentialExpired = playlistResult == null
        errorHint = if (playlistResult == null && !isQq && !isQishui) api.kugouLastErrorHint else null
        loading = false
    }
    // 关注歌手暂无详情页，先不展示，避免卡片点了没反应
    val visibleProfileItems = profileItems.filterNot { it.kind == moe.ouom.neriplayer.platform.account.AccountPlaylistApi.ProfileKind.FOLLOWED_ARTIST }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 8.dp + miniPlayerHeight),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        if (!hasAuth) {
            item {
                Card(
                    shape = cardShape,
                    colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp).clip(cardShape)
                ) {
                    ListItem(
                        headlineContent = { Text("登录 $platformLabel 查看个人歌单") },
                        supportingContent = {
                            Text("请到 设置 → 第三方平台登录 扫码授权，登录后这里会显示你的歌单与个人资料", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(56.dp)
                            )
                        }
                    )
                }
            }
        } else if (loading) {
            item {
                Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        } else {
            if (credentialExpired) {
                item {
                    Card(
                        shape = cardShape,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        ),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        ListItem(
                            headlineContent = {
                                Text(if (errorHint != null) "账号歌单拉取失败" else "登录凭证可能已过期")
                            },
                            supportingContent = {
                                Text(
                                    if (errorHint != null) {
                                        "$errorHint\n请到 设置 → 第三方平台登录 退出后重新扫码登录"
                                    } else {
                                        "暂时无法拉取个人资料，请到 设置 → 第三方平台登录 重新扫码登录"
                                    },
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Filled.AccountCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        )
                    }
                }
            }
            if (visibleProfileItems.isNotEmpty()) {
                item {
                    Text(
                        text = "我的音乐资料",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
                item {
                    androidx.compose.foundation.lazy.LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(visibleProfileItems, key = { it.routeKey }) { entry ->
                            ProfileCard(entry, cardShape, onClick = {
                                val routeId = when {
                                    entry.kind == moe.ouom.neriplayer.platform.account.AccountPlaylistApi.ProfileKind.FAVORITE_SONGS && (isQq || isQishui) -> "favorite"
                                    entry.kind == moe.ouom.neriplayer.platform.account.AccountPlaylistApi.ProfileKind.COLLECTED_ALBUM && isQq -> "album:${entry.id}"
                                    entry.kind == moe.ouom.neriplayer.platform.account.AccountPlaylistApi.ProfileKind.COLLECTED_ALBUM ||
                                        entry.kind == moe.ouom.neriplayer.platform.account.AccountPlaylistApi.ProfileKind.FOLLOWED_ARTIST -> return@ProfileCard
                                    else -> entry.id
                                }
                                onPlaylistClick("$channel:$routeId", entry.name)
                            })
                        }
                    }
                }
                item {
                    Text(
                        text = "我创建的歌单",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }
            if (playlists.isNullOrEmpty()) {
                item {
                    ListItem(
                        headlineContent = { Text("暂无创建的歌单") },
                        supportingContent = { Text("切换平台再切回可重试", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                    )
                }
            } else {
                items(playlists.orEmpty(), key = { it.id }) { playlist ->
                    Card(
                        shape = cardShape,
                        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                        modifier = Modifier
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .clip(cardShape)
                            .clickable { onPlaylistClick("$channel:${playlist.id}", playlist.name) }
                    ) {
                        ListItem(
                            headlineContent = { Text(playlist.name, maxLines = 1) },
                            supportingContent = { Text("${playlist.trackCount} 首") },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            leadingContent = {
                                AsyncImage(
                                    model = playlist.coverUrl,
                                    contentDescription = null,
                                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(6.dp)),
                                    contentScale = ContentScale.Crop
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileCard(
    entry: moe.ouom.neriplayer.platform.account.AccountPlaylistApi.AccountProfileItem,
    shape: Shape,
    onClick: () -> Unit
) {
    val icon = when (entry.kind) {
        moe.ouom.neriplayer.platform.account.AccountPlaylistApi.ProfileKind.FAVORITE_SONGS -> Icons.Filled.Favorite
        moe.ouom.neriplayer.platform.account.AccountPlaylistApi.ProfileKind.COLLECTED_PLAYLIST -> Icons.AutoMirrored.Filled.QueueMusic
        moe.ouom.neriplayer.platform.account.AccountPlaylistApi.ProfileKind.COLLECTED_ALBUM -> Icons.Filled.Album
        moe.ouom.neriplayer.platform.account.AccountPlaylistApi.ProfileKind.FOLLOWED_ARTIST -> Icons.Filled.AccountCircle
    }
    val kindLabel = when (entry.kind) {
        moe.ouom.neriplayer.platform.account.AccountPlaylistApi.ProfileKind.FAVORITE_SONGS -> "我喜欢"
        moe.ouom.neriplayer.platform.account.AccountPlaylistApi.ProfileKind.COLLECTED_PLAYLIST -> "收藏歌单"
        moe.ouom.neriplayer.platform.account.AccountPlaylistApi.ProfileKind.COLLECTED_ALBUM -> "收藏专辑"
        moe.ouom.neriplayer.platform.account.AccountPlaylistApi.ProfileKind.FOLLOWED_ARTIST -> "关注歌手"
    }
    // 收藏歌单/专辑显示真实名称，避免多张卡片长得一模一样
    val label = if (entry.kind == moe.ouom.neriplayer.platform.account.AccountPlaylistApi.ProfileKind.FAVORITE_SONGS) {
        kindLabel
    } else {
        entry.name.ifBlank { kindLabel }
    }
    Card(
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier
            .width(120.dp)
            .clip(shape)
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (entry.coverUrl.isNotBlank()) {
                AsyncImage(
                    model = entry.coverUrl,
                    contentDescription = null,
                    modifier = Modifier.size(64.dp).clip(RoundedCornerShape(6.dp)),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(64.dp).clip(RoundedCornerShape(6.dp))
                )
            }
            Spacer(Modifier.padding(top = 4.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            if (entry.subtitle.isNotBlank()) {
                Text(
                    entry.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}
