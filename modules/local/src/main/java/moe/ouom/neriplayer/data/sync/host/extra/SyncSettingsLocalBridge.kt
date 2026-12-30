package moe.ouom.neriplayer.data.sync.host.extra

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.first
import moe.ouom.neriplayer.data.model.sync.SyncPreferenceEntry
import moe.ouom.neriplayer.data.model.sync.SyncSettingsSnapshot
import moe.ouom.neriplayer.data.settings.dataStore
import moe.ouom.neriplayer.data.sync.extra.mergeSyncedSettings
import moe.ouom.neriplayer.data.sync.store.github.SecureTokenStorage

/** 主设置 DataStore 与同步快照之间的类型安全桥接，纯转换见 SyncSettingsLocalLogic。 */
internal object SyncSettingsLocalBridge {
    suspend fun readLocal(context: Context, baseline: Map<String, SyncPreferenceEntry>): List<SyncPreferenceEntry> {
        val prefs = context.dataStore.data.first()
        return syncPreferenceEntriesFrom(
            prefs.asMap().entries.associate { it.key.name to it.value },
            baseline
        )
    }

    suspend fun buildSnapshot(
        context: Context,
        storage: SecureTokenStorage,
        enabled: Boolean,
        now: Long
    ): SyncSettingsSnapshot? {
        if (!enabled) return null
        return syncSettingsSnapshotOrNull(
            readLocal(context, storage.getSettingsSyncBaseline()),
            now
        )
    }

    /** 按三方合并结果写回本机设置；若合并期间本机设置版本变化则放弃本次写入。 */
    suspend fun apply(
        context: Context,
        remote: SyncSettingsSnapshot?,
        storage: SecureTokenStorage,
        expectedMutationVersion: Long,
        now: Long
    ): Boolean {
        val baseline = storage.getSettingsSyncBaseline()
        val local = readLocal(context, baseline)
        val merged = mergeSyncedSettings(local, remote, baseline, now)
        val baselineKeys = baseline.keys
        var conflict = false
        context.dataStore.edit { prefs ->
            if (storage.getSyncMutationVersion() != expectedMutationVersion) {
                conflict = true
                return@edit
            }
            val plan = syncSettingsWritePlan(baselineKeys, merged.entries)
            plan.removedKeys.forEach { key ->
                prefs.remove(booleanPreferencesKey(key))
            }
            plan.writes.forEach { (key, value) ->
                prefs.putSyncPreferenceIfChanged(key, value)
            }
        }
        if (conflict) return false
        return storage.saveSettingsSyncBaseline(merged.entries)
    }
}
