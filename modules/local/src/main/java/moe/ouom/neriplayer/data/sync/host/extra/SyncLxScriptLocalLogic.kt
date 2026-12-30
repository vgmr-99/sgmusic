package moe.ouom.neriplayer.data.sync.host.extra

import moe.ouom.neriplayer.data.model.sync.SyncLxScriptEntry
import moe.ouom.neriplayer.data.model.sync.SyncLxScriptSnapshot
import moe.ouom.neriplayer.data.sync.extra.SyncExtraLimits
import moe.ouom.neriplayer.platform.lxsource.LxSourceInfo
import moe.ouom.neriplayer.platform.lxsource.LxSourceItem
import moe.ouom.neriplayer.platform.lxsource.LxSourceState

/**
 * 本机 LX 脚本与同步快照之间的纯转换逻辑，不依赖 Context/文件存储，
 * 便于单测覆盖全部分支；桥接层只负责读写本机存储。
 */
internal fun isSyncableLxItem(item: LxSourceItem): Boolean =
    item.id.isNotBlank() && item.scriptText.isNotBlank()

internal fun syncLxEntriesFrom(
    items: List<LxSourceItem>,
    baseline: Map<String, SyncLxScriptEntry>
): List<SyncLxScriptEntry> = items
    .asSequence()
    .filter { isSyncableLxItem(it) }
    .take(SyncExtraLimits.MAX_LX_SCRIPTS)
    .map { item ->
        SyncLxScriptEntry(
            id = item.id,
            name = item.name,
            scriptText = item.scriptText,
            enabled = item.enabled,
            remark = item.remark,
            updatedAt = baseline[item.id]?.updatedAt ?: 0L
        )
    }
    .sortedBy { it.id }
    .toList()

/** 基线里有、本机已消失的脚本记为删除墓碑，保留既有墓碑时间。 */
internal fun lxDeletionsWithMissingBaseline(
    baselineKeys: Set<String>,
    localIds: Set<String>,
    existingDeletions: Map<String, Long>,
    now: Long
): MutableMap<String, Long> {
    val deletions = existingDeletions.toMutableMap()
    (baselineKeys - localIds).forEach { deletions[it] = now }
    return deletions
}

internal fun lxTombstoneEntries(deletions: Map<String, Long>): List<SyncLxScriptEntry> =
    deletions.toList()
        .sortedByDescending { it.second }
        .take(SyncExtraLimits.MAX_LX_DELETIONS)
        .map { (id, deletedAt) -> SyncLxScriptEntry(id = id, deleted = true, updatedAt = deletedAt) }

internal fun lxScriptSnapshotOrNull(
    local: List<SyncLxScriptEntry>,
    deletions: Map<String, Long>,
    now: Long
): SyncLxScriptSnapshot? {
    val entries = local + lxTombstoneEntries(deletions)
    return if (entries.isEmpty()) null else SyncLxScriptSnapshot(entries, now)
}

internal fun sameLxScriptContent(entry: SyncLxScriptEntry, current: LxSourceItem): Boolean =
    current.name == entry.name &&
        current.scriptText == entry.scriptText &&
        current.enabled == entry.enabled &&
        current.remark == entry.remark

private fun lxSourceItemFrom(
    entry: SyncLxScriptEntry,
    state: LxSourceState,
    info: LxSourceInfo?,
    error: String?
): LxSourceItem = LxSourceItem(
    id = entry.id,
    name = entry.name,
    scriptText = entry.scriptText,
    enabled = entry.enabled,
    remark = entry.remark,
    state = state,
    info = info,
    error = error
)

/** 内容未变的脚本保留本机运行状态/信息/错误，变化或新增的重置为初始状态。 */
internal fun restoredLxSourceItem(entry: SyncLxScriptEntry, current: LxSourceItem?): LxSourceItem {
    if (current != null && sameLxScriptContent(entry, current)) {
        return lxSourceItemFrom(entry, current.state, current.info, current.error)
    }
    return lxSourceItemFrom(entry, LxSourceState.INIT, null, null)
}

internal fun lxTombstoneMap(scripts: List<SyncLxScriptEntry>): Map<String, Long> =
    scripts.filter { it.deleted }.associate { it.id to it.updatedAt }
