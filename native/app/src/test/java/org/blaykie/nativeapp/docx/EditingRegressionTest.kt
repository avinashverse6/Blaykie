package org.blaykie.nativeapp.docx

import java.io.File
import org.blaykie.nativeapp.document.*
import org.blaykie.nativeapp.session.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EditingRegressionTest {
    @get:Rule val temp = TemporaryFolder()
    private fun project() = DocumentRepository(temp.root).newDocument("Paper.docx").ready.project

    @Test fun unicodeSurvivesTextDiffAndRealPackageRoundTrip() {
        val p = project()
        p.applyTextEdit(0, "a😀b हिन्दी ગુજરાતી")
        val edited = "a😄b हिन्दी ગુજરાતી"
        p.applyTextEdit(0, edited)
        val file = File(temp.root, "result.docx")
        p.export(file)
        assertEquals(edited, DocxProject(file).blockText(0))
        assertThrows(NotEditable::class.java) { p.applyTextEdit(0, "a\uD83D") }
        assertEquals(edited, p.blockText(0))
    }

    @Test fun nearbyEditsDoNotFlattenRunsAndReplacementKeepsTheSelectedStyle() {
        val p = project()
        p.applyTextEdit(0, "ABCDE")
        p.applyWordEdit(0, WordEdit(WordTool.Bold, 1, 2, "1"))
        p.applyTextEdit(0, "XBZDE")
        fun bold() = Paragraph(p.paragraphMarkup(0)).segments.filter { "<w:b " in it.rpr }.joinToString("") { it.text }
        assertEquals("B", bold())
        p.applyTextEdit(0, "XQZDE")
        assertEquals("Q", bold())
    }

    @Test fun deletingWholeCitationWithKeyboardReconcilesCountAndUndo() {
        val p = project()
        val item = CitationItem("ABCD2345", "Sample", listOf(CitationAuthor("A", "Roy")), "2024")
        p.insertCitation(0, 0, 0, listOf(item))
        val marked = p.blockText(0)
        assertThrows(NotEditable::class.java) { p.applyTextEdit(0, marked.dropLast(1)) }
        assertEquals(marked, p.blockText(0))
        p.applyTextEdit(0, "")
        assertTrue(p.presentKeys().isEmpty())
        assertTrue(p.citations().isEmpty())
        assertTrue(p.undo())
        assertEquals(1, p.citations().size)
        assertEquals(marked, p.blockText(0))
    }
    @Test fun styledTypingAtExactCaretReopensWithRepeatedLettersAndUndo() {
        val repo = DocumentRepository(temp.root)
        val doc = repo.newDocument("Typed.docx")
        val style = mapOf(WordTool.Size to "18", WordTool.Bold to "1")
        val first = inputPatch("AAA", "AAAA", 1, 1).copy(style = style)
        val patches = listOf(first).appendPatch(inputPatch("AAAA", "AAXAA", 2, 2).copy(style = style))
        assertEquals(listOf(TextPatch(1, 1, "AX", style)), patches)
        val typed = Draft(0, "AAXAA", patches)
        val base = doc.ready.session.copy(edits = listOf(EditOperation(0, "AAA")))
        doc.store.save(base.copy(draft = typed))
        assertEquals(typed, repo.openDocument(doc.id)!!.ready.session.draft)
        val op = EditOperation(0, typed.text, patches = patches)
        doc.store.save(base.copy(edits = base.edits + op))
        val restored = repo.openDocument(doc.id)!!.ready
        val p = restored.project
        val runs = Paragraph(p.paragraphMarkup(0)).segments.filter { it.text.isNotEmpty() }
        assertEquals(listOf("A", "AX", "AA"), runs.map { it.text })
        assertEquals(listOf("AX"), runs.filter { "<w:sz " in it.rpr }.map { it.text })
        assertTrue(p.undo())
        assertEquals("AAA", p.blockText(0))
    }
}
