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

    @Test fun correctingProtectedTextPreservesEarlierAndLaterTypingStyles() {
        val p = project()
        p.insertCitation(0, 0, 0, listOf(CitationItem("ABCD2345", "Sample", listOf(CitationAuthor("A", "Roy")), "2024")))
        val marked = p.blockText(0)
        val before = TextPatch(0, 0, "X", mapOf(WordTool.Bold to "1"))
        val end = marked.length + 1
        val refused = listOf(before, TextPatch(end - 1, end, ""))
        val source = p.paragraphMarkup(0)
        assertNull(correctedDraftPatches(source, "X" + marked.dropLast(1), refused))
        val after = TextPatch(end, end, "Y", mapOf(WordTool.Italic to "1"))
        val changes = refused + TextPatch(end - 1, end - 1, marked.takeLast(1)) + after
        val text = "X${marked}Y"
        val corrected = correctedDraftPatches(source, text, changes)!!
        assertEquals(listOf(before, after), corrected)
        val composing = refused + after.copy(start = end - 1, end = end - 1, text = marked.takeLast(1) + "Y")
        assertEquals(corrected, correctedDraftPatches(source, text, composing))
        p.applyTextEdit(0, text, corrected)
        val runs = Paragraph(p.paragraphMarkup(0)).segments
        assertTrue(runs.any { it.text == "X" && "<w:b " in it.rpr })
        assertTrue(runs.any { it.text == "Y" && "<w:i " in it.rpr })
        assertEquals(1, p.citations().size)
        assertTrue(p.undo())
        assertEquals(marked, p.blockText(0))
        val complete = refused + TextPatch(1, end - 1, "")
        p.applyTextEdit(0, "X", correctedDraftPatches(source, "X", complete)!!)
        assertTrue(p.citations().isEmpty())
    }

    @Test fun replacingACitationDoesNotLeaveOrdinaryTextInsideItsBookmark() {
        val p = project()
        p.insertCitation(0, 0, 0, listOf(CitationItem("ABCD2345", "Sample", listOf(CitationAuthor("A", "Roy")), "2024")))
        val original = p.blockText(0)
        p.applyTextEdit(0, "new", listOf(TextPatch(0, original.length, "new")))
        assertEquals("new", p.blockText(0))
        assertTrue(p.citations().isEmpty())
        assertTrue(p.presentKeys().isEmpty())
        assertTrue(p.undo())
        assertEquals(original, p.blockText(0))
        assertEquals(1, p.citations().size)
    }

    @Test fun backspaceAndForwardDeleteRespectTheCaretBetweenRepeatedLetters() {
        val p = project()
        p.applyTextEdit(0, "AAA")
        p.applyWordEdit(0, WordEdit(WordTool.Bold, 1, 2, "1"))
        fun bold() = Paragraph(p.paragraphMarkup(0)).segments.filter { "<w:b " in it.rpr }.joinToString("") { it.text }
        p.applyTextEdit(0, "AA", listOf(inputPatch("AAA", "AA", 2, 2, 1)))
        assertEquals("", bold())
        assertTrue(p.undo())
        p.applyTextEdit(0, "AA", listOf(inputPatch("AAA", "AA", 1, 1, 1)))
        assertEquals("", bold())
        assertTrue(p.undo())
        p.applyTextEdit(0, "AA", listOf(inputPatch("AAA", "AA", 1, 1, 0)))
        assertEquals("A", bold())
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
    @Test fun formatCutPasteAcrossParagraphsAreAtomicAndReplayable() {
        val repo = DocumentRepository(temp.root)
        val doc = repo.newDocument("Paste.docx")
        val split = WordEdit(WordTool.Break, 0, 0, "abc\ndef\nghi")
        val size = WordEdit(WordTool.Size, 1, 10, "18", span = 2)
        val replace = WordEdit(WordTool.Replace, 1, 10, "हिन्दी\nગુજરાતી", span = 2)
        val ops = listOf(split, size, replace).map { EditOperation(0, type = "word", word = it) }
        doc.store.save(doc.ready.session.copy(edits = ops))
        val p = repo.openDocument(doc.id)!!.ready.project
        assertEquals("aहिन्दी", p.blockText(0))
        assertEquals("ગુજરાતીi", p.blockText(1))
        val out = File(temp.root, "paste.docx")
        p.export(out)
        assertEquals("ગુજરાતીi", DocxProject(out).blockText(1))
        assertTrue(p.undo())
        fun sized(i: Int) = Paragraph(p.paragraphMarkup(i)).segments.filter { "<w:sz " in it.rpr }.joinToString("") { it.text }
        assertEquals(listOf("bc", "def", "gh"), (0..2).map(::sized))
        assertTrue(p.undo())
        assertEquals(listOf("", "", ""), (0..2).map(::sized))
        assertTrue(p.applyWordEdit(0, replace.copy(value = "")))
        assertEquals("ai", p.blockText(0))
        assertTrue(p.undo())
        assertEquals(listOf("abc", "def", "ghi"), (0..2).map(p::blockText))
    }

    @Test fun multiParagraphOperationsCannotEraseProtectedContent() {
        val p = project()
        p.applyWordEdit(0, WordEdit(WordTool.Break, 0, 0, "first\nmiddle\nlast"))
        p.insertCitation(1, 0, 0, listOf(CitationItem("ABCD2345", "Book", listOf(CitationAuthor("A","Roy")), "2024")))
        val before = p.buildXml()
        val length = (0..2).sumOf { p.blockText(it).length } + 2
        assertThrows(NotEditable::class.java) {
            p.applyWordEdit(0, WordEdit(WordTool.Replace, 0, length, "", span = 2))
        }
        assertEquals(before, p.buildXml())
    }

    @Test fun repairingCitationAfterUnrelatedTypingRebasesBothSides() {
        val p = project()
        p.applyTextEdit(0, " tail")
        p.insertCitation(0, 0, 0, listOf(CitationItem("ABCD2345", "Sample", listOf(CitationAuthor("A", "Roy")), "2024")))
        val source = p.paragraphMarkup(0)
        val original = p.blockText(0)
        val bracket = original.indexOf(')')
        val prefix = TextPatch(0, 0, "X", mapOf(WordTool.Bold to "1"))
        val suffix = TextPatch(original.length, original.length, "Y", mapOf(WordTool.Italic to "1"))
        val broken = listOf(TextPatch(bracket, bracket + 1, ""), prefix, suffix)
        assertNull(correctedDraftPatches(source, "X" + original.removeRange(bracket, bracket + 1) + "Y", broken))
        val text = "X${original}Y"
        val fixed = correctedDraftPatches(source, text, broken + TextPatch(bracket + 1, bracket + 1, ")"))!!
        assertEquals(listOf(prefix, suffix.copy(start = original.length + 1, end = original.length + 1)), fixed)
        assertTrue(p.applyTextEdit(0, text, fixed))
        assertEquals(setOf("ABCD2345"), p.presentKeys())
        assertEquals(text, p.blockText(0))
        assertTrue(p.undo())
        assertEquals(original, p.blockText(0))
    }

    @Test fun freshJournalCannotSilentlyClaimImportedBookmark() {
        val roy = CitationItem("SAME1234", "Group title", listOf(CitationAuthor("A", "Roy")), "2024")
        val chen = CitationItem("SAME1234", "Personal title", listOf(CitationAuthor("B", "Chen")), "2020")
        val source = File(temp.root, "import.docx")
        project().apply { insertCitation(0, 0, 0, listOf(roy)) }.export(source)
        val p = DocxProject(source)
        val end = p.blockText(0).length
        p.insertCitation(0, end, end, listOf(chen))
        assertEquals(setOf("SAME1234", "SAME1234L001"), p.presentKeys())
        assertEquals(setOf(roy.key), p.missingKeys())
        assertTrue(p.recoverableMissingKeys().isEmpty())
        assertThrows(IllegalArgumentException::class.java) { p.buildXml() }
        assertTrue(p.undo())
        assertEquals(listOf(roy.key), p.recoverableMissingKeys())
        val reserved = ImportedMarkers(setOf(roy.key, "SAME1234L001"))
        assertEquals("SAME1234L002", reserved.allocate(chen).key)
        assertEquals("SAME1234L003", reserved.allocate(chen.copy(key = "SAME1234L001")).key)
    }

    @Test fun lastRemovalClearsOnlyGeneratedBibliographyAndUndoPreservesIt() {
        val p = project()
        val item = CitationItem("ABCD2345", "Book", listOf(CitationAuthor("A", "Roy")), "2024")
        p.insertCitation(0, 0, 0, listOf(item))
        val source = File(temp.root, "earlier.docx")
        p.export(source)
        val imported = DocxProject(source)
        assertTrue(imported.buildXml(allowMissing = true).contains("BLK_BIBLIOGRAPHY"))
        imported.removeCitation(0, 1)
        assertFalse(imported.buildXml().contains("BLK_BIBLIOGRAPHY"))
        assertTrue(imported.undo())
        assertTrue(imported.buildXml(allowMissing = true).contains("BLK_BIBLIOGRAPHY"))
    }

    @Test fun enterMovesIntactGroupedCitationAndUndoRestoresItsBlock() {
        val p = project()
        val item = CitationItem("ABCD2345", "Paper", listOf(CitationAuthor("A", "Roy")), "2024")
        p.applyTextEdit(0, "One.Two.")
        val number = p.insertCitation(0, 8, 8, listOf(item, item.copy(key = "BOOK2345", date = "2023")))
        val before = p.blockText(0)
        val inside = p.citationPosition(0, number)!! + 1
        assertThrows(NotEditable::class.java) { p.applyWordEdit(0, WordEdit(WordTool.Break, inside, inside, "\n")) }
        p.applyWordEdit(0, WordEdit(WordTool.Break, 4, 4, "\n"))
        assertEquals("One.", p.blockText(0))
        assertEquals(before.drop(4), p.blockText(1))
        assertEquals(1, p.citations().single().block)
        assertEquals(2, p.presentKeys().size)
        assertNotNull(p.citationPosition(1, number))
        p.removeCitation(1, number)
        assertTrue(p.presentKeys().isEmpty())
        assertTrue(p.undo())
        assertTrue(p.undo())
        assertEquals(before, p.blockText(0))
        assertEquals(0, p.citations().single().block)
    }

    @Test fun documentYearLabelsMatchAfterReplayRemovalAndUndoWithoutChangingOldJournals() {
        val repo = DocumentRepository(temp.root)
        val doc = repo.newDocument("Labels.docx")
        val first = CitationItem("PAPER001", "Alpha", listOf(CitationAuthor("A", "Roy")), "2024")
        val second = first.copy(key = "PAPER002", title = "Beta")
        val original = "(Roy, 2024)"
        val ops = listOf(EditOperation(0, type = "citation", items = listOf(first)),
            EditOperation(0, type = "citation", position = original.length, items = listOf(second)))
        doc.store.save(doc.ready.session.copy(edits = ops))
        val legacy = repo.openDocument(doc.id)!!.ready.project
        assertEquals("$original $original", legacy.blockText(0))
        doc.store.save(doc.ready.session.copy(edits = ops.map { it.copy(documentApa = true) }))
        val p = repo.openDocument(doc.id)!!.ready.project
        val labels = "(Roy, 2024a) (Roy, 2024b)"
        assertEquals(labels, p.blockText(0))
        val out = File(temp.root, "context.docx")
        p.export(out)
        assertEquals(labels, DocxProject(out).blockText(0))
        p.removeCitation(0, p.citations().last().number)
        assertEquals(original, p.blockText(0))
        assertTrue(p.undo())
        assertEquals(labels, p.blockText(0))
        assertTrue(p.undo())
        assertEquals(original, p.blockText(0))
    }

    @Test fun yearLabelsRemainUniqueAfterZ() {
        val items = (0..52).map { i ->
            CitationItem("K$i", "Title " + i.toString().padStart(2, '0'), listOf(CitationAuthor("A", "Roy")), "2024")
        }
        val labels = CitationFormatting.suffixes(items)
        assertEquals(53, labels.values.toSet().size)
        assertEquals("z", labels["K25"])
        assertEquals("aa", labels["K26"])
        assertEquals("ba", labels["K52"])
    }

    @Test fun sameLabelAtTwoPositionsKeepsSeparateCursorAnchorsAfterSplit() {
        val p = project()
        val item = CitationItem("PAPER001", "Alpha", listOf(CitationAuthor("A", "Roy")), "2024")
        val earlier = p.insertCitation(0, 0, 0, listOf(item))
        val size = p.blockText(0).length
        val later = p.insertCitation(0, size, size, listOf(item))
        assertEquals(0, p.citationPosition(0, earlier))
        assertEquals(size + 1, p.citationPosition(0, later))
        p.applyWordEdit(0, WordEdit(WordTool.Break, size, size + 1, "\n"))
        assertEquals(0, p.citationPosition(0, earlier))
        assertEquals(0, p.citationPosition(1, later))
        assertEquals(p.blockText(0), p.blockText(1))
        assertNull(p.citationPosition(0, later))
        assertTrue(p.undo())
        assertEquals(size + 1, p.citationPosition(0, later))
    }

    @Test fun repairedDraftCanBeCommittedAfterReopeningTheJournal() {
        val repo = DocumentRepository(temp.root)
        val doc = repo.newDocument("Repair.docx")
        val item = CitationItem("ABCD2345", "Book", listOf(CitationAuthor("A", "Roy")), "2024")
        val op = EditOperation(0, type = "citation", items = listOf(item), documentApa = true)
        val label = "(Roy, 2024)"
        val typing = TextPatch(0, 0, "X", mapOf(WordTool.Bold to "1"))
        val edits = listOf(TextPatch(label.lastIndex, label.length, ""), typing,
            TextPatch(label.length, label.length, ")"))
        val draft = Draft(0, "X$label", edits)
        doc.store.save(doc.ready.session.copy(edits = listOf(op), draft = draft))
        val reopened = repo.openDocument(doc.id)!!.ready
        val saved = reopened.session.draft!!
        val fixed = correctedDraftPatches(reopened.project.paragraphMarkup(0), saved.text, saved.patches)!!
        assertEquals(listOf(typing), fixed)
        doc.store.save(reopened.session.copy(edits = listOf(op, EditOperation(0, saved.text, patches = fixed)), draft = null))
        val committed = repo.openDocument(doc.id)!!.ready.project
        assertEquals(saved.text, committed.blockText(0))
        assertEquals(setOf(item.key), committed.presentKeys())
        assertTrue(committed.undo())
        assertEquals(label, committed.blockText(0))
    }
}
