@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package moe.ouom.neriplayer.core.player.playback

import androidx.media3.common.Player
import moe.ouom.neriplayer.common.logging.NPLogger
import moe.ouom.neriplayer.core.player.PlayerManager

internal fun PlayerManager.logQueueStopStart(clearMediaUrl: Boolean) {
    NPLogger.d(
        "NERI-PlayerManager",
        "stopPlaybackPreservingQueue(): clearMediaUrl=$clearMediaUrl, queueSize=${currentPlaylist.size}, currentIndex=$currentIndex, currentSong=${currentSongNameForProgressLog()}, mediaUrlPresent=${hasQueueStopMediaUrl()}, stack=[${debugStackHint()}]"
    )
}

internal fun PlayerManager.cancelActivePlayForQueueStop() {
    playJob?.cancel()
    playJob = null
}

internal fun PlayerManager.cancelPrefetchForQueueStop() {
    currentYouTubePrefetchJob?.cancel()
    currentYouTubePrefetchJob = null
    currentYouTubePrefetchVideoIds = emptySet()
}

internal fun PlayerManager.stopPlayerForQueuePreservation() {
    runCatching { player.playWhenReady = false }
    runCatching { player.stop() }
    runCatching { player.clearMediaItems() }
    _isPlayingFlow.value = false
    pauseLyriconIfEnabled()
    _playWhenReadyFlow.value = false
    _playerPlaybackStateFlow.value = Player.STATE_IDLE
    clearPendingSeekPosition()
    _playbackPositionMs.value = 0L
}

internal fun PlayerManager.restoreQueueAfterStop(clearMediaUrl: Boolean) {
    if (currentPlaylist.isEmpty()) clearEmptyQueueAfterStop()
    else restoreNonemptyQueueAfterStop(clearMediaUrl)
}

private fun PlayerManager.clearEmptyQueueAfterStop() {
    clearRestoredPlayback()
    currentIndex = -1
    setCurrentSongForPlayback(null)
    clearQueueStopMediaUrl()
}

private fun PlayerManager.restoreNonemptyQueueAfterStop(clearMediaUrl: Boolean) {
    currentIndex = currentIndex.coerceIn(0, currentPlaylist.lastIndex)
    setCurrentSongForPlayback(currentPlaylist.getOrNull(currentIndex))
    if (clearMediaUrl) clearQueueStopMediaUrl()
}

private fun PlayerManager.clearQueueStopMediaUrl() {
    _currentMediaUrl.value = null
    _currentPlaybackAudioInfo.value = null
    currentMediaUrlResolvedAtMs = 0L
}

internal fun PlayerManager.logQueueStopComplete() {
    NPLogger.d(
        "NERI-PlayerManager",
        "stopPlaybackPreservingQueue(): completed, queueSize=${currentPlaylist.size}, currentIndex=$currentIndex, retainedSong=${currentSongNameForProgressLog()}, mediaUrlPresent=${hasQueueStopMediaUrl()}"
    )
}

private fun PlayerManager.currentSongNameForProgressLog(): String? = _currentSongFlow.value?.name

private fun PlayerManager.hasQueueStopMediaUrl(): Boolean = hasNonBlankMediaUrl(_currentMediaUrl.value)

