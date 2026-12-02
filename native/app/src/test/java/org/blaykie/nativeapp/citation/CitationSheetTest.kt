package org.blaykie.nativeapp.citation

import kotlinx.serialization.json.JsonObject
import org.blaykie.nativeapp.zotero.ZoteroItem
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
    @Test fun searchTransitionsKeepSheetSelectionOptionsAndDocumentTarget() {
        val first = ZoteroItem("first", JsonObject(emptyMap()))
        val second = ZoteroItem("second", JsonObject(emptyMap()))
        val new = ZoteroItem("new", JsonObject(emptyMap()))
        val initial = SearchState(open = true, block = 17, position = 4, query = "new",
            results = listOf(first, second), selected = setOf(1), page = "12", prefix = "see",
            options = CitationOptions(suffix = "note", omitAuthor = true))
        val loading = initial.beginSearch()
        assertTrue(loading.open)
        assertEquals(initial.results, loading.results)
        assertEquals(initial.selected, loading.selected)
        val updated = loading.withSearchResults(listOf(new, second, new))
        assertTrue(updated.open)
        assertFalse(updated.loading)
        assertEquals(listOf(second, new), updated.results)
        assertEquals(listOf("second"), updated.selectedItems().map { it.key })
        assertEquals(initial.options, updated.options)
        assertEquals(initial.page, updated.page)
        assertEquals(initial.prefix, updated.prefix)
        assertEquals(initial.block, updated.block)
        assertEquals(initial.position, updated.position)
    }

}
