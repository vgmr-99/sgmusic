package moe.ouom.neriplayer.platform.search.api.client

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
 * File: moe.ouom.neriplayer.platform.search.api.client/KuwoSearchDetailApi
 * Created: 2026/12/15
 */

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.platform.search.api.PlatformSearchDetailApi
import moe.ouom.neriplayer.platform.search.api.PlatformSearchProvider
import moe.ouom.neriplayer.platform.search.api.PlatformSearchResult
import moe.ouom.neriplayer.platform.search.api.PlatformSearchType
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * 酷我搜索结果详情。
 *
 * - 歌手：`r.s` 带 `artistid` 匿名可取到该歌手的歌曲（实测 HIT=26）
 * - 专辑：没有匿名可用的按 id 取曲目接口——`www.kuwo.cn/api/www/album/getAlbumInfo`
 *   需要 csrf（实测返回 `The request is illegal!`），`r.s` 的 `albumid` 参数返回空。
 *   所以这里改用「专辑名 + 歌手」站内搜索兜底，并只保留该歌手的歌：
 *   酷我搜索索引里 ALBUM 字段基本是空的（实测歌手 26 首里 23 首为空），
 *   按专辑名直接搜会混进有声书 / 小说（实测 3 张真实专辑精确命中 0），
 *   必须靠歌手名把无关条目挡掉。兜底结果只是「相关歌曲」，不保证就是专辑曲目。
 */
class KuwoSearchDetailApi(
    private val client: OkHttpClient
) : PlatformSearchDetailApi {

    override val provider: PlatformSearchProvider = PlatformSearchProvider.KUWO

    // 酷我专辑没有匿名可用的按 id 取曲目接口
    override val supportsCollectionTracks: Boolean = false

    // 退而求其次：用「专辑名 + 歌手」站内搜索兜底
    override val supportsKeywordCollectionTracks: Boolean = true

    // r.s 的 artistid 一次就返回全部（实测 26 首），翻页只会拿到同一页
    override val supportsArtistTracksPaging: Boolean = false

    override suspend fun collectionTracks(
        rawId: String,
        title: String
    ): List<PlatformSearchResult>? = null

    override suspend fun collectionTracksByKeyword(
        title: String,
        artist: String
    ): List<PlatformSearchResult>? = withContext(Dispatchers.IO) {
        // 没有歌手名就没法过滤无关条目，宁可不展开也不给一屏有声书
        if (title.isBlank() || artist.isBlank()) return@withContext null
        val url = "http://search.kuwo.cn/r.s".toHttpUrl().newBuilder()
            .addQueryParameter("all", "$title $artist")
            .addQueryParameter("ft", "music")
            .addQueryParameter("itemset", "web_2013")
            .addQueryParameter("client", "kt")
            .addQueryParameter("pn", "0")
            .addQueryParameter("rn", KEYWORD_PAGE_SIZE.toString())
            .addQueryParameter("rformat", "json")
            .addQueryParameter("encoding", "utf8")
            .build()
        val raw = requestText(url.toString()) ?: return@withContext null
        val root = runCatching { JSONObject(toJsonLiteral(raw)) }.getOrNull() ?: return@withContext null
        val list = root.optJSONArray("abslist") ?: return@withContext null
        val wantedArtist = artist.normalizedForMatch()
        val wantedAlbum = title.normalizedForMatch()
        val matched = parseSongs(list).filter { it.subtitle.matchesArtist(wantedArtist) }
        if (matched.isEmpty()) return@withContext null
        // 专辑名对得上的排前面，其余保持搜索相关度顺序
        matched.sortedBy { if (it.album.normalizedForMatch() == wantedAlbum) 0 else 1 }
            .take(KEYWORD_RESULT_LIMIT)
    }

    override suspend fun artistTracks(
        rawId: String,
        artistName: String,
        page: Int
    ): List<PlatformSearchResult>? = withContext(Dispatchers.IO) {
        // page 不生效：r.s 的 artistid 不支持翻页
        if (rawId.isBlank()) return@withContext null
        val url = "http://search.kuwo.cn/r.s".toHttpUrl().newBuilder()
            .addQueryParameter("ft", "music")
            .addQueryParameter("itemset", "web_2013")
            .addQueryParameter("client", "kt")
            .addQueryParameter("pn", "0")
            .addQueryParameter("rn", PAGE_SIZE.toString())
            .addQueryParameter("rformat", "json")
            .addQueryParameter("encoding", "utf8")
            .addQueryParameter("artistid", rawId)
            .build()
        val raw = requestText(url.toString()) ?: return@withContext null
        val root = runCatching { JSONObject(toJsonLiteral(raw)) }.getOrNull() ?: return@withContext null
        val list = root.optJSONArray("abslist") ?: return@withContext null
        parseSongs(list)
    }

    private fun parseSongs(list: JSONArray): List<PlatformSearchResult> = buildList {
        for (index in 0 until list.length()) {
            val item = list.optJSONObject(index) ?: continue
            val rid = item.resolveKuwoRid()
            val name = item.optString("NAME", "").cleanKuwoText()
            if (rid.isEmpty() || name.isEmpty()) continue
            add(
                PlatformSearchResult(
                    type = PlatformSearchType.SONG,
                    id = rid,
                    name = name,
                    subtitle = item.optString("ARTIST", "").cleanKuwoText(),
                    album = item.optString("ALBUM", "").cleanKuwoText(),
                    durationMs = item.optString("DURATION", "0").toLongOrNull()?.times(1000L) ?: 0L,
                    provider = provider,
                    extras = mapOf("rid" to rid)
                )
            )
        }
    }

    /**
     * 实测量产接口里 `DC_TARGETID` 经常是空数组 `[]`（搜索接口才填），
     * 真正带 rid 的是 `MUSICRID`（`MUSIC_166031326`）或 `MP3RID`（`MP3_166031326`）。
     */
    private fun JSONObject.resolveKuwoRid(): String {
        val targetId = optString("DC_TARGETID", "").trim().trim('[', ']').trim('"', '\'')
        if (targetId.isNotEmpty()) return targetId
        val musicRid = optString("MUSICRID", "").trim().removePrefix("MUSIC_").trim()
        if (musicRid.isNotEmpty()) return musicRid
        return optString("MP3RID", "").trim().removePrefix("MP3_").trim()
    }

    /** 匹配用的归一化：去 HTML 实体、去空白、统一小写 */
    private fun String.normalizedForMatch(): String = cleanKuwoText()
        .filterNot { it.isWhitespace() }
        .lowercase()

    /**
     * 条目歌手是否就是目标歌手。
     *
     * 酷我会把合唱写成 `周杰伦&张惠妹`、带后缀写成 `周杰伦_`，所以用双向包含；
     * 反向包含要求条目歌手至少两个字，避免「林」这种短串把同名路人全放进来。
     */
    private fun String.matchesArtist(wanted: String): Boolean {
        if (wanted.isEmpty()) return false
        val self = normalizedForMatch()
        if (self.isEmpty()) return false
        return self.contains(wanted) || (self.length >= 2 && wanted.contains(self))
    }

    private fun requestText(url: String): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json, text/plain, */*")
            .header("Referer", "https://www.kuwo.cn/")
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                response.body.string().takeIf { it.isNotBlank() }
            }
        }.getOrNull()
    }

    /**
     * 酷我返回体带 HTML 实体，直接显示会出现「Six&nbsp;Degrees」这种脏字面；
     * 合唱歌手名里的 `&` 会被多重转义成 `\\u0026`，同样要还原。
     */
    private fun String.cleanKuwoText(): String = replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace(ESCAPED_AMPERSAND, "&")
        .trim()

    /**
     * 把单引号 JS 字面量转成标准 JSON。
     *
     * 酷我的 r.s 返回形如 {'key':'value',...}；org.json 的 JSONTokener 本身接受单引号，
     * 所以以 `{` 开头的响应原样返回，只有不以 `{` 开头时才做引号替换。
     */
    private fun toJsonLiteral(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("{")) return trimmed
        return buildString(trimmed.length) {
            var index = 0
            while (index < trimmed.length) {
                val ch = trimmed[index]
                when (ch) {
                    '\'' -> append('"')
                    '\\' -> {
                        val next = trimmed.getOrNull(index + 1)
                        if (next == '\'') {
                            append('\'')
                            index++
                        } else {
                            append(ch)
                        }
                    }
                    else -> append(ch)
                }
                index++
            }
        }
    }

    private companion object {
        const val PAGE_SIZE = 50

        /**
         * 关键词兜底一次多取一些：实测「专辑名 + 歌手」第一页 50 条经常全是
         * 有声书 / 小说（魔杰座 50 条过闸 0 首，100 条过闸 11 首）。
         */
        const val KEYWORD_PAGE_SIZE = 100

        /** 兜底列表最多展示这么多首，避免把歌手全部歌曲塞进一个专辑面板 */
        const val KEYWORD_RESULT_LIMIT = 50

        /** 酷我把合唱里的 `&` 多重转义成 `\u0026`（反斜杠数量不定），统一还原 */
        val ESCAPED_AMPERSAND = Regex("\\\\+u0026")

        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    }
}
