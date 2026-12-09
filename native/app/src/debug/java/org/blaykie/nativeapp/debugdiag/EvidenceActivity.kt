package org.blaykie.nativeapp.debugdiag

import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.blaykie.nativeapp.SettingsStore

private fun report(context: Context, customCsl: Boolean): String = buildString {
    val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val memory = ActivityManager.MemoryInfo().also { manager.getMemoryInfo(it) }
    val web = runCatching { WebView.getCurrentWebViewPackage() }.getOrNull()
    appendLine("PID=${Process.myPid()} process start=${EvidenceLog.processStartTime}")
    appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
    appendLine("Low RAM=${manager.isLowRamDevice} memoryClass=${manager.memoryClass} MB")
    appendLine("Memory total=${memory.totalMem / 1048576} MB available=${memory.availMem / 1048576} MB")
    appendLine("WebView=${web?.packageName ?: "unknown"} ${web?.versionName ?: "unknown"}")
    appendLine("Input method=${Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/') ?: "unknown"}")
    appendLine("Custom CSL enabled=$customCsl")
    if (Build.VERSION.SDK_INT >= 30) {
        val exits = runCatching { manager.getHistoricalProcessExitReasons(null, 0, 10) }.getOrDefault(emptyList())
        exits.forEach { exit ->
            val reason = when (exit.reason) {
                android.app.ApplicationExitInfo.REASON_ANR -> "ANR"
                android.app.ApplicationExitInfo.REASON_CRASH -> "CRASH"
                android.app.ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
                android.app.ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
                android.app.ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_REQUESTED"
                android.app.ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE_USAGE"
                android.app.ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
                android.app.ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "INITIALIZATION_FAILURE"
                android.app.ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED"
                android.app.ApplicationExitInfo.REASON_OTHER -> "OTHER"
                android.app.ApplicationExitInfo.REASON_USER_STOPPED -> "USER_STOPPED"
                android.app.ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "PERMISSION_CHANGE"
                android.app.ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
                else -> "UNKNOWN(${exit.reason})"
            }
            appendLine("Exit pid=${exit.pid} time=${exit.timestamp} reason=$reason status=${exit.status} importance=${exit.importance} pss=${exit.pss / 1024} MB rss=${exit.rss / 1024} MB description=${exit.description}")
            runCatching { exit.traceInputStream?.bufferedReader()?.use { reader -> repeat(40) { val line = reader.readLine() ?: return@use; appendLine(line) } } }
        }
    } else appendLine("Historical process exit reasons require Android 11 or newer.")
    appendLine("Events (grouped by PID):")
    EvidenceLog.read().lineSequence().filter { it.isNotBlank() }.groupBy { line -> line.substringAfter("PID=", "unknown").substringBefore(' ') }
        .forEach { (pid, lines) -> appendLine("PID $pid"); lines.forEach { appendLine(it) } }
}

class EvidenceActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        EvidenceLog.start(applicationContext)
        val store = SettingsStore(applicationContext)
        setContent {
            val settings by store.settings.collectAsState(initial = null)
            var revision by remember { mutableIntStateOf(0) }
            val text = remember(settings?.customCitationStyles, revision) { report(this, settings?.customCitationStyles ?: false) }
            MaterialTheme {
                Column(Modifier.fillMaxSize().padding(16.dp)) {
                    Text("Why did the app stop (debug)", style = MaterialTheme.typography.headlineSmall)
                    Row {
                        TextButton(onClick = { (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Debug evidence", text)) }) { Text("Copy") }
                        TextButton(onClick = { EvidenceLog.clear(); revision++ }) { Text("Clear log") }
                    }
                    SelectionContainer { Text(text, Modifier.weight(1f).verticalScroll(rememberScrollState())) }
                }
            }
        }
    }
}
