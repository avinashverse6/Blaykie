package org.blaykie.nativeapp

import androidx.compose.ui.text.TextRange
import org.blaykie.nativeapp.docx.WordEdit
import org.blaykie.nativeapp.docx.WordTool
import org.blaykie.nativeapp.render.RenderAlignment
import org.blaykie.nativeapp.render.RenderParagraph
import org.blaykie.nativeapp.render.RenderRun
import org.blaykie.nativeapp.render.RunFormat
import org.junit.Assert.*
import org.junit.Test

class EditorFormatTest {
    private val paragraph = RenderParagraph(
        listOf(
            RenderRun("abc", RunFormat(bold = true, italic = true, font = "Tinos", sizePoints = 12f)),
            RenderRun("def", RunFormat(italic = true, underline = true, font = "Lora", sizePoints = 12f)),
        ), alignment = RenderAlignment.Justify, lineSpacing = 360, lineRule = "auto",
    )

    @Test fun reversedSelectionUsesOnlyIntersectingRuns() {
        val first = editorFormat(paragraph, TextRange(3, 1))
        assertEquals("Tinos", first.font)
        assertEquals("0", first.toggle(WordTool.Bold))
        assertEquals("single", first.toggle(WordTool.Underline))
        val last = editorFormat(paragraph, TextRange(3, 6))
        assertEquals("Lora", last.font)
        assertEquals("none", last.toggle(WordTool.Underline))
        assertEquals("1", last.toggle(WordTool.Bold))
    }

    @Test fun mixedFacesKeepOnlySharedProperties() {
        val range = editorFormat(paragraph, TextRange(1, 4))
        assertNull(range.font)
        assertEquals(12f, range.size)
        assertFalse(range.bold)
        assertFalse(range.underline)
        assertTrue(range.italic)
        assertEquals("both", range.alignment)
        assertEquals("360", range.spacing)
        assertNull(editorFormat(paragraph.copy(lineRule = "exact"), TextRange.Zero).spacing)
        assertEquals(range, editorFormat(paragraph, TextRange(1)))
    }

    @Test fun headingsRespectExplicitOverridesAndMatchTheRenderedWeight() {
        val heading = RenderParagraph(listOf(RenderRun("A", RunFormat()), RenderRun("B", RunFormat(bold = false))),
            headingLevel = 1)
        assertTrue(editorFormat(heading, TextRange(0, 1)).bold)
        assertFalse(editorFormat(heading, TextRange(1, 2)).bold)
    }

    @Test fun formattingTargetsSelectedTextOrWholeParagraph() {
        val bold = WordTool.Bold
        assertEquals(WordEdit(bold, 1, 5, "1"), formatChange(bold, "1", TextRange(5, 1), 7))
        assertEquals(WordEdit(bold, 0, 7, "1"), formatChange(bold, "1", TextRange(2), 7))
        assertEquals(WordEdit(bold, 0, 0, "1"), formatChange(bold, "1", TextRange.Zero, 0))
    }

    @Test fun styleChangesKeepToolsVisibleAndContentEditsRestoreKeyboard() {
        assertTrue(keepRibbonOpen(WordTool.Font))
        assertTrue(keepRibbonOpen(WordTool.Alignment))
        assertTrue(keepRibbonOpen(WordTool.Bold))
        assertFalse(keepRibbonOpen(WordTool.Break))
        assertFalse(keepRibbonOpen(WordTool.Join))
        assertFalse(keepRibbonOpen(WordTool.Replace))
        assertFalse(keepRibbonOpen(null))
        assertEquals(RibbonPage.Home, RibbonPage.Fonts.parent)
        assertEquals(RibbonPage.Paragraph, RibbonPage.Spacing.parent)
    }
}
