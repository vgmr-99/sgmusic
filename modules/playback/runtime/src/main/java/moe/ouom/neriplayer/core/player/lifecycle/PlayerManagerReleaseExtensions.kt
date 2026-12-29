@file:androidx.annotation.OptIn(
    markerClass = [androidx.media3.common.util.UnstableApi::class, androidx.media3.common.util.ExperimentalApi::class]
)

package moe.ouom.neriplayer.core.player.lifecycle

import androidx.media3.common.Player
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import moe.ouom.neriplayer.common.logging.NPLogger
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.core.player.audio.focus.StartupAudioFocusController
import moe.ouom.neriplayer.core.player.audio.reactive.AudioReactive
import moe.ouom.neriplayer.core.player.lyrics.FloatingLyricsOverlayManager
import moe.ouom.neriplayer.core.player.lyrics.clearExternalBluetoothLyricLine
import moe.ouom.neriplayer.core.player.lyrics.releaseLiveLyricSurfaces
import moe.ouom.neriplayer.core.player.network.PlaybackNetworkResumeOwner
import moe.ouom.neriplayer.core.player.usb.session.UsbExclusiveSessionController
import moe.ouom.neriplayer.core.player.usb.system.UsbExclusiveSystemSoundGuard
import moe.ouom.neriplayer.lyrics.lyricon.LyriconManager

internal fun PlayerManager.logPlaybackReleaseBegin() {
    NPLogger.d(
        "NERI-PlayerManager",
        "release(): begin, currentSong=${_currentSongFlow.value?.name}, queueSize=${currentPlaylist.size}, currentIndex=$currentIndex, isPlaying=${_isPlayingFlow.value}, mediaUrl=${_currentMediaUrl.value}, stack=[${debugStackHint()}]"
    )
}

private fun cancelJobForRelease(job: Job?) {
    job?.cancel()
}

internal fun PlayerManager.preparePlaybackRelease() {
    updateResumePlaybackRequested(false)
    playbackTransportOwner.resetForRelease()
    cancelPlaybackStartupWatchdog(reason = "release")
    resetPlaybackRuntimeWatchdog(reason = "release")
    PlaybackNetworkResumeOwner.disarm("release")
    clearActivePlaybackCandidates()
    StartupAudioFocusController.release("player_release")

    audioDeviceRouteOwner.release()
}

internal fun PlayerManager.stopPlaybackForRelease() {
    stopProgressUpdates()
    cancelVolumeFade(resetToFull = true)
    clearAudioRouteMuteSuppression(
        reason = "release",
        preserveExplicitRestore = false
    )
    cancelPendingPauseRequest(resetVolumeToFull = true)
    audioDeviceRouteOwner.cancelBluetoothDisconnectPause()
    flushPlaybackStatsAsync("release", stopTracking = true)
}

internal fun PlayerManager.releaseUsbSessionsAndJobs() {
    playbackSoundOwner.cancelPersistenceForRelease()
    usbPlaybackRouteOwner.release()
}

internal fun PlayerManager.releaseMediaJobsAndLyrics(): Unit = synchronized(this) {
    cancelJobForRelease(playJob)
    playJob = null
    cancelJobForRelease(currentGenericUrlPrefetchJob)
    currentGenericUrlPrefetchJob = null
    currentGenericUrlPrefetchKey = null
    genericUrlPrefetchCache.clear()
    cancelLyriconUpdate()
    cancelJobForRelease(externalBluetoothLyricsLoadJob)
    externalBluetoothLyricsLoadJob = null
    cancelJobForRelease(externalBluetoothTranslationLoadJob)
    externalBluetoothTranslationLoadJob = null
    externalBluetoothLyrics = emptyList()
    externalBluetoothPreferredLyricSource = null
    floatingTranslatedLyrics = emptyList()
    floatingTranslationMatchesByIndex = emptyMap()
    externalBluetoothLyricsSongKey = null
    externalBluetoothLyricsEnabled = false
    externalBluetoothTranslationEnabled = false
    carUcarLyricsEnabled = false
    dynamicIslandLyricsEnabled = false
    floatingLyricsEnabled = false
    floatingLyricsShowTranslation = true
    statusBarLyricsEnable = false
    clearExternalBluetoothLyricLine()
    releaseLiveLyricSurfaces()
    FloatingLyricsOverlayManager.release()
    LyriconManager.release()
}

private fun PlayerManager.stopAudioOutputRouteMonitor() {
    audioOutputRouteMonitor?.stop()
    audioOutputRouteMonitor = null
}

internal fun PlayerManager.releasePlayerEngine() {
    releasePlayerIfInitialized()
    playbackSoundOwner.releaseEngine()
    stopAudioOutputRouteMonitor()
    _playWhenReadyFlow.value = false
    _playerPlaybackStateFlow.value = Player.STATE_IDLE
    releaseMediaCache()
    closeConditionalHttpFactory()
    conditionalHttpFactory = null
}

private fun PlayerManager.releasePlayerIfInitialized() {
    if (isPlayerInitialized()) {
        runCatching { player.stop() }
        player.release()
    }
}

private fun PlayerManager.closeConditionalHttpFactory() {
    conditionalHttpFactory?.close()
}

internal fun PlayerManager.releasePlaybackScopes() {
    mainScope.cancel()
    playbackStatsOwner.cancelSharedScopeAfterWrites()
}

internal fun PlayerManager.clearPlaybackStateAfterRelease() {
    _isPlayingFlow.value = false
    _currentMediaUrl.value = null
    _currentPlaybackAudioInfo.value = null
    currentMediaUrlResolvedAtMs = 0L
    setCurrentSongForPlayback(null)
    publishCurrentQueue(emptyList(), -1)
    clearPendingSeekPosition()
    _playbackPositionMs.value = 0L

    consecutivePlayFailures = 0
}

internal fun PlayerManager.finishPlaybackRelease() {
    initialized = false
    _localPlaylistsReadyFlow.value = false
    AudioReactive.setEnabledChangeListener(null)
    lastRequiresPcmAudioProcessing = null
    runCatching { closeConditionalHttpFactory() }
        .onFailure { NPLogger.w("NERI-PlayerManager", "release(): final conditional factory close failed", it) }
    conditionalHttpFactory = null
    UsbExclusiveSessionController.forceStopAllSessions("player_release_finally")
    UsbExclusiveSystemSoundGuard.forceRelease(application, "player_release_finally")
    StartupAudioFocusController.forceRelease("player_release_finally")
}
