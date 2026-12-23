package app.cineark.tv.feature.player

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 固定数量的协程按原顺序取任务，结果按完成顺序串行交给调用方。 */
internal suspend fun <T, R> List<T>.forEachConcurrentResult(
    parallelism: Int,
    request: suspend (T) -> R,
    publish: (Int, R) -> Unit,
) = coroutineScope {
    require(parallelism > 0)
    val next = AtomicInteger()
    val resultLock = Mutex()
    repeat(minOf(size, parallelism)) {
        launch {
            while (true) {
                ensureActive()
                val index = next.getAndIncrement()
                if (index >= size) break
                val result = request(get(index))
                resultLock.withLock {
                    ensureActive()
                    publish(index, result)
                }
            }
        }
    }
}
