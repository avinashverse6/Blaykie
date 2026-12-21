package org.blaykie.nativeapp

import androidx.compose.ui.text.TextRange
import org.blaykie.nativeapp.docx.TextPatch
import org.blaykie.nativeapp.docx.WordEdit
import org.blaykie.nativeapp.docx.characterStyle
import org.blaykie.nativeapp.docx.WordTool
import org.blaykie.nativeapp.render.RenderAlignment
import org.blaykie.nativeapp.render.BodyRange
import org.blaykie.nativeapp.render.MobilePage
import org.blaykie.nativeapp.render.MobilePageItem
import org.blaykie.nativeapp.render.ParagraphWindow
import org.blaykie.nativeapp.render.defaultFontSize
import org.blaykie.nativeapp.render.RenderParagraph
import org.blaykie.nativeapp.render.RenderListKind
import org.blaykie.nativeapp.render.RenderRun
import org.blaykie.nativeapp.render.RunFormat

internal enum class RibbonPage(val title: String) {
    Home("Home"), Layout("Layout"), Insert("Insert"), Paragraph("Paragraph"), Styles("Styles"), Lists("Lists"), Fonts("Font"), Size("Font size"),
    Colour("Font colour"), Highlight("Highlight"), Spacing("Line spacing"), Find("Find and replace");

    val parent: RibbonPage? get() = when (this) {
        Home, Layout, Insert, Paragraph, Find -> null
        Spacing -> Paragraph
        else -> Home
    }
}

internal data class EditorFormat(
    val bold: Boolean = false, val italic: Boolean = false, val underline: Boolean = false,
    val font: String? = null, val size: Float? = null, val ink: Int? = null, val highlight: Int? = null,
    val alignment: String = "left", val spacing: String? = null,
    val heading: Int = 0, val listKind: RenderListKind? = null,
) {
    fun enabled(tool: WordTool) = when (tool) {
        WordTool.Bold -> bold
        WordTool.Italic -> italic
        WordTool.Underline -> underline
        else -> false
    }

    fun toggle(tool: WordTool): String = when (tool) {
        WordTool.Underline -> if (underline) "none" else "single"
        WordTool.Bold, WordTool.Italic -> if (enabled(tool)) "0" else "1"
        else -> error("Unsupported toggle")
    }
}

/** The quick strip is available before a draft has been committed to the DOCX.
 * Follow Paragraph.format: insertions inherit the left neighbour, replacements
 * inherit the first replaced character. A caret move clears pending overrides
 * but must not forget the formatting already applied to typed characters. */
internal fun RenderParagraph.withDraftRuns(patches: List<TextPatch>): RenderParagraph {
    if (patches.isEmpty()) return this
    var current = this
    var length = runs.sumOf { it.text.length }
    for (patch in patches) {
        if (patch.start !in 0..patch.end || patch.end > length) return this
        length += patch.text.length - (patch.end - patch.start)
        val next = ArrayList<RenderRun>(current.runs.size + 2)
        var offset = 0
        var insertion = 0
        for (run in current.runs) {
            val start = offset
            offset += run.text.length
            when {
                offset <= patch.start -> { next.add(run); insertion++ }
                start >= patch.end -> next.add(run)
                else -> {
                    if (start < patch.start) {
                        next.add(run.copy(text = run.text.take(patch.start - start)))
                        insertion++
                    }
                    if (offset > patch.end) next.add(run.copy(text = run.text.drop(patch.end - start)))
                }
            }
        }
        if (patch.text.isNotEmpty()) {
            val sample = if (patch.start == patch.end) patch.start else patch.start + 1
            val f = editorFormat(current, TextRange(sample)).withTyping(patch.style)
            next.add(insertion, RenderRun(patch.text, RunFormat(f.bold, f.italic, f.underline,
                f.font, f.size, f.ink, f.highlight)))
        }
        current = current.copy(runs = next)
    }
    return current
}

/** Aggregate only real text. The LF separators occupy offsets but have no font. */
internal fun MobilePage.selectionFormat(selected: BodyRange, active: Int = -1, draft: RenderParagraph? = null): EditorFormat {
    val first = items.indexOfFirst { it.blockIndex == selected.first }
    if (first < 0) return EditorFormat()
    val paragraphs = (selected.first..selected.last).map { index ->
        val item = items.getOrNull(first + index - selected.first) as? MobilePageItem.Block
        if (item?.blockIndex != index) return EditorFormat()
        if (index == active && draft != null) draft else item.content as? RenderParagraph ?: return EditorFormat()
    }
    return editorFormat(ParagraphWindow(first, selected.first, paragraphs).combined, selected.range)
}

/** A caret inherits the character to its left, or the first character at paragraph start. */
internal fun editorFormat(paragraph: RenderParagraph?, selection: TextRange): EditorFormat {
    if (paragraph == null) return EditorFormat()
    var offset = 0
    var common: RunFormat? = null
    val defaultSize = paragraph.defaultFontSize(12f)
    for (run in paragraph.runs) {
        val start = offset
        offset += run.text.length
        if (selection.collapsed) {
            val index = (selection.start - 1).coerceAtLeast(0)
            if (index !in start until offset && paragraph.runs.size > 1) continue
        } else if (start >= selection.max || offset <= selection.min) continue
        if (run.text == "\n" || (run.text.isEmpty() && paragraph.runs.size > 1)) continue
        val f = run.format.copy(
            bold = run.format.bold ?: (paragraph.headingLevel != null),
            sizePoints = run.format.sizePoints ?: defaultSize,
        )
        val prior = common
        common = if (prior == null) f else RunFormat(
            bold = prior.bold == true && f.bold == true,
            italic = prior.italic == true && f.italic == true,
            underline = prior.underline == true && f.underline == true,
            font = prior.font?.takeIf { it == f.font },
            sizePoints = prior.sizePoints?.takeIf { it == f.sizePoints },
            rgb = prior.rgb?.takeIf { it == f.rgb },
            shadingRgb = prior.shadingRgb?.takeIf { it == f.shadingRgb },
        )
        if (selection.collapsed || offset >= selection.max) break
    }
    val f = common ?: RunFormat(sizePoints = paragraph.print.mark.sizePoints ?: defaultSize)
    return EditorFormat(f.bold == true, f.italic == true, f.underline == true,
        f.font, f.sizePoints, f.rgb, f.shadingRgb,
        when (paragraph.alignment) {
            RenderAlignment.Center -> "center"
            RenderAlignment.End, RenderAlignment.Right -> "right"
            RenderAlignment.Justify -> "both"
            else -> "left"
        }, paragraph.lineSpacing?.takeIf { paragraph.lineRule == null || paragraph.lineRule == "auto" }?.toString(),
        paragraph.headingLevel ?: 0, paragraph.list?.kind)
}

internal fun formatChange(tool: WordTool, value: String, selection: TextRange, length: Int): WordEdit =
    if (selection.collapsed && !tool.characterStyle) WordEdit(tool, 0, length, value)
    else WordEdit(tool, selection.min, selection.max, value)

// These actions leave the insertion style alone, even when the paragraph is still empty.
internal fun keepTypingStyle(tool: WordTool?) = when (tool) {
    WordTool.Break, WordTool.Alignment, WordTool.Spacing, WordTool.ListStyle,
    WordTool.Layout, WordTool.Header, WordTool.Footer, WordTool.PageNumber -> true
    else -> false
}

internal fun keepRibbonOpen(tool: WordTool?) = when (tool) {
    null, WordTool.Join, WordTool.Break, WordTool.Picture, WordTool.InsertTable, WordTool.EditTable, WordTool.Replace -> false
    else -> true
}

internal fun EditorFormat.withTyping(style: Map<WordTool, String>): EditorFormat {
    fun flag(tool: WordTool, default: Boolean) = style[tool]?.let { it == "1" } ?: default
    return copy(
        bold = flag(WordTool.Bold, bold), italic = flag(WordTool.Italic, italic),
        underline = style[WordTool.Underline]?.let { it == "single" } ?: underline,
        font = style[WordTool.Font] ?: font, size = style[WordTool.Size]?.toFloatOrNull() ?: size,
        ink = if (WordTool.Colour in style) style[WordTool.Colour]?.toIntOrNull(16) else ink,
        highlight = if (WordTool.Highlight in style) highlightColor(style[WordTool.Highlight]) else highlight,
    )
}

internal fun highlightColor(name: String?): Int? = when (name) {
    "yellow" -> 0xffff00
    "green" -> 0x00ff00
    "cyan" -> 0x00ffff
    "magenta" -> 0xff00ff
    else -> null
}
