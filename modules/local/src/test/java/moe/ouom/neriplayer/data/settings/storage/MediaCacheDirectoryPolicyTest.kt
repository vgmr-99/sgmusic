package moe.ouom.neriplayer.data.settings.storage

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaCacheDirectoryPolicyTest {

    private fun tempRoot(name: String): File =
        Files.createTempDirectory(name).toFile().apply { deleteOnExit() }

    private fun writeCache(root: File, relative: String, content: String): File =
        File(root, "media_cache/$relative").apply {
            parentFile?.mkdirs()
            writeText(content)
        }

    @Test
    fun `blank or relative configuration resolves to internal default`() {
        val internal = tempRoot("internal")
        val external = tempRoot("external")
        val roots = listOf(internal, external)
        for (configured in listOf(null, "", "  ", "relative/path")) {
            assertEquals(
                File(internal, "media_cache").absolutePath,
                MediaCacheDirectoryPolicy
                    .resolveMediaCacheDirectory(configured, internal, roots).absolutePath
            )
        }
    }

    @Test
    fun `configured external root is used when available`() {
        val internal = tempRoot("internal")
        val external = tempRoot("external")
        assertEquals(
            File(external, "media_cache").absolutePath,
            MediaCacheDirectoryPolicy.resolveMediaCacheDirectory(
                external.absolutePath, internal, listOf(internal, external)
            ).absolutePath
        )
    }

    @Test
    fun `unavailable configured root falls back to internal without clearing config`() {
        val internal = tempRoot("internal")
        // SD 卡拔出：配置路径不在当前可用根里
        assertEquals(
            File(internal, "media_cache").absolutePath,
            MediaCacheDirectoryPolicy.resolveMediaCacheDirectory(
                "/storage/removed-sd/Android/data/app/cache", internal, listOf(internal)
            ).absolutePath
        )
        assertEquals(
            "/storage/removed-sd/Android/data/app/cache",
            MediaCacheDirectoryPolicy.normalizeConfiguredRoot(
                " /storage/removed-sd/Android/data/app/cache "
            )
        )
    }

    @Test
    fun `migration copies verifies then removes source files`() {
        val internal = tempRoot("internal")
        val external = tempRoot("external")
        writeCache(internal, "span1", "hello")
        writeCache(internal, "sub/span2", "world!")
        val target = File(external, "media_cache")

        val result = MediaCacheDirectoryPolicy.migrateIfNeeded(
            target, listOf(internal, external)
        )

        assertTrue(result is MediaCacheDirectoryPolicy.MigrationResult.Migrated)
        result as MediaCacheDirectoryPolicy.MigrationResult.Migrated
        assertEquals(2, result.fileCount)
        assertEquals(11L, result.totalBytes)
        assertEquals("hello", File(target, "span1").readText())
        assertEquals("world!", File(target, "sub/span2").readText())
        assertFalse(File(internal, "media_cache/span1").exists())
        assertFalse(File(internal, "media_cache/sub/span2").exists())
    }

    @Test
    fun `migration does not merge when target already has cache`() {
        val internal = tempRoot("internal")
        val external = tempRoot("external")
        writeCache(internal, "old", "old")
        writeCache(external, "new", "new")
        val target = File(external, "media_cache")

        val result = MediaCacheDirectoryPolicy.migrateIfNeeded(
            target, listOf(internal, external)
        )

        assertEquals(MediaCacheDirectoryPolicy.MigrationResult.NotNeeded, result)
        assertTrue(File(internal, "media_cache/old").exists())
        assertEquals("new", File(target, "new").readText())
    }

    @Test
    fun `migration is not needed without old cache`() {
        val internal = tempRoot("internal")
        val external = tempRoot("external")
        assertEquals(
            MediaCacheDirectoryPolicy.MigrationResult.NotNeeded,
            MediaCacheDirectoryPolicy.migrateIfNeeded(
                File(external, "media_cache"), listOf(internal, external)
            )
        )
    }

    @Test
    fun `switching back migrates external cache to internal`() {
        val internal = tempRoot("internal")
        val external = tempRoot("external")
        writeCache(external, "span", "data")
        val target = File(internal, "media_cache")

        val result = MediaCacheDirectoryPolicy.migrateIfNeeded(
            target, listOf(internal, external)
        )

        assertTrue(result is MediaCacheDirectoryPolicy.MigrationResult.Migrated)
        assertEquals("data", File(target, "span").readText())
        assertFalse(File(external, "media_cache/span").exists())
    }
}
