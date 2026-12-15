package moe.ouom.neriplayer.ui.viewmodel.artist

import moe.ouom.neriplayer.ui.i18n.UiText
import moe.ouom.neriplayer.ui.viewmodel.feedbackText
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.common.logging.NPLogger
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.platform.search.api.PlatformSearchDetailApi
import moe.ouom.neriplayer.platform.search.api.PlatformSearchResult

private const val TAG = "NERI-PlatformArtistVM"

/**
 * 平台歌手详情页状态。
 *
 * @param supportsAlbums 平台是否开放了歌手专辑接口；不支持时界面只显示歌曲
 * @param supportsSongsPaging 歌手歌曲能否翻页；不支持时界面不显示「加载更多」
 */
data class PlatformArtistDetailUiState(
    val loading: Boolean = true,
    val error: UiText? = null,
    val songs: List<PlatformSearchResult> = emptyList(),
    val albums: List<PlatformSearchResult> = emptyList(),
    val songsHasMore: Boolean = false,
    val albumsHasMore: Boolean = false,
    val songsLoadingMore: Boolean = false,
    val albumsLoadingMore: Boolean = false,
    val supportsAlbums: Boolean = false,
    val supportsSongsPaging: Boolean = false
)

/**
 * 平台（QQ音乐 / 酷狗 / 酷我）歌手详情页。
 *
 * 数据来自 [PlatformSearchDetailApi]：歌曲走歌手接口（QQ 是签名搜索按歌手名取回再按
 * singer mid 过滤），专辑走歌手专辑接口；平台没开放的能力直接标记为不支持，不去硬凑。
 */
class PlatformArtistDetailViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(PlatformArtistDetailUiState())
    val uiState: StateFlow<PlatformArtistDetailUiState> = _uiState

    private var api: PlatformSearchDetailApi? = null
    private var sourceTag: String = ""
    private var rawId: String = ""
    private var artistName: String = ""
    private var songsPage: Int = 0
    private var albumsPage: Int = 0
    private var generation: Long = 0L

    fun start(
        sourceTag: String,
        rawId: String,
        artistName: String,
        forceRefresh: Boolean = false
    ) {
        val detailApi = AppContainer.platformSearchDetailApi(sourceTag)
        if (detailApi == null) {
            _uiState.value = PlatformArtistDetailUiState(
                loading = false,
                error = feedbackText(CoreCommonR.string.error_platform_search_unsupported)
            )
            return
        }
        if (!forceRefresh && api === detailApi && this.rawId == rawId &&
            this.artistName == artistName && (songsPage > 0 || albumsPage > 0)
        ) {
            return
        }
        api = detailApi
        this.sourceTag = sourceTag
        this.rawId = rawId
        this.artistName = artistName
        songsPage = 0
        albumsPage = 0
        val token = ++generation
        _uiState.value = PlatformArtistDetailUiState(
            loading = true,
            supportsAlbums = detailApi.supportsArtistAlbums,
            supportsSongsPaging = detailApi.supportsArtistTracksPaging
        )
        viewModelScope.launch {
            try {
                coroutineScope {
                    val songsDeferred = async { detailApi.artistTracks(rawId, artistName, 1).orEmpty() }
                    val albumsDeferred = if (detailApi.supportsArtistAlbums) {
                        async { detailApi.artistAlbums(rawId, artistName, 1).orEmpty() }
                    } else {
                        null
                    }
                    val songs = songsDeferred.await()
                    val albums = albumsDeferred?.await().orEmpty()
                    if (token != generation) return@coroutineScope
                    songsPage = 1
                    albumsPage = if (detailApi.supportsArtistAlbums) 1 else 0
                    _uiState.update {
                        it.copy(
                            loading = false,
                            error = null,
                            songs = songs,
                            albums = albums,
                            songsHasMore = detailApi.supportsArtistTracksPaging && songs.isNotEmpty(),
                            albumsHasMore = detailApi.supportsArtistAlbums && albums.isNotEmpty()
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                NPLogger.w(TAG, "平台歌手页加载失败: artist=$artistName, ${e.message}")
                if (token == generation) {
                    _uiState.update {
                        it.copy(
                            loading = false,
                            error = feedbackText(
                                CoreCommonR.string.artist_load_failed,
                                e.message.orEmpty()
                            )
                        )
                    }
                }
            }
        }
    }

    fun retry() {
        if (sourceTag.isEmpty()) return
        start(sourceTag, rawId, artistName, forceRefresh = true)
    }

    fun loadMoreSongs() {
        val detailApi = api ?: return
        val state = _uiState.value
        if (state.songsLoadingMore || !state.songsHasMore) return
        val token = generation
        val nextPage = songsPage + 1
        _uiState.update { it.copy(songsLoadingMore = true) }
        viewModelScope.launch {
            try {
                val more = detailApi.artistTracks(rawId, artistName, nextPage).orEmpty()
                if (token != generation) return@launch
                songsPage = nextPage
                _uiState.update { current ->
                    val seen = current.songs.mapTo(HashSet()) { it.id }
                    val appended = more.filter { seen.add(it.id) }
                    current.copy(
                        songs = current.songs + appended,
                        songsLoadingMore = false,
                        songsHasMore = more.isNotEmpty()
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                NPLogger.w(TAG, "平台歌手歌曲加载更多失败: artist=$artistName, ${e.message}")
                if (token == generation) {
                    _uiState.update { it.copy(songsLoadingMore = false) }
                }
            }
        }
    }

    fun loadMoreAlbums() {
        val detailApi = api ?: return
        val state = _uiState.value
        if (!state.supportsAlbums || state.albumsLoadingMore || !state.albumsHasMore) return
        val token = generation
        val nextPage = albumsPage + 1
        _uiState.update { it.copy(albumsLoadingMore = true) }
        viewModelScope.launch {
            try {
                val more = detailApi.artistAlbums(rawId, artistName, nextPage).orEmpty()
                if (token != generation) return@launch
                albumsPage = nextPage
                _uiState.update { current ->
                    val seen = current.albums.mapTo(HashSet()) { it.id }
                    val appended = more.filter { seen.add(it.id) }
                    current.copy(
                        albums = current.albums + appended,
                        albumsLoadingMore = false,
                        albumsHasMore = more.isNotEmpty()
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                NPLogger.w(TAG, "平台歌手专辑加载更多失败: artist=$artistName, ${e.message}")
                if (token == generation) {
                    _uiState.update { it.copy(albumsLoadingMore = false) }
                }
            }
        }
    }
}
