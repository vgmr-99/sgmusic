package moe.ouom.neriplayer.data.sync.host.extra

import android.content.Context
import moe.ouom.neriplayer.data.model.sync.SyncLxScriptEntry
import moe.ouom.neriplayer.data.model.sync.SyncLxScriptSnapshot
import moe.ouom.neriplayer.data.sync.extra.activeSyncedLxScripts
import moe.ouom.neriplayer.data.sync.extra.mergeSyncedLxScripts
import moe.ouom.neriplayer.data.sync.store.github.SecureTokenStorage
import moe.ouom.neriplayer.platform.lxsource.FileLxSourceStore
import moe.ouom.neriplayer.platform.lxsource.LxSourceStore

/** 本机 lx_sources.json 与同步快照之间的桥接，纯转换见 SyncLxScriptLocalLogic。 */
internal object SyncLxScriptLocalBridge {
    suspend fun readLocal(
        store: LxSourceStore,
        baseline: Map<String, SyncLxScriptEntry>
    ): List<SyncLxScriptEntry> = syncLxEntriesFrom(store.loadAll(), baseline)

    suspend fun buildSnapshot(
        context: Context,
        storage: SecureTokenStorage,
        enabled: Boolean,
        now: Long
    ): SyncLxScriptSnapshot? {
        if (!enabled) return null
        val store = FileLxSourceStore(context)
        val baseline = storage.getLxScriptSyncBaseline()
        val local = readLocal(store, baseline)
        val deletions = lxDeletionsWithMissingBaseline(
            baselineKeys = baseline.keys,
            localIds = local.mapTo(HashSet()) { it.id },
            existingDeletions = storage.getLxScriptSyncDeletions(),
            now = now
        )
        return lxScriptSnapshotOrNull(local, deletions, now)
    }

    suspend fun apply(
        context: Context,
        remote: SyncLxScriptSnapshot?,
        storage: SecureTokenStorage,
        expectedMutationVersion: Long,
        now: Long
    ): Boolean {
        val store = FileLxSourceStore(context)
        val baseline = storage.getLxScriptSyncBaseline()
        val local = readLocal(store, baseline)
        val deletions = lxDeletionsWithMissingBaseline(
            baselineKeys = baseline.keys,
            localIds = local.mapTo(HashSet()) { it.id },
            existingDeletions = storage.getLxScriptSyncDeletions(),
            now = now
        )
        val merged = mergeSyncedLxScripts(local, remote, baseline, deletions, now)
        if (storage.getSyncMutationVersion() != expectedMutationVersion) return false

        val existing = store.loadAll().associateBy { it.id }
        val active = activeSyncedLxScripts(merged)
        val restored = active.map { entry -> restoredLxSourceItem(entry, existing[entry.id]) }
        store.saveAll(restored)
        return syncExtraBoth(
            storage.mergeLxScriptSyncDeletions(lxTombstoneMap(merged.scripts))
        ) {
            storage.saveLxScriptSyncBaseline(active)
        }
    }
}
