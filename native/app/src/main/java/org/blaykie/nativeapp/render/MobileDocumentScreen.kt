package org.blaykie.nativeapp.render

import android.graphics.Typeface
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import org.blaykie.nativeapp.BibliographyStatus
import org.blaykie.nativeapp.BibliographyViewState
import org.blaykie.nativeapp.R
import org.blaykie.nativeapp.bibliography
import org.blaykie.nativeapp.docx.DocxProject
import org.blaykie.nativeapp.document.DocumentView

@Composable
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
internal fun MobileDocumentScreen(project: DocxProject, state: MobileDocumentState, footer: BibliographyViewState?,
                                  onViewChanged: () -> Unit, onParagraph: (Int, Int) -> Unit, onCitation: (Int, Int) -> Unit,
                                  editingBlock: Int? = null, editorText: TextFieldValue = TextFieldValue(),
                                  onEditorChange: (TextFieldValue) -> Unit = {}, editorFocus: FocusRequester? = null,
                                  previewSelection: Boolean = false) {
    var failed by remember(project, state.revision) { mutableStateOf(false) }
    val hideBibliography = remember(project) { project.hasBlaykieBibliography() } && when {
        footer == null || footer.error != null -> false
        footer.content == null -> state.hiddenBibliography
        else -> footer.content.end.bibliography.isNotEmpty()
    }
    LaunchedEffect(project, state.revision, hideBibliography) {
        try {
            state.update(project, hideBibliography)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    val catalog by DocumentFonts.families.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    LaunchedEffect(context) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { DocumentFonts.load(context) }
    }
    val fonts = remember(catalog) { mutableMapOf<String, FontFamily?>() }
    val tableScroll = remember(state) { mutableMapOf<Int, ScrollState>() }
    val content = state.page
    var viewportHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    // Keep the paragraph being edited fully in view when the keyboard resizes the viewport,
    // with a small inset above the docked controls.
    LaunchedEffect(editingBlock, content, viewportHeight, state.view) {
        val target = editingBlock ?: return@LaunchedEffect
        if (state.view != DocumentView.Mobile) return@LaunchedEffect
        val index = content?.items?.indexOfFirst { it.blockIndex == target } ?: return@LaunchedEffect
        if (index < 0) return@LaunchedEffect
        val info = state.scroll.layoutInfo
        val shown = info.visibleItemsInfo.firstOrNull { it.index == index }
        val barAllowance = with(density) { 12.dp.toPx() }
        val fullyVisible = shown != null && shown.offset >= info.viewportStartOffset &&
            shown.offset + shown.size <= info.viewportEndOffset - barAllowance
        if (!fullyVisible) state.scroll.scrollToItem(index)
    }
    val bodyTypography = MaterialTheme.typography.bodyLarge
    // References match the body paragraphs' sp size, line height and font family instead of
    // the theme's bodyLarge (which would render Lora at 18sp/26sp). The bibliography runs
    // carry no font of their own, so they take the exact family the body runs resolve to —
    // the device face for Times-like names, otherwise the metric-compatible fallback (Tinos).
    val referencesStyle = remember(content, bodyTypography, catalog) {
        val paragraph = content?.items?.asSequence()
            ?.mapNotNull { (it as? MobilePageItem.Block)?.content as? RenderParagraph }
            ?.firstOrNull { it.headingLevel == null && it.runs.isNotEmpty() }
        if (paragraph == null) null else {
            val defaultSize = paragraph.defaultFontSize(bodyTypography.fontSize.value)
            val size = paragraph.runs.maxOf { it.format.sizePoints?.coerceIn(6f, 100f) ?: defaultSize }
            val family = paragraph.runs.firstOrNull { it.format.font != null }?.format?.font
                ?.let { name -> if (fonts.containsKey(name)) fonts[name] else availableFont(name).also { fonts[name] = it } }
                ?: FontFamily.SansSerif
            bodyTypography.copy(
                fontFamily = family,
                fontSize = size.sp,
                lineHeight = paragraph.lineHeightPoints(defaultSize).sp,
            )
        }
    }
    val lightPageAvailable = state.view == DocumentView.Print && MaterialTheme.colorScheme.background.luminance() < .5f
    val list = if (state.view == DocumentView.Print) state.printScroll else state.scroll
    var showToggle by remember(state, state.view) { mutableStateOf(true) }
    val threshold = with(LocalDensity.current) { 12.dp.toPx() }
    val scrollObserver = remember(list, threshold) {
        object : NestedScrollConnection {
            private var travel = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val y = consumed.y
                if (y == 0f) return Offset.Zero
                if ((travel > 0) != (y > 0)) travel = 0f
                travel += y
                if (travel <= -threshold) { showToggle = false; travel = 0f }
                if (travel >= threshold || !list.canScrollBackward) { showToggle = true; travel = 0f }
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(list) {
        snapshotFlow { list.canScrollBackward }.collect { if (!it) showToggle = true }
    }
    LaunchedEffect(content, state.view) {
        if (content != null && state.view == DocumentView.Mobile) state.restoreMobileFocus(content)
    }
    Column(Modifier.fillMaxSize()) {
        if (showToggle && lightPageAvailable) {
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Light page", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(end = 6.dp))
                    Switch(checked = state.lightPrintPage, onCheckedChange = { state.lightPrintPage = it; onViewChanged() },
                        modifier = Modifier.semantics { contentDescription = "Light page" })
                }
                CompactDocumentViewToggle(state.view) { view ->
                    if (state.view != view) { state.switchView(view); onViewChanged() }
                }
            }
        } else if (showToggle && editingBlock == null) Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp),
            contentAlignment = Alignment.CenterEnd) {
            CompactDocumentViewToggle(state.view) { view ->
                if (state.view != view) { state.switchView(view); onViewChanged() }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().nestedScroll(scrollObserver)
            .onSizeChanged { viewportHeight = it.height }) {
            when {
                failed -> Text("Could not load the mobile view for this document.", Modifier.padding(16.dp))
                content == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                state.view == DocumentView.Print -> PrintDocument(content, state, footer, fonts, tableScroll, onParagraph, onCitation)
                else -> LazyColumn(state = state.scroll, contentPadding = PaddingValues(
                    start = 16.dp, top = 16.dp, end = 16.dp, bottom = 16.dp)) {
                    if (content.items.isEmpty()) item { Text("No readable document content.", Modifier.padding(16.dp)) }
                    itemsIndexed(content.items) { index, item ->
                        DocumentBlock(content.source, item, fonts, tableScroll,
                            previousAfterTwips = ((content.items.getOrNull(index - 1) as? MobilePageItem.Block)
                                ?.content as? RenderParagraph)?.afterTwips ?: 0,
                            onParagraph = { position -> onParagraph(item.blockIndex, position) },
                            onCitation = { onCitation(item.blockIndex, it) },
                            editing = editingBlock != null && item.blockIndex == editingBlock,
                            editorText = editorText, onEditorChange = if (previewSelection) null else onEditorChange,
                            editorFocus = editorFocus)
                    }
                    if (footer != null) {
                        val result = footer.content
                        if (result == null) item { BibliographyStatus(footer, Modifier.padding(vertical = 12.dp)) }
                        else {
                            if (result.end.bibliography.isEmpty() && result.missingCitations.isEmpty()) item { Text("No citations yet.") }
                            bibliography(result.end.bibliography, referencesStyle)
                            if (footer.lookupAttempted) item { androidx.compose.material3.TextButton(onClick = footer.retry) { Text("Retry") } }
                            result.missingNote?.let { note -> item { Text(note, style = MaterialTheme.typography.titleSmall) } }
                            items(result.missingCitations) { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                }
            }
        }
    }

}

@Composable
private fun CompactDocumentViewToggle(view: DocumentView, onChange: (DocumentView) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(20.dp), color = colors.surfaceVariant,
        border = androidx.compose.foundation.BorderStroke(1.dp, colors.outlineVariant)) {
        Row(Modifier.height(36.dp).selectableGroup().padding(2.dp), verticalAlignment = Alignment.CenterVertically) {
            DocumentView.entries.forEach { option ->
                val selected = option == view
                Surface(shape = RoundedCornerShape(18.dp),
                    color = if (selected) colors.primaryContainer else Color.Transparent) {
                    Box(Modifier.fillMaxHeight().selectable(selected, role = Role.RadioButton, onClick = { onChange(option) })
                        .padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                        Text(if (option == DocumentView.Mobile) "Mobile" else "Print", style = MaterialTheme.typography.labelLarge,
                            color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
internal fun DocumentBlock(source: java.io.File, item: MobilePageItem, fonts: MutableMap<String, FontFamily?>,
                           tableScroll: MutableMap<Int, ScrollState>, previousAfterTwips: Int = 0,
                           onParagraph: ((Int) -> Unit)? = null, onCitation: ((Int) -> Unit)? = null,
                           editing: Boolean = false, editorText: TextFieldValue? = null,
                           onEditorChange: ((TextFieldValue) -> Unit)? = null, editorFocus: FocusRequester? = null) {
    when (item) {
        is MobilePageItem.Block -> when (val block = item.content) {
            is RenderParagraph -> MobileParagraph(block, fonts, onParagraph, onCitation, previousAfterTwips,
                editing, editorText, onEditorChange, editorFocus)
            is RenderImage -> MobileImage(source, block)
            is RenderHorizontalRule -> MobileHorizontalRule(block)
            is RenderTable -> Unit
        }
        is MobilePageItem.TableRows -> MobileTableBand(source, item.widths, item.band,
            tableScroll.getOrPut(item.blockIndex) { ScrollState(0) }, fonts)
    }
}

@Composable
internal fun MobileParagraph(paragraph: RenderParagraph, fonts: MutableMap<String, FontFamily?>,
                             onParagraph: ((Int) -> Unit)? = null, onCitation: ((Int) -> Unit)? = null,
                             previousAfterTwips: Int = 0, editing: Boolean = false,
                             editorText: TextFieldValue? = null, onEditorChange: ((TextFieldValue) -> Unit)? = null,
                             editorFocus: FocusRequester? = null) {
    val body = MaterialTheme.typography.bodyLarge
    val paper = LocalDarkPaper.current
    val paragraphShade = paper?.let { page -> paragraph.shadingRgb?.let { printColor(it, page.onSurface, page.background) } }
    val background = paragraphShade ?: paper?.background ?: MaterialTheme.colorScheme.background
    val foreground = paper?.onSurface ?: MaterialTheme.colorScheme.onBackground
    val heading = paragraph.headingLevel
    val defaultSize = paragraph.defaultFontSize(body.fontSize.value)
    val colors = MaterialTheme.colorScheme
    val citationBackground = if (paper != null) printColor(null, colors.primaryContainer, background) else colors.primaryContainer
    val citationForeground = if (paper != null) printColor(null, colors.onPrimaryContainer, citationBackground) else colors.onPrimaryContainer
    val liveCitationHandler by rememberUpdatedState(onCitation)
    val catalog by DocumentFonts.families.collectAsState()
    val text = remember(catalog, paragraph, body, background, foreground, paper, citationBackground, citationForeground, onCitation != null) {
        buildAnnotatedString {
            paragraph.list?.let { append(it.label); append("\u00a0\u00a0") }
            // Keep same-format runs together so shaping can cross Word's run boundaries.
            var previous: RunFormat? = null
            var citation: Int? = null
            val buffer = StringBuilder()
            fun flush() {
                val format = previous ?: return
                val family = format.font?.let { name ->
                    if (fonts.containsKey(name)) fonts[name] else availableFont(name).also { fonts[name] = it }
                } ?: FontFamily.SansSerif
                val color = format.rgb?.let { Color(it or 0xff000000.toInt()) } ?: foreground
                val contrast = (maxOf(color.luminance(), background.luminance()) + .05f) /
                    (minOf(color.luminance(), background.luminance()) + .05f)
                val highlight = format.shadingRgb?.let { rgb ->
                    if (paper != null) printColor(rgb, foreground, background) else Color(rgb or 0xff000000.toInt())
                }
                withStyle(SpanStyle(
                    fontFamily = family, fontSize = (format.sizePoints?.coerceIn(6f, 100f) ?: defaultSize).sp,
                    fontWeight = if (format.bold ?: (heading != null)) FontWeight.Bold else FontWeight.Normal,
                    fontStyle = if (format.italic == true) FontStyle.Italic else FontStyle.Normal,
                    textDecoration = if (format.underline == true) TextDecoration.Underline else TextDecoration.None,
                    color = when {
                        citation != null -> citationForeground
                        paper != null -> printColor(format.rgb, foreground, highlight ?: background)
                        highlight != null -> {
                            val ratio = (maxOf(color.luminance(), highlight.luminance()) + .05f) /
                                (minOf(color.luminance(), highlight.luminance()) + .05f)
                            if (ratio >= 4.5f) color else if (highlight.luminance() > .18f) Color.Black else Color.White
                        }
                        contrast >= 3f -> color
                        else -> foreground
                    },
                    background = if (citation != null) citationBackground else highlight ?: Color.Unspecified,
                )) {
                    val number = citation
                    if (number != null && onCitation != null) {
                        withLink(LinkAnnotation.Clickable("citation-$number", TextLinkStyles(),
                            LinkInteractionListener { liveCitationHandler?.invoke(number) })) { append(buffer.toString()) }
                    } else append(buffer.toString())
                }
                buffer.setLength(0)
            }
            for (run in paragraph.runs) {
                val format = run.format
                if (format != previous || run.citationNumber != citation) {
                    flush(); previous = format; citation = run.citationNumber
                }
                buffer.append(run.text)
            }
            flush()
        }
    }
    val left = paragraph.leftTwips.coerceIn(0, 2400) / 20f
    val hanging = paragraph.hangingTwips.coerceIn(0, 1440) / 20f
    val listIndent = paragraph.list?.let { 16f + it.level * 10f } ?: 0f
    val continuation = if (left == 0f) listIndent else left
    val first = if (paragraph.list != null && hanging == 0f) (continuation - 16f).coerceAtLeast(0f)
        else (continuation - hanging + paragraph.firstLineTwips.coerceIn(0, 1440) / 20f).coerceAtLeast(0f)
    val line = paragraph.lineHeightPoints(defaultSize)
    val borders = paragraph.borders
    val edgeModifier = if (borders == RenderBorders()) Modifier else Modifier.drawBehind {
        fun edge(border: RenderBorder?, horizontal: Boolean, far: Boolean) {
            if (border == null) return
            val width = (border.widthEighthPoints / 8f).dp.toPx().coerceAtLeast(1f)
            val cross = if (horizontal) size.height else size.width
            val coordinate = if (far) cross - width / 2f else width / 2f
            val start = if (horizontal) Offset(0f, coordinate) else Offset(coordinate, 0f)
            val end = if (horizontal) Offset(size.width, coordinate) else Offset(coordinate, size.height)
            val color = if (paper != null) printColor(border.rgb, foreground, background) else border.rgb?.let { Color(it or 0xff000000.toInt()) } ?: foreground
            drawLine(color, start, end, strokeWidth = width)
        }
        edge(borders.top, horizontal = true, far = false)
        edge(borders.bottom, horizontal = true, far = true)
        edge(borders.left, horizontal = false, far = false)
        edge(borders.right, horizontal = false, far = true)
    }.absolutePadding(
        left = borderInset(borders.left).dp, right = borderInset(borders.right).dp,
        top = borderInset(borders.top).dp, bottom = borderInset(borders.bottom).dp,
    )
    // Word uses the greater of adjacent paragraph gaps rather than adding both.
    val before = (paragraph.beforeTwips.coerceIn(0, 4800) - previousAfterTwips.coerceIn(0, 4800)).coerceAtLeast(0)
    // A tap opens the citation sheet at the tapped character, snapped to the nearest word
    // end; screen-reader activation falls back to the end of the paragraph. The text layout
    // offsets are relative to the text itself, so the paragraph padding is subtracted.
    val liveParagraphHandler by rememberUpdatedState(onParagraph)
    var textLayout by remember(paragraph) { mutableStateOf<TextLayoutResult?>(null) }
    val listPrefix = paragraph.list?.let { it.label.length + 2 } ?: 0
    val padTopPx = with(LocalDensity.current) { ((before / 20f) + borderInset(borders.top)).dp.toPx() }
    val padLeftPx = with(LocalDensity.current) { borderInset(borders.left).dp.toPx() }
    val interaction = if (editing && onEditorChange != null) Modifier else if (onParagraph == null) Modifier else Modifier
        .pointerInput(paragraph, previousAfterTwips) {
            detectTapGestures { tap ->
                val layout = textLayout
                val handler = liveParagraphHandler
                if (layout != null && handler != null) {
                    val raw = layout.getOffsetForPosition(Offset(tap.x - padLeftPx, tap.y - padTopPx))
                    handler(paragraphTapPosition(text, listPrefix, raw))
                }
            }
        }
        .semantics {
            onClick(label = "Edit paragraph") {
                liveParagraphHandler?.invoke(paragraphEndPosition(text, listPrefix))
                true
            }
        }
    val paragraphModifier = Modifier.fillMaxWidth().then(interaction).padding(
        top = (before / 20f).dp,
        bottom = (paragraph.afterTwips.coerceIn(0, 4800) / 20f).dp,
    ).then(if (paragraphShade == null) Modifier else Modifier.background(paragraphShade)).then(edgeModifier)
    val alignment = when (paragraph.alignment) {
        RenderAlignment.Start -> TextAlign.Start; RenderAlignment.End -> TextAlign.End
        RenderAlignment.Left -> TextAlign.Left; RenderAlignment.Right -> TextAlign.Right
        RenderAlignment.Center -> TextAlign.Center; RenderAlignment.Justify -> TextAlign.Justify
    }
    if (editing && editorText != null && onEditorChange != null) {
        // An empty styled run sets the face for the first character in a new paragraph.
        val sample = paragraph.runs.firstOrNull { it.text.isNotEmpty() } ?: paragraph.runs.firstOrNull()
        val family = sample?.format?.font?.let { name ->
            if (fonts.containsKey(name)) fonts[name] else availableFont(name).also { fonts[name] = it }
        } ?: FontFamily.SansSerif
        val label = paragraph.list?.let { it.label + "\u00a0\u00a0" } ?: ""
        // Keep the list label visible (and untouchable) while the block's own text is edited.
        val formatted = text
        val listLabel = object : VisualTransformation {
            override fun filter(text: AnnotatedString): TransformedText {
                val display = styledDraft(formatted, label + text.text)
                return TransformedText(display, object : OffsetMapping {
                    override fun originalToTransformed(offset: Int): Int = offset + label.length
                    override fun transformedToOriginal(offset: Int): Int = (offset - label.length).coerceAtLeast(0)
                })
            }
        }
        val requester = editorFocus
        if (requester != null) LaunchedEffect(requester) { runCatching { requester.requestFocus() } }
        BasicTextField(
            value = editorText,
            onValueChange = onEditorChange,
            modifier = paragraphModifier.then(if (requester == null) Modifier else Modifier.focusRequester(requester)),
            textStyle = body.copy(
                fontFamily = family,
                fontSize = (sample?.format?.sizePoints?.coerceIn(6f, 100f) ?: defaultSize).sp,
                fontWeight = if (sample?.format?.bold ?: (heading != null)) FontWeight.Bold else FontWeight.Normal,
                fontStyle = if (sample?.format?.italic == true) FontStyle.Italic else FontStyle.Normal,
                textDecoration = if (sample?.format?.underline == true) TextDecoration.Underline else TextDecoration.None,
                color = sample?.format?.rgb?.let { Color(it or 0xff000000.toInt()) } ?: foreground,
                lineHeight = line.sp,
                lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Proportional, LineHeightStyle.Trim.None),
                textIndent = TextIndent(firstLine = first.sp, restLine = continuation.sp),
                textAlign = alignment,
            ),
            visualTransformation = listLabel,
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        )
    } else {
        // Keep the range visible in the formatted preview while the IME is dismissed.
        val range = if (editing) editorText?.selection else null
        val selectionColor = MaterialTheme.colorScheme.primary.copy(alpha = .22f)
        val preview = if (range == null || editorText == null) text else remember(text, range, selectionColor, editorText.text) {
            val draft = styledDraft(text, text.text.take(listPrefix) + editorText.text)
            if (range.collapsed) draft else buildAnnotatedString {
                append(draft)
                addStyle(SpanStyle(background = selectionColor),
                    (range.min + listPrefix).coerceAtMost(draft.length),
                    (range.max + listPrefix).coerceAtMost(draft.length))
            }
        }
        Text(preview, modifier = paragraphModifier,
            onTextLayout = { textLayout = it },
            color = foreground, style = body.copy(fontFamily = FontFamily.SansSerif,
            fontSize = defaultSize.sp, lineHeight = line.sp,
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Proportional, LineHeightStyle.Trim.None),
            textIndent = TextIndent(firstLine = first.sp, restLine = continuation.sp),
            textAlign = alignment))
    }
}

internal fun borderInset(border: RenderBorder?): Float =
    border?.let { it.spacePoints + it.widthEighthPoints / 8f } ?: 0f

internal val documentSerif = FontFamily(
    Font(R.font.lora_regular, FontWeight.Normal),
    Font(R.font.lora_bold, FontWeight.Bold),
)

internal val documentTinosFonts: List<Font> = listOf(
    Font(R.font.tinos_regular, FontWeight.Normal, FontStyle.Normal),
    Font(R.font.tinos_bold, FontWeight.Bold, FontStyle.Normal),
    Font(R.font.tinos_italic, FontWeight.Normal, FontStyle.Italic),
    Font(R.font.tinos_bold_italic, FontWeight.Bold, FontStyle.Italic),
)

// Tinos is metrically compatible with Times New Roman, so documents laid out for Times
// keep their line breaks and page breaks when the real face is not installed.
internal val documentTinos = FontFamily(documentTinosFonts)

/** Keep existing spans on either side of the active edit, without clickable citation links. */
internal fun styledDraft(base: AnnotatedString, draft: String): AnnotatedString {
    if (base.text == draft) return AnnotatedString(draft, spanStyles = base.spanStyles)
    if (base.spanStyles.isEmpty()) return AnnotatedString(draft)
    val old = base.text
    val shortest = minOf(old.length, draft.length)
    var start = 0
    while (start < shortest && draft[start] == old[start]) start++
    var tail = 0
    while (tail < shortest - start && draft[draft.lastIndex - tail] == old[old.lastIndex - tail]) tail++
    val delta = draft.length - old.length
    val styleAt = if (start == 0) 0 else start - 1
    return buildAnnotatedString {
        append(draft)
        for (span in base.spanStyles) {
            if (span.start < start) addStyle(span.item, span.start, minOf(span.end, start))
            if (span.end > old.length - tail) addStyle(span.item, maxOf(span.start + delta, draft.length - tail), span.end + delta)
            if (start < draft.length - tail && styleAt in span.start until span.end)
                addStyle(span.item, start, draft.length - tail)
        }
    }
}

internal fun isTimesNewRomanFamily(name: String): Boolean =
    name.trim().lowercase(java.util.Locale.ROOT).replace(" ", "").replace("-", "") in
        setOf("times", "timesnewroman", "timesnewromanpsmt")

/** [device] is the face Android resolved for the name, or null when it has none. */
internal fun resolveDocumentFont(name: String, device: FontFamily?): FontFamily {
    if (device != null) return device
    if (isTimesNewRomanFamily(name)) return documentTinos
    return when (documentFontCategory(name.trim())) {
        DocumentFontCategory.SansSerif -> FontFamily.SansSerif
        DocumentFontCategory.Serif -> documentSerif
        DocumentFontCategory.Monospace -> FontFamily.Monospace
        DocumentFontCategory.Cursive -> FontFamily.Cursive
    }
}

internal fun availableFont(name: String): FontFamily {
    val family = name.trim()
    DocumentFonts.find(family)?.let { return it }
    val device = runCatching {
        val typeface = Typeface.create(family, Typeface.NORMAL)
        // Android silently substitutes its default Typeface when a name is not installed.
        if (typeface == Typeface.DEFAULT) null else FontFamily(typeface)
    }.getOrNull()
    return resolveDocumentFont(family, device)
}

internal fun RenderParagraph.defaultFontSize(bodySize: Float): Float =
    headingLevel?.let { (28f - (it - 1) * 2).coerceAtLeast(18f) } ?: bodySize

internal fun RenderParagraph.lineHeightPoints(defaultSize: Float): Float {
    val maxSize = runs.maxOfOrNull { it.format.sizePoints?.coerceIn(6f, 100f) ?: defaultSize } ?: defaultSize
    val naturalLine = maxSize * 1.2f
    val line = lineSpacing?.takeIf { it > 0 }?.let {
        when (lineRule) {
            "exact" -> it / 20f
            "atLeast" -> maxOf(naturalLine, it / 20f)
            else -> naturalLine * it / 240f
        }.coerceIn(1f, 240f)
    } ?: naturalLine
    return line
}
