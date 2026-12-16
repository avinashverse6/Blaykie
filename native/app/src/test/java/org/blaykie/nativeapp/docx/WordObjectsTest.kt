package org.blaykie.nativeapp.docx

import org.blaykie.nativeapp.document.DocumentRepository
import org.blaykie.nativeapp.document.newDocument
import org.blaykie.nativeapp.render.RenderTable
import org.blaykie.nativeapp.session.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class WordObjectsTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun tableCanBeEditedAndUndoneFromTheFollowingParagraph() {
        val opened = DocumentRepository(temp.root).newDocument("Data.docx")
        val before = "A & B\tग\n<1>\t"
        val after = "A & B\tગ\n<1>\tTwo"
        fun op(tool: WordTool, text: String) = EditOperation(0, type = "word", word = WordEdit(tool, 0, 0, text))
        val session = opened.ready.session.copy(draft = Draft(2, ""), edits = listOf(
            op(WordTool.InsertTable, before), op(WordTool.EditTable, after)))
        opened.store.save(session)
        val restored = (opened.store.read() as SessionRead.Ready).project
        val out = File(temp.root, "out.docx")
        restored.export(out)
        val p = DocxProject(out)
        assertEquals(after, p.followingTable(0))
        val table = p.renderInput().read().blocks.filterIsInstance<RenderTable>().single()
        assertEquals(4, table.cells.size)
        val reverted = opened.store.undo(session, 2) as UndoResult.Success
        assertEquals(before, reverted.project.followingTable(0))
        val removed = opened.store.undo(reverted.session, 2) as UndoResult.Success
        assertEquals(0, removed.session.draft!!.block)
        assertNull(removed.project.followingTable(0))
    }

    @Test fun rejectsRaggedAndOversizedTablesAndLeavesCustomMarkupAlone() {
        assertThrows(IllegalArgumentException::class.java) { tableXml("a\tb\nc") }
        assertThrows(IllegalArgumentException::class.java) { tableXml("x".repeat(MAX_CELL_TEXT + 1)) }
        assertNull(editableGrid(tableXml("A").replace("<w:p>", "<w:p><w:bookmarkStart w:id=\"1\"/>")))
    }
}
