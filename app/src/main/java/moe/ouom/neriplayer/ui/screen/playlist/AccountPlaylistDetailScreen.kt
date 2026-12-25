package moe.ouom.neriplayer.ui.screen.playlist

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
 * along with this software. If not, see <https://www.gnu.org/licenses/>.
 *
 * File: moe.ouom.neriplayer.ui.screen.playlist/AccountPlaylistDetailScreen
 * Created: 2026/12/14
 */

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.core.download.GlobalDownloadManager
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.data.local.playlist.LocalPlaylistRepository
import moe.ouom.neriplayer.data.local.playlist.launchLocalPlaylistMutation
import moe.ouom.neriplayer.data.local.playlist.system.LocalFilesPlaylist
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.ui.component.playlist.PlaylistExportSheet
import moe.ouom.neriplayer.ui.component.playlist.PlaylistFastScrollOverlay
import moe.ouom.neriplayer.ui.component.playlist.showPlaylistBatchExportAddedResult
import moe.ouom.neriplayer.ui.component.playlist.showPlaylistBatchExportCreatedResult
import moe.ouom.neriplayer.ui.feedback.showNeriSnackbar
import moe.ouom.neriplayer.ui.navigation.LocalMiniPlayerHeight
import moe.ouom.neriplayer.common.R as CoreCommonR

/**
 * 账号个人歌单详情（QQ 音乐 / 酷狗）：拉取歌单歌曲，支持全部播放、加入队列、
 * 批量下载、导入/追加到本地歌单以及手动刷新；点击歌曲按平台播放
 * （channelId=qq/kugou，取流自动走账号直连 → LX 回退）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AccountPlaylistDetailScreen(
    channelId: String,
    playlistId: String,
    playlistName: String,
    onBack: () -> Unit,
    onSongClick: (List<SongItem>, Int) -> Unit
) {
    val context = LocalContext.current
    val composeResources = LocalResources.current
    val scope = rememberCoroutineScope()
    val repo = remember(context) { LocalPlaylistRepository.getInstance(context) }
    val allPlaylists by repo.playlists.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val miniPlayerHeight = LocalMiniPlayerHeight.current

    var songs by remember { mutableStateOf<List<moe.ouom.neriplayer.platform.account.AccountPlaylistApi.AccountSong>?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<Boolean>(false) }
    var reloadToken by remember { mutableIntStateOf(0) }
    var showImportSheet by remember { mutableStateOf(false) }
    var menuSong by remember { mutableStateOf<SongItem?>(null) }

    LaunchedEffect(channelId, playlistId, reloadToken) {
        loading = true
        error = false
        val result = runCatching {
            // 统一入口：识别 "favorite" 虚拟歌单走"我喜欢"分页接口，其余走普通歌单
            AppContainer.accountPlaylistApi.accountTracks(channelId, playlistId)
        }.getOrNull()
        songs = result
        error = result == null
        loading = false
    }

    val songItems = songs.orEmpty().map { song ->
        SongItem(
            id = song.audioId.hashCode().toLong().takeIf { it != 0L } ?: 1L,
            name = song.name,
            artist = song.artist,
            album = song.album,
            albumId = 0L,
            durationMs = song.durationMs,
            coverUrl = song.coverUrl,
            channelId = channelId,
            audioId = song.audioId
        )
    }
    val listState = rememberLazyListState()

    fun showMessage(message: String) {
        scope.launch { snackbarHostState.showNeriSnackbar(message) }
    }

    fun startDownload(items: List<SongItem>) {
        if (items.isEmpty()) return
        GlobalDownloadManager.startBatchDownload(context, items)
        showMessage(
            composeResources.getString(CoreCommonR.string.account_playlist_download_started, items.size)
        )
    }

    fun addToQueue(items: List<SongItem>) {
        if (items.isEmpty()) return
        // addToQueueNext 逐首插到当前歌曲之后：倒序插入可保持歌单原有顺序
        items.asReversed().forEach { PlayerManager.addToQueueNext(it) }
        showMessage(
            composeResources.getString(CoreCommonR.string.account_playlist_queued, items.size)
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(playlistName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
                actions = {
                    IconButton(
                        onClick = { reloadToken++ },
                        enabled = !loading
                    ) {
                        Icon(
                            Icons.Outlined.Refresh,
                            contentDescription = stringResource(CoreCommonR.string.account_playlist_refresh)
                        )
                    }
                    IconButton(
                        onClick = { showImportSheet = true },
                        enabled = songItems.isNotEmpty()
                    ) {
                        Icon(
                            Icons.AutoMirrored.Outlined.PlaylistAdd,
                            contentDescription = stringResource(CoreCommonR.string.account_playlist_import_local)
                        )
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                loading -> {
                    Box(
                        Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) { CircularProgressIndicator() }
                }
                error -> {
                    Box(
                        Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                stringResource(CoreCommonR.string.settings_account_profile_unavailable),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = { reloadToken++ },
                                modifier = Modifier.padding(top = 12.dp)
                            ) {
                                Text(stringResource(CoreCommonR.string.action_retry))
                            }
                        }
                    }
                }
                songItems.isEmpty() -> {
                    Box(
                        Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                stringResource(CoreCommonR.string.settings_account_profile_unavailable),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = { reloadToken++ },
                                modifier = Modifier.padding(top = 12.dp)
                            ) {
                                Text(stringResource(CoreCommonR.string.action_retry))
                            }
                        }
                    }
                }
                else -> {
                    Box(Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 12.dp,
                            end = 12.dp,
                            top = 8.dp,
                            bottom = 8.dp + miniPlayerHeight
                        ),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        item(key = "account_playlist_actions") {
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                ),
                                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 10.dp)
                                ) {
                                    Text(
                                        text = stringResource(
                                            CoreCommonR.string.account_playlist_track_count,
                                            songItems.size
                                        ),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp)
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceEvenly,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        AccountPlaylistActionButton(
                                            icon = Icons.Filled.PlayArrow,
                                            label = stringResource(CoreCommonR.string.account_playlist_play_all),
                                            onClick = { onSongClick(songItems, 0) }
                                        )
                                        AccountPlaylistActionButton(
                                            icon = Icons.AutoMirrored.Filled.QueueMusic,
                                            label = stringResource(CoreCommonR.string.account_playlist_add_to_queue),
                                            onClick = { addToQueue(songItems) }
                                        )
                                        AccountPlaylistActionButton(
                                            icon = Icons.Outlined.Download,
                                            label = stringResource(CoreCommonR.string.account_playlist_download_all),
                                            onClick = { startDownload(songItems) }
                                        )
                                        AccountPlaylistActionButton(
                                            icon = Icons.AutoMirrored.Outlined.PlaylistAdd,
                                            label = stringResource(CoreCommonR.string.account_playlist_import_local),
                                            onClick = { showImportSheet = true }
                                        )
                                    }
                                }
                            }
                        }

                        itemsIndexed(
                            songItems,
                            key = { index, song -> "${song.channelId}:${song.audioId}:$index" }
                        ) { index, song ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        menuSong = null
                                        onSongClick(songItems, index)
                                    }
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (song.coverUrl.isNullOrBlank()) {
                                        Icon(
                                            Icons.Filled.MusicNote,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        AsyncImage(
                                            model = song.coverUrl,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        song.name,
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        song.artist,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Box {
                                    IconButton(onClick = { menuSong = song }) {
                                        Icon(
                                            Icons.Filled.MoreVert,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = menuSong == song,
                                        onDismissRequest = { menuSong = null }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(CoreCommonR.string.account_playlist_play_next)) },
                                            onClick = {
                                                PlayerManager.addToQueueNext(song)
                                                menuSong = null
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(CoreCommonR.string.playlist_add_to_end)) },
                                            onClick = {
                                                PlayerManager.addToQueueEnd(song)
                                                menuSong = null
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(CoreCommonR.string.download_to_local)) },
                                            onClick = {
                                                startDownload(listOf(song))
                                                menuSong = null
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    PlaylistFastScrollOverlay(
                            listState = listState,
                            leadingItemCount = 1,
                            titleAt = { index -> songItems.getOrNull(index - 1)?.name },
                            trackBottomPadding = 16.dp + miniPlayerHeight,
                            capsuleBottomPadding = 16.dp + miniPlayerHeight
                        )
                    }
                }
            }
        }
    }

    if (showImportSheet) {
        PlaylistExportSheet(
            title = stringResource(CoreCommonR.string.playlist_export_to_local),
            playlists = allPlaylists.filterNot {
                LocalFilesPlaylist.isSystemPlaylist(it, context)
            },
            selectedCount = songItems.size,
            onDismissRequest = { showImportSheet = false },
            onCreateAndExport = { name ->
                val songsToExport = songItems
                scope.launchLocalPlaylistMutation(
                    operation = "createPlaylistFromAccount",
                    onResult = { result ->
                        scope.showPlaylistBatchExportCreatedResult(
                            context = context,
                            snackbarHostState = snackbarHostState,
                            repository = repo,
                            result = result
                        )
                    }
                ) {
                    repo.createPlaylistWithSongs(name, songsToExport)
                }
                showImportSheet = false
            },
            onExportToPlaylist = { playlist ->
                val songsToExport = songItems
                scope.launchLocalPlaylistMutation(
                    operation = "exportSongsFromAccount",
                    onResult = { result ->
                        scope.showPlaylistBatchExportAddedResult(
                            context = context,
                            snackbarHostState = snackbarHostState,
                            repository = repo,
                            targetPlaylistId = playlist.id,
                            targetPlaylistName = playlist.name,
                            result = result
                        )
                    }
                ) {
                    repo.addSongsToPlaylistWithResult(playlist.id, songsToExport)
                }
                showImportSheet = false
            }
        )
    }
}

@Composable
private fun AccountPlaylistActionButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val tint = if (enabled) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
    }
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = tint,
            maxLines = 1
        )
    }
}
