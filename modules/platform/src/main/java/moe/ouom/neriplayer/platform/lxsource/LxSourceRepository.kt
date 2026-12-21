package moe.ouom.neriplayer.platform.lxsource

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
 */

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import moe.ouom.neriplayer.common.logging.NPLogger
import moe.ouom.neriplayer.data.model.SongItem
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 多脚本管理：启停 / 状态三态 / 并行 runtime
 * 合入后升为主仓的 LxSourceRepository，持久化经 LxSourceStore 窄接口注入。
 */
class LxSourceRepository(
    private val http: LxHttpClient,
    private val preloadJs: String,
    private val store: LxSourceStore,
    /** 用我们自己的平台搜索为脚本定位 musicInfo（脚本常常不实现 search） */
    private val locator: LxMusicInfoLocator? = null,
) {
    private val runtimes = ConcurrentHashMap<String, LxRuntime>()
    private val _items = MutableStateFlow<List<LxSourceItem>>(emptyList())
    val items: StateFlow<List<LxSourceItem>> = _items

    /**
     * 已知「不提供歌词」的脚本 id。
     *
     * 社区脚本绝大多数只实现取流（inited 里每个 source 只有 `musicUrl`），
     * 歌词 action 会被立刻拒绝。不记住的话，每首歌都要白跑一遍三个 action。
     */
    private val lyricUnsupportedScriptIds = ConcurrentHashMap.newKeySet<String>()

    /** 脚本初始化是否已经开始（冷启动时 init 跑在后台 IO 上） */
    private val initStarted = AtomicBoolean(false)

    /** 脚本初始化是否已经结束（成功或失败都算） */
    private val initFinished = AtomicBoolean(false)
    /**
     * init 与 import 共用同一把锁：冷启动时 Application 里的 init() 往往与外部 Intent
     * 触发的 importScript() 并发，两者都往 _items 与 lx_sources.json 写，
     * 不串行会出现重复初始化、状态互相覆盖、落盘丢脚本。
     */
    private val mutationLock = Mutex()

    suspend fun init() {
        initStarted.set(true)
        try {
            mutationLock.withLock {
                val loaded = store.loadAll()
                NPLogger.d("LxSource", "init start: scripts=${loaded.size}")
                _items.value = loaded
                loaded.filter { it.enabled }.forEach { item ->
                    val runtime = LxRuntime(http, preloadJs)
                    runtimes[item.id] = runtime
                    NPLogger.d("LxSource", "init script=${item.name} id=${item.id}")
                    when (val r = runtime.init(item.scriptText, CurrentScriptInfo(name = item.name))) {
                        is LxResult.Ok -> {
                            NPLogger.d("LxSource", "init OK script=${item.name} sources=${r.value.sources.keys}")
                            val ok = item.copy(state = LxSourceState.OK, info = r.value, error = null)
                            replace(ok)
                        }
                        is LxResult.Err -> {
                            NPLogger.w("LxSource", "init FAIL script=${item.name} code=${r.code} message=${r.message}")
                            val fail = item.copy(state = LxSourceState.FAIL, error = "${r.code}:${r.message}")
                            replace(fail)
                        }
                    }
                }
            }
        } finally {
            initFinished.set(true)
        }
    }

    /**
     * 等待脚本就绪。
     *
     * 冷启动时 QuickJS 求值大脚本要十几秒，这期间点歌必然解析失败
     * （`no enabled LX source matched`）；脚本已经在加载的话就等它加载完再试，
     * 最多等 [timeoutMs]。
     *
     * 没有配置脚本、或脚本已经加载完但没有可用源时不等待，直接失败。
     */
    suspend fun awaitRuntimeReady(timeoutMs: Long = LX_READY_WAIT_TIMEOUT_MS) {
        if (runtimes.isNotEmpty()) return
        if (!initStarted.get()) return
        if (initFinished.get() && _items.value.none { it.state == LxSourceState.OK }) return
        NPLogger.d("LxSource", "await runtime ready (timeout=${timeoutMs}ms)")
        withTimeoutOrNull(timeoutMs) {
            items.first { list -> list.any { it.state == LxSourceState.OK } }
        }
    }

    suspend fun importScript(name: String, scriptText: String): LxSourceItem =
        importScriptInternal(name = name, scriptText = scriptText, replaceExisting = false)

    /**
     * 同名覆盖导入：已存在同名脚本时复用其 id 替换内容（保留启用状态），
     * 避免反复打开同一个 .js 时列表里堆出多个同名条目。
     */
    suspend fun importScriptReplacingSameName(name: String, scriptText: String): LxSourceItem =
        importScriptInternal(name = name, scriptText = scriptText, replaceExisting = true)

    private suspend fun importScriptInternal(
        name: String,
        scriptText: String,
        replaceExisting: Boolean,
    ): LxSourceItem = mutationLock.withLock {
        val existing = if (replaceExisting) {
            _items.value.firstOrNull { it.name == name }
        } else {
            null
        }
        val id = existing?.id ?: UUID.randomUUID().toString()
        val item = LxSourceItem(
            id = id,
            name = name,
            scriptText = scriptText,
            enabled = existing?.enabled ?: true
        )
        replace(item)
        store.save(item)
        existing?.let { old ->
            // 复用 id 时先关掉旧 runtime，避免同一脚本两个 QuickJS 实例并存
            runtimes.remove(old.id)?.close()
        }
        val runtime = LxRuntime(http, preloadJs)
        runtimes[id] = runtime
        // 脚本内容变了，之前「不支持歌词」的结论不再作废
        lyricUnsupportedScriptIds.remove(id)
        when (val r = runtime.init(scriptText, CurrentScriptInfo(name = name))) {
            is LxResult.Ok -> {
                val okItem = item.copy(state = LxSourceState.OK, info = r.value, error = null)
                replace(okItem)
                store.save(okItem)
                okItem
            }
            is LxResult.Err -> {
                val fail = item.copy(state = LxSourceState.FAIL, error = "${r.code}:${r.message}")
                replace(fail)
                store.save(fail)
                fail
            }
        }
    }

    suspend fun resolveMusicUrl(
        musicInfo: LxMusicInfo,
        platform: LxPlatform,
        quality: LxQuality,
    ): LxResult<LxMusicUrl> {
        for ((id, runtime) in runtimes) {
            val item = _items.value.firstOrNull { it.id == id } ?: continue
            if (!item.enabled || item.state != LxSourceState.OK) continue
            if (item.info?.supports(platform) != true) continue
            val declaredQualities = item.info.qualities(platform)
            // 音质降级链：对齐 Mint 的 _qualityFallbackChain（只向下）
            for (q in qualityChain(quality, declaredQualities)) {
                val info = if (q == quality) musicInfo else musicInfo.withQuality(q)
                when (val r = runtime.requestMusicUrl(info, platform, q)) {
                    is LxResult.Ok -> {
                        // 酷我提示音（试听片段）不是真正的歌曲地址，直接换下一档音质
                        if (isPromptUrl(platform, r.value.url)) continue
                        return r
                    }
                    is LxResult.Err -> continue
                }
            }
        }
        return LxResult.Err("no_source", "no enabled LX source matched")
    }

    /**
     * 按 Neri 的 SongItem 解析播放地址。
     *
     * 洛雪脚本只认自己平台的 songmid，所以这里先定位出该平台真实存在的 musicInfo：
     * 1) 网易云歌曲直接用自己的 id（脚本的 wy 源认的就是它）
     * 2) 脚本自带 search 时用它的候选（最准）
     * 3) 都不行就用我们自己的平台搜索定位（社区脚本常常不实现 search）
     */
    suspend fun resolveMusicUrlForSong(
        song: SongItem,
        platform: LxPlatform,
        quality: LxQuality,
    ): LxResult<LxMusicUrl> {
        // 脚本还在加载就等它加载完，否则冷启动后第一时间点歌必然取不到地址
        awaitRuntimeReady()
        NPLogger.d(
            "LxSource",
            "resolve start: song=${song.name} platform=${platform.code} " +
                "quality=${quality.code} runtimes=${runtimes.size} items=${_items.value.size}"
        )
        for ((id, runtime) in runtimes) {
            val item = _items.value.firstOrNull { it.id == id }
            if (item == null) {
                NPLogger.w("LxSource", "resolve skip runtime id=$id: no matching item")
                continue
            }
            NPLogger.d(
                "LxSource",
                "resolve candidate: name=${item.name} enabled=${item.enabled} state=${item.state} " +
                    "supports=${item.info?.supports(platform)} sources=${item.info?.sources?.keys}"
            )
            if (!item.enabled || item.state != LxSourceState.OK) continue
            if (item.info?.supports(platform) != true) continue
            val musicInfo = resolveMusicInfo(runtime, song, platform, quality)
            if (musicInfo == null) {
                NPLogger.w("LxSource", "resolve skip: musicInfo 定位失败 platform=${platform.code}")
                continue
            }
            val declaredQualities = item.info.qualities(platform)
            val chain = qualityChain(quality, declaredQualities)
            NPLogger.d(
                "LxSource",
                "resolve chain: songmid=${musicInfo.songmid} declared=$declaredQualities " +
                    "chain=${chain.map { it.code }}"
            )
            // 音质降级链：对齐 Mint 的 _qualityFallbackChain（只向下），
            // 脚本只支持更低档时自动降级，而不是直接判定取流失败。
            for (q in chain) {
                val info = if (q == quality) musicInfo else musicInfo.withQuality(q)
                when (val r = runtime.requestMusicUrl(info, platform, q)) {
                    is LxResult.Ok -> {
                        NPLogger.d("LxSource", "resolve probe ok: q=${q.code} url=${r.value.url.take(120)}")
                        // 酷我提示音（试听片段）不是真正的歌曲地址，直接换下一档音质
                        if (isPromptUrl(platform, r.value.url)) {
                            NPLogger.w("LxSource", "拒绝酷我提示音地址: ${r.value.url}")
                            continue
                        }
                        // 把脚本声明的音质一并返回，播放页据此只列出该源真正支持的档位
                        return LxResult.Ok(
                            r.value.copy(supportedQualities = declaredQualities)
                        )
                    }
                    is LxResult.Err -> {
                        NPLogger.w("LxSource", "resolve probe fail: q=${q.code} code=${r.code} message=${r.message}")
                        continue
                    }
                }
            }
        }
        NPLogger.w("LxSource", "resolve failed: no enabled LX source matched song=${song.name}")
        return LxResult.Err("no_source", "no enabled LX source matched")
    }

    /**
     * 音质降级链（对齐 Mint-Music 的 `_qualityFallbackChain`）。
     *
     * 规则：
     * - 以请求音质为起点，按 [LxQuality.FALLBACK_ORDER] **只向下**取（请求档 + 更低档）
     * - 脚本声明了音质时，只在声明范围内取（脚本不支持的档位给了也是白给）
     * - 请求音质不在标准序里（脚本用了自定义档）时，退回 320k → 128k
     */
    private fun qualityChain(requested: LxQuality, supported: List<String>): List<LxQuality> {
        val supportedCodes = supported.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        val order = LxQuality.FALLBACK_ORDER
        val index = order.indexOf(requested)
        val base = if (index < 0) {
            listOf(LxQuality.Q320, LxQuality.Q128)
        } else {
            order.subList(0, index + 1).reversed()
        }
        val filtered = if (supportedCodes.isEmpty()) {
            base
        } else {
            base.filter { qualityCodeMatches(it.code, supportedCodes) }
        }
        // 脚本声明的档位与标准序对不上时，至少保证请求档本身被尝试一次
        if (filtered.isEmpty()) {
            val requestedSupported = supportedCodes.any { qualityCodeMatches(requested.code, setOf(it)) }
            return if (requestedSupported) listOf(requested) else emptyList()
        }
        return filtered
    }

    /** 音质码比较：flac24bit / 24bit 视为同一档。 */
    private fun qualityCodeMatches(code: String, supported: Set<String>): Boolean {
        if (supported.contains(code)) return true
        val alias = when (code) {
            "flac24bit" -> "24bit"
            "24bit" -> "flac24bit"
            else -> null
        }
        return alias != null && supported.contains(alias)
    }

    /**
     * 是不是「提示音 / 试听片段」地址。
     *
     * 对齐 Mint-Music 的 `_isKuwoPromptUrl`：酷我音源常返回 10~30 秒的试听片段，
     * 拿它当歌曲播放会表现为「能播但只有几秒」。
     */
    private fun isPromptUrl(platform: LxPlatform, url: String): Boolean {
        if (platform != LxPlatform.KW) return false
        val lower = url.lowercase()
        val markers = listOf(
            "kw_promo", "kuwo_promo", "/promo/", "permission_prompt", "trial",
        )
        if (markers.any { lower.contains(it) }) return true
        val path = lower.substringBefore('?').substringBefore('#')
        return path.endsWith(".mflac") || path.endsWith(".mgg")
    }

    /**
     * 经脚本取歌词（对齐 Mint 的 getLyricResult 兜底链）。
     *
     * 脚本没实现歌词时返回 Err，调用方自行决定是否回落到平台内置歌词。
     *
     * 社区脚本里**只有取流、没有歌词**是常态（脚本的 inited 声明里
     * 每个 source 只有 `musicUrl` 一个 action）。这类脚本会立刻回
     * 「action not support」，这里把它记进 [lyricUnsupportedScriptIds]，
     * 之后所有歌都直接跳过这个脚本，不再每首重试一遍。
     */
    suspend fun requestLyric(
        platform: LxPlatform,
        musicInfo: LxMusicInfo,
    ): LxResult<LxLyricBundle> {
        for ((id, runtime) in runtimes) {
            val item = _items.value.firstOrNull { it.id == id } ?: continue
            if (!item.enabled || item.state != LxSourceState.OK) continue
            if (item.info?.supports(platform) != true) continue
            if (id in lyricUnsupportedScriptIds) continue
            when (val r = runtime.requestLyric(platform, musicInfo)) {
                is LxResult.Ok -> {
                    val bundle = LxLyricParser.parse(r.value)
                    if (!bundle.isEmpty) return LxResult.Ok(bundle)
                }
                is LxResult.Err -> {
                    if (r.isLyricUnsupported()) {
                        lyricUnsupportedScriptIds.add(id)
                        NPLogger.d(
                            "LxSource",
                            "脚本不支持歌词 action，跳过后续请求: name=${item.name} id=$id message=${r.message}"
                        )
                    }
                    continue
                }
            }
        }
        return LxResult.Err("no_source", "no enabled LX source returned lyric")
    }

    /**
     * 当前是否有「可能提供歌词」的脚本。
     *
     * 已知不支持歌词的脚本会被排除；调用方可以在没有可用脚本时直接跳过，
     * 省掉一次跨进程等待。
     */
    fun hasLyricCapableSource(): Boolean {
        if (lyricUnsupportedScriptIds.isEmpty()) return true
        return _items.value.any { item ->
            item.enabled && item.state == LxSourceState.OK && item.id !in lyricUnsupportedScriptIds
        }
    }

    /**
     * 按歌曲向脚本要歌词。
     *
     * 歌词链路原本只走平台内置接口（网易云 / QQ / 酷狗 / B 站 / AMLL 模糊匹配），
     * 脚本的 `lyric` action 从来没被调用过 ——
     * 于是「用 LX 音源播放汽水 / 咪咕这类没有内置歌词接口的平台」时，
     * 明明脚本能按平台 id 精确查到歌词，界面却一直是「暂无歌词」。
     *
     * @return 脚本返回的歌词包；平台不支持或脚本没实现歌词时返回 Err
     */
    suspend fun requestLyricForSong(song: SongItem): LxResult<LxLyricBundle> {
        val platform = LxPlatform.forChannelId(song.channelId)
            ?: return LxResult.Err(
                "no_platform",
                "歌曲来源 ${song.channelId.orEmpty()} 不在 LX 支持的平台里"
            )
        val musicInfo = buildLyricMusicInfo(song, platform)
            ?: return LxResult.Err("no_songmid", "歌曲缺少平台 id")
        return requestLyric(platform, musicInfo)
    }

    /**
     * 歌曲 -> LX 歌词请求参数。
     *
     * songmid 取 [SongItem.audioId]（平台原生 id：汽水的 track id、酷狗的 FileHash、
     * 网易云的歌曲 id），与取流时保持一致；脚本认的就是这些 id。
     *
     * @return 请求参数；歌曲缺少可用 id 时返回 null
     */
    internal fun buildLyricMusicInfo(song: SongItem, platform: LxPlatform): LxMusicInfo? {
        // 与取流一致：酷狗优先用真 hash，歌词脚本也靠它定位
        val songmid = song.platformHash?.takeIf { it.isNotBlank() }
            ?: song.audioId?.takeIf { it.isNotBlank() }
            ?: song.id.toString()
        if (songmid.isBlank() || songmid == "0") return null
        return LxMusicInfo(
            source = platform.code,
            songmid = songmid,
            name = song.name,
            singer = song.artist,
            albumName = song.album,
            durationMs = song.durationMs,
            types = listOf(LxQuality.Q128),
            coverUrl = song.coverUrl,
            extras = platformExtras(platform, songmid, song)
        )
    }

    /** 经脚本取封面地址（对齐 Mint 的 getPic：musicPic → pic）。 */
    suspend fun requestPic(
        platform: LxPlatform,
        musicInfo: LxMusicInfo,
    ): LxResult<String> {
        for ((id, runtime) in runtimes) {
            val item = _items.value.firstOrNull { it.id == id } ?: continue
            if (!item.enabled || item.state != LxSourceState.OK) continue
            if (item.info?.supports(platform) != true) continue
            when (val r = runtime.requestPic(platform, musicInfo)) {
                is LxResult.Ok -> {
                    val url = r.value.trim().trim('"')
                    if (url.isNotEmpty() && url != "null") return LxResult.Ok(url)
                }
                is LxResult.Err -> continue
            }
        }
        return LxResult.Err("no_source", "no enabled LX source returned pic")
    }

    private suspend fun resolveMusicInfo(
        runtime: LxRuntime,
        song: SongItem,
        platform: LxPlatform,
        quality: LxQuality
    ): LxMusicInfo? {
        // 歌曲本身就是这个平台的 id 时，直接用它，不必再搜一遍。
        // 网易云的 audioId 是歌曲 id；酷狗/QQ/酷我/咪咕的 audioId 是该平台的 id。
        if (LxPlatform.matchesChannelId(platform, song.channelId)) {
            // 酷狗搜索结果的 audioId 是数字 audio_id，但 LX 音源脚本取流/歌词必须要
            // 32 位文件 hash；SongItem.platformHash 保存了搜索时从 extras 带过来的真 hash。
            // 有真 hash 就优先用它，否则退回 audioId（兼容歌单/历史里没有 hash 的旧数据）。
            val songmid = song.platformHash?.takeIf { it.isNotBlank() }
                ?: song.audioId?.takeIf { it.isNotBlank() }
                ?: song.id.toString()
            if (songmid.isNotBlank() && songmid != "0") {
                return LxMusicInfo(
                    source = platform.code,
                    songmid = songmid,
                    name = song.name,
                    singer = song.artist,
                    albumName = song.album,
                    durationMs = song.durationMs,
                    types = listOf(quality),
                    coverUrl = song.coverUrl,
                    extras = platformExtras(platform, songmid, song)
                )
            }
        }
        val keyword = song.name.trim()
        if (keyword.isBlank()) return null
        // 脚本自带 search 时优先用它的候选（mobile 契约失败会退回 desktop 契约）
        val candidates = searchCandidates(runtime, platform, keyword)
        LxIdMatcher.best(song.name, song.artist, song.durationMs, candidates)?.let { best ->
            return LxMusicInfo(
                source = platform.code,
                songmid = best.songmid,
                name = best.title.ifBlank { song.name },
                singer = best.artist.ifBlank { song.artist },
                albumName = best.album,
                durationMs = best.durationMs.takeIf { it > 0L } ?: song.durationMs,
                types = listOf(quality),
                coverUrl = best.picUrl,
                extras = platformExtras(platform, best.songmid)
            )
        }
        // 脚本不实现 search 时，用我们自己的平台搜索定位同一首歌
        return locator?.locate(
            platform = platform,
            keyword = "$keyword ${song.artist}".trim(),
            types = listOf(quality),
            quality = quality
        )?.let { located ->
            located.copy(extras = located.extras + platformExtras(platform, located.songmid))
        }
    }

    /**
     * 平台特有字段（洛雪协议里各平台的 id 落位）。
     *
     * 社区脚本按固定字段名取 id，字段名不对就换不出地址：
     * - kg：FileHash → `hash`
     * - kw：rid → `rid`（`hash` 兜底同值）
     * - tx：mid → `strMediaMid`（数字 tid 落 `songId`，宿主拿不到就不写）
     * - mg：copyrightId → `copyrightId`（`songId` 兜底同值，由 toJson 补）
     * - wy：数字 songid → `songId`（`hash` 兜底同值）
     *
     * 缺失的字段必须整个 key 省略，否则 `hash ?? songmid` 会被空串遮住。
     */
    private fun platformExtras(
        platform: LxPlatform,
        songmid: String,
        song: SongItem? = null
    ): Map<String, String> = when (platform) {
        // 酷狗：脚本认 musicInfo.hash（32 位文件 hash），不能用数字 audio_id。
        // 有 platformHash 时优先用它；albumId 也一并带上，供 v5/官方后端取流。
        LxPlatform.KG -> buildMap {
            put("hash", song?.platformHash?.takeIf { it.isNotBlank() } ?: songmid)
            song?.albumId?.takeIf { it > 0L }?.let { put("albumId", it.toString()) }
        }
        LxPlatform.KW -> mapOf("rid" to songmid, "hash" to songmid)
        LxPlatform.TX -> mapOf("strMediaMid" to songmid)
        LxPlatform.MG -> mapOf("copyrightId" to songmid)
        LxPlatform.WY -> mapOf("songId" to songmid, "hash" to songmid)
        else -> emptyMap()
    }

    /**
     * 脚本搜索候选。
     *
     * 社区脚本两种契约都存在：mobile 是 action "search" + info.searchParam，
     * desktop/CeruMusic 是 action "musicSearch" + info{keyword,page,limit,pagesize}。
     * 只认一种，另一半脚本永远定位不到歌曲，取流就会退到「无播放地址」。
     */
    private suspend fun searchCandidates(
        runtime: LxRuntime,
        platform: LxPlatform,
        keyword: String
    ): List<LxIdMatcher.Candidate> {
        val mobile = (runtime.search(platform, keyword) as? LxResult.Ok)?.value.orEmpty()
        if (mobile.isNotEmpty()) return mobile
        val desktop = (runtime.searchDesktop(platform, keyword) as? LxResult.Ok)?.value.orEmpty()
        return mobile + desktop
    }

    /**
     * 探索页搜索用：经首个可用脚本取候选并映射为 SongItem。
     * id 由 songmid 稳定派生（播放实际走 LX 解析，不以 id 为播放 key）；
     * audioId 带 songmid，保证探索页 stableKey 唯一。
     */
    suspend fun searchSongsForUi(keyword: String, platform: LxPlatform = LxPlatform.WY): List<SongItem> {
        for ((id, runtime) in runtimes) {
            val item = _items.value.firstOrNull { it.id == id } ?: continue
            if (!item.enabled || item.state != LxSourceState.OK) continue
            if (item.info?.supports(platform) != true) continue
            val candidates = searchCandidates(runtime, platform, keyword)
            if (candidates.isEmpty()) continue
            return candidates.take(50).map { c ->
                SongItem(
                    id = kotlin.math.abs(c.songmid.hashCode().toLong()) + 1_000_000_000L,
                    name = c.title.ifBlank { keyword },
                    artist = c.artist,
                    album = c.album,
                    albumId = 0L,
                    durationMs = c.durationMs,
                    coverUrl = c.picUrl,
                    audioId = c.songmid,
                )
            }
        }
        return emptyList()
    }

    suspend fun setEnabled(sourceId: String, enabled: Boolean) {
        mutationLock.withLock {
            val item = _items.value.firstOrNull { it.id == sourceId } ?: return
            val updated = if (!enabled) {
                item.copy(enabled = false, state = LxSourceState.DISABLED)
            } else {
                // 重新启用意味着脚本可能被换过，清掉「不支持歌词」的旧结论
                lyricUnsupportedScriptIds.remove(item.id)
                item.copy(enabled = true)
            }
            replace(updated)
            store.save(updated)
            if (enabled) {
                val runtime = runtimes[sourceId] ?: LxRuntime(http, preloadJs).also { runtimes[sourceId] = it }
                if (updated.state != LxSourceState.OK) {
                    when (val r = runtime.init(updated.scriptText, CurrentScriptInfo(name = updated.name))) {
                        is LxResult.Ok -> replace(updated.copy(state = LxSourceState.OK, info = r.value, error = null))
                        is LxResult.Err -> replace(updated.copy(state = LxSourceState.FAIL, error = "${r.code}:${r.message}"))
                    }
                }
            }
        }
    }

    /**
     * 只更新用户备注名，不改脚本文件名（同名替换语义不变），也不需要重新 init 运行时。
     */
    suspend fun setRemark(sourceId: String, remark: String) {
        mutationLock.withLock {
            val item = _items.value.firstOrNull { it.id == sourceId } ?: return
            val updated = item.copy(remark = remark.trim())
            replace(updated)
            store.save(updated)
        }
    }

    suspend fun remove(sourceId: String) {
        mutationLock.withLock {
            runtimes.remove(sourceId)?.close()
            _items.value = _items.value.filterNot { it.id == sourceId }
            store.remove(sourceId)
        }
    }

    /** 供外部（Intent 导入）判断是否已有同名脚本，用于「覆盖」提示文案。 */
    fun hasScriptNamed(name: String): Boolean = _items.value.any { it.name == name }

    private fun replace(item: LxSourceItem) {
        _items.value = _items.value.filterNot { it.id == item.id } + item
    }

    private companion object {
        /**
         * 等脚本就绪的上限。
         *
         * 1.4MB 量级的社区脚本用 QuickJS 求值要十几秒，给到这个量级才够；
         * 再久就没意义了，用户宁可看到失败提示。
         */
        const val LX_READY_WAIT_TIMEOUT_MS = 20_000L
    }
}
