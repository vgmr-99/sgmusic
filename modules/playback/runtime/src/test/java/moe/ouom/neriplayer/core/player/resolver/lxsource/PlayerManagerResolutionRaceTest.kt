package moe.ouom.neriplayer.core.player.resolver.lxsource

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 账号直连与 LX 脚本并发竞速：先成功者胜出，另一个被取消；
 * 单边失败/返回 null 不影响另一边。
 */
class PlayerManagerResolutionRaceTest {

    @Test
    fun `lx wins when account direct is slower`() = runTest {
        var accountCancelled = false
        val outcome = raceAccountDirectAndLx(
            resolveAccountDirect = {
                try {
                    delay(10_000)
                } finally {
                    accountCancelled = true
                }
                "account"
            },
            resolveLx = {
                delay(10)
                "lx"
            }
        )

        assertEquals("lx", outcome?.result)
        assertEquals(SelectedResolutionSource.LX, outcome?.source)
        assertTrue("loser should be cancelled", accountCancelled)
    }

    @Test
    fun `account direct wins when lx is slower`() = runTest {
        var lxCancelled = false
        val outcome = raceAccountDirectAndLx(
            resolveAccountDirect = { "account" },
            resolveLx = {
                try {
                    delay(10_000)
                } finally {
                    lxCancelled = true
                }
                "lx"
            }
        )

        assertEquals("account", outcome?.result)
        assertEquals(SelectedResolutionSource.ACCOUNT_DIRECT, outcome?.source)
        assertTrue("loser should be cancelled", lxCancelled)
    }

    @Test
    fun `account direct failure falls back to lx`() = runTest {
        val outcome = raceAccountDirectAndLx<String>(
            resolveAccountDirect = { error("boom") },
            resolveLx = {
                delay(50)
                "lx"
            }
        )

        assertEquals("lx", outcome?.result)
        assertEquals(SelectedResolutionSource.LX, outcome?.source)
    }

    @Test
    fun `null from account direct does not block lx`() = runTest {
        val outcome = raceAccountDirectAndLx(
            resolveAccountDirect = { null },
            resolveLx = {
                delay(50)
                "lx"
            }
        )

        assertEquals("lx", outcome?.result)
    }

    @Test
    fun `both sources returning null yields null`() = runTest {
        val outcome = raceAccountDirectAndLx<String>(
            resolveAccountDirect = { delay(10); null },
            resolveLx = { delay(20); null }
        )

        assertNull(outcome)
    }
}
