package moe.ouom.neriplayer.data.settings.storage

import java.io.File

/**
 * 音乐缓存目录选择与迁移策略（纯文件逻辑，可单测）。
 *
 * 下载目录已有 SAF 树授权 + 迁移；播放缓存是 Media3 SimpleCache，
 * 只能落在真实文件路径上，SAF 树 URI 无法直接承载，因此缓存目录
 * 在应用可用的缓存根之间选择：内部 cacheDir（默认）与各外部存储的
 * externalCacheDirs（SD 卡等）。配置值保存所选缓存根的绝对路径，
 * 空字符串表示内部默认。
 *
 * 迁移在下次启动、SimpleCache 打开之前执行：目标为空且其它已知
 * 缓存根里有旧缓存时，逐文件复制并按大小校验，全部成功后才删除
 * 源文件；任一步失败都回退到源目录继续用旧缓存，绝不丢数据。
 * 两边都有数据时不合并（SimpleCache 索引会冲突），用目标目录，
 * 旧目录原样保留。
 */
object MediaCacheDirectoryPolicy {
    const val MEDIA_CACHE_DIRECTORY_NAME = "media_cache"

    /** 配置值归一化：空白即内部默认；只接受绝对路径。 */
    fun normalizeConfiguredRoot(configured: String?): String =
        configured?.trim()?.takeIf { it.startsWith("/") }.orEmpty()

    /**
     * 解析生效的缓存目录。
     *
     * [availableRoots] 为当前可用的缓存根（内部在前，外部在后）。
     * 配置的根不可用（SD 卡拔出、路径失效、不可写）时回退内部默认，
     * 但不清除配置，卡插回后自动恢复。
     */
    fun resolveMediaCacheDirectory(
        configuredRoot: String?,
        internalCacheRoot: File,
        availableRoots: List<File>
    ): File {
        val configured = normalizeConfiguredRoot(configuredRoot)
        if (configured.isEmpty()) return File(internalCacheRoot, MEDIA_CACHE_DIRECTORY_NAME)
        val match = availableRoots.firstOrNull { it.absolutePath == configured }
        val root = match?.takeIf { isUsableRoot(it) } ?: internalCacheRoot
        return File(root, MEDIA_CACHE_DIRECTORY_NAME)
    }

    fun isUsableRoot(root: File): Boolean =
        runCatching {
            (root.isDirectory || root.mkdirs()) && root.canWrite()
        }.getOrDefault(false)

    /** 已知缓存根里除目标外、确实存有缓存文件的目录（迁移来源候选）。 */
    fun migrationSources(targetDir: File, knownRoots: List<File>): List<File> =
        knownRoots
            .map { File(it, MEDIA_CACHE_DIRECTORY_NAME) }
            .filter { it.absolutePath != targetDir.absolutePath }
            .filter { dir -> dir.isDirectory && (dir.listFiles()?.isNotEmpty() == true) }

    sealed interface MigrationResult {
        /** 无需迁移：目标已有数据或没有旧缓存。 */
        data object NotNeeded : MigrationResult

        data class Migrated(val fileCount: Int, val totalBytes: Long) : MigrationResult

        /** 迁移失败，调用方应回退到 [sourceDir] 继续使用旧缓存。 */
        data class Failed(val sourceDir: File, val reason: String) : MigrationResult
    }

    /**
     * 把旧缓存迁到 [targetDir]。仅当目标为空（或不存在）时迁移；
     * 复制逐个校验大小，全部成功后删除源文件。失败时清理已复制的
     * 目标文件，源文件保持完整。
     */
    fun migrateIfNeeded(targetDir: File, knownRoots: List<File>): MigrationResult {
        if (targetDir.isDirectory && targetDir.listFiles()?.isNotEmpty() == true) {
            return MigrationResult.NotNeeded
        }
        val source = migrationSources(targetDir, knownRoots).firstOrNull()
            ?: return MigrationResult.NotNeeded
        return runCatching { copyVerified(source, targetDir) }
            .getOrElse { error ->
                cleanupPartialCopy(targetDir)
                MigrationResult.Failed(source, error.message ?: error.javaClass.simpleName)
            }
    }

    private fun copyVerified(source: File, targetDir: File): MigrationResult {
        check(targetDir.isDirectory || targetDir.mkdirs()) { "cannot create target directory" }
        var fileCount = 0
        var totalBytes = 0L
        val copied = mutableListOf<Pair<File, File>>()
        source.walkTopDown().forEach { entry ->
            val relative = entry.relativeTo(source).path
            if (relative.isEmpty()) return@forEach
            val destination = File(targetDir, relative)
            if (entry.isDirectory) {
                check(destination.isDirectory || destination.mkdirs()) {
                    "cannot create subdirectory $relative"
                }
            } else if (entry.isFile) {
                entry.inputStream().use { input ->
                    destination.outputStream().use { output -> input.copyTo(output) }
                }
                check(destination.length() == entry.length()) {
                    "size mismatch after copying $relative"
                }
                copied += entry to destination
                fileCount++
                totalBytes += entry.length()
            }
        }
        // 全部复制并校验通过后才删源文件；删除失败不回滚，旧文件留作冗余
        copied.forEach { (entry, _) -> runCatching { entry.delete() } }
        source.walkBottomUp().forEach { entry ->
            if (entry != source && entry.isDirectory) runCatching { entry.delete() }
        }
        return MigrationResult.Migrated(fileCount, totalBytes)
    }

    private fun cleanupPartialCopy(targetDir: File) {
        runCatching {
            targetDir.walkBottomUp().forEach { entry ->
                if (entry != targetDir) entry.delete()
            }
        }
    }
}
