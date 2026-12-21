package moe.ouom.neriplayer.ui.viewmodel.tab

import android.app.Application
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.platform.search.api.PlatformBrowseApi
import moe.ouom.neriplayer.platform.search.api.PlatformBrowseCard
import moe.ouom.neriplayer.platform.search.api.PlatformBrowseKind
import moe.ouom.neriplayer.platform.search.api.PlatformBrowseSupport
import moe.ouom.neriplayer.platform.search.api.PlatformSearchProvider
import moe.ouom.neriplayer.platform.search.api.PlatformSearchResult
import moe.ouom.neriplayer.platform.search.api.stablePlatformSongId

/**
 * 媒体库「歌单导入」：把各大平台歌单链接解析成可落库的曲目列表。
 *
 * 职责边界：
 * - 复用 [recognizeExploreLink] 识别链接
 * - 按平台分发到对应的 BrowseApi.tracks() 拉曲目
 * - 统一转成 [SongItem]，交给调用方写入本地歌单
 *
 * 本类只做「链接 -> 曲目」的解析，不碰数据库；落库由媒体库侧负责，
 * 解析逻辑可单测、可复用，且与 LocalPlaylistRepository 生命周期解耦。
 */
class PlaylistLinkImporter(private val app: Application) {

    /** 一次导入的结果 */
    data class ImportedPlaylist(
        val name: String,
        val songs: List<SongItem>,
        val sourcePlatform: String
    )

    sealed class ImportResult {
        data class Success(val playlist: ImportedPlaylist) : ImportResult()
        data class Failure(val message: String) : ImportResult()
    }

    /**
     * 从粘贴文本解析并拉取歌单。纯 IO，调用方应在 IO 协程中调用。
     */
    suspend fun import(input: String): ImportResult = withContext(Dispatchers.IO) {
        try {
            val target = recognizeExploreLink(input)
                ?: return@withContext ImportResult.Failure(
                    app.getString(CoreCommonR.string.explore_link_invalid)
                )
            val playlist = when (target) {
                is ExploreLinkTarget.MusicPlatformPlaylist ->
                    importViaBrowseApi(target.platform, target.playlistId)
                is ExploreLinkTarget.NeteasePlaylist ->
                    importViaBrowseApi("netease", target.id.toString())
                is ExploreLinkTarget.NeteaseShortLink -> {
                    val finalUrl = expandExploreRedirectUrl(target.url, AppContainer.sharedOkHttpClient)
                    return@withContext import(finalUrl)
                }
                else -> return@withContext ImportResult.Failure(
                    app.getString(CoreCommonR.string.link_playlist_import_unsupported)
                )
            }
            if (playlist.songs.isEmpty()) {
                ImportResult.Failure(app.getString(CoreCommonR.string.link_playlist_import_empty))
            } else {
                ImportResult.Success(playlist)
            }
        } catch (e: Exception) {
            ImportResult.Failure(
                app.getString(
                    CoreCommonR.string.link_playlist_import_failed,
                    e.message ?: app.getString(CoreCommonR.string.github_sync_failed_message)
                )
            )
        }
    }

    /**
     * 统一走 BrowseApi.tracks()。
     *
     * 各平台都能用「平台内原始 id」直接读歌单曲目：
     * - 网易云：mint 版 playlistDetail(id)
     * - QQ：mint 版 playlistTracks(id)
     * - 酷狗：specialPlaylistTracks(id)
     * - 酷我：playlistTracks(id)
     * - 咪咕：playlistTracks(id)
     *
     * 歌单名走 BrowseApi 的默认名（各平台 tracks() 不返回歌单元数据），
     * 导入后用户可在本地歌单里自行改名。
     */
    private suspend fun importViaBrowseApi(
        platform: String,
        rawId: String
    ): ImportedPlaylist {
        val provider = PlatformSearchProvider.fromChannel(platform)
            ?: error(app.getString(CoreCommonR.string.link_playlist_import_unsupported))
        val api = browseApiFor(provider)
            ?: error(app.getString(CoreCommonR.string.link_playlist_import_unsupported))
        val card = PlatformBrowseCard(
            id = PlatformBrowseSupport.qualifyId(provider, rawId),
            title = app.getString(CoreCommonR.string.link_playlist_import_default_name, provider.lxCode),
            kind = PlatformBrowseKind.PLAYLIST,
            provider = provider
        )
        val songs = api.tracks(card).map { it.toSongItem() }
        return ImportedPlaylist(
            name = card.title,
            songs = songs,
            sourcePlatform = platform
        )
    }

    private fun browseApiFor(provider: PlatformSearchProvider): PlatformBrowseApi? = when (provider) {
        PlatformSearchProvider.NETEASE -> AppContainer.mintNeteaseBrowseApi
        PlatformSearchProvider.QQ -> AppContainer.mintQqBrowseApi
        PlatformSearchProvider.KUGOU -> AppContainer.mintKugouBrowseApi
        PlatformSearchProvider.KUWO -> AppContainer.mintKuwoBrowseApi
        PlatformSearchProvider.MIGU -> AppContainer.mintMiguBrowseApi
        PlatformSearchProvider.QISHUI -> AppContainer.qishuiBrowseApi
    }

    /** 平台曲目 -> 通用歌曲：与探索页搜索结果保持一致 */
    private fun PlatformSearchResult.toSongItem(): SongItem {
        val providerCode = provider.code
        return SongItem(
            id = stablePlatformSongId(provider, id),
            name = name,
            artist = subtitle,
            album = album,
            albumId = extras["album_id"]?.toLongOrNull() ?: 0L,
            durationMs = durationMs,
            coverUrl = coverUrl,
            channelId = providerCode,
            audioId = id,
            platformHash = extras["hash"]?.takeIf { it.isNotBlank() }
        )
    }
}
