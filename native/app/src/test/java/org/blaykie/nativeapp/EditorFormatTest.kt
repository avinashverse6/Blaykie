package org.blaykie.nativeapp

import androidx.compose.ui.text.TextRange
import org.blaykie.nativeapp.docx.TextPatch
import org.blaykie.nativeapp.docx.WordEdit
import org.blaykie.nativeapp.docx.WordTool
import org.blaykie.nativeapp.render.RenderAlignment
import org.blaykie.nativeapp.render.RenderParagraph
import org.blaykie.nativeapp.render.RenderRun
import org.blaykie.nativeapp.render.RunFormat
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import org.blaykie.nativeapp.render.MobilePage
import org.blaykie.nativeapp.render.MobilePageItem
import org.blaykie.nativeapp.render.PageSetup
import org.blaykie.nativeapp.render.BodyRange

class EditorFormatTest {
    private val paragraph = RenderParagraph(
        listOf(
            RenderRun("abc", RunFormat(bold = true, italic = true, font = "Tinos", sizePoints = 12f)),
            RenderRun("def", RunFormat(italic = true, underline = true, font = "Lora", sizePoints = 12f)),
        ), alignment = RenderAlignment.Justify, lineSpacing = 360, lineRule = "auto",
    )

    @Test fun boldFollowsDraftTextEvenAfterMovingTheCaret() {
        val original = RenderParagraph(listOf(RenderRun("plain", RunFormat())))
        val typed = original.withDraftRuns(listOf(TextPatch(5, 5, "abc", mapOf(WordTool.Bold to "1"))))
        assertFalse(editorFormat(typed, TextRange(5)).bold)
        for (selection in listOf(TextRange(7), TextRange(8, 5))) {
            val state = editorFormat(typed, selection)
            assertTrue(state.bold)
            assertFalse(state.italic)
            assertFalse(state.underline)
            assertEquals("0", state.toggle(WordTool.Bold))
        }
        assertEquals("1", editorFormat(typed, TextRange(4, 8)).toggle(WordTool.Bold))
        val after = typed.withDraftRuns(listOf(TextPatch(7, 7, "x", mapOf(WordTool.Bold to "0"))))
        assertEquals("plainabxc", after.runs.joinToString("") { it.text })
        assertFalse(editorFormat(after, TextRange(8)).bold)
        assertTrue(editorFormat(after, TextRange(9)).bold)
        assertEquals("plain", original.runs.single().text)
    }

    @Test fun draftReplacementUsesFirstReplacedStyleAndHandlesReversedDrag() {
        val styled = paragraph.withDraftRuns(listOf(
            TextPatch(3, 5, "XYZ"), TextPatch(6, 7, ""), TextPatch(3, 3, "!", mapOf(WordTool.Bold to "0"))
        ))
        assertEquals("abc!XYZ", styled.runs.joinToString("") { it.text })
        assertFalse(editorFormat(styled, TextRange(5)).bold)
        assertTrue(editorFormat(styled, TextRange(5)).underline)
        val plain = RenderParagraph(listOf(RenderRun("X", RunFormat())))
        val page = MobilePage(File("draft.docx"), listOf(
            MobilePageItem.Block(0, paragraph.copy(runs = paragraph.runs.take(1)), true), MobilePageItem.Block(1, plain, true)
        ), PageSetup())
        val draft = plain.withDraftRuns(listOf(TextPatch(0, 1, "B", mapOf(WordTool.Bold to "1"))))
        val selection = BodyRange(0, 1, TextRange(5, 0))
        assertTrue(page.selectionFormat(selection, 1, draft).bold)
    }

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
        assertTrue(editorFormat(paragraph, TextRange(1)).bold)
        assertEquals("Tinos", editorFormat(paragraph, TextRange(3)).font)
        assertEquals("Lora", editorFormat(paragraph, TextRange(4)).font)
    }

    @Test fun headingsRespectExplicitOverridesAndMatchTheRenderedWeight() {
        val heading = RenderParagraph(listOf(RenderRun("A", RunFormat()), RenderRun("B", RunFormat(bold = false))),
            headingLevel = 1)
        assertTrue(editorFormat(heading, TextRange(0, 1)).bold)
        assertFalse(editorFormat(heading, TextRange(1, 2)).bold)
    }

    @Test fun caretFormattingIsForNewTextOnly() {
        val bold = WordTool.Bold
        assertEquals(WordEdit(bold, 1, 5, "1"), formatChange(bold, "1", TextRange(5, 1), 7))
        for (tool in listOf(bold, WordTool.Italic, WordTool.Underline, WordTool.Size, WordTool.Font,
            WordTool.Highlight, WordTool.Colour)) {
            assertEquals(WordEdit(tool, 2, 2, "1"), formatChange(tool, "1", TextRange(2), 7))
        }
        assertEquals(WordEdit(WordTool.Alignment, 0, 7, "left"),
            formatChange(WordTool.Alignment, "left", TextRange(2), 7))
        val pending = EditorFormat().withTyping(mapOf(bold to "1", WordTool.Size to "18"))
        assertTrue(pending.bold)
        assertEquals(18f, pending.size)
        assertEquals(WordEdit(bold, 0, 0, "1"), formatChange(bold, "1", TextRange.Zero, 0))
    }

    @Test fun styleChangesKeepToolsVisibleAndContentEditsRestoreKeyboard() {
        assertTrue(keepTypingStyle(WordTool.Alignment))
        assertTrue(keepTypingStyle(WordTool.Spacing))
        assertTrue(keepTypingStyle(WordTool.Break))
        assertTrue(keepTypingStyle(WordTool.Layout))
        assertFalse(keepTypingStyle(WordTool.Replace))
        assertFalse(keepTypingStyle(null))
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

    @Test fun toolbarUsesAllSelectedParagraphsAndIgnoresSyntheticSeparators() {
        fun page(sizes: List<Int>) = MobilePage(File("mixed.docx"), sizes.mapIndexed { i, size ->
            MobilePageItem.Block(i, RenderParagraph(listOf(RenderRun("word",
                RunFormat(sizePoints = size.toFloat(), bold = true, font = "Lora")))), true)
        }, PageSetup())
        val mixed = page(listOf(11, 48, 16))
        for (range in listOf(TextRange(1, 13), TextRange(13, 1))) {
            val selection = BodyRange(0, 2, range)
            val format = mixed.selectionFormat(selection)
            assertNull(format.size)
            assertTrue(format.bold)
            assertEquals("Lora", format.font)
            assertEquals(14f, page(listOf(14, 14, 14)).selectionFormat(selection).size)
        }
        assertEquals(12f, editorFormat(RenderParagraph(emptyList()), TextRange.Zero).size)
    }
}
