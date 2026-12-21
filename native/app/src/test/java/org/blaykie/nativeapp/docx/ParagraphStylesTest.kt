package org.blaykie.nativeapp.docx

import org.blaykie.nativeapp.document.DocumentRepository
import org.blaykie.nativeapp.document.newDocument
import org.blaykie.nativeapp.document.openDocument
import org.blaykie.nativeapp.render.RenderParagraph
import org.blaykie.nativeapp.session.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipFile

class ParagraphStylesTest {
    @get:Rule val temp = TemporaryFolder()

    private fun DocxProject.paragraphs() = renderInput().read().blocks.filterIsInstance<RenderParagraph>()

    @Test fun headingsAndRealListsSurviveReplayExportAndASecondExport() {
        val repo = DocumentRepository(temp.root)
        val opened = repo.newDocument("Lists.docx")
        fun op(block: Int, tool: WordTool, value: String) =
            EditOperation(block, type = "word", word = WordEdit(tool, 0, 0, value))
        val changes = listOf(
            op(0, WordTool.Break, "शीर्षक\nOne\nબે\nThree\nOther"),
            op(0, WordTool.Heading, "2"),
            op(1, WordTool.ListStyle, "decimal"),
            op(2, WordTool.ListStyle, "decimal"),
            op(3, WordTool.ListStyle, "bullet"),
            op(4, WordTool.ListStyle, "decimal"),
        )
        opened.store.save(opened.ready.session.copy(edits = changes))
        val current = repo.openDocument(opened.id)!!.ready
        fun verify(project: DocxProject) {
            val paragraphs = project.paragraphs()
            assertEquals(2, paragraphs.first().headingLevel)
            assertEquals(listOf(null, "1.", "2.", "•", "1."), paragraphs.map { it.list?.label })
            assertEquals("બે", project.blockText(2))
        }
        verify(current.project)
        val output = File(temp.root, "lists.docx")
        current.project.export(output)
        ZipFile(output).use { zip ->
            fun xml(path: String) = zip.getInputStream(zip.getEntry(path)).use {
                SafeDocumentXml.parse(it, 512000, path).first
            }
            assertTrue(xml("word/styles.xml").contains("Heading2"))
            assertTrue(xml("word/numbering.xml").contains("abstractNum"))
            assertTrue(xml("word/_rels/document.xml.rels").contains("numbering.xml"))
            assertTrue(xml("[Content_Types].xml").contains("styles+xml"))
        }
        val imported = DocxProject(output)
        verify(imported)
        imported.applyWordEdit(4, WordEdit(WordTool.ListStyle, 0, 0, "bullet"))
        val next = File(temp.root, "more.docx")
        imported.export(next)
        assertEquals(listOf(null, "1.", "2.", "•", "•"), DocxProject(next).paragraphs().map { it.list?.label })
        val undo = opened.store.undo(current.session) as UndoResult.Success
        assertNull(undo.project.paragraphs().last().list)
    }

    @Test fun enterContinuesNumberingAndTurningItOffDoesNotTouchTheText() {
        val project = DocumentRepository(temp.root).newDocument("List.docx").ready.project
        project.applyWordEdit(0, WordEdit(WordTool.ListStyle, 0, 0, "decimal"))
        project.applyWordEdit(0, WordEdit(WordTool.Break, 0, 0, "One\nTwo"))
        assertEquals(listOf("1.", "2."), project.paragraphs().map { it.list?.label })
        project.applyWordEdit(1, WordEdit(WordTool.ListStyle, 0, 0, "none"))
        assertNull(project.paragraphs().last().list)
        assertEquals("Two", project.blockText(1))
        assertTrue(project.undo())
        assertEquals("2.", project.paragraphs().last().list?.label)
    }
}
