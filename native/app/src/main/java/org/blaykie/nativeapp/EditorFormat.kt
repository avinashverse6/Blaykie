package org.blaykie.nativeapp

import androidx.compose.ui.text.TextRange
import org.blaykie.nativeapp.docx.WordEdit
import org.blaykie.nativeapp.docx.WordTool
import org.blaykie.nativeapp.render.RenderAlignment
import org.blaykie.nativeapp.render.RenderParagraph
import org.blaykie.nativeapp.render.RenderListKind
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

/** A collapsed selection formats the paragraph. Mixed runs have no single active face. */
internal fun editorFormat(paragraph: RenderParagraph?, selection: TextRange): EditorFormat {
    if (paragraph == null) return EditorFormat()
    var offset = 0
    var common: RunFormat? = null
    for (run in paragraph.runs) {
        val start = offset
        offset += run.text.length
        if (!selection.collapsed && (start >= selection.max || offset <= selection.min)) continue
        if (run.text.isEmpty() && paragraph.runs.size > 1) continue
        val f = if (paragraph.headingLevel != null && run.format.bold == null) run.format.copy(bold = true) else run.format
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
    }
    val f = common ?: RunFormat()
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
    if (selection.collapsed) WordEdit(tool, 0, length, value)
    else WordEdit(tool, selection.min, selection.max, value)

internal fun keepRibbonOpen(tool: WordTool?) = when (tool) {
    null, WordTool.Join, WordTool.Break, WordTool.Picture, WordTool.InsertTable, WordTool.EditTable, WordTool.Replace -> false
    else -> true
}
