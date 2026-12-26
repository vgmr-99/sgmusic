package moe.ouom.neriplayer.platform.lxsource

import org.junit.Assert.assertEquals
import org.junit.Test

/** 脚本健康度排序：坏脚本后置、成功恢复、慢成功降级、同分保持配置顺序。 */
class LxScriptHealthTrackerTest {

    @Test
    fun `failed script is ordered after healthy script`() {
        var now = 1_000L
        val tracker = LxScriptHealthTracker(now = { now })
        tracker.recordFailure("bad", 0L)
        val ordered = tracker.orderByHealth(listOf("bad", "good")) { it }
        assertEquals(listOf("good", "bad"), ordered)
    }

    @Test
    fun `success clears prior failure penalty`() {
        var now = 1_000L
        val tracker = LxScriptHealthTracker(now = { now })
        tracker.recordFailure("a", 0L)
        tracker.recordSuccess("a", 500L)
        val ordered = tracker.orderByHealth(listOf("a", "b")) { it }
        assertEquals(listOf("a", "b"), ordered)
    }

    @Test
    fun `slow success is demoted behind fast script`() {
        val tracker = LxScriptHealthTracker(
            now = { 1_000L },
            slowThresholdMs = 5_000L,
        )
        tracker.recordSuccess("slow", 9_000L)
        tracker.recordSuccess("fast", 800L)
        val ordered = tracker.orderByHealth(listOf("slow", "fast")) { it }
        assertEquals(listOf("fast", "slow"), ordered)
    }

    @Test
    fun `equal penalties preserve configured order`() {
        val tracker = LxScriptHealthTracker(now = { 1_000L })
        val ordered = tracker.orderByHealth(listOf("a", "b", "c")) { it }
        assertEquals(listOf("a", "b", "c"), ordered)
    }

    @Test
    fun `repeated failures accumulate penalty`() {
        var now = 1_000L
        val tracker = LxScriptHealthTracker(now = { now })
        tracker.recordFailure("a", 0L)
        tracker.recordFailure("b", 0L)
        tracker.recordFailure("b", 0L)
        assertEquals(listOf("a", "b"), tracker.orderByHealth(listOf("b", "a")) { it })
    }
}
