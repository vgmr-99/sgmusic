package moe.ouom.neriplayer.platform.lxsource

import okhttp3.OkHttpClient
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 取流请求代次隔离：新请求/取消使旧请求失效，且旧请求的取消不会误伤新请求。 */
class LxRuntimeRequestEpochTest {

    private fun runtime(): LxRuntime =
        LxRuntime(LxHttpClient(OkHttpClient.Builder().build()), "{}")

    @Test
    fun `new request epoch invalidates previous request`() {
        val r = runtime()
        val first = r.beginRequestEpoch()
        assertFalse(r.isRequestStale(first))
        val second = r.beginRequestEpoch()
        assertTrue(r.isRequestStale(first))
        assertFalse(r.isRequestStale(second))
    }

    @Test
    fun `cancelling a superseded epoch does not cancel newer request`() {
        val r = runtime()
        val first = r.beginRequestEpoch()
        val second = r.beginRequestEpoch()
        r.cancelRequest(first)
        assertFalse(r.isRequestStale(second))
    }

    @Test
    fun `cancelling current epoch invalidates it`() {
        val r = runtime()
        val current = r.beginRequestEpoch()
        r.cancelRequest(current)
        assertTrue(r.isRequestStale(current))
    }

    @Test
    fun `cancelActiveRequest invalidates in-flight request`() {
        val r = runtime()
        val current = r.beginRequestEpoch()
        r.cancelActiveRequest()
        assertTrue(r.isRequestStale(current))
    }
}
