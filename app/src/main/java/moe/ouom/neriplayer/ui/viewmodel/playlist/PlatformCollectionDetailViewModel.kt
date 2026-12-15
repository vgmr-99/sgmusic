package moe.ouom.neriplayer.ui.viewmodel.playlist

import moe.ouom.neriplayer.ui.i18n.UiText
import moe.ouom.neriplayer.ui.viewmodel.feedbackText
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.common.logging.NPLogger
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.platform.search.api.PlatformCollectionKind
import moe.ouom.neriplayer.platform.search.api.PlatformSearchResult

private const val TAG = "NERI-PlatformCollectionVM"

/**
 * 平台歌单 / 专辑详情页状态。
 *
 * @param keywordFallback 曲目来自「标题 + 歌手」站内搜索兜底（酷我专辑），界面要标明
 */
data class PlatformCollectionDetailUiState(
    val loading: Boolean = true,
    val error: UiText? = null,
    val tracks: List<PlatformSearchResult> = emptyList(),
    val keywordFallback: Boolean = false
)

/**
 * 平台（QQ音乐 / 酷狗 / 酷我）歌单 / 专辑详情页。
 *
 * 优先按 id 取曲目（QQ 歌单走 dissid、QQ 专辑走 albumMID、酷狗走 albumid）；
 * 平台没有按 id 取曲目的接口时（酷我专辑），退回「标题 + 歌手」站内搜索。
 */
class PlatformCollectionDetailViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(PlatformCollectionDetailUiState())
    val uiState: StateFlow<PlatformCollectionDetailUiState> = _uiState

    private var sourceTag: String = ""
    private var kind: PlatformCollectionKind = PlatformCollectionKind.PLAYLIST
    private var rawId: String = ""
    private var title: String = ""
    private var artist: String = ""
    private var loaded: Boolean = false
    private var generation: Long = 0L

    fun start(
        sourceTag: String,
        kind: PlatformCollectionKind,
        rawId: String,
        title: String,
        artist: String,
        forceRefresh: Boolean = false
    ) {
        val detailApi = AppContainer.platformSearchDetailApi(sourceTag)
        if (detailApi == null) {
            _uiState.value = PlatformCollectionDetailUiState(
                loading = false,
                error = feedbackText(CoreCommonR.string.error_platform_search_unsupported)
            )
            return
        }
        if (!forceRefresh && loaded && this.sourceTag == sourceTag && this.kind == kind &&
            this.rawId == rawId && this.title == title
        ) {
            return
        }
        this.sourceTag = sourceTag
        this.kind = kind
        this.rawId = rawId
        this.title = title
        this.artist = artist
        loaded = false
        val token = ++generation
        _uiState.value = PlatformCollectionDetailUiState(loading = true)
        viewModelScope.launch {
            try {
                val byId = when {
                    kind == PlatformCollectionKind.ALBUM && detailApi.supportsAlbumTracks ->
                        detailApi.albumTracks(rawId, title)
                    kind == PlatformCollectionKind.PLAYLIST && detailApi.supportsCollectionTracks ->
                        detailApi.collectionTracks(rawId, title)
                    else -> null
                }
                val tracks = byId ?: if (detailApi.supportsKeywordCollectionTracks) {
                    detailApi.collectionTracksByKeyword(title, artist)
                } else {
                    null
                }
                if (token != generation) return@launch
                loaded = true
                _uiState.update {
                    it.copy(
                        loading = false,
                        error = null,
                        tracks = tracks.orEmpty(),
                        keywordFallback = byId == null && tracks != null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                NPLogger.w(TAG, "平台歌单/专辑加载失败: title=$title, ${e.message}")
                if (token == generation) {
                    _uiState.update {
                        it.copy(
                            loading = false,
                            error = feedbackText(
                                CoreCommonR.string.error_load_playlist,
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
        start(sourceTag, kind, rawId, title, artist, forceRefresh = true)
    }
}
