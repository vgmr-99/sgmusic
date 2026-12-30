@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package moe.ouom.neriplayer.data.sync.extra

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.encodeToByteArray
import kotlinx.serialization.protobuf.ProtoBuf
import moe.ouom.neriplayer.data.model.sync.SyncData
import moe.ouom.neriplayer.data.model.sync.SyncLxScriptEntry
import moe.ouom.neriplayer.data.model.sync.SyncLxScriptSnapshot
import moe.ouom.neriplayer.data.model.sync.SyncPlaybackStatBucket
import moe.ouom.neriplayer.data.model.sync.SyncPreferenceEntry
import moe.ouom.neriplayer.data.model.sync.SyncSettingsSnapshot
import moe.ouom.neriplayer.data.model.sync.SyncTrackStat
import moe.ouom.neriplayer.data.sync.archive.SyncArchiveRecords
import moe.ouom.neriplayer.data.sync.runtime.dataset.SyncPlaybackBucketOrder
import moe.ouom.neriplayer.data.sync.runtime.dataset.SyncPlaybackCursor
import moe.ouom.neriplayer.data.sync.runtime.dataset.SyncPlaybackSink
import moe.ouom.neriplayer.data.sync.runtime.dataset.SyncPlaybackSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class SyncExtraMergeTest {
    private fun pref(key: String, value: String, updatedAt: Long = 10L) =
        SyncPreferenceEntry(key, 5, value, updatedAt)

    private fun script(id: String, text: String, enabled: Boolean = true, updatedAt: Long = 10L) =
        SyncLxScriptEntry(id = id, name = "$id.js", scriptText = text, enabled = enabled, updatedAt = updatedAt)

    @Test fun settingsMergeUsesBaselineForThreeWayMerge() {
        val baseline = mapOf("a" to pref("a", "old"), "b" to pref("b", "old"), "c" to pref("c", "old"))
        val local = listOf(pref("a", "local", 0L), pref("b", "old", 0L), pref("c", "local", 0L))
        val remote = SyncSettingsSnapshot(listOf(pref("a", "old", 10L), pref("b", "remote", 20L), pref("c", "remote", 30L)))
        val merged = mergeSyncedSettings(local, remote, baseline, now = 100L).entries.associateBy { it.key }
        assertEquals("local", merged["a"]!!.value) // 仅本机变化
        assertEquals("remote", merged["b"]!!.value) // 仅远端变化
        assertEquals("local", merged["c"]!!.value) // 双方冲突，本机优先
        assertTrue(merged["a"]!!.updatedAt >= 100L)
    }

    @Test fun settingsMergePropagatesClearedKeyAndExcludesDeviceKeys() {
        val baseline = mapOf("a" to pref("a", "value"), "background_image_uri" to pref("background_image_uri", "content://x"))
        val local = listOf(pref("background_image_uri", "content://x", 0L))
        val remote = SyncSettingsSnapshot(listOf(pref("a", "value", 10L)))
        val merged = mergeSyncedSettings(local, remote, baseline, now = 100L)
        assertTrue(merged.entries.isEmpty())
        val sanitized = sanitizeSyncedSettings(
            SyncSettingsSnapshot(listOf(pref("download_directory_uri", "content://d"), pref("theme", "dark", 5L)))
        )
        assertEquals(listOf("theme"), sanitized!!.entries.map { it.key })
    }

    @Test fun lxScriptsMergeHandlesAddUpdateDeleteAndConflict() {
        val baseline = mapOf("keep" to script("keep", "v1"), "gone" to script("gone", "v1"), "conflict" to script("conflict", "v1"))
        val local = listOf(
            script("keep", "v1", updatedAt = 0L),
            script("conflict", "local", updatedAt = 0L),
            script("added", "new", updatedAt = 0L)
        )
        val remote = SyncLxScriptSnapshot(
            listOf(
                script("keep", "v1", updatedAt = 10L),
                script("gone", "v1", updatedAt = 10L),
                script("conflict", "remote", updatedAt = 20L),
                script("added", "new", updatedAt = 20L),
                SyncLxScriptEntry(id = "removedRemote", deleted = true, updatedAt = 20L)
            )
        )
        val merged = mergeSyncedLxScripts(local, remote, baseline, mapOf("gone" to 50L), now = 100L).scripts.associateBy { it.id }
        assertEquals("v1", merged["keep"]!!.scriptText)
        assertEquals(true, merged["gone"]!!.deleted) // 本机删除传播
        assertEquals(true, merged["removedRemote"]!!.deleted) // 远端删除传播
        assertEquals("local", merged["conflict"]!!.scriptText)
        assertEquals("new", merged["added"]!!.scriptText)
    }

    @Test fun sanitizeRejectsOversizedScripts() {
        val big = "x".repeat(SyncExtraLimits.MAX_LX_SCRIPT_BYTES + 1)
        assertNull(sanitizeSyncedLxScripts(SyncLxScriptSnapshot(listOf(script("big", big)))))
        val valid = sanitizeSyncedLxScripts(SyncLxScriptSnapshot(listOf(script("ok", "console.log(1)"))))
        assertEquals(listOf("ok"), activeSyncedLxScripts(valid).map { it.id })
    }

    @Test fun settingsAndLxScriptsRoundTripThroughProtobufAndArchiveRecords() {
        val input = SyncData(
            lastModified = 1L,
            settingsPreferences = SyncSettingsSnapshot(listOf(pref("lyric_font_scale", "1.2", 50L)), 50L),
            lxScripts = SyncLxScriptSnapshot(listOf(script("a", "return 1", enabled = false, updatedAt = 60L)), 60L)
        )
        assertEquals(input, ProtoBuf.decodeFromByteArray<SyncData>(ProtoBuf.encodeToByteArray(input)))
        val bytes = ByteArrayOutputStream()
        val count = SyncArchiveRecords.write(input, bytes)
        assertEquals(2L, count)
        val result = SyncArchiveRecords.read(
            SyncArchiveRecords.header(input), bytes.toByteArray().inputStream(), count, bytes.size().toLong()
        )
        assertEquals(input.settingsPreferences, result.settingsPreferences)
        assertEquals(input.lxScripts, result.lxScripts)
    }

    @Test fun archiveExtraSnapshotUpdatedAtIsMaxEntryTimeNotLastEntry() {
        // 最大 updatedAt 放在中间：读回的快照时间应取最大值，而非首条或末条。
        val input = SyncData(
            lastModified = 1L,
            settingsPreferences = SyncSettingsSnapshot(
                listOf(pref("a", "1", 10L), pref("b", "2", 50L), pref("c", "3", 30L)), 50L
            ),
            lxScripts = SyncLxScriptSnapshot(
                listOf(
                    script("a", "return 1", updatedAt = 20L),
                    script("b", "return 2", updatedAt = 70L),
                    script("c", "return 3", updatedAt = 40L)
                ), 70L
            )
        )
        val bytes = ByteArrayOutputStream()
        val count = SyncArchiveRecords.write(input, bytes)
        assertEquals(6L, count)
        val result = SyncArchiveRecords.read(
            SyncArchiveRecords.header(input), bytes.toByteArray().inputStream(), count, bytes.size().toLong()
        )
        assertEquals(input.settingsPreferences, result.settingsPreferences)
        assertEquals(input.lxScripts, result.lxScripts)
    }

    @Test fun sanitizeSettingsRejectsInvalidEntriesAndHandlesNull() {
        assertNull(sanitizeSyncedSettings(null))
        assertNull(sanitizeSyncedSettings(SyncSettingsSnapshot(emptyList(), 10L)))
        val oversized = "x".repeat(SyncExtraLimits.MAX_SETTING_VALUE_BYTES + 1)
        val sanitized = sanitizeSyncedSettings(
            SyncSettingsSnapshot(
                listOf(
                    pref("", "blank"),
                    pref("sync_lx_scripts_enabled", "true"),
                    SyncPreferenceEntry("bad_low", 0, "x", 10L),
                    SyncPreferenceEntry("bad_high", 7, "x", 10L),
                    pref("huge", oversized),
                    pref("theme", "dark", 50L),
                    pref("theme", "light", 60L),
                    SyncPreferenceEntry("volume", 2, "3", 40L)
                ),
                updatedAt = 5L
            )
        )
        assertEquals(listOf("theme", "volume"), sanitized!!.entries.map { it.key })
        assertEquals("dark", sanitized.entries.first().value)
        assertEquals(50L, sanitized.updatedAt)
        val newerSnapshot = sanitizeSyncedSettings(
            SyncSettingsSnapshot(listOf(pref("theme", "dark", 50L)), updatedAt = 90L)
        )
        assertEquals(90L, newerSnapshot!!.updatedAt)
    }

    @Test fun sanitizeLxScriptsBoundsAndRejectsInvalidEntries() {
        assertNull(sanitizeSyncedLxScripts(null))
        assertNull(sanitizeSyncedLxScripts(SyncLxScriptSnapshot(emptyList(), 10L)))
        val longName = SyncLxScriptEntry(
            id = "long", name = "n".repeat(1025), scriptText = "return 1", updatedAt = 10L
        )
        val sanitized = sanitizeSyncedLxScripts(
            SyncLxScriptSnapshot(
                listOf(
                    script("", "return 0"),
                    longName,
                    script("blank", "  "),
                    SyncLxScriptEntry(id = "gone", name = "gone.js", scriptText = "", updatedAt = 30L, deleted = true),
                    script("ok", "return 1", updatedAt = 20L),
                    script("ok", "return 2", updatedAt = 10L)
                ),
                updatedAt = 5L
            )
        )
        assertEquals(listOf("gone", "ok"), sanitized!!.scripts.map { it.id })
        assertEquals(listOf("ok"), activeSyncedLxScripts(sanitized).map { it.id })
        assertEquals(30L, sanitized.updatedAt)
        assertTrue(activeSyncedLxScripts(null).isEmpty())

        val chunk = "x".repeat(500_000)
        val bounded = sanitizeSyncedLxScripts(
            SyncLxScriptSnapshot((1..5).map { script("s$it", chunk, updatedAt = it.toLong()) })
        )
        assertEquals(4, bounded!!.scripts.size)

        val hugeTombstone = SyncLxScriptEntry(
            id = "huge",
            name = "huge.js",
            scriptText = "x".repeat(SyncExtraLimits.MAX_LX_TOTAL_BYTES + 1),
            updatedAt = 10L,
            deleted = true
        )
        assertNull(sanitizeSyncedLxScripts(SyncLxScriptSnapshot(listOf(hugeTombstone))))
    }

    @Test fun settingsMergeCoversOnlyLocalOnlyRemoteAndBaselineOnly() {
        val baseline = mapOf(
            "baseline_only" to pref("baseline_only", "old"),
            "remote_cleared" to pref("remote_cleared", "old"),
            "local_cleared" to pref("local_cleared", "old"),
            "typed" to SyncPreferenceEntry("typed", 5, "same", 10L)
        )
        val local = listOf(
            pref("", "blank", 0L),
            pref("background_image_uri", "content://x", 0L),
            pref("local_only", "mine", 0L),
            pref("remote_cleared", "old", 0L),
            SyncPreferenceEntry("typed", 5, "same", 0L)
        )
        val remote = SyncSettingsSnapshot(
            listOf(
                pref("remote_only_zero", "theirs", 0L),
                pref("remote_only", "theirs", 30L),
                pref("local_cleared", "changed", 40L),
                SyncPreferenceEntry("typed", 2, "same", 20L)
            )
        )
        val merged = mergeSyncedSettings(local, remote, baseline, now = 100L).entries.associateBy { it.key }
        assertEquals(
            setOf("local_only", "remote_only_zero", "remote_only", "local_cleared", "typed"),
            merged.keys
        )
        assertEquals(100L, merged["local_only"]!!.updatedAt)
        assertEquals(100L, merged["remote_only_zero"]!!.updatedAt)
        assertEquals(30L, merged["remote_only"]!!.updatedAt)
        assertEquals("changed", merged["local_cleared"]!!.value)
        assertEquals(2, merged["typed"]!!.type)

        val noRemote = mergeSyncedSettings(listOf(pref("a", "mine", 0L)), null, emptyMap(), now = 7L)
        assertEquals(listOf("a"), noRemote.entries.map { it.key })
        assertEquals(7L, noRemote.updatedAt)
    }

    @Test fun settingsMergeCoversSameValueAndMissingBaseline() {
        val baseline = mapOf(
            "same" to pref("same", "v", 10L),
            "same_baseline_newest" to pref("same_baseline_newest", "v", 50L),
            "remote_zero" to pref("remote_zero", "old", 10L)
        )
        val local = listOf(
            pref("same", "v", 30L),
            pref("same_baseline_newest", "v", 30L),
            pref("same_new", "v", 30L),
            pref("same_new_remote_newest", "v", 10L),
            pref("conflict_new", "mine", 0L),
            pref("remote_zero", "old", 0L)
        )
        val remote = SyncSettingsSnapshot(
            listOf(
                pref("same", "v", 20L),
                pref("same_baseline_newest", "v", 20L),
                pref("same_new", "v", 20L),
                pref("same_new_remote_newest", "v", 40L),
                pref("conflict_new", "theirs", 20L),
                pref("remote_zero", "new", 0L)
            )
        )
        val merged = mergeSyncedSettings(local, remote, baseline, now = 100L).entries.associateBy { it.key }
        assertEquals(30L, merged["same"]!!.updatedAt)
        assertEquals(50L, merged["same_baseline_newest"]!!.updatedAt)
        assertEquals(30L, merged["same_new"]!!.updatedAt)
        assertEquals(40L, merged["same_new_remote_newest"]!!.updatedAt)
        assertEquals("mine", merged["conflict_new"]!!.value)
        assertEquals(100L, merged["conflict_new"]!!.updatedAt)
        assertEquals("new", merged["remote_zero"]!!.value)
        assertEquals(100L, merged["remote_zero"]!!.updatedAt)
    }

    @Test fun lxMergeCoversConflictWithoutBaseline() {
        val merged = mergeSyncedLxScripts(
            listOf(script("conflict_new", "mine", updatedAt = 0L)),
            SyncLxScriptSnapshot(listOf(script("conflict_new", "theirs", updatedAt = 20L))),
            emptyMap(),
            emptyMap(),
            now = 100L
        ).scripts.associateBy { it.id }
        assertEquals("mine", merged["conflict_new"]!!.scriptText)
        assertEquals(100L, merged["conflict_new"]!!.updatedAt)
    }

    @Test fun lxMergeCoversOnlySidesAndTombstoneTimestamps() {
        val baseline = mapOf(
            "baseline_only" to script("baseline_only", "v1"),
            "name_changed" to script("name_changed", "v1"),
            "enabled_changed" to script("enabled_changed", "v1"),
            "remark_changed" to SyncLxScriptEntry(
                id = "remark_changed", name = "remark_changed.js", scriptText = "v1", remark = "old", updatedAt = 10L
            )
        )
        val local = listOf(
            script("local_only", "mine", updatedAt = 0L),
            script("name_changed", "v1", updatedAt = 0L),
            script("enabled_changed", "v1", updatedAt = 0L),
            SyncLxScriptEntry(
                id = "remark_changed", name = "remark_changed.js", scriptText = "v1", remark = "old", updatedAt = 0L
            )
        )
        val remote = SyncLxScriptSnapshot(
            listOf(
                script("remote_only_zero", "theirs", updatedAt = 0L),
                script("remote_only", "theirs", updatedAt = 30L),
                SyncLxScriptEntry(id = "name_changed", name = "renamed.js", scriptText = "v1", updatedAt = 20L),
                script("enabled_changed", "v1", enabled = false, updatedAt = 20L),
                SyncLxScriptEntry(
                    id = "remark_changed", name = "remark_changed.js", scriptText = "v1", remark = "new", updatedAt = 20L
                ),
                SyncLxScriptEntry(id = "remote_gone", deleted = true, updatedAt = 0L)
            )
        )
        val merged = mergeSyncedLxScripts(
            local, remote, baseline, mapOf("local_gone" to 0L), now = 100L
        ).scripts.associateBy { it.id }
        assertTrue("baseline_only" !in merged)
        assertEquals(100L, merged["local_only"]!!.updatedAt)
        assertEquals(100L, merged["remote_only_zero"]!!.updatedAt)
        assertEquals(30L, merged["remote_only"]!!.updatedAt)
        assertEquals("renamed.js", merged["name_changed"]!!.name)
        assertEquals(false, merged["enabled_changed"]!!.enabled)
        assertEquals("new", merged["remark_changed"]!!.remark)
        assertEquals(true, merged["local_gone"]!!.deleted)
        assertEquals(100L, merged["local_gone"]!!.updatedAt)
        assertEquals(true, merged["remote_gone"]!!.deleted)
        assertEquals(100L, merged["remote_gone"]!!.updatedAt)

        val noRemote = mergeSyncedLxScripts(listOf(script("a", "mine", updatedAt = 0L)), null, emptyMap(), emptyMap(), now = 7L)
        assertEquals(listOf("a"), noRemote.scripts.map { it.id })
        assertEquals(7L, noRemote.updatedAt)
    }

    @Test fun archiveExtraAbsentAndReadDatasetSanitizesPlayback() = runBlocking {
        val emptyBytes = ByteArrayOutputStream()
        val emptyCount = SyncArchiveRecords.write(SyncData(lastModified = 1L), emptyBytes)
        assertEquals(0L, emptyCount)
        val empty = SyncArchiveRecords.read(
            SyncData(lastModified = 1L), emptyBytes.toByteArray().inputStream(), emptyCount, 0L
        )
        assertNull(empty.settingsPreferences)
        assertNull(empty.lxScripts)

        val input = SyncData(
            lastModified = 1L,
            playbackStats = listOf(SyncTrackStat(identityKey = "track-1", id = 1L, playCount = 2)),
            playbackStatBuckets = listOf(SyncPlaybackStatBucket(identityKey = "track-1", dayStartAt = 2L)),
            settingsPreferences = SyncSettingsSnapshot(listOf(pref("theme", "dark", 50L)), 50L),
            lxScripts = SyncLxScriptSnapshot(listOf(script("a", "return 1", updatedAt = 60L)), 60L)
        )
        val bytes = ByteArrayOutputStream()
        val count = SyncArchiveRecords.write(input, bytes)
        val raw = bytes.toByteArray()

        val droppedSink = CollectingPlaybackSink()
        val dropped = SyncArchiveRecords.readDataset(
            SyncArchiveRecords.header(input), raw.inputStream(), count, raw.size.toLong(),
            droppedSink, { null }, { null }
        ) {}
        assertTrue(droppedSink.tracks.isEmpty())
        assertTrue(droppedSink.buckets.isEmpty())
        assertEquals(input.settingsPreferences, dropped.data.settingsPreferences)
        assertEquals(input.lxScripts, dropped.data.lxScripts)
        dropped.close()

        val keptSink = CollectingPlaybackSink()
        val kept = SyncArchiveRecords.readDataset(
            SyncArchiveRecords.header(input), raw.inputStream(), count, raw.size.toLong(),
            keptSink, { it }, { it }
        ) {}
        assertEquals(1, keptSink.tracks.size)
        assertEquals(1, keptSink.buckets.size)
        kept.close()
    }

    private class CollectingPlaybackSink : SyncPlaybackSink {
        val tracks = mutableListOf<SyncTrackStat>()
        val buckets = mutableListOf<SyncPlaybackStatBucket>()

        override suspend fun appendTracks(page: List<SyncTrackStat>) {
            tracks += page
        }

        override suspend fun appendBuckets(page: List<SyncPlaybackStatBucket>) {
            buckets += page
        }

        override suspend fun seal(): SyncPlaybackSource = object : SyncPlaybackSource {
            override fun openTracks(): SyncPlaybackCursor<SyncTrackStat> = emptyCursor()
            override fun openBuckets(order: SyncPlaybackBucketOrder): SyncPlaybackCursor<SyncPlaybackStatBucket> =
                emptyCursor()

            override fun close() = Unit
        }

        override fun close() = Unit

        private fun <T> emptyCursor(): SyncPlaybackCursor<T> = object : SyncPlaybackCursor<T> {
            override suspend fun nextPage(): List<T> = emptyList()
            override fun close() = Unit
        }
    }
}
