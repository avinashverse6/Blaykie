package org.blaykie.nativeapp.document

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import org.blaykie.nativeapp.docx.BibliographyOptions
import org.blaykie.nativeapp.OptionalSelectionState
import org.blaykie.nativeapp.citation.style.reconcileAvailableSelections
import org.blaykie.nativeapp.citation.style.sessionStyle
import org.blaykie.nativeapp.citation.style.withSessionSelection
import org.blaykie.nativeapp.csl.StyleChoice
import org.blaykie.nativeapp.export.ExportCslStyle
import org.blaykie.nativeapp.export.optionalExportSelection
import org.blaykie.nativeapp.export.prepareCslExport
import org.blaykie.nativeapp.citation.processor.BuiltInApaProcessor
import org.blaykie.nativeapp.session.Session
import org.blaykie.nativeapp.session.SessionRead
import kotlinx.coroutines.runBlocking
import org.blaykie.nativeapp.docx.CitationAuthor
import org.blaykie.nativeapp.docx.CitationItem
import org.blaykie.nativeapp.session.UndoResult
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.blaykie.nativeapp.session.EditOperation
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DocumentSessionsTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun homeCountsBothCitationsWhenTheirRawKeysCollide() {
        val repo = DocumentRepository(temp.newFolder())
        val doc = repo.newDocument("Paper.docx")
        val first = CitationItem("SAME1234", "First", emptyList(), "2020")
        val edits = listOf("user", "group:555").map { library ->
            EditOperation(0, type = "citation", items = listOf(first.copy(title = library)),
                itemLibraries = listOf(library))
        }
        val session = doc.ready.session.copy(edits = edits)
        doc.store.save(session)
        val active = repo.openDocument(doc.id)!!.ready.project.citations()
        repo.recordSession(doc.id, session, null, null, DocumentPosition(), activeCitations = active)
        val indexed = repo.load(doc.id)!!.state.citations
        assertEquals(listOf("SAME1234", "SAME1234"), indexed.flatMap { it.zoteroItemIds })
    }

    @Test fun separatelyImportedDocumentsResumeTheirOwnEditsAfterRename() {
        val filesDir = temp.newFolder()
        val repository = DocumentRepository(filesDir)
        val one = docx("First text").use { repository.importDocument("content://documents/first", "One.docx", it) }
        val two = docx("Second text").use { repository.importDocument("content://documents/second", "Two.docx", it) }
        one.store.save(one.ready.session.copy(edits = listOf(EditOperation(0, "First edited"))))
        two.store.save(two.ready.session.copy(edits = listOf(EditOperation(0, "Second edited"))))
        val state = checkNotNull(repository.load(one.id)).state
        repository.saveState(one.id, state.copy(displayName = "Renamed.docx"))

        val restarted = DocumentRepository(filesDir)
        assertEquals(setOf("Renamed.docx", "Two.docx"), restarted.list().map { it.state.displayName }.toSet())
        val reopenedOne = checkNotNull(restarted.openDocument(one.id)).ready
        val reopenedTwo = checkNotNull(restarted.openDocument(two.id)).ready
        assertEquals("Renamed.docx", reopenedOne.session.fileName)
        assertEquals("First edited", reopenedOne.project.blockText(0))
        assertEquals("Second edited", reopenedTwo.project.blockText(0))
        assertNotEquals(reopenedOne.session.sourceName, reopenedTwo.session.sourceName)
    }

    @Test fun reopensBibliographyPositionCitationChoiceAndUndoHistory() {
        val filesDir = temp.newFolder()
        val repository = DocumentRepository(filesDir)
        val a = docx("First text", "Second text").use { repository.importDocument("content://docs/a", "A.docx", it) }
        val b = docx("Another text").use { repository.importDocument("content://docs/b", "B.docx", it) }
        val options = BibliographyOptions(enabled = false, heading = "Bibliography")
        val operations = listOf("ABCD1234", "EFGH5678").mapIndexed { index, key ->
            EditOperation(block = index, type = "citation", position = 0, items = listOf(CitationItem(
                key = key, title = "Sample $index", authors = listOf(CitationAuthor("Ada", "Lovelace")), date = "2020",
            )))
        }
        val edited = a.ready.session.copy(edits = operations, bibliography = options)
        a.store.save(edited)
        repository.recordSession(a.id, edited, "chicago-author-date", "fr-FR", DocumentPosition(1, 12), languageExplicit = true)

        val restarted = DocumentRepository(filesDir)
        val reopened = checkNotNull(restarted.openDocument(a.id))
        assertEquals(options, reopened.ready.session.bibliography)
        assertEquals(options, reopened.state.bibliography)
        assertEquals(DocumentPosition(1, 12), reopened.state.position)
        assertEquals("chicago-author-date", reopened.state.citationStyle)
        assertEquals("fr-FR", reopened.state.citationLanguage)
        assertTrue(reopened.state.citationLanguageExplicit)
        assertEquals(listOf(InsertedCitation(0, 0, listOf("ABCD1234")), InsertedCitation(1, 0, listOf("EFGH5678"))), reopened.state.citations)
        assertEquals(2, reopened.ready.project.citations().size)
        val undone = reopened.store.undo(reopened.ready.session) as UndoResult.Success
        restarted.recordSession(a.id, undone.session, "chicago-author-date", "fr-FR", DocumentPosition(1, 12), languageExplicit = true)
        val afterUndo = checkNotNull(restarted.openDocument(a.id))
        assertEquals(1, afterUndo.ready.project.citations().size)
        assertEquals(1, afterUndo.state.citations.size)
        val other = checkNotNull(restarted.openDocument(b.id))
        assertEquals(b.state, other.state)
        assertEquals(BibliographyOptions(), other.ready.session.bibliography)
        assertTrue(other.ready.project.citations().isEmpty())
    }

    @Test fun staleIndexNeverRollsBackAnExplicitJournalChoice() {
        val root = temp.newFolder()
        val repo = DocumentRepository(root)
        val doc = docx("Paper").use { repo.importDocument("content://docs/a", "A.docx", it) }
        val options = BibliographyOptions(enabled = false, heading = "Bibliography")
        // Simulate a successful journal flush with a lost secondary index write.
        doc.store.save(doc.ready.session.copy(bibliography = options))
        repeat(2) {
            val restored = checkNotNull(DocumentRepository(root).openDocument(doc.id))
            assertEquals(options, restored.ready.session.bibliography)
            assertEquals(options, restored.state.bibliography)
        }
        // Resetting to defaults must also survive an older non-default index.
        repo.saveState(doc.id, doc.state.copy(bibliography = options))
        doc.store.save(doc.ready.session)
        assertEquals(BibliographyOptions(), repo.openDocument(doc.id)!!.ready.session.bibliography)
    }

    @Test fun oldIndexOnlyBibliographyMigratesOnce() {
        val repo = DocumentRepository(temp.newFolder())
        val doc = docx("Body").use { repo.importDocument("content://docs/old", "Old.docx", it) }
        val old = BibliographyOptions(enabled = false)
        repo.saveState(doc.id, doc.state.copy(bibliography = old))
        val journal = File(repo.load(doc.id)!!.workingDocx.parentFile, "session.json")
        journal.writeText("""{"uri":"content://docs/old","fileName":"Old.docx","sourceName":"${doc.ready.session.sourceName}","version":2}""")
        assertEquals(old, repo.openDocument(doc.id)!!.ready.session.bibliography)
        repo.saveState(doc.id, doc.state)
        assertEquals(old, repo.openDocument(doc.id)!!.ready.session.bibliography)
    }

    @Test fun olderStateWithoutResumeFieldsUsesDefaults() {
        val repository = DocumentRepository(temp.newFolder())
        val document = docx("First text").use { repository.importDocument("content://docs/old", "Old.docx", it) }
        val stored = checkNotNull(repository.load(document.id))
        File(stored.workingDocx.parentFile, "state.json").writeText(
            """{"displayName":"Old.docx","createdAtMillis":1,"lastEditedAtMillis":1}""",
        )
        val restored = checkNotNull(repository.openDocument(document.id))
        assertEquals(BibliographyOptions(), restored.ready.session.bibliography)
        assertEquals(DocumentPosition(), restored.state.position)
        assertEquals("apa", restored.state.citationStyle)
        assertEquals("en-US", restored.state.citationLanguage)
        assertFalse(restored.state.citationLanguageExplicit)
        assertTrue(restored.state.citations.isEmpty())
        assertEquals(0L, restored.state.citationLibraryGroupId)
        assertEquals(1, restored.state.schemaVersion)
    }

    @Test fun deleteRemovesWorkingFolderAndResumeStateWithoutTouchingOriginal() {
        val filesDir = temp.newFolder()
        val source = temp.newFile("original.docx")
        source.writeBytes(docx("Original text").readBytes())
        val original = source.readBytes()
        val repository = DocumentRepository(filesDir)
        val document = source.inputStream().use { repository.importDocument("content://docs/original", source.name, it) }
        val stored = checkNotNull(repository.load(document.id))
        val folder = checkNotNull(stored.workingDocx.parentFile)
        assertTrue(File(folder, "state.json").isFile)
        assertTrue(File(folder, "session.json").isFile)
        assertTrue(repository.delete(document.id))
        assertFalse(folder.exists())
        val restarted = DocumentRepository(filesDir)
        assertTrue(restarted.list().isEmpty())
        assertFalse(restarted.delete(document.id))
        assertArrayEquals(original, source.readBytes())
    }

    private val asa = "http://www.zotero.org/styles/american-sociological-association"
    private val inventory = listOf(StyleChoice(null, "APA"), StyleChoice(asa, "ASA"))

    private fun settingsSelection(journal: Session, documentStyle: String?, settingsStyle: String?, imports: Boolean): Session {
        val selected = sessionStyle(settingsStyle, documentStyle, inventory)
        return reconcileAvailableSelections(OptionalSelectionState(selected, null, true), journal,
            imports, true, inventory, emptyList())
    }

    @Test fun openingSavingAndExportingWithSettingsStyleDoesNotChangeExistingApaRecord() = runBlocking {
        for (imports in listOf(false, true)) {
            val original = temp.newFile("original-$imports.docx").apply { writeBytes(docx("First text").readBytes()) }
            val sourceBytes = original.readBytes()
            val repository = DocumentRepository(temp.newFolder(), now = { 123L })
            val imported = original.inputStream().use { repository.importDocument("content://docs/existing", original.name, it) }
            val folder = checkNotNull(repository.load(imported.id)).workingDocx.parentFile!!
            val stateFile = File(folder, "state.json")
            val journalFile = File(folder, "session.json")
            val beforeState = stateFile.readBytes()
            val beforeJournal = journalFile.readBytes()
            val opened = checkNotNull(repository.openDocument(imported.id))
            val selection = settingsSelection(opened.ready.session, null, asa, imports)
            val effective = withSessionSelection(opened.ready.session, selection)
            assertEquals(asa, effective.debugCitationStyleId)
            assertNull(opened.ready.session.debugCitationStyleId)
            // Normal session save and record, but never save the effective overlay.
            opened.store.save(opened.ready.session)
            repository.recordSession(opened.id, opened.ready.session, opened.state.citationStyle,
                opened.state.citationLanguage, opened.state.position, opened.state.citationLanguageExplicit,
                opened.ready.project.citations(), opened.state.view, opened.state.lightPrintPage, opened.state.citationLibraryGroupId)
            val exportSelection = optionalExportSelection(true, effective) { ExportCslStyle("ASA", BuiltInApaProcessor) }
            assertNotNull(exportSelection)
            val output = File(temp.root, "export-$imports.docx")
            prepareCslExport(opened.ready.project, output, "match", false, ExportCslStyle("ASA", BuiltInApaProcessor))
            assertTrue(opened.store.recordExport(opened.ready.session))
            assertArrayEquals(beforeState, stateFile.readBytes())
            assertArrayEquals(beforeJournal, journalFile.readBytes())
            assertArrayEquals(sourceBytes, original.readBytes())
            assertArrayEquals(sourceBytes, checkNotNull(repository.load(opened.id)).workingDocx.readBytes())
        }
    }

    @Test fun insertUndoAndInsertAgainKeepSettingsTransientAndHistoryCorrect() {
        for (imports in listOf(false, true)) {
            val repository = DocumentRepository(temp.newFolder(), now = { 123L })
            val opened = docx("First text").use { repository.importDocument("content://docs/new", "New.docx", it) }
            val originalBytes = checkNotNull(repository.load(opened.id)).workingDocx.readBytes()
            val initialRecord = checkNotNull(repository.load(opened.id)).state
            val item = CitationItem("ABCD1234", "Sample title", listOf(CitationAuthor("Ada", "Lovelace")), "2020")
            val selection = settingsSelection(opened.ready.session, null, asa, imports)
            var journal = opened.ready.session
            var project = opened.ready.project
            val base = project.blockText(0)
            val preview = "(Lovelace 2020)"
            fun checkStored(expectedEdits: Int, expectedText: String, expectedCitations: Int) {
                val replay = opened.store.read() as SessionRead.Ready
                assertEquals(expectedEdits, replay.session.edits.size)
                assertEquals(journal.edits, replay.session.edits)
                assertEquals(expectedText, project.blockText(0))
                assertEquals(expectedText, replay.project.blockText(0))
                val citations = if (expectedCitations == 0) emptyList() else listOf(InsertedCitation(0, base.length, listOf("ABCD1234")))
                assertEquals(initialRecord.copy(citations = citations), checkNotNull(repository.load(opened.id)).state)
                assertNull(replay.session.debugCitationStyleId)
                assertEquals(asa, withSessionSelection(replay.session, selection).debugCitationStyleId)
                assertArrayEquals(originalBytes, checkNotNull(repository.load(opened.id)).workingDocx.readBytes())
            }
            fun insert() {
                val position = project.blockText(0).length
                project.insertCitation(0, position, position, listOf(item), previewText = preview)
                journal = journal.copy(edits = journal.edits + EditOperation(0, type = "citation", position = position,
                    items = listOf(item), previewText = preview))
                opened.store.save(journal)
                repository.recordSession(opened.id, journal, "apa", "en-US", DocumentPosition(), activeCitations = project.citations())
            }
            checkStored(0, base, 0)
            insert()
            checkStored(1, base + " " + preview, 1)
            val undone = opened.store.undo(journal) as UndoResult.Success
            journal = undone.session; project = undone.project
            repository.recordSession(opened.id, journal, "apa", "en-US", DocumentPosition(), activeCitations = project.citations())
            checkStored(0, base, 0)
            insert()
            checkStored(1, base + " " + preview, 1)
        }
    }

    private fun docx(vararg text: String): ByteArrayInputStream {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            zip.putNextEntry(ZipEntry("word/document.xml"))
            val paragraphs = text.joinToString("") { "<w:p><w:r><w:t>$it</w:t></w:r></w:p>" }
            zip.write("""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>$paragraphs</w:body></w:document>""".toByteArray())
            zip.closeEntry()
        }
        return ByteArrayInputStream(bytes.toByteArray())
    }
}
