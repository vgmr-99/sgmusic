package moe.ouom.neriplayer.data.sync.extra

import moe.ouom.neriplayer.data.model.sync.SyncLxScriptEntry
import moe.ouom.neriplayer.data.model.sync.SyncLxScriptSnapshot
import moe.ouom.neriplayer.data.model.sync.SyncPreferenceEntry
import moe.ouom.neriplayer.data.model.sync.SyncSettingsSnapshot

/** 同步扩展内容（应用偏好、LX 音源脚本）的体积上限与排除键。 */
object SyncExtraLimits {
    const val MAX_SETTINGS_ENTRIES = 256
    const val MAX_SETTING_VALUE_BYTES = 8 * 1024
    const val MAX_LX_SCRIPTS = 20
    const val MAX_LX_SCRIPT_BYTES = 512 * 1024
    const val MAX_LX_TOTAL_BYTES = 2 * 1024 * 1024
    const val MAX_LX_DELETIONS = 64

    /** 设备专属路径、首次启动标记和同步开关本身不参与跨设备同步。 */
    val EXCLUDED_SETTINGS_KEYS = setOf(
        "background_image_uri",
        "download_directory_uri",
        "download_directory_label",
        "startup_onboarding_completed",
        "disclaimer_accepted_v2",
        "preview_theme_prompt_answered",
        "silent_github_sync_failure",
        "sync_settings_preferences_enabled",
        "sync_lx_scripts_enabled"
    )
}

/** 对远端下发的设置快照做防御性清洗，忽略设备专属键与超限条目。 */
fun sanitizeSyncedSettings(snapshot: SyncSettingsSnapshot?): SyncSettingsSnapshot? {
    val entries = snapshot?.entries.orEmpty()
        .asSequence()
        .filter { it.key.isNotBlank() && it.key !in SyncExtraLimits.EXCLUDED_SETTINGS_KEYS }
        .filter { it.type in 1..6 && it.value.toByteArray(Charsets.UTF_8).size <= SyncExtraLimits.MAX_SETTING_VALUE_BYTES }
        .distinctBy { it.key }
        .take(SyncExtraLimits.MAX_SETTINGS_ENTRIES)
        .sortedBy { it.key }
        .toList()
    return if (entries.isEmpty()) null else SyncSettingsSnapshot(
        entries = entries,
        updatedAt = maxOf(snapshot?.updatedAt ?: 0L, entries.maxOf { it.updatedAt })
    )
}

/** 对远端下发的脚本快照做防御性清洗，限制数量与文本体积。 */
fun sanitizeSyncedLxScripts(snapshot: SyncLxScriptSnapshot?): SyncLxScriptSnapshot? {
    val entries = snapshot?.scripts.orEmpty()
        .asSequence()
        .filter { it.id.isNotBlank() }
        .filter { it.name.toByteArray(Charsets.UTF_8).size <= 1024 }
        .filter { it.deleted || (it.scriptText.toByteArray(Charsets.UTF_8).size <= SyncExtraLimits.MAX_LX_SCRIPT_BYTES && it.scriptText.isNotBlank()) }
        .distinctBy { it.id }
        .sortedByDescending { it.updatedAt }
        .take(SyncExtraLimits.MAX_LX_SCRIPTS)
        .sortedBy { it.id }
        .toList()
    if (entries.isEmpty()) return null
    val bounded = boundedLxScripts(entries)
    return if (bounded.isEmpty()) null else SyncLxScriptSnapshot(
        scripts = bounded,
        updatedAt = maxOf(snapshot?.updatedAt ?: 0L, bounded.maxOf { it.updatedAt })
    )
}

private fun boundedLxScripts(entries: List<SyncLxScriptEntry>): List<SyncLxScriptEntry> {
    var total = 0
    return entries.filter { entry ->
        val size = entry.scriptText.toByteArray(Charsets.UTF_8).size
        if (total + size > SyncExtraLimits.MAX_LX_TOTAL_BYTES) false else { total += size; true }
    }
}

private fun positiveOrNow(value: Long, now: Long): Long = value.takeIf { it > 0L } ?: now

/** 返回脚本快照中的有效（未删除）脚本。 */
fun activeSyncedLxScripts(snapshot: SyncLxScriptSnapshot?): List<SyncLxScriptEntry> =
    snapshot?.scripts.orEmpty().filterNot { it.deleted }

private fun samePreference(a: SyncPreferenceEntry, b: SyncPreferenceEntry): Boolean =
    a.value == b.value && a.type == b.type

private fun sameScript(a: SyncLxScriptEntry, b: SyncLxScriptEntry): Boolean =
    a.name == b.name && a.scriptText == b.scriptText && a.enabled == b.enabled && a.remark == b.remark

/**
 * 以「上次同步基线」做三方合并：
 * - 仅本机变化 -> 本机胜出；仅远端变化 -> 远端胜出
 * - 双方都变化且不同 -> 本机胜出（避免静默覆盖当前设备现场），下次同步会把结果推给其它设备
 * - 一侧清除键 -> 视作删除并同步到另一侧
 */
fun mergeSyncedSettings(
    local: List<SyncPreferenceEntry>,
    remote: SyncSettingsSnapshot?,
    baseline: Map<String, SyncPreferenceEntry>,
    now: Long
): SyncSettingsSnapshot {
    val localMap = local.asSequence()
        .filter { it.key.isNotBlank() && it.key !in SyncExtraLimits.EXCLUDED_SETTINGS_KEYS }
        .associateBy { it.key }
    val remoteMap = remote?.entries.orEmpty().associateBy { it.key }
    val keys = (localMap.keys + remoteMap.keys + baseline.keys).sorted()
    val merged = keys.mapNotNull { key ->
        mergedSetting(localMap[key], remoteMap[key], baseline[key], now)
    }
    return SyncSettingsSnapshot(merged, now)
}

private fun mergedSetting(
    local: SyncPreferenceEntry?,
    remote: SyncPreferenceEntry?,
    baseline: SyncPreferenceEntry?,
    now: Long
): SyncPreferenceEntry? = when {
    local == null -> remoteOnlySetting(remote, baseline, now)
    remote == null -> localOnlySetting(local, baseline, now)
    else -> presentSetting(local, remote, baseline, now)
}

private fun remoteOnlySetting(
    remote: SyncPreferenceEntry?,
    baseline: SyncPreferenceEntry?,
    now: Long
): SyncPreferenceEntry? {
    if (remote == null) return null
    if (baseline != null && samePreference(remote, baseline)) return null
    return remote.copy(updatedAt = positiveOrNow(remote.updatedAt, now))
}

private fun localOnlySetting(
    local: SyncPreferenceEntry,
    baseline: SyncPreferenceEntry?,
    now: Long
): SyncPreferenceEntry? =
    if (baseline != null && samePreference(local, baseline)) null else local.copy(updatedAt = now)

private fun presentSetting(
    local: SyncPreferenceEntry,
    remote: SyncPreferenceEntry,
    baseline: SyncPreferenceEntry?,
    now: Long
): SyncPreferenceEntry {
    if (samePreference(local, remote)) {
        return local.copy(updatedAt = maxOf(baseline?.updatedAt ?: 0L, remote.updatedAt, local.updatedAt))
    }
    if (baseline == null) return local.copy(updatedAt = now)
    // 仅远端变化时远端胜出；仅本机变化或双方冲突时本机胜出。
    return if (samePreference(local, baseline)) {
        remote.copy(updatedAt = positiveOrNow(remote.updatedAt, now))
    } else {
        local.copy(updatedAt = now)
    }
}

/** 合并 LX 脚本；删除墓碑双向传播，冲突时本机优先。 */
fun mergeSyncedLxScripts(
    local: List<SyncLxScriptEntry>,
    remote: SyncLxScriptSnapshot?,
    baseline: Map<String, SyncLxScriptEntry>,
    localDeletions: Map<String, Long>,
    now: Long
): SyncLxScriptSnapshot {
    val localMap = local.associateBy { it.id }
    val remoteMap = remote.orEmpty().scripts.associateBy { it.id }
    val keys = (localMap.keys + remoteMap.keys + baseline.keys + localDeletions.keys).sorted()
    val merged = keys.mapNotNull { id ->
        mergedLxScript(id, localMap[id], remoteMap[id], baseline[id], localDeletions[id], now)
    }
    return SyncLxScriptSnapshot(merged, now)
}

private fun mergedLxScript(
    id: String,
    local: SyncLxScriptEntry?,
    remote: SyncLxScriptEntry?,
    baseline: SyncLxScriptEntry?,
    localDeletedAt: Long?,
    now: Long
): SyncLxScriptEntry? {
    if (remote?.deleted == true || localDeletedAt != null) {
        return lxTombstone(id, remote, baseline, localDeletedAt, now)
    }
    return when {
        local == null -> remote?.let { it.copy(updatedAt = positiveOrNow(it.updatedAt, now)) }
        remote == null -> local.copy(updatedAt = now)
        else -> presentLxScript(local, remote, baseline, now)
    }
}

private fun lxTombstone(
    id: String,
    remote: SyncLxScriptEntry?,
    baseline: SyncLxScriptEntry?,
    localDeletedAt: Long?,
    now: Long
): SyncLxScriptEntry = SyncLxScriptEntry(
    id = id,
    deleted = true,
    updatedAt = positiveOrNow(
        maxOf(localDeletedAt ?: 0L, remote?.updatedAt ?: 0L, baseline?.updatedAt ?: 0L),
        now
    )
)

private fun presentLxScript(
    local: SyncLxScriptEntry,
    remote: SyncLxScriptEntry,
    baseline: SyncLxScriptEntry?,
    now: Long
): SyncLxScriptEntry {
    if (sameScript(local, remote)) {
        return local.copy(updatedAt = maxOf(baseline?.updatedAt ?: 0L, remote.updatedAt, local.updatedAt))
    }
    if (baseline == null) return local.copy(updatedAt = now)
    // 仅远端变化时远端胜出；仅本机变化或双方冲突时本机胜出。
    return if (sameScript(local, baseline)) {
        remote.copy(updatedAt = positiveOrNow(remote.updatedAt, now))
    } else {
        local.copy(updatedAt = now)
    }
}

private fun SyncLxScriptSnapshot?.orEmpty(): SyncLxScriptSnapshot =
    this ?: SyncLxScriptSnapshot()
