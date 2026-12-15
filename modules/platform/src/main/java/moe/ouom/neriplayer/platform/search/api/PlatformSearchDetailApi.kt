package moe.ouom.neriplayer.platform.search.api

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
 * File: moe.ouom.neriplayer.platform.search.api/PlatformSearchDetailApi
 * Created: 2026/12/15
 */

/** 搜索结果里的「歌单 / 专辑」条目用哪种方式取曲目 */
enum class PlatformCollectionKind {
    /** 歌单：用 [PlatformSearchDetailApi.collectionTracks] */
    PLAYLIST,

    /** 专辑：用 [PlatformSearchDetailApi.albumTracks] */
    ALBUM
}

/**
 * 搜索结果详情：把「歌单 / 专辑 / 歌手」在站内展开成可播放的曲目列表。
 *
 * 与 [PlatformBrowseApi] 分开：浏览页卡片有自己的一套 id 语义，
 * 搜索结果的 id（QQ dissid、酷狗专辑 id、酷我歌手 id）各不相同，
 * 硬塞进浏览接口会让 id 语义混在一起。
 *
 * 平台没有匿名可用的详情接口时返回 null，由界面退回「打开官方页面」，
 * 避免出现点进去只有空面板的死路。
 */
interface PlatformSearchDetailApi {

    /** 所属平台 */
    val provider: PlatformSearchProvider

    /** 该平台的歌单 / 专辑能否在站内展开；没有匿名接口时为 false，界面退回「打开官方页面」 */
    val supportsCollectionTracks: Boolean get() = true

    /** 该平台的歌手能否在站内展开；没有匿名接口时为 false，界面退回「打开官方页面」 */
    val supportsArtistTracks: Boolean get() = true

    /**
     * 平台没有按 id 取曲目的接口时，能否用「标题 + 歌手」站内搜索兜底。
     *
     * 兜底结果只是相关歌曲，不保证就是该歌单 / 专辑的曲目，界面必须标明这是站内搜索。
     */
    val supportsKeywordCollectionTracks: Boolean get() = false

    /** 歌手歌曲能否翻页；不支持时界面不显示「加载更多」（酷我只有一页） */
    val supportsArtistTracksPaging: Boolean get() = true

    /** 能否列出歌手的专辑（歌手页的「专辑」Tab）；没有匿名接口时为 false，界面只显示歌曲 */
    val supportsArtistAlbums: Boolean get() = false

    /** 能否按专辑 id 取曲目；QQ 专辑用 albumMID，和歌单 dissid 不是一回事 */
    val supportsAlbumTracks: Boolean get() = false

    /**
     * 搜索结果里的歌单 / 专辑 → 曲目。
     *
     * @param rawId 平台内的原始 id（不是列表 key 用的哈希值）
     * @param title 展示用标题，接口失败时可回退到它
     * @return 曲目列表；平台没有匿名接口时返回 null
     */
    suspend fun collectionTracks(rawId: String, title: String): List<PlatformSearchResult>?

    /**
     * 用「标题 + 歌手」站内搜索兜底展开歌单 / 专辑。
     *
     * 只在 [supportsKeywordCollectionTracks] 为 true 时调用。
     *
     * @param title 歌单 / 专辑名
     * @param artist 歌手名（搜索结果里的副标题），用于过滤掉无关条目
     * @return 相关曲目；一条都对不上时返回 null，界面退回「打开官方页面」
     */
    suspend fun collectionTracksByKeyword(
        title: String,
        artist: String
    ): List<PlatformSearchResult>? = null

    /**
     * 专辑 id → 曲目。
     *
     * 只在 [supportsAlbumTracks] 为 true 时调用。
     *
     * @param rawId 平台内的专辑 id（QQ 是 albumMID，酷狗是 albumid）
     * @return 曲目列表；平台没有匿名接口时返回 null
     */
    suspend fun albumTracks(rawId: String, title: String): List<PlatformSearchResult>? = null

    /**
     * 搜索结果里的歌手 → 歌曲。
     *
     * @param rawId 平台内的歌手 id
     * @param artistName 歌手名，用于按名字兜底匹配
     * @param page 从 1 开始的页码；不支持翻页的平台忽略它
     * @return 曲目列表；平台没有匿名接口时返回 null
     */
    suspend fun artistTracks(
        rawId: String,
        artistName: String,
        page: Int
    ): List<PlatformSearchResult>?

    /**
     * 歌手 → 专辑列表。
     *
     * 只在 [supportsArtistAlbums] 为 true 时调用。
     *
     * @param page 从 1 开始的页码
     * @return 专辑列表（[PlatformSearchType.PLAYLIST] 类型，id 为专辑 id）；没有接口时返回 null
     */
    suspend fun artistAlbums(
        rawId: String,
        artistName: String,
        page: Int
    ): List<PlatformSearchResult>? = null
}
