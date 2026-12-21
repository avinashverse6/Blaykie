package org.blaykie.nativeapp

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.blaykie.nativeapp.docx.*
import org.blaykie.nativeapp.render.DocumentFonts
import org.blaykie.nativeapp.render.RenderListKind
import org.blaykie.nativeapp.render.FontImportFailure
import org.blaykie.nativeapp.render.availableFont
import org.blaykie.nativeapp.render.documentTinos

private val emphasis = listOf(WordTool.Bold, WordTool.Italic, WordTool.Underline)
private val spacingValues = linkedMapOf("240" to "1.0", "276" to "1.15", "360" to "1.5", "480" to "2.0")
private val inkOptions = listOf("Black" to 0x000000, "Blue" to 0x1D4ED8, "Red" to 0xB91C1C,
    "Green" to 0x166534, "Purple" to 0x7E22CE)
private val marks = listOf("Yellow" to 0xFFFF00, "Green" to 0x00FF00, "Cyan" to 0x00FFFF, "Magenta" to 0xFF00FF)

@Composable
internal fun EmphasisButtons(format: EditorFormat, set: (WordTool, String) -> Unit) {
    for (tool in emphasis) {
        val checked = format.enabled(tool)
        IconToggleButton(checked, { set(tool, format.toggle(tool)) },
            modifier = Modifier.size(48.dp).semantics { contentDescription = tool.name }) {
            Box(Modifier.size(36.dp).background(if (checked) MaterialTheme.colorScheme.primaryContainer
                else Color.Transparent, RoundedCornerShape(7.dp)), contentAlignment = Alignment.Center) {
                Text(tool.name.take(1), fontSize = 20.sp,
                    fontFamily = if (tool == WordTool.Italic) FontFamily.Serif else FontFamily.SansSerif,
                    fontStyle = if (tool == WordTool.Italic) FontStyle.Italic else FontStyle.Normal,
                    fontWeight = if (tool == WordTool.Bold) FontWeight.Bold else FontWeight.Medium,
                    color = if (checked) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                    textDecoration = if (tool == WordTool.Underline) TextDecoration.Underline else TextDecoration.None)
            }
        }
    }
}

@Composable
internal fun ColourButton(highlight: Boolean, current: Int?, click: () -> Unit) {
    IconButton(onClick = click, modifier = Modifier.size(48.dp).semantics {
        contentDescription = if (highlight) "Highlight" else "Font colour"
    }) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (highlight) Icon(painterResource(R.drawable.ic_highlight), null, Modifier.size(20.dp))
            else Text("A", fontFamily = FontFamily.SansSerif, fontSize = 20.sp, lineHeight = 22.sp)
            val colour = current?.let { Color(it or 0xff000000.toInt()) }
                ?: if (highlight) Color(0xffffdf39) else MaterialTheme.colorScheme.onSurface
            Spacer(Modifier.width(22.dp).height(3.dp).background(colour))
        }
    }
}

@Composable
internal fun RibbonRow(label: String, click: () -> Unit, modifier: Modifier = Modifier,
                      value: String? = null, icon: Int? = null, checked: Boolean = false,
                      family: FontFamily? = null, drill: Boolean = true, supportingText: String? = null) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.clickable(onClick = click).heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(painterResource(icon), null, Modifier.size(21.dp), tint = colors.onSurfaceVariant)
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(label, color = if (checked) colors.primary else colors.onSurface,
                style = MaterialTheme.typography.bodyMedium, fontSize = 15.sp, fontFamily = family,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (supportingText != null) Text(supportingText, color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall)
        }
        if (value != null) Text(value, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        if (checked) Icon(Icons.Filled.Check, null, tint = colors.primary, modifier = Modifier.size(20.dp))
        else if (drill) Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(18.dp),
            tint = colors.onSurfaceVariant)
    }
}

@Composable
private fun Separator() = HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f))

/** Reserve a portion of the viewport for Word commands. The page remains visible and scrollable. */
@Composable
internal fun WordTools(
    page: RibbonPage, format: EditorFormat, selection: TextRange, block: Int,
    project: DocxProject, setup: org.blaykie.nativeapp.render.PageSetup?,
    show: (RibbonPage) -> Unit, dismiss: () -> Unit, cite: () -> Unit, undo: () -> Unit,
    view: org.blaykie.nativeapp.render.SavedEditorSelection,
    set: (WordTool, String) -> Unit, structure: (WordEdit) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val parent = page.parent
    BackHandler { if (parent != null) show(parent) else dismiss() }
    val height = (LocalConfiguration.current.screenHeightDp * .39f).coerceIn(144f, 320f).dp
    Surface(Modifier.height(height).fillMaxWidth(), color = colors.surface, shadowElevation = 4.dp) {
        Column {
            Row(Modifier.fillMaxWidth().background(colors.primaryContainer.copy(alpha = .4f)).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (parent != null) {
                    IconButton(onClick = { show(parent) }) { Icon(painterResource(R.drawable.ic_arrow_back), "Back to " + parent.title) }
                    Text(page.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleSmall)
                } else {
                    var expanded by remember { mutableStateOf(false) }
                    Box(Modifier.weight(1f)) {
                        Row(Modifier.clickable { expanded = true }.heightIn(min = 48.dp).padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f, fill = false).padding(vertical = 4.dp)) {
                                Text(page.title, color = colors.primary, style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (page == RibbonPage.Home) Text(if (selection.collapsed) "New text" else "Selected text",
                                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Icon(painterResource(R.drawable.ic_chevron_right), "Switch tools",
                                Modifier.size(18.dp).rotate(90f), tint = colors.primary)
                        }
                        DropdownMenu(expanded, { expanded = false }) {
                            for (target in listOf(RibbonPage.Home, RibbonPage.Insert, RibbonPage.Paragraph, RibbonPage.Layout, RibbonPage.Find)) {
                                DropdownMenuItem(text = { Text(target.title) }, onClick = { expanded = false; show(target) })
                            }
                        }
                    }
                }
                IconButton(onClick = cite) { Icon(painterResource(R.drawable.ic_insert_citation), "Insert citation") }
                IconButton(onClick = undo) { Icon(painterResource(R.drawable.ic_undo), "Undo") }
                IconButton(onClick = dismiss) {
                    Icon(painterResource(R.drawable.ic_chevron_right), "Return to keyboard", Modifier.rotate(90f))
                }
            }
            Separator()
            key(page) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                    when (page) {
                        RibbonPage.Home -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RibbonRow(format.font ?: "Font", { show(RibbonPage.Fonts) }, Modifier.weight(1f))
                                VerticalDivider(Modifier.height(24.dp))
                                RibbonRow(format.size?.toString()?.removeSuffix(".0") ?: "Mixed",
                                    { show(RibbonPage.Size) }, Modifier.width(108.dp))
                            }
                            Separator()
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically) {
                                EmphasisButtons(format, set)
                                VerticalDivider(Modifier.height(20.dp))
                                ColourButton(true, format.highlight) { show(RibbonPage.Highlight) }
                                ColourButton(false, format.ink) { show(RibbonPage.Colour) }
                            }
                            Separator()
                            Alignments(format.alignment) { set(WordTool.Alignment, it) }
                            Separator()
                            Box {
                                var zoomMenu by remember { mutableStateOf(false) }
                                RibbonRow("Mobile zoom", { zoomMenu = true }, value = "${view.zoom}%")
                                DropdownMenu(zoomMenu, onDismissRequest = { zoomMenu = false }) {
                                    for (percent in listOf(75, 100, 125, 150, 175, 200)) {
                                        DropdownMenuItem(text = { Text("$percent%") }, onClick = {
                                            view.zoom = percent
                                            zoomMenu = false
                                        })
                                    }
                                }
                            }
                            RibbonRow("Line spacing", { show(RibbonPage.Spacing) },
                                value = spacingValues[format.spacing], icon = R.drawable.ic_line_spacing)
                            RibbonRow("Styles", { show(RibbonPage.Styles) },
                                value = if (format.heading == 0) "Normal" else "Heading ${format.heading}")
                            RibbonRow("Bullets and numbering", { show(RibbonPage.Lists) })
                            RibbonRow("Paragraph", { show(RibbonPage.Paragraph) }, icon = R.drawable.ic_paragraph)
                            RibbonRow("Insert", { show(RibbonPage.Insert) })
                            RibbonRow("Page layout", { show(RibbonPage.Layout) }, icon = R.drawable.ic_document_outline)
                            RibbonRow("Find and replace", { show(RibbonPage.Find) }, icon = R.drawable.ic_search)
                        }
                        RibbonPage.Insert -> InsertPanel(project, block, cite, set)
                        RibbonPage.Layout -> LayoutPanel(setup, project.pageText, set)
                        RibbonPage.Styles -> {
                            for (level in 0..3) {
                                RibbonRow(if (level == 0) "Normal" else "Heading $level",
                                    { set(WordTool.Heading, level.toString()) },
                                    checked = level == format.heading, drill = false)
                            }
                        }
                        RibbonPage.Lists -> {
                            RibbonRow("No list", { set(WordTool.ListStyle, "none") },
                                checked = format.listKind == null, drill = false)
                            RibbonRow("•    Bullets", { set(WordTool.ListStyle, "bullet") },
                                checked = format.listKind == RenderListKind.Bullet, drill = false)
                            RibbonRow("1.   Numbering", { set(WordTool.ListStyle, "decimal") },
                                checked = format.listKind == RenderListKind.Numbered, drill = false)
                        }
                        RibbonPage.Paragraph -> {
                            RibbonRow("Bullets and numbering", { show(RibbonPage.Lists) })
                            Alignments(format.alignment) { set(WordTool.Alignment, it) }
                            Separator()
                            RibbonRow("Line spacing", { show(RibbonPage.Spacing) },
                                value = spacingValues[format.spacing], icon = R.drawable.ic_line_spacing)
                            Separator()
                            RibbonRow("New paragraph at cursor", {
                                structure(WordEdit(WordTool.Break, selection.max, selection.max, "\n"))
                            }, icon = R.drawable.ic_enter, drill = false)
                            if (block > 0) RibbonRow("Join with previous paragraph", {
                                structure(WordEdit(WordTool.Join, 0, 0))
                            }, icon = R.drawable.ic_paragraph, drill = false)
                        }
                        RibbonPage.Fonts -> FontPanel(format.font) { set(WordTool.Font, it) }
                        RibbonPage.Size -> Sizes(format.size) { set(WordTool.Size, it) }
                        RibbonPage.Spacing -> { for ((value, label) in spacingValues) {
                            RibbonRow(label, { set(WordTool.Spacing, value) }, checked = format.spacing == value, drill = false)
                        } }
                        RibbonPage.Highlight -> Swatches(true, format.highlight) { set(WordTool.Highlight, it) }
                        RibbonPage.Colour -> Swatches(false, format.ink) { set(WordTool.Colour, it) }
                        RibbonPage.Find -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun Alignments(alignment: String, choose: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        for ((value, label) in listOf("left" to "Align left", "center" to "Centre", "right" to "Align right", "both" to "Justify")) {
            val checked = value == alignment
            IconToggleButton(checked, { choose(value) }, Modifier.size(48.dp).semantics { contentDescription = label }) {
                val ink = if (checked) colors.onPrimaryContainer else colors.onSurface
                Canvas(Modifier.size(36.dp).background(if (checked) colors.primaryContainer else Color.Transparent,
                    RoundedCornerShape(7.dp)).padding(8.dp)) {
                    repeat(4) { row ->
                        val gap = if (value != "both" && row % 2 == 1) size.width * .32f else 0f
                        val x = when (value) { "right" -> gap; "center" -> gap / 2; else -> 0f }
                        val y = size.height * (.125f + .25f * row)
                        drawLine(ink, Offset(x, y), Offset(x + size.width - gap, y), 1.8.dp.toPx(), StrokeCap.Round)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Swatches(highlight: Boolean, selected: Int?, choose: (String) -> Unit) {
    val automatic = if (highlight) "none" else "auto"
    RibbonRow(if (highlight) "No highlight" else "Automatic", { choose(automatic) },
        checked = selected == null, drill = false)
    Separator()
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((label, rgb) in if (highlight) marks else inkOptions) {
            val colour = Color(rgb or 0xff000000.toInt())
            val checked = selected == rgb
            IconToggleButton(checked, {
                choose(if (highlight) label.lowercase() else rgb.toString(16).padStart(6, '0').uppercase())
            }, Modifier.size(48.dp).semantics { contentDescription = label }) {
                Box(Modifier.size(34.dp).background(colour, CircleShape)
                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = .45f), CircleShape),
                    contentAlignment = Alignment.Center) {
                    if (checked) Icon(Icons.Filled.Check, null, tint = if (colour.luminance() > .18f) Color.Black else Color.White)
                }
            }
        }
    }
}

@Composable
private fun Sizes(current: Float?, choose: (String) -> Unit) {
    var custom by rememberSaveable { mutableStateOf(false) }
    var value by rememberSaveable { mutableStateOf("") }
    RibbonRow("Custom size", { custom = true })
    if (custom) AlertDialog(onDismissRequest = { custom = false },
        title = { Text("Font size") },
        text = {
            OutlinedTextField(value, { if (it.length <= 2 && it.all(Char::isDigit)) value = it },
                label = { Text("6–96 pt") }, singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
        }, confirmButton = {
            TextButton(enabled = (value.toIntOrNull() ?: 0) in 6..96,
                onClick = { custom = false; choose(value) }) { Text("Apply") }
        }, dismissButton = { TextButton(onClick = { custom = false }) { Text("Cancel") } })
    Separator()
    for (points in listOf(8, 9, 10, 11, 12, 14, 16, 18, 20, 22, 24, 26, 28, 36, 48, 72)) {
        RibbonRow("$points pt", { choose(points.toString()) }, checked = current == points.toFloat(), drill = false)
    }
}

internal fun fontSubstitutionNote(family: FontFamily?): String? =
    if (family === documentTinos) "Using Tinos as a substitute" else null

@Composable
private fun FontPanel(current: String?, choose: (String) -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val families by DocumentFonts.families.collectAsState()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var showDownloads by remember { mutableStateOf(false) }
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
    RibbonRow("Add font", {
        if (!busy) try { picker.launch(arrayOf("*/*")) }
        catch (_: Exception) { error = "Could not open the file picker." }
    }, icon = R.drawable.ic_new_file, drill = false)
    RibbonRow("Download fonts", { if (!busy) showDownloads = true })
    if (showDownloads) FontDownloadDialog { showDownloads = false }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (error.isNotEmpty()) Text(error, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error)
    Separator()
    for ((name, family) in families.toSortedMap()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RibbonRow(name, { choose(name) }, Modifier.weight(1f), checked = name == current, family = family, drill = false)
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
    if (families.isNotEmpty()) Separator()
    for (name in listOf("Times New Roman", "Lora", "Sans-serif", "Monospace")) {
        if (DocumentFonts.find(name) == null) {
            val family = availableFont(name)
            RibbonRow(name, { choose(name) }, family = family, supportingText = fontSubstitutionNote(family),
                checked = current == name, drill = false)
        }
    }
    Text("Imported TTF and OTF files stay on this device. DOCX files store the font name.",
        Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun FindText(project: DocxProject, block: Int, start: Int, close: () -> Unit,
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
