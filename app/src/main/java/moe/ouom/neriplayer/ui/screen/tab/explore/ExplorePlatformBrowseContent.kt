package moe.ouom.neriplayer.ui.screen.tab.explore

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
 * File: moe.ouom.neriplayer.ui.screen.tab.explore/ExplorePlatformBrowseContent
 * Created: 2026/11/12
 */

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import moe.ouom.neriplayer.data.playlist.favorite.FavoritePlaylistRepository
import moe.ouom.neriplayer.ui.screen.playlist.platformCollectionFavoriteId
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.platform.search.api.PlatformBrowseCard
import moe.ouom.neriplayer.platform.search.api.PlatformSearchResult
import moe.ouom.neriplayer.platform.search.api.stablePlatformSongId
import moe.ouom.neriplayer.ui.navigation.LocalMiniPlayerHeight
import moe.ouom.neriplayer.ui.screen.tab.home.PlaylistCard
import moe.ouom.neriplayer.ui.viewmodel.tab.PlaylistSummary
import moe.ouom.neriplayer.ui.viewmodel.tab.PlatformBrowseTrackScope
import moe.ouom.neriplayer.util.platform.tryStartActivity
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * 平台浏览页状态。
 *
 * @param cards 歌单 / 榜单卡片
 * @param trackTitle 展开中的榜单标题；非空表示当前展示的是榜单曲目
 * @param trackScope 展开中曲目属于哪个入口；浏览页只认 BROWSE，搜索页只认 SEARCH
 */
internal data class PlatformBrowseState(
    val cards: List<PlatformBrowseCard> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val categories: List<String> = emptyList(),
    val selectedCategory: String = "",
    val trackTitle: String = "",
    val trackSourceTag: String? = null,
    val trackRawId: String? = null,
    val tracks: List<PlatformSearchResult> = emptyList(),
    val tracksLoading: Boolean = false,
    /**
     * 展开中歌单的官方页面链接。
     *
     * 正常点开就能在站内展开曲目；只有接口读不到时才用它兜底，
     * 给一个「去官方页面看」的出口。
     */
    val trackWebUrl: String? = null,
    /**
     * 展开中曲目属于哪个入口。
     *
     * 浏览页和搜索页共用同一份曲目状态，不区分的话，
     * 浏览页展开的歌单会残留到搜索页，把搜索结果整个挡住。
     */
    val trackScope: PlatformBrowseTrackScope = PlatformBrowseTrackScope.NONE
)

/**
 * 平台浏览页（探索页默认内容）。
 *
 * 和网易云的精品歌单网格同构：上面是卡片网格，点开某个榜单后
 * 在同一页展开它的曲目，曲目可以直接播放。
 */
@Composable
internal fun PlatformBrowseContent(
    browse: PlatformBrowseState,
    onCardClick: (PlatformBrowseCard) -> Unit,
    onCategoryClick: (String) -> Unit,
    /**
     * 由探索页传入的网格滚动状态。
     *
     * 必须绑定外部 state，底部两栏才能读到这个列表的滚动偏移；
     * 之前这里自建 state，探索页上报的却是一个没绑任何列表的 gridState，
     * 导致上滑时播放栏和导航栏永远不变形。
     */
    gridState: LazyGridState,
    /** 加载超时/失败后的重试入口，避免用户只能对着转圈或死文案干等 */
    onRetry: () -> Unit = {},
    onTrackClick: (PlatformSearchResult) -> Unit,
    onCloseTracks: () -> Unit,
    onPlayTrackNow: (PlatformSearchResult) -> Unit,
    /**
     * 分类 key 的展示名。
     *
     * 分类 key 是稳定 id（数字、组合串），没法直接显示，
     * 由调用方把它翻译成中文名；选中判定仍然用 key。
     */
    categoryLabel: (String) -> String = { it },
    tagChipSelectedAlpha: Float = 1f,
    tagChipUnselectedAlpha: Float = 1f,
    tagChipBorderAlpha: Float = 1f,
    isTabletLayout: Boolean = false
) {
    if (browse.trackTitle.isNotEmpty() && browse.trackScope == PlatformBrowseTrackScope.BROWSE) {
        PlatformBrowseTrackList(
            browse = browse,
            onTrackClick = onTrackClick,
            onCloseTracks = onCloseTracks,
            onPlayTrackNow = onPlayTrackNow
        )
        return
    }
    PlatformBrowseCardGrid(
        browse = browse,
        gridState = gridState,
        onCardClick = onCardClick,
        onCategoryClick = onCategoryClick,
        onRetry = onRetry,
        categoryLabel = categoryLabel,
        tagChipSelectedAlpha = tagChipSelectedAlpha,
        tagChipUnselectedAlpha = tagChipUnselectedAlpha,
        tagChipBorderAlpha = tagChipBorderAlpha,
        isTabletLayout = isTabletLayout
    )
}

@Composable
private fun PlatformBrowseCardGrid(
    browse: PlatformBrowseState,
    gridState: LazyGridState,
    onCardClick: (PlatformBrowseCard) -> Unit,
    onCategoryClick: (String) -> Unit,
    onRetry: () -> Unit,
    categoryLabel: (String) -> String,
    tagChipSelectedAlpha: Float,
    tagChipUnselectedAlpha: Float,
    tagChipBorderAlpha: Float,
    isTabletLayout: Boolean
) {
    val miniPlayerHeight = LocalMiniPlayerHeight.current
    val gridHorizontalPadding = if (isTabletLayout) 56.dp else 16.dp
    val gridMinCellSize = if (isTabletLayout) 170.dp else 150.dp
    val gridSpacing = if (isTabletLayout) 16.dp else 12.dp
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Adaptive(gridMinCellSize),
        verticalArrangement = Arrangement.spacedBy(gridSpacing),
        horizontalArrangement = Arrangement.spacedBy(gridSpacing),
        contentPadding = PaddingValues(
            start = gridHorizontalPadding,
            end = gridHorizontalPadding,
            top = 16.dp,
            bottom = 16.dp + miniPlayerHeight
        ),
        modifier = Modifier.exploreCenteredMaxWidth(ExploreBrowseContentMaxWidth)
    ) {
        // 分类行已上移到探索页头部的「平台下拉 + 分类胶囊」单行，
        // 这里不再重复渲染，避免上下两行分类占空间。
        when {
            browse.loading -> item(span = { GridItemSpan(maxLineSpan) }) {
                // 光一个转圈容易让人以为卡死，带上文案说明正在做什么
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp))
                    Text(
                        text = stringResource(CoreCommonR.string.explore_platform_browse_loading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 10.dp)
                    )
                }
            }

            browse.error != null -> item(span = { GridItemSpan(maxLineSpan) }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = browse.error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                    Text(
                        text = stringResource(CoreCommonR.string.explore_platform_browse_retry),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onRetry() }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            browse.cards.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                Column(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 24.dp),
                    horizontalAlignment = Alignment.Start
                ) {
                    Text(
                        text = stringResource(CoreCommonR.string.explore_platform_browse_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    // 接口偶发返回空时给一个手动重试的口子，
                    // 否则用户只能看着「暂未开放」干等
                    Text(
                        text = stringResource(CoreCommonR.string.explore_platform_browse_retry),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onRetry() }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            else -> itemsIndexed(
                items = browse.cards,
                // key 带 index 做第二层保险：上游万一又返回重复卡片，
                // Compose 也不会因为 key 冲突抛 IllegalArgumentException 把 App 打死。
                key = { index, card -> "${card.provider.code}-${card.id}-$index" }
            ) { _, card ->
                PlaylistCard(
                    playlist = card.toPlaylistSummary(),
                    isFavorite = false,
                    onClick = { onCardClick(card) },
                    offlineMode = false
                )
            }
        }
    }
}

@Composable
internal fun PlatformBrowseTrackList(
    browse: PlatformBrowseState,
    onTrackClick: (PlatformSearchResult) -> Unit,
    onCloseTracks: () -> Unit,
    onPlayTrackNow: (PlatformSearchResult) -> Unit
) {
    val miniPlayerHeight = LocalMiniPlayerHeight.current
    val context = LocalContext.current
    val songs = browse.tracks.map { it.toSongItem() }
    val scope = rememberCoroutineScope()
    val favoriteRepo = remember(context) { FavoritePlaylistRepository.getInstance(context) }
    val favorites by favoriteRepo.favorites.collectAsStateWithLifecycle()
    val favoriteSource = browse.trackSourceTag?.takeIf { it.isNotBlank() }
    val favoriteId = remember(favoriteSource, browse.trackRawId, browse.trackTitle) {
        favoriteSource?.let { source ->
            platformCollectionFavoriteId(
                source,
                false,
                browse.trackRawId?.takeIf { it.isNotBlank() } ?: browse.trackTitle
            )
        }
    }
    val isFavorite = remember(favorites, favoriteId, favoriteSource) {
        favoriteId != null && favoriteSource != null && favoriteRepo.isFavorite(favoriteId, favoriteSource)
    }
    LazyColumn(
        contentPadding = PaddingValues(
            start = 8.dp,
            end = 8.dp,
            top = 8.dp,
            bottom = 16.dp + miniPlayerHeight
        ),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.exploreCenteredMaxWidth(ExploreBrowseContentMaxWidth)
    ) {
        item(key = "platform_browse_track_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onCloseTracks)
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(CoreCommonR.string.action_back),
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = browse.trackTitle,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (favoriteId != null && favoriteSource != null) {
                    IconButton(onClick = {
                        scope.launch {
                            if (isFavorite) {
                                favoriteRepo.removeFavorite(favoriteId, favoriteSource)
                            } else {
                                favoriteRepo.addFavorite(
                                    id = favoriteId,
                                    name = browse.trackTitle,
                                    coverUrl = browse.tracks.firstNotNullOfOrNull { it.coverUrl },
                                    trackCount = browse.tracks.size,
                                    source = favoriteSource,
                                    playlistId = browse.trackRawId,
                                    songs = songs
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
                }
            }
        }
        if (browse.tracksLoading) {
            item(key = "platform_browse_track_loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) { CircularProgressIndicator() }
            }
        } else if (browse.tracks.isEmpty()) {
            item(key = "platform_browse_track_empty") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = stringResource(CoreCommonR.string.explore_platform_browse_tracks_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val webUrl = browse.trackWebUrl
                    if (!webUrl.isNullOrBlank()) {
                        Text(
                            text = stringResource(CoreCommonR.string.explore_platform_browse_open_web),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { openPlatformWebPage(context, webUrl) }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        } else {
            itemsIndexedCompat(songs) { index, song ->
                SongRow(
                    state = ExploreSongRowState(
                        index = index + 1,
                        song = song,
                        isFavorite = false,
                        favoriteActionEnabled = false,
                        offlineMode = false
                    ),
                    actions = ExploreSongRowActions(
                        onClick = { onTrackClick(browse.tracks[index]) },
                        onPlayNow = { onPlayTrackNow(browse.tracks[index]) },
                        onPlayNext = { },
                        onAddToQueueEnd = { },
                        onDownload = { },
                        onToggleFavorite = { },
                        onCopyInfo = { }
                    )
                )
            }
        }
    }
}

/** LazyListScope 的 indexed items 简化版，避免再引一批 import */
private inline fun <T> androidx.compose.foundation.lazy.LazyListScope.itemsIndexedCompat(
    items: List<T>,
    crossinline itemContent: @Composable androidx.compose.foundation.lazy.LazyItemScope.(index: Int, item: T) -> Unit
) = items(items.size) { index -> itemContent(index, items[index]) }

private fun PlatformBrowseCard.toPlaylistSummary(): PlaylistSummary = PlaylistSummary(
    id = (provider.code + "-" + id).hashCode().toLong().and(0x7FFFFFFFFFFFFFFFL),
    name = title,
    picUrl = coverUrl.orEmpty(),
    playCount = playCount,
    trackCount = trackCount
)

/** 平台搜索结果 -> 通用歌曲条目 */
internal fun PlatformSearchResult.toSongItem(): SongItem = SongItem(
    id = stablePlatformSongId(provider, id),
    name = name,
    artist = subtitle,
    album = album,
    albumId = extras["album_id"]?.toLongOrNull() ?: 0L,
    durationMs = durationMs,
    coverUrl = coverUrl,
    channelId = provider.code,
    audioId = id,
    platformHash = extras["hash"]?.takeIf { it.isNotBlank() }
)

/** 在浏览器里打开平台页面（站内读不到内容时的兜底出口） */
internal fun openPlatformWebPage(context: Context, url: String) {
    if (url.isBlank()) return
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
    context.tryStartActivity(intent)
}
