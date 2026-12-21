package org.blaykie.nativeapp

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.blaykie.nativeapp.render.DocumentFonts
import org.blaykie.nativeapp.render.DownloadableFont
import org.blaykie.nativeapp.render.FontImportFailure
import org.blaykie.nativeapp.render.fontCatalog

@Composable
internal fun FontDownloadDialog(close: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val installed by DocumentFonts.families.collectAsState()
    var active by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var credits by remember { mutableStateOf(false) }

    fun download(font: DownloadableFont) {
        if (active != null) return
        active = font.name
        error = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) { DocumentFonts.download(context, font) }
            } catch (e: CancellationException) { throw e }
            catch (e: FontImportFailure) { error = e.message }
            catch (_: Exception) { error = "Could not download ${font.name}. Check your connection and storage, then try again." }
            finally { active = null }
        }
    }

    AlertDialog(
        onDismissRequest = { if (credits) credits = false else close() },
        title = { Text(if (credits) "Font licenses" else "Download fonts") },
        text = {
            if (credits) FontCredits() else Column {
                error?.let {
                    Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.error)
                }
                active?.let {
                    Text("Downloading $it…", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    item {
                        Text("Tap a font to download its regular face from Google Fonts via GitHub. Once installed, select it in the font list.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    fontCatalog.forEach { (group, fonts) ->
                        item { Text(group, Modifier.padding(top = 16.dp, bottom = 4.dp),
                            color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge) }
                        items(fonts, key = { it.name }) { font ->
                            val present = installed.keys.any { it.equals(font.name, ignoreCase = true) }
                            val enabled = active == null && !present
                            Row(Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button,
                                onClickLabel = "Download ${font.name}") { download(font) }
                                .heightIn(min = 56.dp).padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(font.name, style = MaterialTheme.typography.bodyMedium)
                                    Text("${(font.bytes + 1023) / 1024} KiB", style = MaterialTheme.typography.bodySmall)
                                }
                                Text(when {
                                    present -> "Installed"
                                    active == font.name -> "Downloading…"
                                    else -> "Download"
                                }, color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (credits) credits = false else close() }) {
                Text(if (credits) "Back" else if (active == null) "Done" else "Cancel")
            }
        },
        dismissButton = {
            if (!credits && active == null) TextButton(onClick = { credits = true }) { Text("Licenses") }
        }
    )
}

@Composable
private fun FontCredits() {
    val resources = LocalContext.current.resources
    val notices by produceState("", resources) {
        value = withContext(Dispatchers.IO) {
            listOf(R.raw.download_font_credits, R.raw.tinos_ofl).joinToString("\n") { id ->
                resources.openRawResource(id).bufferedReader().use { it.readText() }
            }
        }
    }
    LazyColumn { item { Text(notices, style = MaterialTheme.typography.bodySmall) } }
}
