package moe.ouom.neriplayer.data.sync.host.extra

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import moe.ouom.neriplayer.data.model.sync.SyncPreferenceEntry
import moe.ouom.neriplayer.data.model.sync.SyncSettingsSnapshot
import moe.ouom.neriplayer.data.sync.extra.SyncExtraLimits
import kotlin.reflect.KClass

/**
 * 主设置与同步快照之间的纯转换逻辑，不依赖 Context/DataStore 文件，
 * 便于单测覆盖全部分支；桥接层只负责读写本机存储。
 */
private val syncSettingsJson = Json { ignoreUnknownKeys = true }

// 标量类型均为 final 类，可按运行时类精确映射；Set 是接口，单独判断以兼容任意实现。
private val syncPreferenceScalarTypes: Map<KClass<*>, Int> = mapOf(
    Boolean::class to 1,
    Int::class to 2,
    Float::class to 3,
    Long::class to 4,
    String::class to 5
)

internal fun syncPreferenceTypeOf(value: Any): Int? =
    if (value is Set<*>) 6 else syncPreferenceScalarTypes[value::class]

internal fun encodeSyncPreferenceValue(value: Any): String? {
    val type = syncPreferenceTypeOf(value)
    if (type == null) return null
    if (type == 6) return encodeSyncPreferenceStringSet(value as Set<*>)
    return value.toString()
}

private fun encodeSyncPreferenceStringSet(value: Set<*>): String? =
    runCatching { syncSettingsJson.encodeToString(value.filterIsInstance<String>()) }.getOrNull()

internal fun syncPreferenceEntryOrNull(
    key: String,
    value: Any,
    baseline: Map<String, SyncPreferenceEntry>
): SyncPreferenceEntry? {
    val type = syncPreferenceTypeOf(value) ?: return null
    if (key in SyncExtraLimits.EXCLUDED_SETTINGS_KEYS) return null
    val encoded = encodeSyncPreferenceValue(value) ?: return null
    if (encoded.toByteArray(Charsets.UTF_8).size > SyncExtraLimits.MAX_SETTING_VALUE_BYTES) return null
    return SyncPreferenceEntry(key, type, encoded, baseline[key]?.updatedAt ?: 0L)
}

internal fun syncPreferenceEntriesFrom(
    values: Map<String, Any>,
    baseline: Map<String, SyncPreferenceEntry>
): List<SyncPreferenceEntry> = values
    .mapNotNull { (key, value) -> syncPreferenceEntryOrNull(key, value, baseline) }
    .sortedBy { it.key }
    .take(SyncExtraLimits.MAX_SETTINGS_ENTRIES)

internal fun syncSettingsSnapshotOrNull(
    entries: List<SyncPreferenceEntry>,
    now: Long
): SyncSettingsSnapshot? =
    if (entries.isEmpty()) null else SyncSettingsSnapshot(entries, now)

private fun decodeSyncPreferenceBoolean(entry: SyncPreferenceEntry): kotlin.Pair<Preferences.Key<*>, Any>? =
    entry.value.toBooleanStrictOrNull()?.let { kotlin.Pair(booleanPreferencesKey(entry.key), it) }

private fun decodeSyncPreferenceInt(entry: SyncPreferenceEntry): kotlin.Pair<Preferences.Key<*>, Any>? =
    entry.value.toIntOrNull()?.let { kotlin.Pair(intPreferencesKey(entry.key), it) }

private fun decodeSyncPreferenceFloat(entry: SyncPreferenceEntry): kotlin.Pair<Preferences.Key<*>, Any>? =
    entry.value.toFloatOrNull()?.let { kotlin.Pair(floatPreferencesKey(entry.key), it) }

private fun decodeSyncPreferenceLong(entry: SyncPreferenceEntry): kotlin.Pair<Preferences.Key<*>, Any>? =
    entry.value.toLongOrNull()?.let { kotlin.Pair(longPreferencesKey(entry.key), it) }

private fun decodeSyncPreferenceString(entry: SyncPreferenceEntry): kotlin.Pair<Preferences.Key<*>, Any> =
    kotlin.Pair(stringPreferencesKey(entry.key), entry.value)

private fun decodeSyncPreferenceStringSet(entry: SyncPreferenceEntry): kotlin.Pair<Preferences.Key<*>, Any>? =
    runCatching { syncSettingsJson.decodeFromString<List<String>>(entry.value) }
        .getOrNull()
        ?.let { kotlin.Pair(stringSetPreferencesKey(entry.key), it.toSet()) }

// 按类型分发表解码，避免单个 when 累积复杂度；未知类型直接忽略。
// 注意：Preferences.Key 有成员 infix to 返回 Preferences.Pair，这里必须显式构造 kotlin.Pair。
private val syncPreferenceDecoders: Map<Int, (SyncPreferenceEntry) -> kotlin.Pair<Preferences.Key<*>, Any>?> =
    mapOf(
        1 to ::decodeSyncPreferenceBoolean,
        2 to ::decodeSyncPreferenceInt,
        3 to ::decodeSyncPreferenceFloat,
        4 to ::decodeSyncPreferenceLong,
        5 to ::decodeSyncPreferenceString,
        6 to ::decodeSyncPreferenceStringSet
    )

internal fun decodeSyncPreferenceValue(
    entry: SyncPreferenceEntry
): kotlin.Pair<Preferences.Key<*>, Any>? =
    syncPreferenceDecoders[entry.type]?.invoke(entry)

/** 一次设置写回的纯计划：要删除的基线键与要写入的键值（无效条目已剔除）。 */
internal class SyncSettingsWritePlan(
    val removedKeys: Set<String>,
    val writes: List<kotlin.Pair<Preferences.Key<*>, Any>>
)

internal fun syncSettingsWritePlan(
    baselineKeys: Set<String>,
    entries: List<SyncPreferenceEntry>
): SyncSettingsWritePlan {
    val mergedKeys = entries.mapTo(HashSet()) { it.key }
    return SyncSettingsWritePlan(
        removedKeys = baselineKeys - mergedKeys,
        writes = entries.mapNotNull { decodeSyncPreferenceValue(it) }
    )
}

internal fun MutablePreferences.putSyncPreferenceIfChanged(key: Preferences.Key<*>, value: Any) {
    if (this[key] != value) {
        @Suppress("UNCHECKED_CAST")
        this[key as Preferences.Key<Any>] = value
    }
}
