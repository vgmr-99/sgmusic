package moe.ouom.neriplayer.core.player.runtime.prefetch

import moe.ouom.neriplayer.data.model.playback.SongUrlResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GenericUrlPrefetchCacheTest {
    private fun success(url: String) = SongUrlResult.Success(url = url)

    @Test
    fun peekReturnsFreshEntryWithoutConsuming() {
        val cache = GenericUrlPrefetchCache(ttlMs = 1_000L)
        cache.put("key", success("https://example.com/a.mp3"), nowMs = 100L)
        assertEquals("https://example.com/a.mp3", cache.peek("key", nowMs = 500L)?.url)
        assertEquals("https://example.com/a.mp3", cache.consume("key", nowMs = 600L)?.url)
    }

    @Test
    fun peekReturnsNullForMissingAndExpiredEntries() {
        val cache = GenericUrlPrefetchCache(ttlMs = 1_000L)
        assertNull(cache.peek("missing", nowMs = 0L))
        cache.put("key", success("https://example.com/a.mp3"), nowMs = 100L)
        assertNull(cache.peek("key", nowMs = 1_100L))
        assertNull(cache.peek("key", nowMs = 2_000L))
    }
}
