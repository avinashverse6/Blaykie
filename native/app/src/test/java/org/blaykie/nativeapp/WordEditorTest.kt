package org.blaykie.nativeapp

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import org.blaykie.nativeapp.render.styledDraft
import org.blaykie.nativeapp.render.projectEdits
import org.blaykie.nativeapp.render.previewEdits
import org.blaykie.nativeapp.render.RenderParagraph
import org.blaykie.nativeapp.render.RenderRun
import org.blaykie.nativeapp.render.RunFormat
import org.blaykie.nativeapp.render.withRowHeights
import org.blaykie.nativeapp.document.blankDocx
import org.blaykie.nativeapp.docx.*
import org.blaykie.nativeapp.session.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WordEditorTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun typingKeepsSpanPositionsAndMovesTheSuffix() {
        val base = buildAnnotatedString {
            append("ABCD")
            addStyle(SpanStyle(fontWeight = FontWeight.Bold), 2, 4)
        }
        val inserted = styledDraft(base, "AxBCD")
        assertEquals(3, inserted.spanStyles.single().start)
        assertEquals(5, inserted.spanStyles.single().end)
        assertTrue(styledDraft(base, "AB").spanStyles.isEmpty())
        assertEquals("A", styledDraft(base, "A").text)
    }

    @Test fun enterAndPasteUseTheActualSelection() {
        assertEquals(WordEdit(WordTool.Break, 1, 2, "a\na"), paragraphBreak("aaa", TextRange(2, 1), "aa\r\naa"))
        assertEquals(WordEdit(WordTool.Break, 0, 0, "\n"), paragraphBreak("", TextRange(0), "\n"))
        assertNull(paragraphBreak("x", TextRange(1), "xx"))
    }

    @Test fun enterReturnsToBodyTextAfterAHeadingAndExitsEmptyLists() {
        val enter = WordEdit(WordTool.Break, 1, 1, "\n")
        val heading = """<w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>A</w:t></w:r></w:p>"""
        val blocks = listOf(Block("w:p", "", heading))
        assertEquals("<w:p/>", wordChange(blocks, 0, enterAction(heading, 1, enter)).paragraphs.last())
        assertTrue(wordChange(blocks, 0, enter).paragraphs.last().contains("Heading1"))
        val list = """<w:p><w:pPr><w:numPr><w:numId w:val="1"/></w:numPr></w:pPr></w:p>"""
        assertEquals(WordTool.ListStyle, enterAction(list, 0, enter.copy(start = 0, end = 0)).tool)
        assertEquals(enter, enterAction(list, 1, enter))
    }

    @Test fun journalRefusalRollsBackAndJoinPlacesCaretAtBoundary() {
        val ready = SessionStore(temp.root).open("local", "draft.docx") { it.writeBytes(blankDocx()) }
        val p = ready.project
        val paste = WordEdit(WordTool.Break, 0, 0, "one\ntwo")
        assertThrows(NotEditable::class.java) {
            changeWordDocument(p, ready.session, 0, paste, TextRange(0)) { false }
        }
        assertEquals("", p.blockText(0))
        assertFalse(p.undo())
        var session = ready.session
        val moved = changeWordDocument(p, session, 0, paste, TextRange(0)) { session = it; true }
        assertEquals(WordSelection(1, TextRange(3), true), moved)
        val join = WordEdit(WordTool.Join, 0, 0)
        val back = changeWordDocument(p, session, 1, join, TextRange(0)) { session = it; true }
        assertEquals(WordSelection(0, TextRange(3), true), back)
        assertEquals(Draft(0, "onetwo"), session.draft)
    }
    @Test fun undoAndRedoPreserveTheAffectedCaret() {
        val original = Session("local", "test.docx", "source.docx")
        val op = EditOperation(0, "abXYcd", patches = listOf(TextPatch(2, 2, "XY")))
        val changed = original.copy(edits = listOf(op))
        assertEquals(2, restoredCaret(changed, original, Draft(0, "abcd"), false, 4))
        assertEquals(4, restoredCaret(original, changed, Draft(0, "abXYcd"), true, 2))
    }

    @Test fun previewPreservesTheRunAndStylesJustTheInsertedText() {
        val original = buildAnnotatedString { append("AA") }
        val result = org.blaykie.nativeapp.render.previewEdits(original, "", "AAA",
            listOf(TextPatch(1, 1, "A", mapOf(WordTool.Bold to "1"))), androidx.compose.ui.graphics.Color.Black)
        val span = result.spanStyles.single()
        assertEquals(FontWeight.Bold, span.item.fontWeight)
        assertEquals(1, span.start)
        assertEquals(2, span.end)
    }

    @Test fun cachedPrefixMatchesFullReplayAcrossComposingRewrites() {
        val label = "1. "
        val base = buildAnnotatedString { append(label + "AD") }
        val colour = androidx.compose.ui.graphics.Color.Black
        val earlier = listOf(TextPatch(1, 1, "B", mapOf(WordTool.Bold to "1")))
        val prefix = projectEdits(base, label, earlier, colour)!!
        for (word in listOf("C", "क", "ગુજરાતી", "😀")) {
            val next = TextPatch(2, 2, word, mapOf(WordTool.Size to "18"))
            val draft = "AB${word}D"
            assertEquals(previewEdits(base, label, draft, earlier + next, colour),
                previewEdits(prefix, label, draft, listOf(next), colour, base))
        }
        assertNull(projectEdits(base, label, listOf(TextPatch(8, 9, "")), colour))
        assertEquals(styledDraft(base, label + "AD"), previewEdits(prefix, label, "AD", earlier, colour, base))
    }

    @Test fun aLargeMiddleParagraphDoesNotInflateItsNeighbours() {
        val rows = listOf(12f, 48f, 12f).map { RenderParagraph(listOf(RenderRun("a", RunFormat(sizePoints = it)))) }
        val original = buildAnnotatedString { append("aaaa\nb\nc") }
        val display = original.withRowHeights(rows, 12f)
        assertEquals("aaaa\nb\nc", original.text)
        assertEquals(original.length, display.length)
        assertFalse("style boundaries already start a new line", '\n' in display.text)
        val uniform = original.withRowHeights(List(3) { rows.first() }, 12f)
        assertSame(original, uniform)
        assertTrue(uniform.paragraphStyles.isEmpty())
        assertEquals(listOf(0, 5, 7), display.paragraphStyles.map { it.start })
        assertEquals(listOf(5, 7, 8), display.paragraphStyles.map { it.end })
        for ((i, expected) in listOf(14.4f, 57.6f, 14.4f).withIndex()) {
            assertEquals(expected, display.paragraphStyles[i].item.lineHeight.value, .001f)
        }
    }
}
