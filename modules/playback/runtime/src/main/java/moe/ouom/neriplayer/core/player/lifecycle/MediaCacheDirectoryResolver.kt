package moe.ouom.neriplayer.core.player.lifecycle

import android.app.Application
import java.io.File
import moe.ouom.neriplayer.common.logging.NPLogger
import moe.ouom.neriplayer.data.settings.storage.MediaCacheDirectoryPolicy

/** 用户选择的音乐缓存根目录，空表示内部默认；启动时由偏好快照填入 */
internal var pendingMediaCacheDirectoryRoot: String = ""

/** 当前可用的缓存根：内部 cacheDir + 各外部存储的 externalCacheDirs */
internal fun availableMediaCacheRoots(app: Application): List<File> =
    (listOf(app.cacheDir) + app.externalCacheDirs.filterNotNull())
        .distinctBy { it.absolutePath }

/**
 * 解析生效缓存目录并在 SimpleCache 打开前迁移旧缓存。
 * 配置根不可用回退内部；迁移失败回退旧目录，旧缓存不丢。
 */
internal fun resolveAndMigrateMediaCacheDirectory(
    app: Application,
    configuredCacheRoot: String
): File {
    val roots = availableMediaCacheRoots(app)
    val target = MediaCacheDirectoryPolicy.resolveMediaCacheDirectory(
        configuredRoot = configuredCacheRoot,
        internalCacheRoot = app.cacheDir,
        availableRoots = roots
    )
    return when (val result = MediaCacheDirectoryPolicy.migrateIfNeeded(target, roots)) {
        is MediaCacheDirectoryPolicy.MigrationResult.Migrated -> {
            NPLogger.d(
                "NERI-PlayerManager",
                "media cache migrated to ${target.absolutePath}: " +
                    "${result.fileCount} files, ${result.totalBytes} bytes"
            )
            target
        }
        is MediaCacheDirectoryPolicy.MigrationResult.Failed -> {
            NPLogger.w(
                "NERI-PlayerManager",
                "media cache migration failed (${result.reason}); " +
                    "falling back to ${result.sourceDir.absolutePath}"
            )
            result.sourceDir
        }
        MediaCacheDirectoryPolicy.MigrationResult.NotNeeded -> target
    }
}

