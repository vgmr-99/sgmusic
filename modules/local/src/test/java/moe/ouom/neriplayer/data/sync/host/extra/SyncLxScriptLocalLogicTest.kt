package moe.ouom.neriplayer.data.sync.host.extra

import moe.ouom.neriplayer.data.model.sync.SyncLxScriptEntry
import moe.ouom.neriplayer.platform.lxsource.LxSourceInfo
import moe.ouom.neriplayer.platform.lxsource.LxSourceItem
import moe.ouom.neriplayer.platform.lxsource.LxSourceState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncLxScriptLocalLogicTest {

    private fun item(
        id: String = "a",
        name: String = "a.js",
        scriptText: String = "script",
        enabled: Boolean = true,
        remark: String = ""
    ) = LxSourceItem(
        id = id,
        name = name,
        scriptText = scriptText,
        enabled = enabled,
        remark = remark
    )

    @Test
    fun `isSyncable requires non blank id and script`() {
        assertTrue(isSyncableLxItem(item()))
        assertFalse(isSyncableLxItem(item(id = "")))
        assertFalse(isSyncableLxItem(item(id = "  ")))
        assertFalse(isSyncableLxItem(item(scriptText = "")))
        assertFalse(isSyncableLxItem(item(scriptText = "  ")))
        assertFalse(isSyncableLxItem(item(id = "", scriptText = "")))
    }

    @Test
    fun `entriesFrom filters sorts caps and carries baseline timestamps`() {
        val entries = syncLxEntriesFrom(
            listOf(
                item(id = "zeta", remark = "z"),
                item(id = ""),
                item(id = "blank", scriptText = " "),
                item(id = "alpha", enabled = false)
            ),
            mapOf("zeta" to SyncLxScriptEntry(id = "zeta", updatedAt = 99L))
        )
        assertEquals(listOf("alpha", "zeta"), entries.map { it.id })
        assertEquals(0L, entries[0].updatedAt)
        assertFalse(entries[0].enabled)
        assertEquals(99L, entries[1].updatedAt)
        assertEquals("z", entries[1].remark)
        assertFalse(entries[1].deleted)

        val many = (0 until 30).map { item(id = "s%02d".format(29 - it)) }
        val capped = syncLxEntriesFrom(many, emptyMap())
        assertEquals(20, capped.size)
        // 上限在排序前按本机顺序截取，与既有行为一致
        assertEquals((10..29).map { "s%02d".format(it) }, capped.map { it.id })
    }

    @Test
    fun `deletions add missing baseline keys and keep existing tombstones`() {
        val deletions = lxDeletionsWithMissingBaseline(
            baselineKeys = setOf("keep", "gone"),
            localIds = setOf("keep"),
            existingDeletions = mapOf("old" to 10L, "gone" to 20L),
            now = 100L
        )
        assertEquals(mapOf("old" to 10L, "gone" to 100L), deletions)

        val unchanged = lxDeletionsWithMissingBaseline(
            baselineKeys = setOf("keep"),
            localIds = setOf("keep", "extra"),
            existingDeletions = mapOf("old" to 10L),
            now = 100L
        )
        assertEquals(mapOf("old" to 10L), unchanged)
    }

    @Test
    fun `tombstone entries sort newest first and cap at limit`() {
        val tombstones = lxTombstoneEntries(mapOf("a" to 10L, "b" to 30L, "c" to 20L))
        assertEquals(listOf("b", "c", "a"), tombstones.map { it.id })
        assertTrue(tombstones.all { it.deleted })
        assertEquals(listOf(30L, 20L, 10L), tombstones.map { it.updatedAt })

        val many = (0 until 100).associate { "d%03d".format(it) to it.toLong() }
        val capped = lxTombstoneEntries(many)
        assertEquals(64, capped.size)
        assertEquals("d099", capped.first().id)
        assertEquals("d036", capped.last().id)
    }

    @Test
    fun `snapshotOrNull is null only when no local and no tombstones`() {
        assertNull(lxScriptSnapshotOrNull(emptyList(), emptyMap(), 100L))

        val local = listOf(SyncLxScriptEntry(id = "a", scriptText = "s"))
        val withLocal = lxScriptSnapshotOrNull(local, emptyMap(), 100L)
        assertEquals(local, withLocal?.scripts)
        assertEquals(100L, withLocal?.updatedAt)

        val withTombstone = lxScriptSnapshotOrNull(emptyList(), mapOf("gone" to 50L), 100L)
        assertEquals(listOf("gone"), withTombstone?.scripts?.map { it.id })
        assertTrue(withTombstone!!.scripts.single().deleted)

        val both = lxScriptSnapshotOrNull(local, mapOf("gone" to 50L), 100L)
        assertEquals(listOf("a", "gone"), both?.scripts?.map { it.id })
    }

    @Test
    fun `sameContent compares name script enabled and remark`() {
        val entry = SyncLxScriptEntry(
            id = "a",
            name = "a.js",
            scriptText = "script",
            enabled = true,
            remark = "r"
        )
        assertTrue(sameLxScriptContent(entry, item(remark = "r")))
        assertFalse(sameLxScriptContent(entry, item(name = "b.js", remark = "r")))
        assertFalse(sameLxScriptContent(entry, item(scriptText = "other", remark = "r")))
        assertFalse(sameLxScriptContent(entry, item(enabled = false, remark = "r")))
        assertFalse(sameLxScriptContent(entry, item(remark = "other")))
    }

    @Test
    fun `restored item keeps runtime state only when content unchanged`() {
        val entry = SyncLxScriptEntry(
            id = "a",
            name = "a.js",
            scriptText = "script",
            enabled = false,
            remark = "r"
        )
        val info = LxSourceInfo()
        val current = item(enabled = false, remark = "r").copy(
            state = LxSourceState.OK,
            info = info,
            error = "warn"
        )
        val unchanged = restoredLxSourceItem(entry, current)
        assertEquals(LxSourceState.OK, unchanged.state)
        assertEquals(info, unchanged.info)
        assertEquals("warn", unchanged.error)
        assertFalse(unchanged.enabled)
        assertEquals("r", unchanged.remark)

        val changed = restoredLxSourceItem(entry.copy(scriptText = "new"), current)
        assertEquals(LxSourceState.INIT, changed.state)
        assertNull(changed.info)
        assertNull(changed.error)
        assertEquals("new", changed.scriptText)

        val added = restoredLxSourceItem(entry, null)
        assertEquals(LxSourceState.INIT, added.state)
        assertNull(added.info)
        assertNull(added.error)
        assertEquals("a.js", added.name)
    }

    @Test
    fun `tombstone map keeps only deleted entries`() {
        val map = lxTombstoneMap(
            listOf(
                SyncLxScriptEntry(id = "a", scriptText = "s", updatedAt = 1L),
                SyncLxScriptEntry(id = "b", deleted = true, updatedAt = 2L),
                SyncLxScriptEntry(id = "c", deleted = true, updatedAt = 3L)
            )
        )
        assertEquals(mapOf("b" to 2L, "c" to 3L), map)
        assertEquals(emptyMap<String, Long>(), lxTombstoneMap(emptyList()))
    }
}
