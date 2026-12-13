package org.blaykie.nativeapp.session

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Keeps disk saves off the caller's thread. [submit] records the newest value and writes
 * it after [delayMs] of quiet (a keystroke only ever queues); [flushNow] writes the queued
 * value immediately, still on [Dispatchers.IO], and blocks the caller until it is done so
 * navigation can wait for it. A version counter under a short state lock means an older
 * save can never overwrite a newer one, while a separate write lock keeps the file writes
 * themselves in order. [dropPending] discards a queued value once a newer writer (an
 * undo) owns the file.
 */
internal class DebouncedSaver<T : Any>(
    private val scope: CoroutineScope,
    private val write: (T) -> Unit,
    private val onWriteFailed: () -> Unit = {},
    private val delayMs: Long = 300L,
) {
    private val stateLock = ReentrantLock()
    private val writeLock = ReentrantLock()
    private var timer: Job? = null
    private var pending: T? = null
    private var version = 0L
    private var writtenVersion = 0L

    /** Queue [value] for a debounced save. Never blocks the caller. */
    fun submit(value: T) {
        stateLock.withLock { pending = value; version += 1 }
        timer?.cancel()
        timer = scope.launch {
            delay(delayMs)
            val saved = withContext(Dispatchers.IO) { writeNewest() }
            if (!saved) onWriteFailed()
        }
    }

    /** Write the queued value now, on [Dispatchers.IO]; false when the write failed. */
    fun flushNow(): Boolean {
        timer?.cancel()
        return runBlocking(Dispatchers.IO) { writeNewest() }
    }

    /** Forget the queued value; used when a newer writer (an undo) owns the file. */
    fun dropPending() {
        timer?.cancel()
        stateLock.withLock { pending = null }
    }

    private fun writeNewest(): Boolean {
        writeLock.lock()
        try {
            val snapshot = stateLock.withLock { pending?.let { it to version } } ?: return true
            val (value, myVersion) = snapshot
            if (myVersion <= writtenVersion) {
                stateLock.withLock { if (version == myVersion) pending = null }
                return true
            }
            return try {
                write(value)
                stateLock.withLock { writtenVersion = myVersion; if (version == myVersion) pending = null }
                true
            } catch (error: Exception) {
                stateLock.withLock { if (version == myVersion) pending = null }
                false
            }
        } finally {
            writeLock.unlock()
        }
    }
}
