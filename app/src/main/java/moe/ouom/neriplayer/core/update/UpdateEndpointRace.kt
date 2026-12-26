package moe.ouom.neriplayer.core.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select

/**
 * 端点竞速：并发探测多个端点，第一个拿到有效结果的胜出，其余立即取消。
 *
 * 设计要点：
 * - 慢/失败的端点不阻塞快的端点；
 * - 全部失败或超过 [timeoutMillis] 时返回 null，由调用方决定回退策略；
 * - 探测逻辑必须是可取消的挂起函数（见 [awaitResponse]），否则胜出后无法及时取消流量；
 * - [onLineStatus] 把每条线路的探测/胜出/失败/取消与耗时实时报给调用方，
 *   供 UI 可视化竞速过程；不关心过程的调用方（版本检查）可不传。
 *   回调在竞速内部锁下调用，必须轻量且不能反过来阻塞竞速。
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal object UpdateEndpointRace {

    suspend fun <T> firstSuccess(
        endpoints: List<UpdateEndpoint>,
        timeoutMillis: Long,
        onLineStatus: (UpdateEndpoint, UpdateLineStatus, Long?) -> Unit = { _, _, _ -> },
        probe: suspend (UpdateEndpoint) -> T?,
    ): T? {
        if (endpoints.isEmpty()) return null
        return coroutineScope {
            val winner = CompletableDeferred<T?>()
            val allDone = CompletableDeferred<Unit>()
            // 终态判定与收尾上报共用一把锁，避免出现「已报取消、又报胜出」
            // 或超时后迟到的成功被报成胜出这类自相矛盾的线路状态。
            val lock = Any()
            val settledIds = mutableSetOf<String>()
            var winnerClaimed = false
            var raceClosed = false

            fun reportLocked(
                endpoint: UpdateEndpoint,
                status: UpdateLineStatus,
                elapsedMillis: Long?,
            ) {
                if (status != UpdateLineStatus.Probing) settledIds.add(endpoint.id)
                onLineStatus(endpoint, status, elapsedMillis)
            }

            val jobs = endpoints.map { endpoint ->
                async {
                    val startedAt = System.nanoTime()
                    fun elapsedMillis(): Long = (System.nanoTime() - startedAt) / 1_000_000L
                    synchronized(lock) {
                        reportLocked(endpoint, UpdateLineStatus.Probing, null)
                    }
                    val result = try {
                        probe(endpoint)
                    } catch (e: CancellationException) {
                        // 被胜出线路/超时取消不是探测失败，终态由收尾统一报 Cancelled
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                    synchronized(lock) {
                        when {
                            raceClosed ->
                                reportLocked(endpoint, UpdateLineStatus.Cancelled, elapsedMillis())
                            result == null ->
                                reportLocked(endpoint, UpdateLineStatus.Failed, elapsedMillis())
                            !winnerClaimed -> {
                                winnerClaimed = true
                                // 先报胜出再 complete，保证收尾时胜出线路已是终态
                                reportLocked(endpoint, UpdateLineStatus.Winner, elapsedMillis())
                                winner.complete(result)
                            }
                            else ->
                                // 探测成功但已有更快的线路胜出，按已取消展示
                                reportLocked(endpoint, UpdateLineStatus.Cancelled, elapsedMillis())
                        }
                    }
                }
            }
            launch {
                try {
                    jobs.awaitAll()
                    allDone.complete(Unit)
                } catch (e: CancellationException) {
                    // 胜出/超时后取消其余探测会让 awaitAll 抛取消，
                    // 此时 select 已经有结果，不能让它冒泡成整场竞速失败
                }
            }

            val result = select<T?> {
                winner.onAwait { it }
                allDone.onAwait { null }
                onTimeout(timeoutMillis) { null }
            }
            synchronized(lock) {
                raceClosed = true
                endpoints.forEach { endpoint ->
                    if (endpoint.id !in settledIds) {
                        reportLocked(endpoint, UpdateLineStatus.Cancelled, null)
                    }
                }
            }
            jobs.forEach { it.cancel() }
            result
        }
    }
}
