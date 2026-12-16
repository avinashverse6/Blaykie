package org.blaykie.nativeapp.docx

import org.blaykie.nativeapp.document.DocumentRepository
import org.blaykie.nativeapp.document.newDocument
import org.blaykie.nativeapp.render.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class WordLayoutTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun layoutAndRunningTextMatchBeforeAndAfterExport() {
        val p = DocumentRepository(temp.root).newDocument("Paper.docx").ready.project
        fun set(tool: WordTool, value: String) = p.applyWordEdit(0, WordEdit(tool, 0, 0, value))
        set(WordTool.Layout, "landscape")
        set(WordTool.Layout, "letter")
        set(WordTool.Layout, "narrow")
        set(WordTool.Header, "शोध <A & B>")
        set(WordTool.Footer, "ગુજરાતી")
        set(WordTool.PageNumber, "true")
        fun verify(project: DocxProject) {
            val rendered = project.renderInput().read()
            assertEquals(15840, rendered.pageSetup.widthTwips)
            assertEquals(12240, rendered.pageSetup.heightTwips)
            assertTrue(rendered.pageSetup.landscape)
            assertEquals(720, rendered.pageSetup.leftTwips)
            val section = rendered.sections.single()
            val header = section.headers.getValue(HeaderFooterKind.Default).single() as RenderParagraph
            val footer = section.footers.getValue(HeaderFooterKind.Default).single() as RenderParagraph
            assertEquals("शोध <A & B>", header.runs.joinToString("") { it.text })
            assertEquals("ગુજરાતી", footer.runs.first().text.trim())
            assertEquals(PageField.Page, footer.runs.last().field)
        }
        verify(p)
        val file = File(temp.root, "print.docx")
        p.export(file)
        val again = DocxProject(file)
        verify(again)
        assertThrows(NotEditable::class.java) { again.applyWordEdit(0, WordEdit(WordTool.Header, 0, 0, "overwrite")) }
        assertTrue(p.undo())
        assertFalse(p.pageText.numbers)
        set(WordTool.Footer, "")
        assertTrue(p.renderInput().read().sections.single().footers.isEmpty())
    }

    @Test fun refusesMultipleSectionsAndPreservesUnrelatedSettings() {
        val op = WordEdit(WordTool.Layout, 0, 0, "wide")
        val final = Block("w:sectPr", "", """<w:sectPr><w:pgMar w:gutter="400"/><w:cols w:num="2"/></w:sectPr>""")
        val changed = editLayout(listOf(final), PageText(), op, false)
        assertTrue(changed.section.contains("w:gutter=\"400\""))
        assertTrue(changed.section.contains("<w:cols"))
        val extended = final.copy(xml = final.xml.replace("</w:sectPr>", "<w15:extension/></w:sectPr>"))
        assertTrue(editLayout(listOf(extended), PageText(), op, false).section.contains("<w15:extension/>"))
        val section = Block("w:p", "", "<w:p><w:pPr><w:sectPr/></w:pPr></w:p>")
        assertThrows(NotEditable::class.java) { editLayout(listOf(section, final), PageText(), op, false) }
    }
}
