package com.example.ai

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

@Immutable
data class AiConcurrencyStats(
    val activeLocal: Int = 0,
    val queuedLocal: Int = 0,
    val maxLocalConcurrent: Int = AiConcurrencyController.DEFAULT_MAX_LOCAL_CONCURRENT,
    val activeCloud: Int = 0,
    val queuedCloud: Int = 0,
    val maxCloudConcurrent: Int = AiConcurrencyController.DEFAULT_MAX_CLOUD_CONCURRENT,
    val completedTasks: Int = 0,
    val rejectedTasks: Int = 0
) {
    val totalActive: Int get() = activeLocal + activeCloud
    val totalQueued: Int get() = queuedLocal + queuedCloud
}

/**
 * Bounded Coroutine Pool & Concurrency Controller for LumaLedger AI Workloads.
 *
 * Prevents RAM/GPU exhaustion, thermal throttling, socket starvation, and OOM crashes
 * by strictly bounding simultaneous execution across two isolated lanes:
 * 1. **On-Device LiteRT-LM Lane** (`maxConcurrent = 1`, `maxQueue = 4`):
 *    Guarantees single-engine serialized execution so mobile NPU/GPU/RAM never doubles weights.
 * 2. **Cloud API Lane** (`maxConcurrent = 3`, `maxQueue = 8`):
 *    Runs Gemini / DeepSeek / Qwen / Spark calls on a dedicated bounded IO coroutine pool
 *    with strict backpressure if too many requests pile up simultaneously.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AiConcurrencyController(
    val maxLocalConcurrent: Int = DEFAULT_MAX_LOCAL_CONCURRENT,
    val maxLocalQueue: Int = DEFAULT_MAX_LOCAL_QUEUE,
    val maxCloudConcurrent: Int = DEFAULT_MAX_CLOUD_CONCURRENT,
    val maxCloudQueue: Int = DEFAULT_MAX_CLOUD_QUEUE
) {
    private val localDispatcher = Dispatchers.Default.limitedParallelism(maxLocalConcurrent)
    private val cloudDispatcher = Dispatchers.IO.limitedParallelism(maxCloudConcurrent)

    private val localSemaphore = Semaphore(permits = maxLocalConcurrent)
    private val cloudSemaphore = Semaphore(permits = maxCloudConcurrent)

    private val localInFlight = AtomicInteger(0)
    private val cloudInFlight = AtomicInteger(0)

    private val _stats = MutableStateFlow(
        AiConcurrencyStats(
            maxLocalConcurrent = maxLocalConcurrent,
            maxCloudConcurrent = maxCloudConcurrent
        )
    )
    val stats: StateFlow<AiConcurrencyStats> = _stats.asStateFlow()

    suspend fun <T> runLocalTask(taskName: String = "local", block: suspend () -> T): T {
        val inFlightNow = localInFlight.incrementAndGet()
        if (inFlightNow > maxLocalQueue + maxLocalConcurrent) {
            localInFlight.decrementAndGet()
            _stats.update { it.copy(rejectedTasks = it.rejectedTasks + 1) }
            throw AiConcurrencyLimitException("端侧模型并发队列已满（$taskName），已自动限流以防内存溢出，请稍候重试。")
        }
        _stats.update { it.copy(queuedLocal = (it.queuedLocal + 1).coerceAtLeast(0)) }

        var acquired = false
        return try {
            localSemaphore.acquire()
            acquired = true
            _stats.update {
                it.copy(
                    queuedLocal = (it.queuedLocal - 1).coerceAtLeast(0),
                    activeLocal = it.activeLocal + 1
                )
            }
            val result = withContext(localDispatcher) { block() }
            _stats.update { it.copy(completedTasks = it.completedTasks + 1) }
            result
        } finally {
            localInFlight.decrementAndGet()
            if (acquired) {
                _stats.update { it.copy(activeLocal = (it.activeLocal - 1).coerceAtLeast(0)) }
                localSemaphore.release()
            } else {
                _stats.update { it.copy(queuedLocal = (it.queuedLocal - 1).coerceAtLeast(0)) }
            }
        }
    }

    suspend fun <T> runCloudTask(taskName: String = "cloud", block: suspend () -> T): T {
        val inFlightNow = cloudInFlight.incrementAndGet()
        if (inFlightNow > maxCloudQueue + maxCloudConcurrent) {
            cloudInFlight.decrementAndGet()
            _stats.update { it.copy(rejectedTasks = it.rejectedTasks + 1) }
            throw AiConcurrencyLimitException("云端请求排队过多（$taskName），已触发并发保护限流，请稍候再试。")
        }
        _stats.update { it.copy(queuedCloud = (it.queuedCloud + 1).coerceAtLeast(0)) }

        var acquired = false
        return try {
            cloudSemaphore.acquire()
            acquired = true
            _stats.update {
                it.copy(
                    queuedCloud = (it.queuedCloud - 1).coerceAtLeast(0),
                    activeCloud = it.activeCloud + 1
                )
            }
            val result = withContext(cloudDispatcher) { block() }
            _stats.update { it.copy(completedTasks = it.completedTasks + 1) }
            result
        } finally {
            cloudInFlight.decrementAndGet()
            if (acquired) {
                _stats.update { it.copy(activeCloud = (it.activeCloud - 1).coerceAtLeast(0)) }
                cloudSemaphore.release()
            } else {
                _stats.update { it.copy(queuedCloud = (it.queuedCloud - 1).coerceAtLeast(0)) }
            }
        }
    }

    fun <T> guardLocalFlow(taskName: String = "local_stream", block: () -> Flow<T>): Flow<T> = flow {
        val inFlightNow = localInFlight.incrementAndGet()
        if (inFlightNow > maxLocalQueue + maxLocalConcurrent) {
            localInFlight.decrementAndGet()
            _stats.update { it.copy(rejectedTasks = it.rejectedTasks + 1) }
            throw AiConcurrencyLimitException("端侧模型正在繁忙处理其他任务（$taskName），请稍候再试。")
        }
        _stats.update { it.copy(queuedLocal = (it.queuedLocal + 1).coerceAtLeast(0)) }
        var acquired = false
        try {
            localSemaphore.acquire()
            acquired = true
            _stats.update {
                it.copy(
                    queuedLocal = (it.queuedLocal - 1).coerceAtLeast(0),
                    activeLocal = it.activeLocal + 1
                )
            }
            block().collect { emit(it) }
            _stats.update { it.copy(completedTasks = it.completedTasks + 1) }
        } finally {
            localInFlight.decrementAndGet()
            if (!acquired) {
                _stats.update { it.copy(queuedLocal = (it.queuedLocal - 1).coerceAtLeast(0)) }
            } else {
                _stats.update { it.copy(activeLocal = (it.activeLocal - 1).coerceAtLeast(0)) }
                localSemaphore.release()
            }
        }
    }

    fun <T> guardCloudFlow(taskName: String = "cloud_stream", block: () -> Flow<T>): Flow<T> = flow {
        val inFlightNow = cloudInFlight.incrementAndGet()
        if (inFlightNow > maxCloudQueue + maxCloudConcurrent) {
            cloudInFlight.decrementAndGet()
            _stats.update { it.copy(rejectedTasks = it.rejectedTasks + 1) }
            throw AiConcurrencyLimitException("云端 AI 请求队列已满（$taskName），已触发并发保护限流。")
        }
        _stats.update { it.copy(queuedCloud = (it.queuedCloud + 1).coerceAtLeast(0)) }
        var acquired = false
        try {
            cloudSemaphore.acquire()
            acquired = true
            _stats.update {
                it.copy(
                    queuedCloud = (it.queuedCloud - 1).coerceAtLeast(0),
                    activeCloud = it.activeCloud + 1
                )
            }
            block().collect { emit(it) }
            _stats.update { it.copy(completedTasks = it.completedTasks + 1) }
        } finally {
            cloudInFlight.decrementAndGet()
            if (!acquired) {
                _stats.update { it.copy(queuedCloud = (it.queuedCloud - 1).coerceAtLeast(0)) }
            } else {
                _stats.update { it.copy(activeCloud = (it.activeCloud - 1).coerceAtLeast(0)) }
                cloudSemaphore.release()
            }
        }
    }

    companion object {
        const val DEFAULT_MAX_LOCAL_CONCURRENT = 1
        const val DEFAULT_MAX_LOCAL_QUEUE = 4
        const val DEFAULT_MAX_CLOUD_CONCURRENT = 3
        const val DEFAULT_MAX_CLOUD_QUEUE = 8
    }
}

class AiConcurrencyLimitException(message: String) : IllegalStateException(message)
