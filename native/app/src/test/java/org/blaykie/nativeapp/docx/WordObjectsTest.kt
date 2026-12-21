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

    @Test fun imageIsEmbeddedAsAPrivateInternalPartAndUndoRemovesIt() {
        val opened = DocumentRepository(temp.root).newDocument("Pictures.docx")
        val p = opened.ready.project
        val picture = InsertedPicture("0".repeat(32) + ".png", 1, 1)
        val asset = pictureFile(p.pictureSource, picture.name)
        asset.parentFile!!.mkdirs()
        val bytes = java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=")
        asset.writeBytes(bytes)
        val op = WordEdit(WordTool.Picture, 0, 0, picture.value)
        p.applyWordEdit(0, op)
        val copy = File(temp.root, "picture.docx")
        p.export(copy)
        java.util.zip.ZipFile(copy).use { zip ->
            assertArrayEquals(bytes, zip.getInputStream(zip.getEntry(picture.path)).use { it.readBytes() })
        }
        val image = DocxProject(copy).renderInput().read().blocks.filterIsInstance<org.blaykie.nativeapp.render.RenderImage>().single()
        assertEquals(picture.path, image.entryName)
        assertTrue(p.undo())
        p.export(copy)
        java.util.zip.ZipFile(copy).use { assertNull(it.getEntry(picture.path)) }
        assertThrows(IllegalArgumentException::class.java) { InsertedPicture.parse("../unsafe.jpg:2:2") }
    }

    @Test fun rejectsRaggedAndOversizedTablesAndLeavesCustomMarkupAlone() {
        assertThrows(IllegalArgumentException::class.java) { tableXml("a\tb\nc") }
        assertThrows(IllegalArgumentException::class.java) { tableXml("x".repeat(MAX_CELL_TEXT + 1)) }
        assertNull(editableGrid(tableXml("A").replace("<w:p>", "<w:p><w:bookmarkStart w:id=\"1\"/>")))
    }
}
