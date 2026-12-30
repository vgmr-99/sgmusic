package moe.ouom.neriplayer.data.sync.host.extra

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import moe.ouom.neriplayer.data.model.sync.SyncPreferenceEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SyncSettingsLocalLogicTest {

    @Test
    fun `typeOf maps every supported type and rejects others`() {
        assertEquals(1, syncPreferenceTypeOf(true))
        assertEquals(2, syncPreferenceTypeOf(42))
        assertEquals(3, syncPreferenceTypeOf(1.5f))
        assertEquals(4, syncPreferenceTypeOf(42L))
        assertEquals(5, syncPreferenceTypeOf("text"))
        assertEquals(6, syncPreferenceTypeOf(setOf("a")))
        assertEquals(6, syncPreferenceTypeOf(HashSet(listOf("a"))))
        assertEquals(6, syncPreferenceTypeOf(emptySet<String>()))
        assertNull(syncPreferenceTypeOf(1.5))
        assertNull(syncPreferenceTypeOf(listOf("a")))
        assertNull(syncPreferenceTypeOf('c'))
    }

    @Test
    fun `encodeValue encodes scalars sets and rejects unsupported`() {
        assertEquals("true", encodeSyncPreferenceValue(true))
        assertEquals("42", encodeSyncPreferenceValue(42))
        assertEquals("1.5", encodeSyncPreferenceValue(1.5f))
        assertEquals("42", encodeSyncPreferenceValue(42L))
        assertEquals("text", encodeSyncPreferenceValue("text"))
        assertEquals("[\"a\",\"b\"]", encodeSyncPreferenceValue(linkedSetOf("a", "b")))
        assertEquals("[]", encodeSyncPreferenceValue(emptySet<String>()))
        // 非字符串元素按既有行为过滤掉
        assertEquals("[\"a\"]", encodeSyncPreferenceValue(linkedSetOf<Any>("a", 1, true)))
        assertNull(encodeSyncPreferenceValue(1.5))
        assertNull(encodeSyncPreferenceValue(listOf("a")))
    }

    @Test
    fun `entryOrNull filters excluded unsupported and oversize values`() {
        val baseline = mapOf("known" to SyncPreferenceEntry("known", 5, "old", 777L))
        assertEquals(
            SyncPreferenceEntry("known", 5, "new", 777L),
            syncPreferenceEntryOrNull("known", "new", baseline)
        )
        assertEquals(
            SyncPreferenceEntry("fresh", 2, "3", 0L),
            syncPreferenceEntryOrNull("fresh", 3, baseline)
        )
        assertNull(syncPreferenceEntryOrNull("sync_lx_scripts_enabled", true, baseline))
        assertNull(syncPreferenceEntryOrNull("background_image_uri", "file:///x", baseline))
        assertNull(syncPreferenceEntryOrNull("ratio", 1.5, baseline))
        assertNull(syncPreferenceEntryOrNull("huge", "x".repeat(8193), baseline))
        // 多字节字符按 UTF-8 字节数判定
        assertNull(syncPreferenceEntryOrNull("huge", "界".repeat(3000), baseline))
        assertEquals(
            SyncPreferenceEntry("edge", 5, "x".repeat(8192), 0L),
            syncPreferenceEntryOrNull("edge", "x".repeat(8192), baseline)
        )
    }

    @Test
    fun `entriesFrom sorts filters and caps at limit`() {
        val entries = syncPreferenceEntriesFrom(
            mapOf(
                "zeta" to 1,
                "alpha" to "a",
                "sync_settings_preferences_enabled" to true,
                "ratio" to 1.5
            ),
            mapOf("zeta" to SyncPreferenceEntry("zeta", 2, "0", 55L))
        )
        assertEquals(listOf("alpha", "zeta"), entries.map { it.key })
        assertEquals(55L, entries[1].updatedAt)
        assertEquals(0L, entries[0].updatedAt)

        val many = (0 until 300).associate { "k%03d".format(it) to it }
        val capped = syncPreferenceEntriesFrom(many, emptyMap())
        assertEquals(256, capped.size)
        assertEquals("k000", capped.first().key)
        assertEquals("k255", capped.last().key)
    }

    @Test
    fun `snapshotOrNull is null only for empty entries`() {
        assertNull(syncSettingsSnapshotOrNull(emptyList(), 100L))
        val entry = SyncPreferenceEntry("a", 5, "v", 1L)
        val snapshot = syncSettingsSnapshotOrNull(listOf(entry), 100L)
        assertEquals(listOf(entry), snapshot?.entries)
        assertEquals(100L, snapshot?.updatedAt)
    }

    @Test
    fun `decodeValue decodes every type and rejects invalid values`() {
        assertEquals(
            kotlin.Pair(booleanPreferencesKey("b"), true),
            decodeSyncPreferenceValue(SyncPreferenceEntry("b", 1, "true"))
        )
        assertEquals(
            kotlin.Pair(booleanPreferencesKey("b"), false),
            decodeSyncPreferenceValue(SyncPreferenceEntry("b", 1, "false"))
        )
        assertNull(decodeSyncPreferenceValue(SyncPreferenceEntry("b", 1, "yes")))
        assertEquals(
            kotlin.Pair(intPreferencesKey("i"), 42),
            decodeSyncPreferenceValue(SyncPreferenceEntry("i", 2, "42"))
        )
        assertNull(decodeSyncPreferenceValue(SyncPreferenceEntry("i", 2, "4.2")))
        assertEquals(
            kotlin.Pair(floatPreferencesKey("f"), 1.5f),
            decodeSyncPreferenceValue(SyncPreferenceEntry("f", 3, "1.5"))
        )
        assertNull(decodeSyncPreferenceValue(SyncPreferenceEntry("f", 3, "abc")))
        assertEquals(
            kotlin.Pair(longPreferencesKey("l"), 42L),
            decodeSyncPreferenceValue(SyncPreferenceEntry("l", 4, "42"))
        )
        assertNull(decodeSyncPreferenceValue(SyncPreferenceEntry("l", 4, "4.2")))
        assertEquals(
            kotlin.Pair(stringPreferencesKey("s"), "text"),
            decodeSyncPreferenceValue(SyncPreferenceEntry("s", 5, "text"))
        )
        assertEquals(
            kotlin.Pair(stringSetPreferencesKey("set"), setOf("a", "b")),
            decodeSyncPreferenceValue(SyncPreferenceEntry("set", 6, "[\"a\",\"b\",\"a\"]"))
        )
        assertEquals(
            kotlin.Pair(stringSetPreferencesKey("set"), emptySet<String>()),
            decodeSyncPreferenceValue(SyncPreferenceEntry("set", 6, "[]"))
        )
        assertNull(decodeSyncPreferenceValue(SyncPreferenceEntry("set", 6, "not json")))
        assertNull(decodeSyncPreferenceValue(SyncPreferenceEntry("set", 6, "[1]")))
        assertNull(decodeSyncPreferenceValue(SyncPreferenceEntry("x", 0, "v")))
        assertNull(decodeSyncPreferenceValue(SyncPreferenceEntry("x", 7, "v")))
    }

    @Test
    fun `encode then decode round trips every type`() {
        val values = listOf<Any>(false, -7, 2.5f, -9L, "hello", linkedSetOf("x", "y"))
        for (value in values) {
            val entry = syncPreferenceEntryOrNull("key", value, emptyMap())
            assertEquals(value, decodeSyncPreferenceValue(entry!!)?.second)
        }
    }

    @Test
    fun `writePlan removes vanished baseline keys and skips invalid entries`() {
        val plan = syncSettingsWritePlan(
            baselineKeys = setOf("keep", "gone", "also_gone"),
            entries = listOf(
                SyncPreferenceEntry("keep", 5, "v"),
                SyncPreferenceEntry("bad", 2, "not-a-number"),
                SyncPreferenceEntry("new", 1, "true")
            )
        )
        assertEquals(setOf("gone", "also_gone"), plan.removedKeys)
        assertEquals(
            listOf(kotlin.Pair(stringPreferencesKey("keep"), "v"), kotlin.Pair(booleanPreferencesKey("new"), true)),
            plan.writes
        )

        val empty = syncSettingsWritePlan(emptySet(), emptyList())
        assertEquals(emptySet<String>(), empty.removedKeys)
        assertEquals(emptyList<Any>(), empty.writes)
    }

    @Test
    fun `putIfChanged only writes absent or different values`() {
        val prefs = mutablePreferencesOf(stringPreferencesKey("s") to "same")
        prefs.putSyncPreferenceIfChanged(stringPreferencesKey("s"), "same")
        assertEquals("same", prefs[stringPreferencesKey("s")])
        prefs.putSyncPreferenceIfChanged(stringPreferencesKey("s"), "changed")
        assertEquals("changed", prefs[stringPreferencesKey("s")])
        prefs.putSyncPreferenceIfChanged(intPreferencesKey("i"), 7)
        assertEquals(7, prefs[intPreferencesKey("i")])
    }
}
