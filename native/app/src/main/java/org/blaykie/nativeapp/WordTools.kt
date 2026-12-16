package org.blaykie.nativeapp

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.blaykie.nativeapp.docx.*
import org.blaykie.nativeapp.render.DocumentFonts
import org.blaykie.nativeapp.render.FontImportFailure

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun WordTools(
    project: DocxProject, block: Int, selection: TextRange, dismiss: () -> Unit,
    apply: (Int, WordEdit?, TextRange) -> Unit,
) {
    var page by rememberSaveable { mutableStateOf("Format") }
    val length = remember(project, block) { project.blockText(block).length }
    val start = if (selection.collapsed) 0 else selection.min
    val end = if (selection.collapsed) length else selection.max
    fun set(tool: WordTool, value: String) = apply(block, WordEdit(tool, start, end, value), selection)
    if (page == "Find") {
        FindText(project, block, selection.min, dismiss, apply)
        return
    }
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
            .padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(page, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                if (page != "Format") TextButton(onClick = { page = "Format" }) { Text("Back") }
                TextButton(onClick = dismiss) { Text("Close") }
            }
            if (page == "Fonts") {
                FontPanel { set(WordTool.Font, it) }
            } else {
                Text(if (selection.collapsed) "Text formatting applies to this paragraph." else "Text formatting applies to the selection.",
                    style = MaterialTheme.typography.bodyMedium)
                val active = remember(project, block, start, end) {
                    val xml = project.searchSnapshot()[block].xml
                    Paragraph(xml).segments.firstOrNull { it.kind == "text" && (it.off1 > start || length == 0) }?.rpr.orEmpty()
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((tool, tag) in listOf(WordTool.Bold to "b", WordTool.Italic to "i", WordTool.Underline to "u")) {
                        val value = Regex("<w:" + tag + "\\b[^>]*>").find(active)?.value
                        val enabled = value != null && !Regex("w:val=[\\\"'](0|false|off|none)[\\\"']").containsMatchIn(value)
                        FilterChip(selected = enabled, onClick = {
                            set(tool, if (tool == WordTool.Underline) { if (enabled) "none" else "single" }
                                else if (enabled) "0" else "1")
                        }, label = {
                            Text(tool.name,
                                fontWeight = if (tool == WordTool.Bold) FontWeight.Bold else null,
                                fontStyle = if (tool == WordTool.Italic) FontStyle.Italic else null,
                                textDecoration = if (tool == WordTool.Underline) TextDecoration.Underline else null)
                        })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { page = "Fonts" }) { Text("Fonts") }
                    Spacer(Modifier.width(12.dp))
                    var size by rememberSaveable { mutableStateOf("") }
                    OutlinedTextField(size, { if (it.length <= 2 && it.all(Char::isDigit)) size = it },
                        Modifier.weight(1f), label = { Text("Size (pt)") }, singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
                    TextButton(enabled = (size.toIntOrNull() ?: 0) in 6..96,
                        onClick = { set(WordTool.Size, size) }) { Text("Set") }
                }
                WordOptions("Text colour", listOf("Auto" to "auto", "Black" to "000000", "Blue" to "1D4ED8",
                    "Red" to "B91C1C", "Green" to "166534", "Purple" to "7E22CE")) { set(WordTool.Colour, it) }
                WordOptions("Highlight", listOf("None" to "none", "Yellow" to "yellow", "Green" to "green",
                    "Cyan" to "cyan", "Pink" to "magenta")) { set(WordTool.Highlight, it) }
                HorizontalDivider()
                WordOptions("Alignment", listOf("Left" to "left", "Centre" to "center", "Right" to "right",
                    "Justify" to "both")) { set(WordTool.Alignment, it) }
                WordOptions("Line spacing", listOf("1.0" to "240", "1.15" to "276", "1.5" to "360",
                    "2.0" to "480")) { set(WordTool.Spacing, it) }
                HorizontalDivider()
                TextButton(onClick = { page = "Find" }) { Text("Find and replace") }
                TextButton(onClick = {
                    apply(block, WordEdit(WordTool.Break, selection.max, selection.max, "\n"), selection)
                }) { Text("New paragraph at cursor") }
                if (block > 0) TextButton(onClick = {
                    apply(block, WordEdit(WordTool.Join, 0, 0), selection)
                }) { Text("Join with previous paragraph") }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WordOptions(title: String, choices: List<Pair<String, String>>, choose: (String) -> Unit) {
    Text(title, style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((label, value) in choices) {
            AssistChip(onClick = { choose(value) }, label = { Text(label) })
        }
    }
}

@Composable
private fun FontPanel(choose: (String) -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val families by DocumentFonts.families.collectAsState()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var removing by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(context) { withContext(Dispatchers.IO) { DocumentFonts.load(context) } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            error = ""
            try {
                withContext(Dispatchers.IO) { DocumentFonts.install(context, uri) }
            } catch (e: CancellationException) { throw e }
            catch (e: FontImportFailure) { error = e.message.orEmpty() }
            catch (_: Exception) {
                error = "Could not add this font. Choose a valid TTF or OTF up to 16 MiB."
            } finally { busy = false }
        }
    }
    Text("Add a TTF or OTF you have permission to use. The file stays on this device. Other devices need the same font to display it exactly.",
        style = MaterialTheme.typography.bodyMedium)
    OutlinedButton(enabled = !busy, onClick = {
        try { picker.launch(arrayOf("*/*")) }
        catch (_: Exception) { error = "Could not open the file picker." }
    }) { Text("Add font") }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
    for ((name, family) in families.toSortedMap()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { choose(name) }, modifier = Modifier.weight(1f)) { Text(name, fontFamily = family) }
            TextButton(enabled = !busy, onClick = { removing = name }) { Text("Remove") }
        }
    }
    removing?.let { name ->
        AlertDialog(onDismissRequest = { removing = null }, title = { Text("Remove $name?") },
            text = { Text("Documents keep the font name. Blaykie will use a fallback on this device.") },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    scope.launch {
                        try { withContext(Dispatchers.IO) { DocumentFonts.remove(name) } }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { error = "Could not remove this font." }
                    }
                }) { Text("Remove") }
            }, dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } })
    }
    HorizontalDivider()
    Text("Document fonts", style = MaterialTheme.typography.titleSmall)
    for (name in listOf("Times New Roman", "Lora", "Sans-serif", "Monospace")) {
        if (DocumentFonts.find(name) == null) {
            TextButton(onClick = { choose(name) }) {
                Text(if (name == "Times New Roman") "Times New Roman (Tinos fallback)" else name,
                    fontFamily = org.blaykie.nativeapp.render.availableFont(name))
            }
        }
    }
}

@Composable
private fun FindText(project: DocxProject, block: Int, start: Int, close: () -> Unit,
                     apply: (Int, WordEdit?, TextRange) -> Unit) {
    val blocks = remember(project) { project.searchSnapshot() }
    var query by rememberSaveable { mutableStateOf("") }
    var replacement by rememberSaveable { mutableStateOf("") }
    var match by remember { mutableStateOf<WordMatch?>(null) }
    var preview by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun find() {
        val last = match
        busy = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.Default) {
                    val hit = searchParagraphs(blocks, query, last?.block ?: block, last?.end ?: start)
                    hit?.let {
                        val line = Paragraph(blocks[it.block].xml).text
                        it to line.substring(maxOf(0, it.start - 32), minOf(line.length, it.end + 32))
                    }
                }
                match = result?.first
                preview = result?.second ?: "No matches in body paragraphs."
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { match = null; preview = "Could not search this document." }
            finally { busy = false }
        }
    }
    AlertDialog(onDismissRequest = close, title = { Text("Find and replace") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(query, { query = it.take(256); match = null; preview = "" },
                    label = { Text("Find in paragraphs") }, singleLine = true, enabled = !busy)
                OutlinedTextField(replacement, { replacement = it }, label = { Text("Replace with") }, singleLine = true)
                TextButton(onClick = ::find, enabled = !busy && query.isNotBlank()) { Text("Find next") }
                if (preview.isNotEmpty()) Text(preview)
                match?.let { hit ->
                    TextButton(enabled = !busy, onClick = {
                        apply(hit.block, null, TextRange(hit.start, hit.end))
                    }) { Text("Show in document") }
                }
            }
        },
        confirmButton = {
            val hit = match
            TextButton(enabled = !busy && hit != null, onClick = {
                if (hit != null) apply(hit.block, WordEdit(WordTool.Replace, hit.start, hit.end, replacement),
                    TextRange(hit.start, hit.end))
            }) { Text(if (replacement.isEmpty()) "Delete match" else "Replace") }
        }, dismissButton = { TextButton(onClick = close) { Text("Close") } })
}
