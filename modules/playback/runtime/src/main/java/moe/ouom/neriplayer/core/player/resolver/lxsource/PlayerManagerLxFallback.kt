package moe.ouom.neriplayer.core.player.resolver.lxsource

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

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.core.player.host.PlayerDependencies
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.playback.SongUrlResult
import moe.ouom.neriplayer.platform.lxsource.LxPlatform
import moe.ouom.neriplayer.platform.lxsource.LxQuality
import moe.ouom.neriplayer.platform.lxsource.LxSourceResolver
import moe.ouom.neriplayer.platform.lxsource.LxSourceState
import moe.ouom.neriplayer.common.logging.NPLogger

/**
 * 偏好音质字符串 -> LxQuality。
 * 枚举共 8 档（128k/192k/320k/flac/flac24bit/hires/atmos/master），
 * 过去这里只硬编码了 128k/flac/flac24bit，其余（hires/atmos/master）被错误打成 320k。
 * 提取为纯函数便于单测锁定全量映射。
 */
internal fun lxQualityFromCode(raw: String): LxQuality {
    val code = raw.trim().lowercase()
    return LxQuality.entries.firstOrNull { it.code == code } ?: LxQuality.Q320
}

/** 并发竞速的两个音源。 */
internal enum class SelectedResolutionSource(val label: String) {
    ACCOUNT_DIRECT("Account direct"),
    LX("LX")
}

internal data class SourceRaceWinner<T : Any>(
    val result: T,
    val source: SelectedResolutionSource
)

/**
 * 账号直连与 LX 脚本并发竞速：哪个先返回可用结果就走哪个，另一个立即取消。
 *
 * 不再按固定顺序等账号直连先失败再走 LX——那样账号接口超时或返回不可播地址时
 * 会把等待时间叠加上去，甚至直接卡住。任一方返回 null/抛异常都不算成功，
 * 继续等另一方；两边都没有结果返回 null，由调用方走后续兜底逻辑。
 */
internal suspend fun <T : Any> raceAccountDirectAndLx(
    resolveAccountDirect: suspend () -> T?,
    resolveLx: suspend () -> T?
): SourceRaceWinner<T>? = coroutineScope {
    val winner = CompletableDeferred<SourceRaceWinner<T>?>()
    val lock = Mutex()
    var emptyResultCount = 0

    suspend fun runSource(source: SelectedResolutionSource, block: suspend () -> T?) {
        val result = try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NPLogger.w(
                "NERI-PlayerManager",
                "${source.label} source resolve failed during race: ${e.message}"
            )
            null
        }
        lock.withLock {
            if (winner.isCompleted) return@withLock
            if (result != null) {
                winner.complete(SourceRaceWinner(result, source))
            } else {
                emptyResultCount++
                if (emptyResultCount == 2) winner.complete(null)
            }
        }
    }

    val accountJob = launch {
        runSource(SelectedResolutionSource.ACCOUNT_DIRECT, resolveAccountDirect)
    }
    val lxJob = launch {
        runSource(SelectedResolutionSource.LX, resolveLx)
    }
    val outcome = winner.await()
    accountJob.cancel()
    lxJob.cancel()
    outcome
}

/**
 * LX 兜底：网易云失败 -> Bilibili 匹配失败 -> LX 自定义源兜底（最后一档）。
 * 由 getNeteaseSongUrl 在 tryResolveNeteaseAutoBiliSource 之后调用。
 * 语义：LX 只做 musicUrl 解析，播放平台按 song.channelId 映射到 LX 平台代码。
 */
internal suspend fun PlayerManager.tryResolveLxSource(
    song: SongItem,
): SongUrlResult? {
    // LX 总开关已移除：只要有就绪脚本即可兜底
    val resolver = lxSourceResolver() ?: return null
    val platform = platformFor(song.channelId)
    var quality = lxQualityFromCode(lxSourceQuality)
    quality = adjustQuality(platform, quality)
    return try {
        val result = resolver.resolve(song, platform, quality)
        if (result != null) {
            NPLogger.w("NERI-PlayerManager", "LX source selected: song=${song.name}, platform=${platform.code}, quality=${quality.code}")
        } else {
            NPLogger.d("NERI-PlayerManager", "LX source not found: song=${song.name}")
        }
        result
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        NPLogger.w("NERI-PlayerManager", "LX source resolve failed: ${e.message}")
        null
    }
}

/**
 * 账号直连：QQ/酷狗/酷我有登录 cookie 时优先走官方取流接口（音质更好、不依赖 LX 脚本）。
 * 没有登录态、平台未实现直链或接口失败时返回 null，调用方回退 LX。
 */
internal suspend fun PlayerManager.tryResolveAccountDirectSource(
    song: SongItem,
): SongUrlResult? {
    val resolver = accountDirectResolver() ?: return null
    return try {
        val resolved = resolver.resolve(song.channelId, song.audioId, song.name) ?: return null
        SongUrlResult.Success(
            url = resolved.url,
            headers = emptyMap(),
            durationMs = song.durationMs.takeIf { it > 0 },
            mimeType = resolved.mimeType,
            audioInfo = moe.ouom.neriplayer.data.model.playback.PlaybackAudioInfo(
                source = moe.ouom.neriplayer.data.model.playback.PlaybackAudioSource.ACCOUNT_DIRECT,
                qualityKey = resolved.qualityKey,
                qualityLabel = resolved.qualityKey,
                qualityOptions = listOf(
                    moe.ouom.neriplayer.data.model.playback.PlaybackQualityOption(
                        resolved.qualityKey, resolved.qualityKey
                    )
                ),
                mimeType = resolved.mimeType,
                codecLabel = moe.ouom.neriplayer.data.model.playback.deriveCodecLabel(resolved.mimeType),
                bitrateKbps = resolved.bitrateKbps,
            ),
            cacheKeyOverride = "account-direct-${song.channelId}-${song.audioId}-${resolved.qualityKey}",
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        NPLogger.w("NERI-PlayerManager", "Account direct resolve failed: ${e.message}")
        null
    }
}

private fun PlayerManager.accountDirectResolver(): moe.ouom.neriplayer.platform.account.AccountDirectSourceResolver? {
    return try {
        moe.ouom.neriplayer.platform.account.AccountDirectSourceResolver(
            client = PlayerDependencies.repositories.sharedOkHttpClient,
            qqCookieRepo = PlayerDependencies.repositories.qqCookieRepo,
            kugouCookieRepo = PlayerDependencies.repositories.kugouCookieRepo,
            kuwoCookieRepo = PlayerDependencies.repositories.kuwoCookieRepo,
            qishuiCookieRepo = PlayerDependencies.repositories.qishuiCookieRepo,
        )
    } catch (_: Exception) {
        null
    }
}

/**
 * 该平台是否已登录账号。账号直连只在已登录时才允许参与竞速；
 * 未登录一律只走 LX 第三方源（QQ / 酷狗 / 酷我 / 汽水统一策略）。
 */
internal fun PlayerManager.hasAccountDirectLogin(channelId: String?): Boolean {
    return accountDirectResolver()?.hasLogin(channelId) == true
}

/** channelId -> LX 平台代码；无匹配回退 WY（与原写死行为一致）。 */
private fun platformFor(channelId: String?): LxPlatform = when (channelId?.trim()?.lowercase()) {
    "netease", "wy", "cloud", "cloudmusic", "neteasecloudmusic" -> LxPlatform.WY
    "kugou", "kg" -> LxPlatform.KG
    "qq", "tx", "qqmusic", "tencent" -> LxPlatform.TX
    "kuwo", "kw" -> LxPlatform.KW
    "migu", "mg" -> LxPlatform.MG
    "qishui", "qs" -> LxPlatform.QS
    else -> LxPlatform.WY
}

/**
 * 音质回退：脚本 inited.sources[platform].qualitys 不含请求的音质时，
 * 选脚本声明的第一档（脚本没声明任何音质则保留请求值）。
 */
private fun PlayerManager.adjustQuality(platform: LxPlatform, requested: LxQuality): LxQuality {
    val repo = try {
        PlayerDependencies.repositories.lxSourceRepository
    } catch (_: Exception) {
        null
    } ?: return requested
    val declared = runCatching {
        repo.items.value
            .filter { it.enabled && it.state == LxSourceState.OK }
            .mapNotNull { it.info }
            .filter { it.supports(platform) }
            .flatMap { it.qualities(platform) }
            // 归一化：与 UI 选项(LxSourceResolver.lxQualityOptions)和 Repository 的比较保持一致，
            // 否则脚本声明 "FLAC"/" hires " 时会因大小写/空格不匹配而错误回退到第一档。
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
    }.getOrNull().orEmpty()
    if (declared.isEmpty() || requested.code in declared) return requested
    val first = declared.first() 
    return LxQuality.entries.firstOrNull { it.code == first } ?: requested
}

private fun PlayerManager.lxSourceResolver(): LxSourceResolver? {
    return try {
        val repo = PlayerDependencies.repositories.lxSourceRepository ?: return null
        LxSourceResolver(repo)
    } catch (_: Exception) {
        null
    }
}
