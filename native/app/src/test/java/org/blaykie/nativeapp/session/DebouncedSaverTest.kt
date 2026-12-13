package org.blaykie.nativeapp.session

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The in-place editor's save path: keystrokes only queue a debounced write, an explicit
 * flush writes immediately, an older save can never overwrite a newer one, and the draft
 * is on disk once the flush returns.
 */
class DebouncedSaverTest {
    private fun scope() = CoroutineScope(Dispatchers.Default)
    private fun sleeper(millis: Long) = Thread { Thread.sleep(millis) }.apply { isDaemon = true; start() }

    @Test fun manyKeystrokesProduceOneSave() {
        val writes = CopyOnWriteArrayList<Int>()
        val saver = DebouncedSaver<Int>(scope(), write = { value -> writes.add(value) }, delayMs = 300)
        repeat(20) { saver.submit(it) }
        Thread.sleep(50)
        assertTrue("no save before the debounce window", writes.isEmpty())
        Thread.sleep(800)
        assertEquals("one save, holding the last value", listOf(19), writes.toList())
    }

    @Test fun flushWritesImmediatelyAndDraftSurvives() {
        val writes = CopyOnWriteArrayList<Int>()
        // A delay far beyond the test so only an explicit flush can write.
        val saver = DebouncedSaver<Int>(scope(), write = { value -> writes.add(value) }, delayMs = 60_000)
        saver.submit(7)
        assertTrue("flush succeeds like the old synchronous save", saver.flushNow())
        assertEquals(listOf(7), writes.toList())
        Thread.sleep(150)
        assertEquals("the draft stays saved; the timer does not write again", listOf(7), writes.toList())
        saver.submit(8)
        assertTrue(saver.flushNow())
        assertEquals(listOf(7, 8), writes.toList())
    }

    @Test fun olderSaveNeverOverwritesNewer() {
        val writes = CopyOnWriteArrayList<Int>()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val saver = DebouncedSaver<Int>(scope(), write = { value ->
            if (value == 1) { started.countDown(); release.await(5, TimeUnit.SECONDS) }
            writes.add(value)
        }, delayMs = 100)
        saver.submit(1)
        assertTrue("the first write starts", started.await(5, TimeUnit.SECONDS))
        saver.submit(2)
        sleeper(100)
        assertTrue("the flush waits for the in-flight write", saver.flushNow())
        assertEquals("the older write lands first, the newer one wins", listOf(1, 2), writes.toList())
        assertTrue("nothing left to write", saver.flushNow())
        assertEquals(listOf(1, 2), writes.toList())
    }

    @Test fun failedWriteReportsAndDropsTheValue() {
        val failures = CopyOnWriteArrayList<Unit>()
        val saver = DebouncedSaver<Int>(scope(), write = { _: Int -> throw java.io.IOException("disk") },
            onWriteFailed = { failures.add(Unit) }, delayMs = 50)
        saver.submit(1)
        Thread.sleep(400)
        assertEquals("the debounce reports the failure", 1, failures.size)
        assertTrue("a later flush finds nothing stale to retry", saver.flushNow())
    }
}
