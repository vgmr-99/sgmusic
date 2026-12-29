package moe.ouom.neriplayer.core.player.policy.audio

/**
 * 静音跳过策略: 是否允许把 Media3 内置的 skip-silence 处理打开。
 *
 * 实际的静音检测与缩短由 ExoPlayer 音频链里的 SilenceSkippingAudioProcessor
 * 完成(阈值约 -30 dBFS 峰值、最短静音 100ms、保留至多 2s), 它按媒体时间
 * 推进位置, 因此歌词与进度不需要额外修正, 也不需要 seek。
 * 这里只做开关层面的守卫, 避免在不合适的场景打开:
 * - 直播/电台: 位置语义不同, 跳过会不断追赶直播边缘;
 * - 一起听: 本地跳过会让各端位置漂移;
 * - 短曲/时长未知: 静音占比高, 容易把整首歌切碎。
 */
const val SILENCE_SKIP_MIN_TRACK_DURATION_MS = 30_000L

fun resolveSilenceSkipEnabled(
    settingEnabled: Boolean,
    isLive: Boolean,
    durationMs: Long,
    listenTogetherActive: Boolean
): Boolean {
    if (!settingEnabled) return false
    if (isLive) return false
    if (listenTogetherActive) return false
    return durationMs >= SILENCE_SKIP_MIN_TRACK_DURATION_MS
}

/** 只在目标值变化时才写播放器, 避免进度 tick 反复切换处理器造成抖动。 */
fun shouldApplySilenceSkipChange(applied: Boolean?, desired: Boolean): Boolean =
    applied != desired
