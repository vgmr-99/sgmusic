package moe.ouom.neriplayer.core.update

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 端点竞速语义：首胜、失败不阻塞、全失败、超时。 */
class UpdateEndpointRaceTest {

    private fun endpoints(vararg ids: String): List<UpdateEndpoint> =
        ids.map { UpdateEndpoint(it, "https://$it") }

    @Test
    fun `first valid result wins even if others are slower`() = runTest {
        val result = UpdateEndpointRace.firstSuccess(
            endpoints = endpoints("slow", "fast"),
            timeoutMillis = 5_000L,
        ) { endpoint ->
            if (endpoint.id == "slow") {
                delay(3_000L)
                "slow-result"
            } else {
                delay(100L)
                "fast-result"
            }
        }
        assertEquals("fast-result", result)
    }

    @Test
    fun `failed endpoint does not block a later success`() = runTest {
        val result = UpdateEndpointRace.firstSuccess(
            endpoints = endpoints("bad", "good"),
            timeoutMillis = 5_000L,
        ) { endpoint ->
            if (endpoint.id == "bad") {
                null
            } else {
                delay(200L)
                "ok"
            }
        }
        assertEquals("ok", result)
    }

    @Test
    fun `all failures return null`() = runTest {
        val result = UpdateEndpointRace.firstSuccess(
            endpoints = endpoints("a", "b"),
            timeoutMillis = 5_000L,
        ) { null }
        assertNull(result)
    }

    @Test
    fun `timeout returns null and late success is ignored`() = runTest {
        val result = UpdateEndpointRace.firstSuccess(
            endpoints = endpoints("stuck"),
            timeoutMillis = 1_000L,
        ) { endpoint ->
            delay(5_000L)
            "${endpoint.id}-late"
        }
        assertNull(result)
    }

    @Test
    fun `empty endpoint list returns null`() = runTest {
        assertNull(
            UpdateEndpointRace.firstSuccess(
                endpoints = emptyList(),
                timeoutMillis = 1_000L,
            ) { "unreachable" }
        )
    }
}
