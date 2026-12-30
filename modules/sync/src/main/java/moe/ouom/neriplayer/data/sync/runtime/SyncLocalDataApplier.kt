package moe.ouom.neriplayer.data.sync.runtime

import moe.ouom.neriplayer.data.model.sync.SyncData

class SyncLocalDataApplier(private val host: SyncLocalApplyHost) {
    suspend fun apply(
        data: SyncData,
        remoteChanged: Boolean,
        expectedMutationVersion: Long,
        applyPlayback: suspend () -> Boolean = { true }
    ): Boolean {
        if (!applyContainers(data, remoteChanged, expectedMutationVersion, applyPlayback)) return false
        host.applyStatistics(data)
        return applyExtras(data, expectedMutationVersion)
    }

    private suspend fun applyContainers(
        data: SyncData,
        remoteChanged: Boolean,
        expectedMutationVersion: Long,
        applyPlayback: suspend () -> Boolean
    ): Boolean {
        // 永久恢复记录先落盘，后续容器写入中断也不能失去防回流依据
        if (!host.applyDeletions(data, expectedMutationVersion)) return false
        if (!host.applyPlaylists(data, expectedMutationVersion)) return false
        if (!host.applyFavorites(data, expectedMutationVersion)) return false
        if (!host.applyHistory(data, remoteChanged, expectedMutationVersion)) return false
        return applyPlayback()
    }

    private suspend fun applyExtras(
        data: SyncData,
        expectedMutationVersion: Long
    ): Boolean {
        if (!host.applyVideoSkipRules(data, expectedMutationVersion)) return false
        if (!host.applySyncedSettings(data, expectedMutationVersion)) return false
        return host.applySyncedLxScripts(data, expectedMutationVersion)
    }
}
