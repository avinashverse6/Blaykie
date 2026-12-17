package org.blaykie.nativeapp

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.TextRange
import androidx.compose.runtime.remember
import org.blaykie.nativeapp.docx.DocxProject
import org.blaykie.nativeapp.docx.TextPatch
import org.blaykie.nativeapp.docx.WordEdit
import org.blaykie.nativeapp.docx.WordTool
import org.blaykie.nativeapp.render.MobileDocumentState
import org.blaykie.nativeapp.render.MobilePageItem
import org.blaykie.nativeapp.render.RenderParagraph
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun ParagraphEditorTopBar(block: Int?, onDone: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Paragraph ${block ?: ""}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        TextButton(onClick = onDone, modifier = Modifier.heightIn(min = 48.dp)) { Text("Done") }
    }
}

@Composable
internal fun ParagraphEditorActions(onFormat: () -> Unit, onInsert: () -> Unit, onUndo: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        FilledTonalButton(onClick = onInsert, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            shape = CircleShape, contentPadding = PaddingValues(horizontal = 8.dp)) {
            Icon(painterResource(R.drawable.ic_insert_citation), contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Cite", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TextButton(onClick = onFormat, modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Format") }
        TextButton(onClick = onUndo, modifier = Modifier.heightIn(min = 48.dp)) { Text("Undo") }
    }
}

/** The quick strip and expanded ribbon share the editor's selection and commands. */
@Composable
internal fun ParagraphEditBar(
    project: DocxProject, mobile: MobileDocumentState, block: Int, patches: List<TextPatch>, selection: TextRange, length: Int,
    typing: Map<WordTool, String>, page: RibbonPage?, onPage: (RibbonPage) -> Unit, onClose: () -> Unit,
    onCite: () -> Unit, onUndo: () -> Unit, apply: (Int, WordEdit?, TextRange) -> Unit,
) {
    val content = mobile.page
    val paragraph = remember(content, block) {
        content?.items?.firstOrNull { it.blockIndex == block && it is MobilePageItem.Block && it.content is RenderParagraph }
            ?.let { (it as MobilePageItem.Block).content as RenderParagraph }
    }
    val draft = remember(paragraph, patches) { paragraph?.withDraftRuns(patches) }
    val bodyRange = mobile.bodyRange
    val format = remember(content, block, draft, selection, typing, bodyRange) {
        val base = if (content != null && bodyRange != null) content.selectionFormat(bodyRange, block, draft)
            else editorFormat(draft, selection)
        if (selection.collapsed && bodyRange == null) base.withTyping(typing) else base
    }
    fun set(tool: WordTool, value: String) = apply(block, formatChange(tool, value, selection, length), selection)
    if (page != null && page != RibbonPage.Find) {
        WordTools(page, format, bodyRange?.range ?: selection, block, project, content?.setup, onPage, onClose, onCite, onUndo, mobile.selection, ::set) {
            apply(block, it, selection)
        }
        return
    }
    if (page == RibbonPage.Find) FindText(project, block, selection.min, onClose, apply)
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)
        .pointerInput(mobile) {
            // Protect the range from pointer-down through click, before focus changes.
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                mobile.ribbonInput.pressing = true
                try {
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Final)
                    } while (event.changes.any { it.pressed })
                } finally { mobile.ribbonInput.pressing = false }
            }
        },
        contentAlignment = Alignment.Center) {
        val width = maxWidth
        Surface(Modifier.widthIn(max = 460.dp).fillMaxWidth(), shape = CircleShape,
            color = colors.surface, shadowElevation = 5.dp,
            border = androidx.compose.foundation.BorderStroke(1.dp, colors.outlineVariant.copy(alpha = .7f))) {
            Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                IconButton(onClick = onCite) {
                    Icon(painterResource(R.drawable.ic_insert_citation), "Insert citation", tint = colors.primary)
                }
                if (width >= 248.dp) {
                    EmphasisButtons(format, ::set)
                    if (width >= 296.dp) ColourButton(false, format.ink) { onPage(RibbonPage.Colour) }
                    if (width >= 344.dp) ColourButton(true, format.highlight) { onPage(RibbonPage.Highlight) }
                    if (width >= 392.dp) IconButton(onClick = { onPage(RibbonPage.Paragraph) }) {
                        Icon(painterResource(R.drawable.ic_paragraph), "Paragraph formatting")
                    }
                }
                IconButton(onClick = { onPage(RibbonPage.Home) }) {
                    Icon(painterResource(R.drawable.ic_chevron_right), "Show formatting tools",
                        Modifier.rotate(-90f), tint = colors.primary)
                }
            }
        }
    }
}

/** Compact bar for a tapped Print paragraph: Cite opens the sheet at the paragraph's end,
 * and editing switches to the Mobile view already in edit mode. */
@Composable
internal fun PrintParagraphBar(onCite: () -> Unit, onEditInMobile: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(onClick = onCite, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                shape = CircleShape, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Icon(painterResource(R.drawable.ic_insert_citation), contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Cite", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            TextButton(onClick = onEditInMobile, modifier = Modifier.heightIn(min = 48.dp)) { Text("Edit in Mobile view") }
        }
    }
}
