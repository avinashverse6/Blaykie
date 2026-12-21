package org.blaykie.nativeapp

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * In-place editing reuses the old full-screen editor's operations: one shared value
 * handler, the same Done/Undo sync, the same protections, and citation insertion at the
 * cursor through the sheet path added in 52ea0ab.
 */
class InPlaceEditTest {
    private val root = listOf(File("../.."), File("."), File("../../.."))
        .first { File(it, "native/app/build.gradle.kts").isFile }
    private fun source(path: String) = File(root, "native/app/src/$path").readText()

    @Test fun typingInPlaceProducesTheSameEditAsTheOldEditor() {
        for (variant in listOf("csl", "release")) {
            val source = source("$variant/java/org/blaykie/nativeapp/MainActivity.kt")
            // Both text fields feed one handler: normalization, selection bookkeeping and
            // draft persistence are literally the same code.
            val shared = source.substringAfter("fun applyEditorValue(next: TextFieldValue) {")
                .substringBefore("fun undoSession")
            assertTrue("$variant shared handler normalizes line breaks",
                shared.contains("""replace("\r\n", " ")"""))
            assertTrue("$variant shared handler queues the draft save off the typing path",
                shared.contains("draftSaver.submit(store to updated)"))
            assertTrue("$variant shared handler saves the selection",
                shared.contains("selectionStart = field.selection.start; selectionEnd = field.selection.end"))
            val editor = source.substringAfter("Screen.EDITOR -> Box(Modifier.fillMaxSize()) {")
                .substringBefore("Screen.BIBLIOGRAPHY ->")
            assertTrue("$variant the old editor feeds the shared handler",
                editor.contains("onValueChange = { applyEditorValue(it) }"))
            assertTrue("$variant the in-place field feeds the shared handler",
                source.contains("onEditorChange = { applyEditorValue(it) }"))
            // Finishing uses exactly the editor's Done operation, and only records an edit
            // when the text actually changed.
            val sync = source.substringAfter("fun syncEditor(keepDraft: Boolean): Boolean {")
                .substringBefore("fun finishEditor")
            assertTrue("$variant one edit only when the text changed",
                sync.contains("edits = if (changed) s.edits + EditOperation(draft.block, field.text,") &&
                    sync.contains("patches = draft.patches, documentApa = citationsChanged) else s.edits"))
            assertTrue("$variant draft follows refreshed citation labels",
                sync.contains("draft = if (keepDraft) Draft(draft.block, committed) else null"))
            assertTrue("$variant unchanged text leaves the project alone",
                sync.contains("val changed = p.applyTextEdit(draft.block, field.text, draft.patches)"))
            assertTrue("$variant the check finishes through Done", source.contains("onDone = { finishEditor() }"))
            assertTrue("$variant Back finishes through Done",
                source.contains("""EvidenceHook.event("edit finish=back"); finishEditor()"""))
            // Tapping another paragraph finishes the current one first, like Done.
            val start = source.substringAfter("fun startInPlaceEdit(block: Int, position: Int) {")
                .substringBefore("fun editInMobileView")
            assertTrue("$variant switching paragraphs finishes the current edit",
                start.contains("pending.block != block && !finishEditor()"))
        }
    }

    @Test fun undoFollowsTheOldEditorPath() {
        for (variant in listOf("csl", "release")) {
            val source = source("$variant/java/org/blaykie/nativeapp/MainActivity.kt")
            val bar = source.substringAfter("ParagraphEditBar(").substringBefore("PrintParagraphBar(")
            assertTrue("$variant bar Undo syncs then undoes the draft block",
                bar.contains("syncEditor(true)) undoSession(currentBlock)"))
            val editor = source.substringAfter("Screen.EDITOR -> Box(Modifier.fillMaxSize()) {")
                .substringBefore("Screen.BIBLIOGRAPHY ->")
            assertTrue("$variant old editor Undo unchanged",
                editor.contains("syncEditor(true)) undoSession(currentBlock)"))
        }
    }

    @Test fun eachDocumentRestoresItsLibraryBeforeRecordingState() {
        for (variant in listOf("csl", "release")) {
            val source = source("$variant/java/org/blaykie/nativeapp/MainActivity.kt")
            val activate = source.substringAfter("fun activate(").substringBefore("LaunchedEffect(Unit)")
            val restore = activate.indexOf("citationSearch.restoreLibrary(opened.state.citationLibraryGroupId)")
            assertTrue(restore >= 0 && restore < activate.indexOf("::recordDocumentState"))
            assertTrue(source.contains("citationSearch.open(block, position, citationSearch.lastLibraryGroupId)"))
            assertTrue(source.contains("writer.record(documents, id, value"))
        }
    }

    @Test fun navigationAndUndoWaitForTheJournal() {
        for (variant in listOf("csl", "release")) {
            val source = source("$variant/java/org/blaykie/nativeapp/MainActivity.kt")
            val leave = source.substringAfter("fun leaveDocument(").substringBefore("fun applyEditorValue")
            assertTrue(leave.contains("!finishEditor()"))
            assertTrue(leave.contains("if (writer.flush()) {"))
            assertTrue(leave.indexOf("navigate(target)") > leave.indexOf("writer.flush()"))
            for (target in listOf("HOME", "EXPORT", "BIBLIOGRAPHY")) {
                assertTrue(source.contains("leaveDocument(Screen.$target)"))
            }
            assertTrue(source.contains("writer.undo(store, current, draftBlock)"))
            assertTrue(source.contains("while (!writer.flush())"))
            assertTrue(source.substringAfter("val saveOnBackground by").substringBefore("val lifecycle")
                .contains("writer.background()"))
            val typing = source.substringAfter("fun applyEditorValue(").substringBefore("fun undoSession")
            assertFalse(typing.contains("recordDocumentState("))
        }
    }

    @Test fun protectedParagraphsKeepTheOldRefusals() {
        for (variant in listOf("csl", "release")) {
            val source = source("$variant/java/org/blaykie/nativeapp/MainActivity.kt")
            val start = source.substringAfter("fun startInPlaceEdit(block: Int, position: Int) {")
                .substringBefore("fun editInMobileView")
            assertTrue("$variant tables and non-paragraphs refused",
                start.contains("""p.blockKind(block) in setOf("table", "other")"""))
            assertTrue("$variant out-of-range blocks refused", start.contains("block !in 0 until p.blockCount"))
            val sync = source.substringAfter("fun syncEditor(keepDraft: Boolean): Boolean {")
                .substringBefore("fun applyEditorValue")
            assertFalse(sync.contains("persist(s.copy(draft = Draft(draft.block, original)))"))
            assertTrue("$variant protected content leaves the draft recoverable",
                sync.contains("catch (error: NotEditable)") &&
                    sync.contains("message = error.message?.take(100) ?: \"That edit touches protected content.\""))
        }
    }

    @Test fun citationInsertionStaysAtTheCursor() {
        for (variant in listOf("csl", "release")) {
            val source = source("$variant/java/org/blaykie/nativeapp/MainActivity.kt")
            val insert = source.substringAfter("fun insertCitationAction()").substringBefore("when (screen)")
            assertTrue("$variant insert keeps the editing draft", insert.contains("val nextDraft = if (continuing)"))
            assertTrue("$variant draft is cleared when not editing", insert.contains("else null"))
            assertTrue("$variant cursor lands after the inserted citation",
                insert.contains("val number = edit ?: p.citations().last().number") &&
                    insert.contains("p.citationPosition(") && insert.contains("found + citation.length"))
            assertFalse("$variant duplicate labels cannot steal the cursor", insert.contains("text.indexOf(citation"))
            assertTrue("$variant Cite opens the sheet through the 52ea0ab path",
                source.contains("citationAtParagraph(draft.block, position)"))
            // The sheet itself keeps one insert handler for both entries.
            val documentBranch = source.substringAfter("Screen.DOCUMENT, Screen.MOBILE_VIEW ->")
                .substringBefore("Screen.EDITOR ->")
            assertTrue("$variant one shared insert handler",
                documentBranch.contains("onInsert = { insertCitationAction() }"))
        }
    }

    @Test fun theFieldIsBorderlessAndTheBarsAreReachable() {
        val ui = source("main/java/org/blaykie/nativeapp/ParagraphEditorUi.kt")
        assertTrue(ui.contains("fun ParagraphEditBar"))
        assertTrue(ui.contains("fun PrintParagraphBar"))
        assertTrue("every bar action is at least 48dp",
            ui.substringAfter("fun ParagraphEditBar").contains("heightIn(min = 48.dp)"))
        val mobile = source("main/java/org/blaykie/nativeapp/render/MobileDocumentScreen.kt")
        val field = mobile.substringAfter("if (editing && editorText != null && onEditorChange != null) {")
            .substringAfter("BasicTextField(").substringBefore("} else {")
        assertTrue("the in-place field keeps the list label visible",
            field.contains("visualTransformation = listLabel"))
        assertTrue("the in-place field takes the paragraph's metrics",
            field.contains("textIndent = TextIndent(firstLine = first.sp, restLine = continuation.sp)"))
        assertFalse("no border or box around the in-place field",
            field.contains("border(") || field.contains("RoundedCornerShape"))
        assertTrue("the field grabs focus for the keyboard", field.contains("focusRequester(requester)"))
        // The sheet's Edit text entry is gone everywhere.
        assertFalse(source("main/java/org/blaykie/nativeapp/citation/CitationForm.kt").contains("Edit text"))
        assertFalse(source("csl/java/org/blaykie/nativeapp/citation/CitationSearchScreen.kt").contains("onEditText"))
    }
}
