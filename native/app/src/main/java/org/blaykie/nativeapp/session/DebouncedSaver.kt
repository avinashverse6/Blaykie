package org.blaykie.nativeapp.session

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * A single ordered journal. Values are complete snapshots, so only a newer snapshot
 * or a successful write may replace a pending one. No disk work under the state lock.
 */
internal class DebouncedSaver<T : Any>(
    private val scope: CoroutineScope,
    private val write: (T) -> Unit,
    private val onWriteFailed: () -> Unit = {},
    private val delayMs: Long = 300L,
    private val retryMs: Long = 1_000L,
) {
    private val writes = Mutex()
    private var timer: Job? = null
    private var pending: T? = null
    private var version = 0L

    @Synchronized fun submit(value: T, immediate: Boolean = false) {
        pending = value
        val ticket = ++version
        timer?.cancel()
        timer = scope.launch {
            if (!immediate) delay(delayMs)
            if (!save(ticket)) {
                delay(retryMs)
                if (!save(ticket)) onWriteFailed()
            }
        }
    }

    /** An explicit attempt supersedes the timer, including any scheduled retry. */
    suspend fun flushNow(): Boolean {
        synchronized(this) {
            timer?.cancel()
            timer = null
        }
        return save(null)
    }

    private suspend fun save(ticket: Long?): Boolean = writes.withLock {
        do {
            val (value, revision) = synchronized(this) {
                if (ticket != null && ticket != version) return true
                (pending ?: return true) to version
            }
            val saved = withContext(Dispatchers.IO) {
                try {
                    write(value)
                    true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    false
                }
            }
            val current = synchronized(this) {
                if (saved && revision == version) pending = null
                revision == version
            }
            if (current) return saved
            // A racing submit owns its own timer. Explicit flushes drain it too.
        } while (ticket == null)
        true
    }
}
