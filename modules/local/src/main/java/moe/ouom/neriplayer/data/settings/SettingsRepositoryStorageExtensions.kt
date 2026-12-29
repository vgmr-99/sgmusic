package moe.ouom.neriplayer.data.settings

import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import moe.ouom.neriplayer.data.settings.playback.updatePlaybackPreferenceSnapshot
import moe.ouom.neriplayer.data.settings.storage.CacheSizePolicy
import moe.ouom.neriplayer.data.settings.storage.MediaCacheDirectoryPolicy

/**
 * 存储相关设置存取（从 SettingsRepository 拆出，避免单文件超过行数门禁）。
 */

suspend fun SettingsRepository.setMaxCacheSizeBytes(bytes: Long) {
    val normalized = CacheSizePolicy.normalizeCacheSizeBytes(bytes)
    settingsContext.dataStore.edit { it[SettingsKeys.MAX_CACHE_SIZE_BYTES] = normalized }
    updatePlaybackPreferenceSnapshot(settingsContext) {
        it.copy(maxCacheSizeBytes = normalized)
    }
}

val SettingsRepository.mediaCacheDirectoryFlow: Flow<String>
    get() = settingsContext.dataStore.data
        .map {
            MediaCacheDirectoryPolicy
                .normalizeConfiguredRoot(it[SettingsKeys.MEDIA_CACHE_DIRECTORY])
        }
        .distinctUntilChanged()

/** 缓存目录下次启动时生效并迁移旧缓存；空字符串恢复内部默认 */
suspend fun SettingsRepository.setMediaCacheDirectory(rootPath: String?) {
    val normalized = MediaCacheDirectoryPolicy.normalizeConfiguredRoot(rootPath)
    settingsContext.dataStore.edit {
        if (normalized.isEmpty()) {
            it.remove(SettingsKeys.MEDIA_CACHE_DIRECTORY)
        } else {
            it[SettingsKeys.MEDIA_CACHE_DIRECTORY] = normalized
        }
    }
    updatePlaybackPreferenceSnapshot(settingsContext) {
        it.copy(mediaCacheDirectory = normalized)
    }
}
