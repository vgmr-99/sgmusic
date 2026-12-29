package moe.ouom.neriplayer.core.player.runtime.prefetch

import moe.ouom.neriplayer.data.model.playback.SongUrlResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class GenericUrlPrefetchCacheTest {
    private fun success(url: String, cacheKeyOverride: String? = null) =
        SongUrlResult.Success(url = url, cacheKeyOverride = cacheKeyOverride)

    @Test
    fun peekReturnsFreshEntryWithoutConsuming() {
        val cache = GenericUrlPrefetchCache(ttlMs = 1_000L)
        cache.put("key", success("https://example.com/a.mp3"), nowMs = 100L)
        assertEquals("https://example.com/a.mp3", cache.peek("key", nowMs = 500L)?.url)
        assertEquals("https://example.com/a.mp3", cache.consume("key", nowMs = 600L)?.url)
        assertNull(cache.consume("key", nowMs = 600L))
    }

    @Test
    fun peekAndConsumeReturnNullForMissingAndExpiredEntries() {
        val cache = GenericUrlPrefetchCache(ttlMs = 1_000L)
        assertNull(cache.peek("missing", nowMs = 0L))
        assertNull(cache.consume("missing", nowMs = 0L))
        cache.put("key", success("https://example.com/a.mp3"), nowMs = 100L)
        assertNull(cache.peek("key", nowMs = 1_100L))
        assertNull(cache.consume("key", nowMs = 1_100L))
    }

    @Test
    fun containsFreshEvictsExpiredEntry() {
        val cache = GenericUrlPrefetchCache(ttlMs = 1_000L)
        assertFalse(cache.containsFresh("missing", nowMs = 0L))
        cache.put("key", success("https://example.com/a.mp3"), nowMs = 100L)
        assertTrue(cache.containsFresh("key", nowMs = 500L))
        assertFalse(cache.containsFresh("key", nowMs = 1_100L))
        assertFalse(cache.containsFresh("key", nowMs = 1_200L))
    }

    @Test
    fun putEvictsExpiredAndOldestAndClampsTtl() {
        val cache = GenericUrlPrefetchCache(ttlMs = 1_000L, maxEntries = 2)
        cache.put("a", success("https://example.com/a.mp3"), nowMs = 0L, ttlMsOverride = 10L)
        cache.put("b", success("https://example.com/b.mp3"), nowMs = 0L)
        cache.put("c", success("https://example.com/c.mp3"), nowMs = 100L)
        assertNull(cache.peek("a", nowMs = 100L))
        cache.put("d", success("https://example.com/d.mp3"), nowMs = 100L)
        assertNull(cache.peek("b", nowMs = 100L))
        cache.put("c", success("https://example.com/c2.mp3"), nowMs = 100L, ttlMsOverride = Long.MAX_VALUE)
        assertEquals("https://example.com/c2.mp3", cache.peek("c", nowMs = 100L)?.url)
        cache.clear()
        assertNull(cache.peek("c", nowMs = 100L))
    }

    @Test
    fun invalidArgumentsAreRejected() {
        try { GenericUrlPrefetchCache(ttlMs = 0L); fail("ttl") } catch (_: IllegalArgumentException) { }
        try { GenericUrlPrefetchCache(maxEntries = 0); fail("max") } catch (_: IllegalArgumentException) { }
        val cache = GenericUrlPrefetchCache()
        try { cache.put(" ", success("https://example.com/a.mp3"), nowMs = 0L); fail("key") }
        catch (_: IllegalArgumentException) { }
    }

    @Test
    fun ttlPolicyCoversDurationAndDefaults() {
        assertEquals(90_000L, resolveGenericUrlPrefetchTtlMs(0L))
        assertEquals(90_000L, resolveGenericUrlPrefetchTtlMs(-1L))
        assertEquals(90_000L, resolveGenericUrlPrefetchTtlMs(60_000L))
        assertEquals(GENERIC_URL_PREFETCH_MAX_TTL_MS, resolveGenericUrlPrefetchTtlMs(Long.MAX_VALUE / 2))
        assertEquals(5L, resolveGenericUrlPrefetchTtlMs(0L, defaultTtlMs = 0L, maxTtlMs = 5L).coerceAtLeast(5L))
    }

    @Test
    fun bytesPolicyClampsContentLength() {
        assertEquals(GENERIC_MEDIA_PREFETCH_BYTES, resolveGenericMediaPrefetchBytes(null))
        assertEquals(GENERIC_MEDIA_PREFETCH_BYTES, resolveGenericMediaPrefetchBytes(0L))
        assertEquals(GENERIC_MEDIA_PREFETCH_BYTES, resolveGenericMediaPrefetchBytes(-1L))
        assertEquals(256L * 1024L, resolveGenericMediaPrefetchBytes(1L))
        assertEquals(512L * 1024L, resolveGenericMediaPrefetchBytes(512L * 1024L))
        assertEquals(GENERIC_MEDIA_PREFETCH_BYTES, resolveGenericMediaPrefetchBytes(Long.MAX_VALUE))
    }

    @Test
    fun cacheKeyPolicyPrefersTrimmedOverride() {
        assertEquals("generic", resolveGenericMediaPrefetchCacheKey("generic", success("u")))
        assertEquals("generic", resolveGenericMediaPrefetchCacheKey("generic", success("u", "  ")))
        assertEquals("override", resolveGenericMediaPrefetchCacheKey("generic", success("u", " override ")))
    }
}
