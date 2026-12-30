package moe.ouom.neriplayer.data.sync.host.extra

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import kotlinx.coroutines.test.runTest
import moe.ouom.neriplayer.data.model.sync.SyncData
import moe.ouom.neriplayer.data.model.sync.SyncLxScriptSnapshot
import moe.ouom.neriplayer.data.model.sync.SyncSettingsSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncExtraLocalGateTest {

    @Test
    fun `applyIfEnabled skips when disabled or unreadable`() = runTest {
        var calls = 0
        assertTrue(applySyncExtraIfEnabled(null) { calls++; false })
        assertTrue(applySyncExtraIfEnabled(false) { calls++; false })
        assertEquals(0, calls)
        assertFalse(applySyncExtraIfEnabled(true) { calls++; false })
        assertTrue(applySyncExtraIfEnabled(true) { calls++; true })
        assertEquals(2, calls)
    }

    @Test
    fun `both short circuits when first step fails`() {
        var calls = 0
        assertFalse(syncExtraBoth(false) { calls++; true })
        assertEquals(0, calls)
        assertFalse(syncExtraBoth(true) { calls++; false })
        assertTrue(syncExtraBoth(true) { calls++; true })
        assertEquals(2, calls)
    }

    @Test
    fun `withSnapshots returns core untouched when prefs unreadable`() = runTest {
        val core = SyncData()
        var calls = 0
        val result = withSyncExtraSnapshots(
            core = core,
            prefs = null,
            settingsKey = booleanPreferencesKey("settings"),
            lxKey = booleanPreferencesKey("lx"),
            buildSettings = { calls++; SyncSettingsSnapshot(updatedAt = 1L) },
            buildLx = { calls++; SyncLxScriptSnapshot(updatedAt = 2L) }
        )
        assertSame(core, result)
        assertEquals(0, calls)
    }

    @Test
    fun `withSnapshots defaults settings on and lx off`() = runTest {
        val seen = mutableListOf<Boolean>()
        val result = withSyncExtraSnapshots(
            core = SyncData(),
            prefs = preferencesOf(),
            settingsKey = booleanPreferencesKey("settings"),
            lxKey = booleanPreferencesKey("lx"),
            buildSettings = { enabled -> seen += enabled; SyncSettingsSnapshot(updatedAt = 1L) },
            buildLx = { enabled -> seen += enabled; SyncLxScriptSnapshot(updatedAt = 2L) }
        )
        assertEquals(listOf(true, false), seen)
        assertEquals(1L, result.settingsPreferences?.updatedAt)
        assertEquals(2L, result.lxScripts?.updatedAt)
    }

    @Test
    fun `withSnapshots passes stored switch values through`() = runTest {
        val seen = mutableListOf<Boolean>()
        val result = withSyncExtraSnapshots(
            core = SyncData(),
            prefs = preferencesOf(
                booleanPreferencesKey("settings") to false,
                booleanPreferencesKey("lx") to true
            ),
            settingsKey = booleanPreferencesKey("settings"),
            lxKey = booleanPreferencesKey("lx"),
            buildSettings = { enabled -> seen += enabled; null },
            buildLx = { enabled -> seen += enabled; null }
        )
        assertEquals(listOf(false, true), seen)
        assertNull(result.settingsPreferences)
        assertNull(result.lxScripts)
    }
}
