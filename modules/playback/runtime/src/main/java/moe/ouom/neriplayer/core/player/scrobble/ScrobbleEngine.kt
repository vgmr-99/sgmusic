package moe.ouom.neriplayer.core.player.scrobble

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import moe.ouom.neriplayer.common.logging.NPLogger
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.data.settings.SettingsRepository
import moe.ouom.neriplayer.platform.scrobble.ScrobbleClient
import moe.ouom.neriplayer.platform.scrobble.ScrobbleCredentials
import moe.ouom.neriplayer.platform.scrobble.ScrobblePolicy
import moe.ouom.neriplayer.platform.scrobble.ScrobbleTrack

/**
 * Scrobble 引擎（批次 C3）：轮询播放状态累计真实收听时长，
 * 开始播放发 Now Playing，达到 [ScrobblePolicy] 阈值提交一次。
 * 暂停不计时；切歌重置；同一首重播（单曲循环回到开头）视为新的一次。
 */
internal object ScrobbleEngine {

    @Volatile private var started: Boolean = false
    @Volatile private var enabled: Boolean = false
    @Volatile private var credentials: ScrobbleCredentials = ScrobbleCredentials()
    private val client = ScrobbleClient()

    fun start(scope: CoroutineScope, settingsRepo: SettingsRepository) {
        if (started) return
        started = true
        scope.launch {
            settingsRepo.scrobbleEnabledFlow.collect { enabled = it }
        }
        scope.launch {
            settingsRepo.scrobbleCredentialsFlow.collect { credentials = it }
        }
        scope.launch { runLoop() }
    }

    private suspend fun runLoop() {
        var currentKey: String? = null
        var track: ScrobbleTrack? = null
        var listenedMs = 0L
        var submitted = false
        var nowPlayingSent = false
        var lastTickMs = System.currentTimeMillis()
        var lastPositionMs = 0L

        while (true) {
            delay(TICK_MS)
            val nowMs = System.currentTimeMillis()
            val elapsedMs = (nowMs - lastTickMs).coerceIn(0L, TICK_MS * 2)
            lastTickMs = nowMs
            if (!enabled || !credentials.anyReady) {
                currentKey = null
                continue
            }
            val song = PlayerManager.currentSongFlow.value
            val isPlaying = PlayerManager.isPlayingFlow.value
            val positionMs = PlayerManager.playbackPositionFlow.value
            val key = song?.let { "${it.id}:${it.name}:${it.artist}" }

            val restartedSameSong = key != null && key == currentKey &&
                positionMs + RESTART_JUMP_MS < lastPositionMs && positionMs < RESTART_JUMP_MS
            if (key != currentKey || restartedSameSong) {
                currentKey = key
                listenedMs = 0L
                submitted = false
                nowPlayingSent = false
                track = song?.let {
                    ScrobbleTrack(
                        artist = it.customArtist ?: it.artist,
                        title = it.customName ?: it.name,
                        album = it.album,
                        durationMs = maxOf(it.durationMs, PlayerManager.playbackDurationFlow.value),
                        startedAtEpochSec = nowMs / 1000
                    )
                }
            }
            lastPositionMs = positionMs
            val currentTrack = track ?: continue
            if (!isPlaying) continue

            if (!nowPlayingSent &&
                ScrobblePolicy.isEligible(
                    currentTrack.durationMs, currentTrack.artist, currentTrack.title
                )
            ) {
                nowPlayingSent = true
                val snapshot = credentials
                PlayerManager.ioScope.launch {
                    client.updateNowPlaying(snapshot, currentTrack)
                }
            }

            listenedMs += elapsedMs
            if (!submitted && ScrobblePolicy.shouldScrobble(
                    currentTrack.durationMs, listenedMs,
                    currentTrack.artist, currentTrack.title
                )
            ) {
                submitted = true
                val snapshot = credentials
                PlayerManager.ioScope.launch {
                    val ok = client.scrobble(snapshot, currentTrack)
                    NPLogger.d(
                        "NERI-Scrobble",
                        "scrobble ${currentTrack.artist} - ${currentTrack.title} ok=$ok"
                    )
                }
            }
        }
    }

    private const val TICK_MS: Long = 5_000L
    private const val RESTART_JUMP_MS: Long = 10_000L
}
