package moe.ouom.neriplayer.platform.lxsource

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 下载设置按启用 LX 脚本声明档位动态禁用不支持项：
 * - 仅统计「启用且已就绪」的脚本，合并其覆盖平台声明的音质；
 * - 停用 / 未就绪 / 初始化失败的脚本不参与；
 * - 没有可用脚本时返回 null，避免启动初期误灰整组选项。
 */
class LxDownloadQualitySupportTest {

    private fun item(
        id: String,
        sources: Map<String, List<String>>,
        enabled: Boolean = true,
        state: LxSourceState = LxSourceState.OK,
        fallbackAllSources: Boolean = false,
    ): LxSourceItem = LxSourceItem(
        id = id,
        name = "$id.js",
        scriptText = "//script",
        state = state,
        info = LxSourceInfo(
            sources = sources,
            sourceActions = sources.keys.associateWith { listOf("musicUrl") },
            hasRequestHandler = true,
            fallbackAllSources = fallbackAllSources,
        ),
        enabled = enabled,
    )

    @Test
    fun `declared qualities merge platforms of enabled ready scripts only`() {
        val items = listOf(
            item("net", mapOf("wy" to listOf("128k", "320k"), "tx" to listOf("flac"))),
            item("disabled", mapOf("kg" to listOf("hires")), enabled = false),
            item("booting", mapOf("kw" to listOf("flac")), state = LxSourceState.INIT),
            item("broken", mapOf("mg" to listOf("atmos")), state = LxSourceState.FAIL),
            item("qs", mapOf("qs" to listOf("24bit"))),
        )

        assertEquals(
            setOf("128k", "320k", "flac", "24bit"),
            items.declaredLxQualities()
        )
    }

    @Test
    fun `support map disables levels not declared by enabled scripts`() {
        val items = listOf(item("net", mapOf("wy" to listOf("128k", "320k", "flac"))))

        val support = downloadQualitySupportMap(items)!!

        assertEquals(DOWNLOAD_AUDIO_QUALITY_LEVELS.toSet(), support.keys)
        assertTrue(support.getValue("standard"))
        assertFalse(support.getValue("higher"))
        assertTrue(support.getValue("exhigh"))
        assertTrue(support.getValue("lossless"))
        assertFalse(support.getValue("hires"))
        assertFalse(support.getValue("jyeffect"))
        assertFalse(support.getValue("sky"))
        assertFalse(support.getValue("jymaster"))
    }

    @Test
    fun `hires family levels follow hires declaration`() {
        val items = listOf(item("net", mapOf("wy" to listOf("128k", "hires"))))

        val support = downloadQualitySupportMap(items)!!

        assertTrue(support.getValue("hires"))
        assertTrue(support.getValue("jyeffect"))
        assertTrue(support.getValue("sky"))
        assertTrue(support.getValue("jymaster"))
        assertFalse(support.getValue("lossless"))
        assertFalse(support.getValue("higher"))
    }

    @Test
    fun `support map is null when no enabled ready script exists`() {
        assertNull(downloadQualitySupportMap(emptyList()))
        assertNull(
            downloadQualitySupportMap(
                listOf(
                    item("disabled", mapOf("wy" to listOf("320k")), enabled = false),
                    item("booting", mapOf("wy" to listOf("320k")), state = LxSourceState.INIT),
                    item("broken", mapOf("wy" to listOf("320k")), state = LxSourceState.FAIL),
                )
            )
        )
    }

    @Test
    fun `fallback all sources script contributes default qualities`() {
        val items = listOf(item("generic", emptyMap(), fallbackAllSources = true))

        val support = downloadQualitySupportMap(items)!!

        assertTrue(support.getValue("standard"))
        assertTrue(support.getValue("exhigh"))
        assertTrue(support.getValue("lossless"))
        assertFalse(support.getValue("higher"))
        assertFalse(support.getValue("hires"))
    }

    @Test
    fun `download level maps to lx quality same as download resolver`() {
        assertEquals(LxQuality.Q128, lxQualityForDownloadLevel("standard"))
        assertEquals(LxQuality.Q192, lxQualityForDownloadLevel("higher"))
        assertEquals(LxQuality.Q320, lxQualityForDownloadLevel("exhigh"))
        assertEquals(LxQuality.FLAC, lxQualityForDownloadLevel("lossless"))
        assertEquals(LxQuality.HIRES, lxQualityForDownloadLevel("hires"))
        assertEquals(LxQuality.HIRES, lxQualityForDownloadLevel("jyeffect"))
        assertEquals(LxQuality.HIRES, lxQualityForDownloadLevel("sky"))
        assertEquals(LxQuality.HIRES, lxQualityForDownloadLevel("jymaster"))
        assertEquals(LxQuality.FLAC24, lxQualityForDownloadLevel("FLAC24BIT"))
        assertEquals(LxQuality.Q320, lxQualityForDownloadLevel("unknown"))
    }
}
