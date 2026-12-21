package org.blaykie.nativeapp.docx

import org.blaykie.nativeapp.document.blankDocx
import org.blaykie.nativeapp.document.DocumentRepository
import org.blaykie.nativeapp.document.newDocument
import org.blaykie.nativeapp.document.openDocument
import org.blaykie.nativeapp.session.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipFile

class WordEditingTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun blankDocumentSurvivesJournalReplayUndoAndExport() {
        val repo = DocumentRepository(temp.root)
        val opened = repo.newDocument("Paper.docx")
        val input = repo.load(opened.id)!!.workingDocx
        val original = input.readBytes()
        val split = WordEdit(WordTool.Break, 2, 2, "\nગુજરાતી\nहिन्दी")
        val edits = listOf(EditOperation(0, "ABCD"),
            EditOperation(0, type = "word", word = WordEdit(WordTool.Bold, 1, 3, "1")),
            EditOperation(0, type = "word", word = split))
        opened.store.save(opened.ready.session.copy(edits = edits, draft = Draft(2, "हिन्दीCD")))
        val restored = repo.openDocument(opened.id)!!.ready
        val project = restored.project
        assertEquals(listOf("AB", "ગુજરાતી", "हिन्दीCD"), (0..2).map(project::blockText))
        val out = File(temp.root, "copy.docx")
        project.export(out)
        assertEquals("हिन्दीCD", DocxProject(out).blockText(2))
        ZipFile(out).use { zip ->
            assertNotNull(zip.getEntry("_rels/.rels"))
            val xml = zip.getInputStream(zip.getEntry("word/document.xml")).bufferedReader().readText()
            assertTrue(xml.contains("<w:b w:val=\"1\"/>"))
            SafeDocumentXml.parseSnapshot(xml, 10000)
        }
        val undo = opened.store.undo(restored.session, 2) as UndoResult.Success
        assertEquals(Draft(0, "ABCD"), undo.session.draft)
        assertEquals("ABCD", repo.openDocument(opened.id)!!.ready.project.blockText(0))
        assertArrayEquals(original, input.readBytes())
    }

    @Test fun boldAloneSurvivesExportAndTogglesWithoutChangingOtherEmphasis() {
        val source = temp.newFile().apply { writeBytes(blankDocx()) }
        val doc = DocxProject(source)
        doc.applyTextEdit(0, "aBoldz")
        fun change(tool: WordTool, value: String) {
            assertTrue(doc.applyWordEdit(0, WordEdit(tool, 1, 5, value)))
        }
        fun exported() = temp.newFile().let { out ->
            doc.export(out)
            val model = org.blaykie.nativeapp.render.readDocumentRenderModel(out, DocxProject(out).buildXml())
            (model.blocks.single() as org.blaykie.nativeapp.render.RenderParagraph).runs
        }
        change(WordTool.Bold, "1")
        val runs = exported()
        assertEquals(listOf("a", "Bold", "z"), runs.map { it.text })
        assertEquals(listOf(false, true, false), runs.map { it.format.bold == true })
        assertTrue(runs.none { it.format.italic == true || it.format.underline == true })
        change(WordTool.Italic, "1")
        change(WordTool.Underline, "single")
        change(WordTool.Bold, "0")
        val middle = exported().single { it.text == "Bold" }.format
        assertEquals(false, middle.bold)
        assertEquals(true, middle.italic)
        assertEquals(true, middle.underline)
    }

    @Test fun propertiesPreserveUnrelatedAttributesStylesAndMixedScripts() {
        val xml = """<w:p><w:pPr><w:spacing w:before="80" w:line="280"/></w:pPr><w:r><w:rPr><w:rFonts w:cs="Hindi" w:asciiTheme="majorHAnsi"/><w:i/></w:rPr><w:t>ABC</w:t></w:r></w:p>"""
        fun change(source: String, tool: WordTool, value: String) =
            wordChange(listOf(Block("w:p", "", source)), 0, WordEdit(tool, 1, 2, value)).paragraphs.single()
        val font = change(xml, WordTool.Font, "A & B")
        val spaced = change(change(font, WordTool.Spacing, "360"), WordTool.Alignment, "both")
        assertTrue(spaced.contains("w:before=\"80\" w:line=\"360\" w:lineRule=\"auto\""))
        assertTrue(spaced.contains("w:ascii=\"A &amp; B\""))
        assertTrue(spaced.contains("w:cs=\"Hindi\""))
        assertTrue(spaced.contains("w:jc w:val=\"both\""))
        assertEquals(3, Regex("<w:i/>").findAll(spaced).count())
        assertEquals("ABC", Paragraph(spaced).text)
        assertThrows(IllegalArgumentException::class.java) { change(xml, WordTool.Font, "bad\"><w:b/>") }
    }

    @Test fun importedBookmarkAttributeOrderAndEmptyParagraphStyle() {
        val protected = """<w:p><w:bookmarkStart w:name='BLK_KEY00001_1' w:id='19'/><w:r><w:t>Roy</w:t></w:r><w:bookmarkEnd w:id='19'/></w:p>"""
        assertThrows(NotEditable::class.java) {
            wordChange(listOf(Block("w:p", "", protected)), 0, WordEdit(WordTool.Replace, 0, 3, "Other"))
        }
        val p = DocxProject(temp.newFile().apply { writeBytes(blankDocx()) })
        assertTrue(p.applyWordEdit(0, WordEdit(WordTool.Font, 0, 0, "Times New Roman")))
        p.applyTextEdit(0, "My paper")
        assertTrue(p.buildXml().contains("w:ascii=\"Times New Roman\""))
        p.applyWordEdit(0, WordEdit(WordTool.Break, 8, 8, "\n"))
        p.applyTextEdit(1, "Next")
        val run = Paragraph(p.searchSnapshot()[1].xml).segments.first { it.text == "Next" }
        assertTrue(run.rpr.contains("Times New Roman"))
    }

    @Test fun searchWrapsAndReplaceProtectsBookmarksAndUnicode() {
        val p = DocxProject(temp.newFile().apply { writeBytes(blankDocx()) })
        p.applyTextEdit(0, "A😀 test")
        assertThrows(NotEditable::class.java) { p.applyWordEdit(0, WordEdit(WordTool.Replace, 2, 3, "x")) }
        p.applyWordEdit(0, WordEdit(WordTool.Break, 1, 1, "\n"))
        assertEquals(WordMatch(1, 3, 7), searchParagraphs(p.searchSnapshot(), "TEST", 1, 7))
        p.applyWordEdit(1, WordEdit(WordTool.Replace, 3, 7, "Ω"))
        p.applyWordEdit(0, WordEdit(WordTool.Join, 0, 0))
        assertEquals("A😀 Ω", p.blockText(0))
        assertTrue(p.undo())
        assertEquals("😀 Ω", p.blockText(1))
        val item = CitationItem(key = "ABCD2345", title = "Book", authors = listOf(CitationAuthor("A", "Roy")), date = "2024")
        p.insertCitation(1, 0, 0, listOf(item))
        p.applyWordEdit(0, WordEdit(WordTool.Break, 1, 1, "\n"))
        assertEquals(2, p.citations().single().block)
        val before = p.buildXml()
        for (op in listOf(WordEdit(WordTool.Replace, 0, 2, "x"), WordEdit(WordTool.Bold, 0, 2, "1"))) {
            assertThrows(NotEditable::class.java) { p.applyWordEdit(2, op) }
        }
        assertEquals(before, p.buildXml())
        assertTrue(p.undo())
        assertEquals(1, p.citations().single().block)
    }

    @Test fun newDocumentsCarryTwelvePointDefaultsThroughExport() {
        val doc = DocumentRepository(temp.root).newDocument("Font.docx")
        val project = doc.ready.project
        project.applyTextEdit(0, "Normal")
        project.applyWordEdit(0, WordEdit(WordTool.Size, 1, 3, "20"))
        val file = temp.newFile("out.docx")
        project.export(file)
        val reopened = DocxProject(file)
        val model = org.blaykie.nativeapp.render.readDocumentRenderModel(file, reopened.buildXml())
        val para = model.blocks.single() as org.blaykie.nativeapp.render.RenderParagraph
        assertEquals(listOf(12f, 20f, 12f), para.runs.map { it.format.sizePoints })
        assertEquals("Normal", reopened.blockText(0))
    }

    @Test fun indicFontSelectionUpdatesOnlyTheTouchedRuns() {
        val project = DocxProject(temp.newFile().apply { writeBytes(blankDocx()) })
        project.applyTextEdit(0, "Aहिन्दी ગુજરાતીZ")
        val stop = project.blockText(0).lastIndex
        project.applyWordEdit(0, WordEdit(WordTool.Font, 1, stop, "My Indic"))
        val runs = Paragraph(project.paragraphMarkup(0)).segments.filter { it.kind == "text" }
        assertEquals(listOf("हिन्दी ગુજરાતી"), runs.filter { "w:cs=\"My Indic\"" in it.rpr }.map { it.text })
        assertTrue(project.undo())
        assertFalse(project.paragraphMarkup(0).contains("My Indic"))
    }

    @Test fun complexScriptEmphasisHonoursBothOnAndOffOverrides() {
        val file = temp.newFile().apply { writeBytes(blankDocx()) }
        val xml = DocxProject(file).buildXml().replace("<w:p/>",
            """<w:p><w:r><w:rPr><w:b/><w:bCs w:val="0"/><w:i w:val="0"/><w:iCs/></w:rPr><w:t>Aकગ</w:t></w:r></w:p>""")
        val model = org.blaykie.nativeapp.render.readDocumentRenderModel(file, xml)
        val runs = (model.blocks.single() as org.blaykie.nativeapp.render.RenderParagraph).runs
        assertEquals(listOf(true, false), runs.map { it.format.bold })
        assertEquals(listOf(false, true), runs.map { it.format.italic })
        assertEquals("Aकગ", runs.joinToString("") { it.text })
    }

    @Test fun complexScriptSizeDoesNotChangeLatinInAMixedRun() {
        val file = temp.newFile().apply { writeBytes(blankDocx()) }
        val xml = DocxProject(file).buildXml().replace("<w:p/>",
            """<w:p><w:r><w:rPr><w:sz w:val="22"/><w:szCs w:val="36"/><w:rFonts w:ascii="Latin" w:cs="Indic"/></w:rPr><w:t>Aकગ</w:t></w:r></w:p>""")
        val model = org.blaykie.nativeapp.render.readDocumentRenderModel(file, xml)
        val runs = (model.blocks.single() as org.blaykie.nativeapp.render.RenderParagraph).runs
        assertEquals(listOf(11f, 18f), runs.map { it.format.sizePoints })
        assertEquals(listOf("Latin", "Indic"), runs.map { it.format.font })
        assertEquals("Aकગ", runs.joinToString("") { it.text })
    }
}
