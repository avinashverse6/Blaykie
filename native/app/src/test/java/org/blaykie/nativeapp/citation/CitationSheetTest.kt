package org.blaykie.nativeapp.citation

import java.io.File
import kotlinx.serialization.json.JsonObject
import org.blaykie.nativeapp.zotero.ZoteroItem
import org.blaykie.nativeapp.zotero.ZoteroGroup
import org.blaykie.nativeapp.zotero.ZoteroLibrary
import org.blaykie.nativeapp.docx.CitationOptions
import org.blaykie.nativeapp.docx.CitationItem
import org.blaykie.nativeapp.docx.CitationAuthor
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
    @Test fun hiddenSelectedReferencesOnlyListWhatTheResultsNoLongerShow() {
        val first = ZoteroItem("first", JsonObject(emptyMap()))
        val second = ZoteroItem("second", JsonObject(emptyMap()))
        val third = ZoteroItem("third", JsonObject(emptyMap()))
        val selected = listOf(first, second)
        assertEquals(selected, hiddenSelectedReferences(emptyList(), 20, selected))
        assertEquals(listOf(first), hiddenSelectedReferences(listOf(second), 20, selected))
        assertEquals(emptyList<ZoteroItem>(), hiddenSelectedReferences(listOf(first, second), 20, selected))
        // A selection can survive a new search: results outside the visible window still count as hidden.
        val many = (0 until 25).map { ZoteroItem("k$it", JsonObject(emptyMap())) }
        assertEquals(listOf(many[24]), hiddenSelectedReferences(many, 20, listOf(many[24])))
        assertEquals(emptyList<ZoteroItem>(), hiddenSelectedReferences(many, 25, listOf(many[24])))
        assertTrue(hiddenSelectedReferences(listOf(third), 20, emptyList()).isEmpty())
    }
    @Test fun selectedRowLabelListsUpToThreeSurnamesThenEtAl() {
        fun item(authors: List<CitationAuthor>, date: String = "2020", title: String = "Title") =
            CitationItem("k", title, authors, date)
        assertEquals("Tagade 2020", selectedReferenceLabel(item(listOf(CitationAuthor("A", "Tagade")))))
        assertEquals("Tagade, Thorat 2020",
            selectedReferenceLabel(item(listOf(CitationAuthor("A", "Tagade"), CitationAuthor("B", "Thorat")))))
        assertEquals("Nienkerke, Thorat, Patel 2023",
            selectedReferenceLabel(item(listOf(CitationAuthor("A", "Nienkerke"), CitationAuthor("B", "Thorat"), CitationAuthor("C", "Patel")), date = "2023")))
        assertEquals("Nienkerke et al. 2023",
            selectedReferenceLabel(item(listOf(CitationAuthor("A", "Nienkerke"), CitationAuthor("B", "Thorat"), CitationAuthor("C", "Patel"), CitationAuthor("D", "Okoye")), date = "2023")))
        assertEquals("Title 2020", selectedReferenceLabel(item(emptyList())))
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

    @Test fun sheetShowsNoContextCardOrChipsAndKeepsHiddenSelectionsVisible() {
        val root = listOf(File("../.."), File("."), File("../../.."))
            .first { File(it, "native/app/build.gradle.kts").isFile }
        val source = File(root, "native/app/src/main/java/org/blaykie/nativeapp/citation/CitationForm.kt").readText()
        val content = source.substringAfter("LazyColumn(Modifier.weight(1f)").substringBefore("CitationActions(editing")
        // The "Goes here" context card and the selected-reference chips are gone.
        assertFalse(content.contains("Goes here"))
        assertFalse(content.contains("CitationContext("))
        assertFalse(source.contains("InputChip"))
        assertFalse(source.contains("showSelectedReferenceChips"))
        // The compact Selected (N) block lists selections the visible results no longer show.
        assertTrue(content.contains("Text(\"Selected (\${hidden.size})\""))
        assertTrue(content.contains("hiddenSelectedReferences(state.results, state.shown, state.selectedReferences)"))
        assertTrue(content.contains("controller.removeReference(result.key)"))
        // Exactly one preview box; the insertion point stays internal (never rendered as an excerpt).
        assertEquals(1, source.split("Text(\"Preview\"").size - 1)
        assertFalse(source.contains("Insertion point"))
        assertTrue(File(root, "native/app/src/main/java/org/blaykie/nativeapp/citation/CitationSearch.kt")
            .readText().contains("fun insertionPoint"))
    }

}
