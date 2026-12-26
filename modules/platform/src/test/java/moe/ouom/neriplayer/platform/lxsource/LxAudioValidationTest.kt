package moe.ouom.neriplayer.platform.lxsource

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 音频返回校验：拒绝酷我镜像短片段/非音频内容，不误杀正常长度音频。 */
class LxAudioValidationTest {

    private fun probe(
        statusCode: Int = 206,
        contentType: String? = "audio/mpeg",
        totalBytes: Long = -1L,
        reachable: Boolean = true,
        error: String? = null,
    ) = LxHttpClient.AudioProbe(
        reachable = reachable,
        statusCode = statusCode,
        contentType = contentType,
        totalBytes = totalBytes,
        error = error,
    )

    @Test
    fun `kuwo six-second mirror clip is rejected for full song`() {
        // 日志中 101273 字节 / bufferedMs=6295 的酷我错误片段
        val result = validateAudioProbe(
            probe = probe(totalBytes = 101_273L),
            expectedDurationMs = 180_000L,
        )
        assertTrue(result is LxAudioValidation.Invalid)
        assertTrue((result as LxAudioValidation.Invalid).reason.startsWith("too_short"))
    }

    @Test
    fun `full-length 128k audio passes`() {
        val result = validateAudioProbe(
            probe = probe(totalBytes = 2_880_000L),
            expectedDurationMs = 180_000L,
        )
        assertEquals(LxAudioValidation.Valid, result)
    }

    @Test
    fun `unknown content length is not rejected`() {
        val result = validateAudioProbe(
            probe = probe(totalBytes = -1L),
            expectedDurationMs = 180_000L,
        )
        assertEquals(LxAudioValidation.Valid, result)
    }

    @Test
    fun `html error page is rejected even when length is unknown`() {
        val result = validateAudioProbe(
            probe = probe(statusCode = 200, contentType = "text/html; charset=utf-8", totalBytes = -1L),
            expectedDurationMs = 180_000L,
        )
        assertTrue(result is LxAudioValidation.Invalid)
        assertTrue((result as LxAudioValidation.Invalid).reason.startsWith("content_type"))
    }

    @Test
    fun `unreachable url is rejected`() {
        val result = validateAudioProbe(
            probe = probe(reachable = false, statusCode = 0, error = "timeout"),
            expectedDurationMs = 180_000L,
        )
        assertTrue(result is LxAudioValidation.Invalid)
        assertTrue((result as LxAudioValidation.Invalid).reason.startsWith("unreachable"))
    }

    @Test
    fun `http error status is rejected`() {
        val result = validateAudioProbe(
            probe = probe(statusCode = 403, contentType = null, totalBytes = -1L),
            expectedDurationMs = 180_000L,
        )
        assertTrue(result is LxAudioValidation.Invalid)
        assertTrue((result as LxAudioValidation.Invalid).reason.startsWith("http_403"))
    }

    @Test
    fun `range not satisfiable is treated as reachable with unknown length`() {
        // 服务器不支持 Range 返回 416 时不能误判为资源不存在
        val result = validateAudioProbe(
            probe = probe(statusCode = 416, contentType = null, totalBytes = -1L),
            expectedDurationMs = 180_000L,
        )
        assertEquals(LxAudioValidation.Valid, result)
    }

    @Test
    fun `json error payload is rejected`() {
        val result = validateAudioProbe(
            probe = probe(statusCode = 200, contentType = "application/json", totalBytes = 100L),
            expectedDurationMs = 180_000L,
        )
        assertTrue(result is LxAudioValidation.Invalid)
        assertTrue((result as LxAudioValidation.Invalid).reason.startsWith("content_type"))
    }

    @Test
    fun `short songs are not rejected by the long-song duration heuristic`() {
        val result = validateAudioProbe(
            probe = probe(totalBytes = 101_273L),
            expectedDurationMs = 20_000L,
        )
        assertEquals(LxAudioValidation.Valid, result)
    }

    @Test
    fun `tiny payload is rejected for normal song`() {
        val result = validateAudioProbe(
            probe = probe(totalBytes = 8_000L),
            expectedDurationMs = 120_000L,
        )
        assertTrue(result is LxAudioValidation.Invalid)
    }

    @Test
    fun `320k request rejects a 128k stream`() {
        // 180s * 128kbps / 8 = 2,880,000 bytes
        val result = validateAudioProbe(
            probe = probe(totalBytes = 2_880_000L),
            expectedDurationMs = 180_000L,
            quality = LxQuality.Q320,
        )
        assertTrue(result is LxAudioValidation.Invalid)
        assertTrue((result as LxAudioValidation.Invalid).reason.startsWith("low_bitrate"))
    }

    @Test
    fun `320k request accepts a 320k stream`() {
        // 180s * 320kbps / 8 = 7,200,000 bytes
        val result = validateAudioProbe(
            probe = probe(totalBytes = 7_200_000L),
            expectedDurationMs = 180_000L,
            quality = LxQuality.Q320,
        )
        assertEquals(LxAudioValidation.Valid, result)
    }

    @Test
    fun `128k request accepts a 128k stream`() {
        val result = validateAudioProbe(
            probe = probe(totalBytes = 2_880_000L),
            expectedDurationMs = 180_000L,
            quality = LxQuality.Q128,
        )
        assertEquals(LxAudioValidation.Valid, result)
    }

    @Test
    fun `lossless request rejects a lossy container even at high bitrate`() {
        val result = validateAudioProbe(
            probe = probe(contentType = "audio/mpeg", totalBytes = 20_000_000L),
            expectedDurationMs = 180_000L,
            quality = LxQuality.FLAC,
        )
        assertTrue(result is LxAudioValidation.Invalid)
        assertTrue((result as LxAudioValidation.Invalid).reason.startsWith("lossless_container_mismatch"))
    }

    @Test
    fun `lossless request accepts a flac container with plausible bitrate`() {
        val result = validateAudioProbe(
            probe = probe(contentType = "audio/flac", totalBytes = 20_000_000L),
            expectedDurationMs = 180_000L,
            quality = LxQuality.FLAC,
        )
        assertEquals(LxAudioValidation.Valid, result)
    }

    @Test
    fun `bitrate check does not apply to short clips or unknown length`() {
        assertEquals(
            LxAudioValidation.Valid,
            validateAudioProbe(
                probe = probe(totalBytes = 101_273L),
                expectedDurationMs = 20_000L,
                quality = LxQuality.Q320,
            )
        )
        assertEquals(
            LxAudioValidation.Valid,
            validateAudioProbe(
                probe = probe(contentType = "audio/flac", totalBytes = -1L),
                expectedDurationMs = 180_000L,
                quality = LxQuality.FLAC,
            )
        )
    }
}
