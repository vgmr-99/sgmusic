package moe.ouom.neriplayer.core.update

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    fun `line events report probing winner and cancelled with elapsed`() = runTest {
        val events = mutableListOf<Triple<String, UpdateLineStatus, Long?>>()
        val result = UpdateEndpointRace.firstSuccess(
            endpoints = endpoints("slow", "fast"),
            timeoutMillis = 5_000L,
            onLineStatus = { endpoint, status, elapsed ->
                events.add(Triple(endpoint.id, status, elapsed))
            },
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
        // 两条线都先报探测中，胜出线报 Winner 且带耗时，慢线报 Cancelled
        assertEquals(
            setOf("slow", "fast"),
            events.filter { it.second == UpdateLineStatus.Probing }.map { it.first }.toSet(),
        )
        val winner = events.single { it.second == UpdateLineStatus.Winner }
        assertEquals("fast", winner.first)
        // 耗时是真实时钟差（runTest 虚拟时间不推进 nanoTime），只断言已上报
        assertTrue(winner.third != null && winner.third!! >= 0L)
        assertEquals(
            listOf("slow"),
            events.filter { it.second == UpdateLineStatus.Cancelled }.map { it.first },
        )
        assertTrue(events.none { it.second == UpdateLineStatus.Failed })
    }

    @Test
    fun `line events report failed lines and no winner when all fail`() = runTest {
        val events = mutableListOf<Pair<String, UpdateLineStatus>>()
        val result = UpdateEndpointRace.firstSuccess(
            endpoints = endpoints("a", "b"),
            timeoutMillis = 5_000L,
            onLineStatus = { endpoint, status, _ -> events.add(endpoint.id to status) },
        ) { null }
        assertNull(result)
        assertEquals(
            setOf("a", "b"),
            events.filter { it.second == UpdateLineStatus.Failed }.map { it.first }.toSet(),
        )
        assertTrue(events.none { it.second == UpdateLineStatus.Winner })
    }

    @Test
    fun `timeout reports cancelled and never a late winner`() = runTest {
        val events = mutableListOf<Pair<String, UpdateLineStatus>>()
        val result = UpdateEndpointRace.firstSuccess(
            endpoints = endpoints("stuck"),
            timeoutMillis = 1_000L,
            onLineStatus = { endpoint, status, _ -> events.add(endpoint.id to status) },
        ) {
            delay(5_000L)
            "late"
        }
        assertNull(result)
        assertEquals(
            listOf(
                "stuck" to UpdateLineStatus.Probing,
                "stuck" to UpdateLineStatus.Cancelled,
            ),
            events,
        )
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
