package org.blaykie.nativeapp.citation

import java.io.File
import kotlinx.serialization.json.JsonObject
import org.blaykie.nativeapp.zotero.ZoteroItem
import org.blaykie.nativeapp.zotero.ZoteroGroup
import org.blaykie.nativeapp.zotero.ZoteroLibrary
import org.blaykie.nativeapp.docx.CitationOptions
import org.blaykie.nativeapp.docx.CitationItem
import org.blaykie.nativeapp.docx.LocatorLabel
import org.junit.Assert.*
import org.junit.Test

class CitationSheetTest {
    @Test fun queryIsTrimmedOnlyForRequest() {
        val typed = "  Thorat  "
        val state = SearchState(query = typed)
        assertEquals("Thorat", searchQueryForRequest(state.query))
        assertEquals(typed, state.query)
        assertEquals("Thorat", searchQueryForRequest("Thorat "))
        assertEquals("", searchQueryForRequest("   "))
    }
    @Test fun locatorChipsUseTheRightEnumValues() {
        assertEquals(listOf(LocatorLabel.Page, LocatorLabel.Chapter, LocatorLabel.Paragraph, LocatorLabel.Section), citationLocatorLabels)
        assertEquals(listOf("Page", "Chapter", "Paragraph", "Section"), citationLocatorLabels.map { it.title })
        assertEquals(listOf("p.", "chap.", "para.", "sec."), citationLocatorLabels.map { it.abbreviation })
    }
    @Test fun footerLabelAndEnabledRules() {
        assertEquals("Insert citation", citationSubmitLabel(false))
        assertEquals("Save", citationSubmitLabel(true))
        assertFalse(citationSubmitEnabled(0, false, false, false))
        assertTrue(citationSubmitEnabled(1, false, false, false))
        assertFalse(citationSubmitEnabled(2, true, false, false))
        assertFalse(citationSubmitEnabled(1, false, true, false))
        assertFalse(citationSubmitEnabled(1, false, false, true))
    }
    @Test fun chipsOnlyForMultipleReferences() {
        assertFalse(showSelectedReferences(0))
        assertFalse(showSelectedReferences(1))
        assertTrue(showSelectedReferences(2))
        assertTrue(showSelectedReferences(3))
    }
    @Test fun selectedChipsRemainVisibleForOneTwoOrThreeReferences() {
        assertFalse(showSelectedReferenceChips(0))
        for (count in 1..3) assertTrue(showSelectedReferenceChips(count))
    }
    @Test fun indicTitlesRemainWhole() {
        assertEquals(3, citationTitleMaxLines("A long English title"))
        assertEquals(Int.MAX_VALUE, citationTitleMaxLines("हिन्दी में एक शीर्षक"))
        assertEquals(Int.MAX_VALUE, citationTitleMaxLines("ગુજરાતી શીર્ષક"))
    }
    @Test fun previewMatchesInsertionTrimming() {
        val item = CitationItem("x", "Title", emptyList(), "2020")
        val state = SearchState(editNumber = 1, existingItems = listOf(item), prefix = "  ", page = "  ")
        assertEquals(state.copy(prefix = "", page = "").preview(), state.preview())
    }
    @Test fun onlyExplicitOverlayActionsDismiss() {
        for (action in listOf(CitationOverlayAction.CANCEL, CitationOverlayAction.CLOSE, CitationOverlayAction.BACK,
            CitationOverlayAction.SCRIM, CitationOverlayAction.DRAG, CitationOverlayAction.SAVE)) assertTrue(citationActionDismisses(action))
        for (action in listOf(CitationOverlayAction.SEARCH, CitationOverlayAction.TYPE, CitationOverlayAction.FOCUS)) assertFalse(citationActionDismisses(action))
    }

    @Test fun styleSegmentsMapToExistingValues() {
        assertEquals(listOf("parenthetical" to "In brackets", "narrative" to "In your sentence"), citationStyleSegments)
    }
    @Test fun searchAndQueryPreserveSelectionAndOptions() {
        val first = ZoteroItem("first", JsonObject(emptyMap()))
        val second = ZoteroItem("second", JsonObject(emptyMap()))
        val options = CitationOptions(suffix = "after", label = LocatorLabel.Chapter, omitAuthor = true)
        val original = SearchState(results = listOf(first, second), style = "narrative", page = "4", prefix = "see", options = options)
            .toggleReference(second).toggleReference(first)
        val searching = original.copy(query = "different").startSearch()
        val completed = searching.copy(loading = false, results = listOf(second))
        assertEquals(listOf("first", "second"), completed.selectedItems().map { it.key })
        assertEquals("different", completed.query)
        assertEquals("narrative", completed.style)
        assertEquals("4", completed.page)
        assertEquals("see", completed.prefix)
        assertEquals(options, completed.options)
        assertEquals(listOf("first"), completed.toggleReference(second).selectedReferences.map { it.key })
    }
    @Test fun switchingLibraryClearsSelectionButNotOptions() {
        val first = ZoteroItem("first", JsonObject(emptyMap()))
        val state = SearchState(results = listOf(first), selectedReferences = listOf(first), page = "2", prefix = "see")
        assertEquals(state, state.withLibrary(ZoteroLibrary.Personal))
        val switched = state.withLibrary(ZoteroLibrary.Group(ZoteroGroup(12, "Group")))
        assertTrue(switched.selectedReferences.isEmpty())
        assertTrue(switched.results.isEmpty())
        assertEquals("Selection cleared. Items in one citation must come from one library.", switched.message)
        assertEquals("2", switched.page)
        assertEquals("see", switched.prefix)
    }
    @Test fun previewIsLastItemInScrollingContentBeforeStickyActions() {
        val root = listOf(File("../.."), File("."), File("../../.."))
            .first { File(it, "native/app/build.gradle.kts").isFile }
        val source = File(root, "native/app/src/main/java/org/blaykie/nativeapp/citation/CitationForm.kt").readText()
        val content = source.substringAfter("LazyColumn(Modifier.weight(1f)").substringBefore("CitationActions(editing")
        assertTrue(content.indexOf("CitationOptionFields(state, controller, cslSelected = cslNote != null)") < content.indexOf("item { CitationPreview("))
        assertTrue(content.contains("if (selected.isNotEmpty()) item { CitationPreview("))
        assertFalse(content.contains("previewMaxHeight"))
    }

}
