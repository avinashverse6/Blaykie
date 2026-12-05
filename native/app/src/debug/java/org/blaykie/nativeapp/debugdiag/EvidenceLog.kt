package org.blaykie.nativeapp.debugdiag

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

internal fun watchdogBlocked(elapsed: Long): Boolean = elapsed > 1500
internal fun evidenceLine(time: Long, pid: Int, event: String): String = "$time PID=$pid $event"
internal fun evidenceTail(lines: List<String>): List<String> = lines.takeLast(200)

/** Only these fixed event formats are accepted; query text and document content are rejected. */
internal fun safeEvidenceEvent(event: String): Boolean = listOf(
    Regex("process start"), Regex("activity create saved=(true|false)"),
    Regex("activity (start|resume|pause|stop|new intent|configuration)"),
    Regex("activity destroy changing=(true|false)"), Regex("window focus=(true|false)"),
    Regex("trim memory=[0-9]+"), Regex("low memory"), Regex("document (composed|disposed)"),
    Regex("overlay (shown|disposed|dismiss=(back|scrim|drag|close|cancel|save))"),
    Regex("search focus=(true|false)"), Regex("ime visible=(true|false)"),
    Regex("keyboard search"), Regex("search started"), Regex("search finished count=[0-9]+"),
    Regex("route [A-Z_]+"), Regex("scroll paragraph=[0-9]+ caller=(editParagraph|saveCitation)"),
).any { it.matches(event) }

object EvidenceLog {
    private lateinit var file: File
    private val started = AtomicBoolean(false)
    val processStartTime = System.currentTimeMillis()
    @JvmStatic fun start(context: Context) {
        if (!started.compareAndSet(false, true)) return
        file = File(context.filesDir, "debug-evidence.log")
        event("process start")
        Thread({ watchdog() }, "Blaykie watchdog").apply { isDaemon = true; start() }
    }
    @JvmStatic fun event(name: String) {
        if (!started.get() || !safeEvidenceEvent(name)) return
        append(name)
    }
    @Synchronized private fun append(message: String) {
        if (!::file.isInitialized) return
        runCatching {
            val line = evidenceLine(System.currentTimeMillis(), Process.myPid(), message.replace('\n', ' '))
            val lines = if (file.exists()) file.readLines() else emptyList()
            file.writeText(evidenceTail(lines + line).joinToString("\n", postfix = "\n"))
        }
    }
    @Synchronized fun read(): String = if (::file.isInitialized && file.exists()) file.readText() else ""
    @Synchronized fun clear() { if (::file.isInitialized) file.writeText("") }
    private fun watchdog() {
        val main = Handler(Looper.getMainLooper())
        while (true) {
            val latch = CountDownLatch(1)
            val start = SystemClock.uptimeMillis()
            main.post { latch.countDown() }
            if (!latch.await(1501, TimeUnit.MILLISECONDS)) {
                val elapsed = SystemClock.uptimeMillis() - start
                if (watchdogBlocked(elapsed)) {
                    append("MAIN THREAD BLOCKED ${elapsed}ms")
                    Looper.getMainLooper().thread.stackTrace.take(25).forEach { append("FRAME $it") }
                    latch.await()
                    append("MAIN THREAD RECOVERED ${SystemClock.uptimeMillis() - start}ms")
                }
            }
            Thread.sleep(500)
        }
    }
}
