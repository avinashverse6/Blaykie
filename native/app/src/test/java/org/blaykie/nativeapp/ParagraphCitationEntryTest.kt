package org.blaykie.nativeapp

import java.io.File
import org.blaykie.nativeapp.render.paragraphEndPosition
import org.blaykie.nativeapp.render.paragraphTapPosition
import org.blaykie.nativeapp.render.snapToWordEnd
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Entry into the citation sheet after in-place editing replaced the full-screen editor:
 * a Mobile tap starts in-place editing whose Cite button opens the sheet at the cursor
 * through citationAtParagraph, Print taps raise a bar that opens it at the paragraph end,
 * and the old editor keeps its Insert citation path as intact but unreachable code.
 */
class ParagraphCitationEntryTest {
    private val root = listOf(File("../.."), File("."), File("../../.."))
        .first { File(it, "native/app/build.gradle.kts").isFile }
    private fun source(path: String) = File(root, "native/app/src/$path").readText()

    @Test fun wordSnapLandsOnTheNearestWordEnd() {
        assertEquals(7, snapToWordEnd("foo bar", 5))   // mid-word moves to that word's end
        assertEquals(3, snapToWordEnd("foo bar", 1))   // inside the first word: its end
        assertEquals(3, snapToWordEnd("foo bar", 3))   // already at a boundary: unchanged
        assertEquals(7, snapToWordEnd("foo bar", 4))   // word start: that word's end
        assertEquals(7, snapToWordEnd("foo bar", 7))   // paragraph end stays
        assertEquals(0, snapToWordEnd("", 4))          // empty paragraph
        assertEquals(3, snapToWordEnd("foo  bar", 3))  // on whitespace: stays at the word end
        assertEquals(10, snapToWordEnd("Plain body", 7))
    }

    @Test fun tapPositionStripsTheListLabelPrefix() {
        // Rendered list paragraphs start with "1." plus two non-breaking spaces; the block's
        // own text begins right after them.
        assertEquals(2, paragraphTapPosition("1.  Introduction section", 4, 6))
        assertEquals(12, paragraphEndPosition("1.  Introduction", 4))
        assertEquals(5, paragraphTapPosition("Plain body", 0, 5))
        assertEquals(7, paragraphTapPosition("Plain body", 0, 7))
        assertEquals(1, paragraphTapPosition("a😀b", 0, 2))
        assertEquals(0, paragraphTapPosition("1.  text", 4, 1))
    }

    @Test fun bothVariantsRouteTapsAndTheBarIntoTheSharedSheetPath() {
        for (variant in listOf("csl", "release")) {
            val source = source("$variant/java/org/blaykie/nativeapp/MainActivity.kt")
            // Tap routing: a Mobile tap starts in-place editing, a Print tap raises the bar.
            val routing = source.substringAfter("onParagraph = { block, position ->")
                .substringBefore("onCitation = { block, number ->")
            assertTrue("$variant mobile taps start in-place editing",
                routing.contains("startInPlaceEdit(block, position)"))
            assertTrue("$variant print taps raise the paragraph bar",
                routing.contains("printBarBlock = block"))
            // The bar's Cite reuses the sheet path added in 52ea0ab, at the cursor.
            val cite = source.substringAfter("ParagraphEditBar(").substringBefore("PrintParagraphBar(")
            val action = cite.substringAfter("onCite = {").substringBefore("onUndo = {")
            val synced = action.substringAfter("draft != null && syncEditor(true)", "")
            assertTrue("$variant Cite syncs then opens the sheet at the cursor",
                action.contains("insertionPoint(field.selection.start") &&
                    synced.contains("if (selected == null) citationAtParagraph(draft.block, position)"))
            assertTrue("$variant Cite uses the last selected paragraph only after activating it",
                synced.contains("selected.endOffset") &&
                    synced.substringAfter("startInPlaceEdit(selected.last, end)", "")
                        .contains("if (session?.draft?.block == selected.last) citationAtParagraph(selected.last, end)"))
            val printBar = source.substringAfter("PrintParagraphBar(")
            assertTrue("$variant print Cite opens at the paragraph end",
                printBar.contains("citationAtParagraph(block, project?.blockText(block)?.length ?: 0)"))
            assertTrue("$variant Edit in Mobile view switches and edits",
                printBar.contains("editInMobileView(block)") && source.contains("fun editInMobileView(block: Int)"))
            // The document branch renders the sheet through the shared insert handler.
            val documentBranch = source.substringAfter("Screen.DOCUMENT, Screen.MOBILE_VIEW ->")
                .substringBefore("Screen.EDITOR ->")
            assertTrue("$variant renders the sheet over the document",
                documentBranch.contains("if (searchState.open)") && documentBranch.contains("CitationSearchScreen("))
            assertTrue("$variant document sheet inserts through the shared handler",
                documentBranch.contains("onInsert = { insertCitationAction() }"))
            // The sheet's Edit text entry is gone and nothing re-enters the old editor.
            assertFalse("$variant sheet entry to the editor removed", source.contains("editTextFromSheet"))
            val callers = source.replace("fun editParagraph(block: Int)", "")
            assertFalse("$variant editParagraph has no UI callers", callers.contains("editParagraph(block)"))
            // Old editor: intact code with the same Insert citation path, now unreachable.
            val editor = source.substringAfter("Screen.EDITOR -> Box(Modifier.fillMaxSize()) {")
                .substringBefore("Screen.BIBLIOGRAPHY ->")
            assertTrue("$variant editor keeps Insert citation opening the sheet",
                editor.contains("citationSearch.open(draft.block, position,"))
            assertTrue("$variant editor sheet shares the insert handler",
                editor.contains("onInsert = { insertCitationAction() }"))
        }
    }

    @Test fun tapMachineryLivesInBothViews() {
        val mobile = source("main/java/org/blaykie/nativeapp/render/MobileDocumentScreen.kt")
        assertTrue(mobile.contains("onParagraph: (Int, Int) -> Unit"))
        assertTrue(mobile.contains("detectTapGestures"))
        assertTrue(mobile.contains("paragraphTapPosition(text, listPrefix, raw)"))
        assertTrue(mobile.contains("paragraphEndPosition(text, listPrefix)"))
        val print = source("main/java/org/blaykie/nativeapp/render/PrintParagraphFragment.kt")
        assertTrue(print.contains("paragraphTapPosition(source, listPrefix, offset)"))
        assertTrue(print.contains("onParagraph: ((Int) -> Unit)?"))
        val sheet = source("main/java/org/blaykie/nativeapp/citation/CitationForm.kt")
        assertFalse("sheet header no longer offers Edit text", sheet.contains("\"Edit text\""))
        assertFalse("the paragraph editor still owns Insert citation",
            sheet.contains("Insert citation") && sheet.contains("ParagraphEditorActions"))
    }
}
