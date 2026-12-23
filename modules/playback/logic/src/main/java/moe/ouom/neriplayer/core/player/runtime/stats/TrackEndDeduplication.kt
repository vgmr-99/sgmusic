package moe.ouom.neriplayer.core.player.runtime.stats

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
 * File: moe.ouom.neriplayer.core.player/TrackEndDeduplication
 * Updated: 2026/3/23
 */

import moe.ouom.neriplayer.data.model.SongItem

const val PENDING_TRACK_END_DEDUPLICATION_KEY = "__pending_track_end__"

const val TRACK_END_DEDUPLICATION_WINDOW_MS = 500L

fun trackEndDeduplicationKey(
    mediaId: String?,
    fallbackSongKey: String?
): String {
    return mediaId ?: fallbackSongKey ?: PENDING_TRACK_END_DEDUPLICATION_KEY
}

fun trackEndKeyForSong(
    mediaId: String?,
    song: SongItem?,
    songKey: (SongItem) -> String
): String = trackEndDeduplicationKey(mediaId, song?.let(songKey))

fun shouldHandleTrackEnd(
    lastHandledKey: String?,
    currentKey: String
): Boolean {
    return lastHandledKey != currentKey
}

fun shouldSkipDuplicateTrackEnd(
    repeatOne: Boolean,
    lastHandledKey: String?,
    currentKey: String
): Boolean = !repeatOne && !shouldHandleTrackEnd(lastHandledKey, currentKey)

// 同 key 去重只在过近窗口内成立：无时间界的丢弃会让同曲目合法重播（repeat-all 单曲/
// 队列内重复曲目且上次推进未装载新媒体时）被永久吞掉，失败上限永远凑不齐
fun shouldAcceptTrackEndIdentity(
    repeatOne: Boolean,
    lastHandledKey: String?,
    currentKey: String,
    elapsedMs: Long,
    windowMs: Long
): Boolean = !(shouldSkipDuplicateTrackEnd(repeatOne, lastHandledKey, currentKey) &&
    elapsedMs < windowMs)

// 只丢弃同一曲目的过近重复事件；不同曲目快速连续结束（如连续不可解码）必须逐首计数
fun shouldAcceptTrackEndTiming(
    lastHandledKey: String?,
    currentKey: String,
    elapsedMs: Long,
    windowMs: Long
): Boolean = !(elapsedMs < windowMs && currentKey == lastHandledKey)

enum class TrackEndOutcome {
    NORMAL_END,
    FAILURE_ADVANCE,
    FAILURE_STOP
}

// 有真实进度推进才算正常结束；无进度结束按失败计数，递增后达到上限则停止而非继续推进
fun trackEndOutcome(
    progressReported: Boolean,
    consecutiveFailuresAfterIncrement: Int,
    maxConsecutiveFailures: Int
): TrackEndOutcome = when {
    progressReported -> TrackEndOutcome.NORMAL_END
    consecutiveFailuresAfterIncrement >= maxConsecutiveFailures -> TrackEndOutcome.FAILURE_STOP
    else -> TrackEndOutcome.FAILURE_ADVANCE
}
