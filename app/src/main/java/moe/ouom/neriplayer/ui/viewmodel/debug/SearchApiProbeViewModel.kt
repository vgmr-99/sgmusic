package moe.ouom.neriplayer.ui.viewmodel.debug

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
 * File: moe.ouom.neriplayer.ui.viewmodel.debug/SearchApiProbeViewModel
 * Created: 2025/8/17
 */
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import moe.ouom.neriplayer.data.model.music.MusicPlatform
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.platform.search.api.PlatformSearchProvider
import moe.ouom.neriplayer.platform.search.api.PlatformSearchResult
import moe.ouom.neriplayer.platform.search.api.PlatformSearchType
import org.json.JSONArray
import org.json.JSONObject
import moe.ouom.neriplayer.R as AppR

data class SearchProbeUiState(
    val running: Boolean = false,
    val keyword: String = "mili",
    val lastMessage: String = "",
    val lastJsonPreview: String = "",
    /** 平台搜索探针当前选中的分类（歌曲 / 歌单 / 歌手） */
    val platformSearchType: PlatformSearchType = PlatformSearchType.SONG
)

class SearchApiProbeViewModel(app: Application) : AndroidViewModel(app) {

    private val cookieRepo = AppContainer.neteaseCookieRepo

    private val cloudMusicApi = AppContainer.cloudMusicSearchApi
    private val json = Json { prettyPrint = true }

    private val _ui = MutableStateFlow(SearchProbeUiState())
    val ui: StateFlow<SearchProbeUiState> = _ui.asStateFlow()

    fun onKeywordChange(newKeyword: String) {
        _ui.value = _ui.value.copy(keyword = newKeyword)
    }

    fun onPlatformSearchTypeChange(type: PlatformSearchType) {
        _ui.value = _ui.value.copy(platformSearchType = type)
    }

    /** 在调用 API 前确保 Cookie 已经注入 NeteaseClient */
    private suspend fun ensureCookies() {
        withContext(Dispatchers.IO) { cookieRepo.getCookiesOnce() }
    }

    fun callSearchAndCopy(platform: MusicPlatform) {
        val keyword = _ui.value.keyword
        if (keyword.isBlank()) {
            _ui.value = _ui.value.copy(lastMessage = getApplication<Application>().getString(AppR.string.debug_error_keyword_empty))
            return
        }

        viewModelScope.launch {
            _ui.value = _ui.value.copy(
                running = true,
                lastMessage = getApplication<Application>().getString(AppR.string.debug_searching, platform.name, keyword),
                lastJsonPreview = ""
            )
            try {
                if (platform == MusicPlatform.CLOUD_MUSIC) {
                    ensureCookies()
                }

                val resultList = withContext(Dispatchers.IO) {
                    when (platform) {
                        MusicPlatform.CLOUD_MUSIC -> cloudMusicApi.search(keyword, 1)
                        // 旧 soso 端点已被风控（实测返回 HTTP 500），QQ 请用下面的平台搜索探针
                        MusicPlatform.QQ_MUSIC -> emptyList()
                    }
                }
                val resultJson = json.encodeToString(resultList)

                copyToClipboard("search_api_${platform.name}", resultJson)
                _ui.value = _ui.value.copy(
                    running = false,
                    lastMessage = getApplication<Application>().getString(AppR.string.debug_search_ok, platform.name),
                    lastJsonPreview = resultJson
                )
            } catch (e: Exception) {
                _ui.value = _ui.value.copy(
                    running = false,
                    lastMessage = getApplication<Application>().getString(AppR.string.debug_call_failed, e.message ?: e.javaClass.simpleName)
                )
            }
        }
    }

    /**
     * 探针 App 实际使用的平台搜索（QQ 走签名 musics.fcg，酷狗 / 酷我 / 汽水走各自的匿名端点）。
     *
     * 与探索页共用同一批 API，探针结果与用户在 App 里搜到的结果一致；
     * 旧 soso CGI 已下线，继续用它排查会得出"QQ 搜不到"的错误结论。
     */
    fun callPlatformSearchAndCopy(provider: PlatformSearchProvider) {
        val keyword = _ui.value.keyword
        if (keyword.isBlank()) {
            _ui.value = _ui.value.copy(lastMessage = getApplication<Application>().getString(AppR.string.debug_error_keyword_empty))
            return
        }
        val type = _ui.value.platformSearchType
        val label = "${provider.code}/${type.name}"

        viewModelScope.launch {
            _ui.value = _ui.value.copy(
                running = true,
                lastMessage = getApplication<Application>().getString(AppR.string.debug_searching, label, keyword),
                lastJsonPreview = ""
            )
            try {
                val results = withContext(Dispatchers.IO) {
                    val api = when (provider) {
                        PlatformSearchProvider.QQ -> AppContainer.qqPlatformSearchApi
                        PlatformSearchProvider.KUGOU -> AppContainer.kugouSearchApi
                        PlatformSearchProvider.KUWO -> AppContainer.kuwoSearchApi
                        PlatformSearchProvider.QISHUI -> AppContainer.qishuiSearchApi
                        // 咪咕 / 网易云没有平台搜索实现，网易云走上面的旧搜索接口
                        PlatformSearchProvider.MIGU, PlatformSearchProvider.NETEASE -> null
                    }
                    api?.search(keyword = keyword, type = type, page = 1).orEmpty()
                }
                val resultJson = platformResultsToJson(results)

                copyToClipboard("search_api_${provider.code}_${type.name}", resultJson)
                _ui.value = _ui.value.copy(
                    running = false,
                    lastMessage = getApplication<Application>().getString(
                        AppR.string.debug_search_ok,
                        "$label (${results.size})"
                    ),
                    lastJsonPreview = resultJson
                )
            } catch (e: Exception) {
                _ui.value = _ui.value.copy(
                    running = false,
                    lastMessage = getApplication<Application>().getString(
                        AppR.string.debug_call_failed,
                        e.message ?: e.javaClass.simpleName
                    )
                )
            }
        }
    }

    /** PlatformSearchResult 不是 @Serializable，这里用 org.json 手工拼，保证探针输出稳定可读 */
    private fun platformResultsToJson(results: List<PlatformSearchResult>): String {
        val array = JSONArray()
        results.forEach { result ->
            array.put(
                JSONObject()
                    .put("type", result.type.name)
                    .put("id", result.id)
                    .put("name", result.name)
                    .put("subtitle", result.subtitle)
                    .put("album", result.album)
                    .put("durationMs", result.durationMs)
                    .put("coverUrl", result.coverUrl ?: JSONObject.NULL)
                    .put("extraCount", result.extraCount)
                    .put("webUrl", result.webUrl ?: JSONObject.NULL)
                    .put("provider", result.provider.code)
                    .put("extras", JSONObject(result.extras))
            )
        }
        return array.toString(2)
    }

    private fun copyToClipboard(label: String, text: String) {
        val cm = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }
}
