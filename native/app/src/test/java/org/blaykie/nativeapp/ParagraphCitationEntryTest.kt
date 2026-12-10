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
 * Both entry paths into the citation sheet: a tap on a paragraph in Mobile/Print opens the
 * sheet directly at the tapped character, and the editor's Insert citation button keeps
 * opening it exactly as before. The word snapping itself is pure and unit-tested here.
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
        assertEquals(12, paragraphTapPosition("1.\u00a0\u00a0Introduction section", 4, 6))
        assertEquals(12, paragraphEndPosition("1.\u00a0\u00a0Introduction", 4))
        assertEquals(5, paragraphTapPosition("Plain body", 0, 5))
        assertEquals(10, paragraphTapPosition("Plain body", 0, 7))
    }

    @Test fun bothVariantsOpenTheSheetFromATapAndFromTheEditor() {
        for (variant in listOf("csl", "release")) {
            val source = source("$variant/java/org/blaykie/nativeapp/MainActivity.kt")
            // Document path: taps route to citationAtParagraph, which opens the sheet over
            // the document, and the document branch renders its own sheet instance.
            assertTrue("$variant routes taps to the sheet",
                source.contains("onParagraph = ::citationAtParagraph"))
            val openAt = source.substringAfter("fun citationAtParagraph")
            assertTrue("$variant tap handler opens the sheet",
                openAt.substringBefore("fun editTextFromSheet").contains("citationSearch.open(block, position,"))
            val documentBranch = source.substringAfter("Screen.DOCUMENT, Screen.MOBILE_VIEW ->")
                .substringBefore("Screen.EDITOR ->")
            assertTrue("$variant renders the sheet over the document",
                documentBranch.contains("if (searchState.open)") && documentBranch.contains("CitationSearchScreen("))
            assertTrue("$variant document sheet inserts through the shared handler",
                documentBranch.contains("onInsert = { insertCitationAction() }"))
            // Editor path: Insert citation still opens the sheet, and Edit text in the sheet
            // header returns to the existing paragraph editor.
            val editor = source.substringAfter("Screen.EDITOR -> Box(Modifier.fillMaxSize()) {")
                .substringBefore("Screen.BIBLIOGRAPHY ->")
            assertTrue("$variant editor keeps Insert citation opening the sheet",
                editor.contains("citationSearch.open(draft.block, position,"))
            assertTrue("$variant editor sheet shares the insert handler",
                editor.contains("onInsert = { insertCitationAction() }"))
            assertTrue("$variant Edit text returns to the editor",
                source.contains("fun editTextFromSheet()") && source.contains("editParagraph(block)"))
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
        assertTrue("sheet header offers Edit text", sheet.contains("\"Edit text\""))
        assertFalse("the paragraph editor still owns Insert citation",
            sheet.contains("Insert citation") && sheet.contains("ParagraphEditorActions"))
    }
}
