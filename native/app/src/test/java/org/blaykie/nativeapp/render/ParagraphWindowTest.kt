package org.blaykie.nativeapp.render

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.blaykie.nativeapp.docx.TextPatch
import org.blaykie.nativeapp.docx.WordEdit
import org.blaykie.nativeapp.docx.WordTool
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ParagraphWindowTest {
    private val paragraphs = listOf("abc", "def", "ghi").map { RenderParagraph(listOf(RenderRun(it, RunFormat()))) }
    private val window = ParagraphWindow(0, 4, paragraphs)

    @Test fun selectionAndCutAcrossPastedParagraphsKeepNewlinesAndDirection() {
        val input = window.bind(5, TextFieldValue("def", TextRange(2)), null)
        assertEquals("abc\ndef\nghi", input.field.text)
        assertEquals(TextRange(6), input.field.selection)
        var selected: BodyRange? = null
        input.dispatch(input.field.copy(selection = TextRange(10, 1)), { selected = it },
            { _, _ -> fail() }, { _, _ -> fail() }, { _, _ -> fail() })
        assertEquals(BodyRange(4, 6, TextRange(10, 1)), selected)
        val highlighted = window.bind(5, TextFieldValue("def"), selected)
        assertEquals(TextRange(10, 1), highlighted.field.selection)
        var change: WordEdit? = null
        highlighted.dispatch(TextFieldValue("ai", TextRange(1)), {}, { _, _ -> fail() }, { _, _ -> fail() },
            { i, op -> assertEquals(4, i); change = op })
        assertEquals(WordEdit(WordTool.Replace, 1, 10, "", span = 2), change)
    }

    @Test fun enterReplacesReversedSelectionAndFinishesCompositionOnce() {
        val selected = TextFieldValue("abXYcd", TextRange(4, 2), TextRange(2, 4))
        assertEquals(TextFieldValue("ab\ncd", TextRange(3)), selected.insertParagraphBreak())
        val end = TextFieldValue("abc", TextRange(3))
        assertEquals(TextFieldValue("abc\n", TextRange(4)), end.insertParagraphBreak())
    }

    @Test fun windowOnlyShiftsPatchesForLaterParagraphs() {
        val patch = TextPatch(1, 2, "ક", mapOf(WordTool.Bold to "1"))
        val local = listOf(patch)
        assertSame(local, window.bind(4, TextFieldValue("abc"), null).patches(local))
        assertEquals(listOf(patch.copy(start = 5, end = 6)),
            window.bind(5, TextFieldValue("def"), null).patches(local))
    }

    @Test fun localTypingAndComposingKeepBlockOffsets() {
        val input = window.bind(5, TextFieldValue("def", TextRange(1)), null)
        var typed: TextFieldValue? = null
        input.dispatch(TextFieldValue("abc\ndXef\nghi", TextRange(6), TextRange(5, 6)), {},
            { _, _ -> fail() }, { i, value -> assertEquals(5, i); typed = value }, { _, _ -> fail() })
        assertEquals("dXef", typed?.text)
        assertEquals(TextRange(2), typed?.selection)
        assertEquals(TextRange(1, 2), typed?.composition)
    }

    @Test fun protectedAndNonAdjacentParagraphsAreNeverJoined() {
        fun page(gap: Int, middle: RenderParagraph) = MobilePage(File("sample.docx"),
            listOf(MobilePageItem.Block(0, paragraphs[0], true),
                MobilePageItem.Block(gap, middle, true)), PageSetup())
        assertNull(page(2, paragraphs[1]).editWindow(0))
        assertNull(page(1, RenderParagraph(listOf(RenderRun("ref", RunFormat(), 1)))).editWindow(0))
        assertNotNull(page(1, paragraphs[1]).editWindow(0))
    }

    @Test fun dragBothDirectionsRetainsTheSameTargetsThroughTheRibbon() {
        val guard = RibbonInput()
        for (drag in listOf(TextRange(1, 10), TextRange(10, 1))) {
            val old = guard.generation
            val input = window.bind(5, TextFieldValue("def", TextRange(2)), null)
            val range = input.locate(drag)
            guard.pressing = true
            assertFalse(guard.accepts(old, selectionOnly = true))
            assertTrue(guard.accepts(old, selectionOnly = false))
            guard.detach()
            guard.pressing = false
            assertFalse(guard.accepts(old, selectionOnly = true))
            val resumed = guard.generation
            assertTrue(guard.accepts(resumed, selectionOnly = true))
            guard.detach() // Done retires the new field as well as the original one.
            assertFalse(guard.accepts(resumed, selectionOnly = true))
            assertFalse(guard.accepts(resumed, selectionOnly = false))
            val restored = BodyRange.restore(range.coordinates())!!
            assertEquals(drag, window.bind(5, TextFieldValue("def"), restored).field.selection)
            assertEquals(2, restored.endOffset { 3 })
            assertEquals(WordEdit(WordTool.Font, 1, 10, "Lora", span = 2),
                restored.target(WordEdit(WordTool.Font, 0, 0, "Lora")))
        }
    }

    @Test fun movingHandlesReusesUnchangedTextButTypingUpdatesTheRange() {
        val first = window.bind(5, TextFieldValue("def"), null)
        val second = window.bind(5, TextFieldValue("def"), first.locate(TextRange(9, 0)))
        assertSame(first.field.text, second.field.text)
        val edited = window.bind(5, TextFieldValue("LONGER"), null)
        assertEquals("abc\nLONGER\nghi", edited.field.text)
        val selected = edited.locate(TextRange(13, 0))
        assertEquals(2, selected.endOffset { if (it == 5) 6 else 3 })
        assertEquals("abc\ndef\nghi", window.bind(5, TextFieldValue("def"), null).field.text)
    }

    @Test fun differentlyAlignedParagraphsShareSelectionAndKeepTheirOwnStyles() {
        val rows = paragraphs.toMutableList()
        rows[2] = rows[2].copy(alignment = RenderAlignment.Center)
        val page = MobilePage(File("sample.docx"), rows.mapIndexed { index, row ->
            MobilePageItem.Block(index, row, true)
        }, PageSetup())
        val window = page.editWindow(0)!!
        val input = window.bind(0, TextFieldValue("abc"), null)
        val text = "abc\ndef\nghi"
        assertEquals(text, input.field.text)
        assertEquals(2, input.locate(TextRange(text.length, 0)).last)
        val display = androidx.compose.ui.text.AnnotatedString(text).withRowHeights(rows, 12f)
        assertEquals(text.length, display.length)
        assertEquals(androidx.compose.ui.text.style.TextAlign.Center, display.paragraphStyles.last().item.textAlign)
        assertEquals(8, display.paragraphStyles.last().start)
    }
}
