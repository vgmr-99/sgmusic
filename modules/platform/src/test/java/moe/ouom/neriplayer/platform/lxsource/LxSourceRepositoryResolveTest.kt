package moe.ouom.neriplayer.platform.lxsource

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import moe.ouom.neriplayer.data.model.SongItem
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * LX 脚本选择改造回归：
 * - 坏脚本挂起时健康脚本并发竞速胜出，输家被取消；
 * - 返回短片段地址时校验拒绝并继续尝试其他脚本；
 * - 已判定无效的地址本会话后续直接跳过；
 * - 单脚本总预算受控，不再 320k + 128k 叠加等待几十秒；
 * - 调用方取消能传播到脚本请求。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LxSourceRepositoryResolveTest {

    private class FakeLxRuntime(
        http: LxHttpClient,
        preload: String,
        private val sourceInfo: LxSourceInfo,
        private val onMusicUrl: suspend (
            LxMusicInfo,
            LxPlatform,
            LxQuality,
            Long,
        ) -> LxResult<LxMusicUrl>,
    ) : LxRuntime(http, preload) {
        override suspend fun init(
            scriptText: String,
            scriptInfo: CurrentScriptInfo,
        ): LxResult<LxSourceInfo> = LxResult.Ok(sourceInfo)

        override suspend fun requestMusicUrl(
            musicInfo: LxMusicInfo,
            platform: LxPlatform,
            quality: LxQuality,
            timeoutMs: Long,
        ): LxResult<LxMusicUrl> = onMusicUrl(musicInfo, platform, quality, timeoutMs)

        override fun close() = Unit
    }

    private class FakeSpec(
        val info: LxSourceInfo,
        val handler: suspend (LxMusicInfo, LxPlatform, LxQuality, Long) -> LxResult<LxMusicUrl>,
    )

    private fun sourceInfo(): LxSourceInfo = LxSourceInfo(
        sources = mapOf("wy" to listOf("128k", "320k")),
        sourceActions = mapOf("wy" to listOf("musicurl")),
        hasRequestHandler = true,
    )

    private fun item(id: String): LxSourceItem = LxSourceItem(
        id = id,
        name = id,
        scriptText = "// fake $id",
        enabled = true,
    )

    private fun song(
        name: String = "等你开口把我留下来",
        durationMs: Long = 180_000L,
    ): SongItem = SongItem(
        id = 157236L,
        name = name,
        artist = "歌手",
        album = "专辑",
        albumId = 0L,
        durationMs = durationMs,
        coverUrl = null,
        channelId = "netease",
        audioId = "157236",
    )

    private fun fake(
        handler: suspend (LxMusicInfo, LxPlatform, LxQuality, Long) -> LxResult<LxMusicUrl>,
    ): FakeSpec = FakeSpec(info = sourceInfo(), handler = handler)

    private suspend fun buildRepository(
        fakes: List<FakeSpec>,
        validator: LxAudioValidator,
    ): LxSourceRepository {
        val store = InMemoryLxSourceStore()
        store.saveAll(fakes.indices.map { item("s$it") })
        val queue = ArrayDeque(fakes)
        val repo = LxSourceRepository(
            http = LxHttpClient(OkHttpClient.Builder().build()),
            preloadJs = "",
            store = store,
        )
        repo.runtimeFactory = { client, preload ->
            val spec = queue.removeFirst()
            FakeLxRuntime(
                http = client,
                preload = preload,
                sourceInfo = spec.info,
                onMusicUrl = spec.handler,
            )
        }
        repo.audioValidator = validator
        repo.init()
        return repo
    }

    private val acceptAll = object : LxAudioValidator {
        override suspend fun validate(
            url: String,
            headers: Map<String, String>,
            expectedDurationMs: Long,
            quality: LxQuality,
        ): LxAudioValidation = LxAudioValidation.Valid
    }

    @Test
    fun `hanging script is cancelled when faster script wins`() = runTest {
        var slowCancelled = false
        val slow = fake { _, _, _, _ ->
            suspendCancellableCoroutine<LxResult<LxMusicUrl>> { cont ->
                cont.invokeOnCancellation { slowCancelled = true }
            }
        }
        val fast = fake { _, _, _, _ ->
            delay(10)
            LxResult.Ok(LxMusicUrl("https://cdn.example/fast.mp3"))
        }
        val repo = buildRepository(listOf(slow, fast), acceptAll)

        val result = withTimeout(5_000) {
            repo.resolveMusicUrlForSong(song(), LxPlatform.WY, LxQuality.Q320)
        }

        assertTrue(result is LxResult.Ok)
        assertEquals("https://cdn.example/fast.mp3", (result as LxResult.Ok).value.url)
        assertTrue("losing script request should be cancelled", slowCancelled)
    }

    @Test
    fun `short clip url is rejected and another script wins`() = runTest {
        val bad = fake { _, _, _, _ ->
            LxResult.Ok(LxMusicUrl("https://mirror.example/bad-939056485.mp3"))
        }
        val good = fake { _, _, _, _ ->
            delay(30)
            LxResult.Ok(LxMusicUrl("https://cdn.example/good.mp3"))
        }
        val validator = object : LxAudioValidator {
            override suspend fun validate(
                url: String,
                headers: Map<String, String>,
                expectedDurationMs: Long,
                quality: LxQuality,
            ): LxAudioValidation = if (url.contains("bad")) {
                LxAudioValidation.Invalid("too_short:101273bytes")
            } else {
                LxAudioValidation.Valid
            }
        }
        val repo = buildRepository(listOf(bad, good), validator)

        val result = withTimeout(5_000) {
            repo.resolveMusicUrlForSong(song(), LxPlatform.WY, LxQuality.Q320)
        }

        assertTrue(result is LxResult.Ok)
        assertEquals("https://cdn.example/good.mp3", (result as LxResult.Ok).value.url)
    }

    @Test
    fun `rejected audio url is skipped for later songs without re-probing`() = runTest {
        var probeCount = 0
        val bad = fake { _, _, _, _ ->
            LxResult.Ok(LxMusicUrl("https://mirror.example/bad-939056485.mp3"))
        }
        val validator = object : LxAudioValidator {
            override suspend fun validate(
                url: String,
                headers: Map<String, String>,
                expectedDurationMs: Long,
                quality: LxQuality,
            ): LxAudioValidation {
                probeCount++
                return LxAudioValidation.Invalid("too_short")
            }
        }
        val repo = buildRepository(listOf(bad), validator)

        val first = repo.resolveMusicUrlForSong(
            song("令世界变得更暖"),
            LxPlatform.WY,
            LxQuality.Q320,
        )
        val second = repo.resolveMusicUrlForSong(
            song("猫になりたい"),
            LxPlatform.WY,
            LxQuality.Q320,
        )

        assertTrue(first is LxResult.Err)
        assertTrue(second is LxResult.Err)
        // 同一脚本两档音质 + 第二首歌都会再次拿到同一坏地址，但只探测一次
        assertEquals(1, probeCount)
    }

    @Test
    fun `single script resolution is bounded by script budget`() = runTest {
        val hanging = fake { _, _, _, _ ->
            suspendCancellableCoroutine<LxResult<LxMusicUrl>> { /* never completes */ }
        }
        val repo = buildRepository(listOf(hanging), acceptAll)

        val result = repo.resolveMusicUrlForSong(song(), LxPlatform.WY, LxQuality.Q320)

        assertTrue(result is LxResult.Err)
        assertEquals("timeout", (result as LxResult.Err).code)
        assertTrue(
            "virtual elapsed=${testScheduler.currentTime}",
            testScheduler.currentTime <= 21_000L
        )
    }

    @Test
    fun `cancelling caller cancels in-flight script request`() = runTest {
        var cancelled = false
        val hanging = fake { _, _, _, _ ->
            suspendCancellableCoroutine<LxResult<LxMusicUrl>> { cont ->
                cont.invokeOnCancellation { cancelled = true }
            }
        }
        val repo = buildRepository(listOf(hanging), acceptAll)

        val job = launch {
            repo.resolveMusicUrlForSong(song(), LxPlatform.WY, LxQuality.Q320)
        }
        testScheduler.runCurrent()
        job.cancel()
        job.join()

        assertTrue("cancellation should reach the in-flight script request", cancelled)
    }

    @Test
    fun `scripts declaring requested quality are prioritized over lower quality scripts`() = runTest {
        val noop: suspend (LxMusicInfo, LxPlatform, LxQuality, Long) -> LxResult<LxMusicUrl> =
            { _, _, _, _ -> LxResult.Err("noop", "unused") }
        val repo = buildRepository(listOf(fake(noop)), acceptAll)
        val http = LxHttpClient(OkHttpClient())
        val lowInfo = sourceInfo()
        val flacInfo = LxSourceInfo(
            sources = mapOf("wy" to listOf("128k", "320k", "flac")),
            sourceActions = mapOf("wy" to listOf("musicurl")),
            hasRequestHandler = true
        )
        val candidates = listOf(
            item("low").copy(info = lowInfo) to FakeLxRuntime(http, "", lowInfo, noop),
            item("flac").copy(info = flacInfo) to FakeLxRuntime(http, "", flacInfo, noop)
        )

        val prioritized = repo.preferRequestedQualityScripts(
            candidates, LxPlatform.WY, LxQuality.FLAC
        )
        assertEquals(listOf("flac"), prioritized.map { it.first.id })

        // 没有任何脚本声明支持 hires 时退回全部候选，由向下降级链处理
        assertEquals(
            2,
            repo.preferRequestedQualityScripts(
                candidates, LxPlatform.WY, LxQuality.HIRES
            ).size
        )
    }
}
