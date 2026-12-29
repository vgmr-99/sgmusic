package moe.ouom.neriplayer.data.sync.store.state.extra

import moe.ouom.neriplayer.data.model.sync.SyncLxScriptEntry
import moe.ouom.neriplayer.data.model.sync.SyncPreferenceEntry
import moe.ouom.neriplayer.data.sync.extra.SyncExtraLimits
import moe.ouom.neriplayer.data.sync.store.state.SyncDeletionStateStorage
import moe.ouom.neriplayer.data.sync.store.state.SyncMutationVersionStore
import moe.ouom.neriplayer.data.sync.store.testing.MemorySyncPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncExtraContentStateStoreTest {
    @Test fun baselinesRoundTripAndSanitizeOnSave() {
        val prefs = MemorySyncPreferences()
        val store = store(prefs)
        assertTrue(store.settingsBaseline().isEmpty())
        assertTrue(store.lxScriptBaseline().isEmpty())

        assertTrue(
            store.saveSettingsBaseline(
                listOf(
                    SyncPreferenceEntry("theme", 5, "dark", 10L),
                    SyncPreferenceEntry("background_image_uri", 5, "content://x", 10L)
                )
            )
        )
        assertEquals(setOf("theme"), store(prefs.restart()).settingsBaseline().keys)

        assertTrue(store.saveSettingsBaseline(emptyList()))
        assertTrue(store.settingsBaseline().isEmpty())

        assertTrue(
            store.saveLxScriptBaseline(
                listOf(
                    SyncLxScriptEntry(id = "a", name = "a.js", scriptText = "return 1", updatedAt = 10L),
                    SyncLxScriptEntry(id = "big", name = "big.js", scriptText = "x".repeat(600_000), updatedAt = 10L)
                )
            )
        )
        assertEquals(setOf("a"), store(prefs.restart()).lxScriptBaseline().keys)

        assertTrue(store.saveLxScriptBaseline(emptyList()))
        assertTrue(store.lxScriptBaseline().isEmpty())
    }

    @Test fun corruptBaselinesAndDeletionsFallBackToEmpty() {
        val prefs = MemorySyncPreferences(
            mapOf(
                "sync_extra_settings_baseline" to "{not-json",
                "sync_extra_lx_baseline" to "{not-json",
                "sync_extra_lx_deletions" to "{not-json"
            )
        )
        val store = store(prefs)
        assertTrue(store.settingsBaseline().isEmpty())
        assertTrue(store.lxScriptBaseline().isEmpty())
        assertTrue(store.lxDeletions().isEmpty())
    }

    @Test fun lxDeletionsMergeCapAndSkipUnchangedCommits() {
        val prefs = MemorySyncPreferences()
        val store = store(prefs)
        assertTrue(store.lxDeletions().isEmpty())

        assertTrue(store.mergeLxDeletions(mapOf("a" to 10L, "" to 20L, "b" to 0L)))
        assertEquals(mapOf("a" to 10L), store.lxDeletions())
        assertEquals(1L, SyncMutationVersionStore(prefs.preferences).getSyncMutationVersion())

        // 无变化时直接返回，不再提交、也不推进同步版本。
        val commits = prefs.commits.size
        assertTrue(store.mergeLxDeletions(mapOf("a" to 10L)))
        assertEquals(commits, prefs.commits.size)
        assertEquals(1L, SyncMutationVersionStore(prefs.preferences).getSyncMutationVersion())

        val many = (1..SyncExtraLimits.MAX_LX_DELETIONS + 5).associate { "id-$it" to it.toLong() }
        assertTrue(store.mergeLxDeletions(many))
        val capped = store(prefs.restart()).lxDeletions()
        assertEquals(SyncExtraLimits.MAX_LX_DELETIONS, capped.size)
        assertEquals(
            (SyncExtraLimits.MAX_LX_DELETIONS + 5).toLong(),
            capped.values.maxOrNull()
        )
    }

    @Test fun lxDeletionsCleanupWithoutIncomingDoesNotBumpVersion() {
        val prefs = MemorySyncPreferences(
            mapOf("sync_extra_lx_deletions" to """{"":10,"a":5,"b":-1}""")
        )
        val store = store(prefs)
        assertEquals(mapOf("" to 10L, "a" to 5L), store.lxDeletions())
        assertTrue(store.mergeLxDeletions(emptyMap()))
        assertEquals(mapOf("a" to 5L), store.lxDeletions())
        assertEquals(0L, SyncMutationVersionStore(prefs.preferences).getSyncMutationVersion())
    }

    private fun store(prefs: MemorySyncPreferences) =
        SyncExtraContentStateStore(prefs.preferences, SyncDeletionStateStorage(prefs.preferences))
}
