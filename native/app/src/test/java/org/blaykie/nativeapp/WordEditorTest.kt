package org.blaykie.nativeapp

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import org.blaykie.nativeapp.render.styledDraft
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
}
