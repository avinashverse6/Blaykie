package org.blaykie.nativeapp.session

import org.blaykie.nativeapp.document.DocumentRepository
import org.blaykie.nativeapp.document.newDocument
import org.blaykie.nativeapp.docx.WordEdit
import org.blaykie.nativeapp.docx.WordTool
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RedoHistoryTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun multipleUndosReplayInOrderAndKeepTheRightDraft() {
        val opened = DocumentRepository(temp.root).newDocument("Test.docx")
        val store = opened.store
        val typed = EditOperation(0, "अक्षर")
        val split = EditOperation(0, type = "word", word = WordEdit(WordTool.Break, 5, 5, "\nશબ્દ"))
        val saved = opened.ready.session.copy(edits = listOf(typed, split), draft = Draft(1, "શબ્દ"))
        store.save(saved)
        val history = RedoHistory()
        val one = (store.undo(saved, 1) as UndoResult.Success).session
        history.afterUndo(saved, one)
        val zero = (store.undo(one, 0) as UndoResult.Success).session
        history.afterUndo(one, zero)
        assertNull(history.next(zero.copy(sourceName = "another.docx")))
        assertNull(history.next(zero.copy(edits = listOf(EditOperation(0, "new")))))
        assertEquals(typed, history.next(zero))
        assertSame(UndoResult.Failed, redoTransaction(zero, 0, typed, store::read) { error("simulated failure") })
        assertTrue((store.read() as SessionRead.Ready).session.edits.isEmpty())
        val first = redoTransaction(zero, 0, history.next(zero)!!, store::read, store::save) as UndoResult.Success
        history.afterRedo(first.session)
        assertEquals(Draft(0, "अक्षर"), first.session.draft)
        assertSame(UndoResult.Failed, redoTransaction(zero, 0, typed, store::read, store::save))
        val second = redoTransaction(first.session, 0, history.next(first.session)!!, store::read, store::save) as UndoResult.Success
        history.afterRedo(second.session)
        assertEquals(saved.draft, second.session.draft)
        assertEquals(saved.edits, (store.read() as SessionRead.Ready).session.edits)
        assertNull(history.next(second.session))
    }
}
