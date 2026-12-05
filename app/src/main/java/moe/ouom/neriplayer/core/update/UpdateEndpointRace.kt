package moe.ouom.neriplayer.core.update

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
 * - 探测逻辑必须是可取消的挂起函数（见 [awaitResponse]），否则胜出后无法及时取消流量。
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal object UpdateEndpointRace {

    suspend fun <T> firstSuccess(
        endpoints: List<UpdateEndpoint>,
        timeoutMillis: Long,
        probe: suspend (UpdateEndpoint) -> T?,
    ): T? {
        if (endpoints.isEmpty()) return null
        return coroutineScope {
            val winner = CompletableDeferred<T?>()
            val allDone = CompletableDeferred<Unit>()

            val jobs = endpoints.map { endpoint ->
                async {
                    val result = runCatching { probe(endpoint) }.getOrNull()
                    if (result != null) winner.complete(result)
                }
            }
            launch {
                jobs.awaitAll()
                allDone.complete(Unit)
            }

            val result = select<T?> {
                winner.onAwait { it }
                allDone.onAwait { null }
                onTimeout(timeoutMillis) { null }
            }
            jobs.forEach { it.cancel() }
            result
        }
    }
}
