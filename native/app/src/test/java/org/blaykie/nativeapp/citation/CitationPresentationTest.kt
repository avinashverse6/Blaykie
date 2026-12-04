package org.blaykie.nativeapp.citation

import org.blaykie.nativeapp.docx.CitationAuthor
import org.blaykie.nativeapp.docx.CitationItem
import org.blaykie.nativeapp.docx.CitationOptions
import org.blaykie.nativeapp.docx.LocatorLabel
import org.junit.Assert.assertEquals
import org.junit.Test

class CitationPresentationTest {
    private val item = CitationItem("item", "Article", listOf(CitationAuthor(last = "Thorat")), "2020")
    private val selected = SearchState(editNumber = 1, existingItems = listOf(item))

    @Test fun optionsSummaryReflectsValuesInOrder() {
        assertEquals("Optional", citationOptionsSummary(SearchState()))
        assertEquals("p. 117", citationOptionsSummary(SearchState(page = " 117 ")))
        assertEquals("p. 117 · see · Omit author", citationOptionsSummary(SearchState(page = "117", prefix = "see", options = CitationOptions(omitAuthor = true))))
        assertEquals("chap. 2 · see · after", citationOptionsSummary(SearchState(page = "2", prefix = "see", options = CitationOptions(suffix = "after", label = LocatorLabel.Chapter))))
        assertEquals("Optional", citationOptionsSummary(SearchState(page = " ", prefix = " ", options = CitationOptions(suffix = "  "))))
    }

    @Test fun examplesUsePreviewFormatterAndSameOptionsForEachMode() {
        assertEquals("(Author, 2020)", citationTileExample(SearchState(), "parenthetical"))
        assertEquals("Author (2020)", citationTileExample(SearchState(), "narrative"))
        val state = selected.copy(page = "117", prefix = "see", options = CitationOptions(suffix = "note", omitAuthor = true))
        assertEquals(state.copy(style = "parenthetical").preview(), citationTileExample(state, "parenthetical"))
        assertEquals(state.copy(style = "narrative").preview(), citationTileExample(state, "narrative"))
        assertEquals("(see 2020, p. 117, note)", citationTileExample(state, "parenthetical"))
        assertEquals("Thorat (2020, p. 117, note)", citationTileExample(state, "narrative"))
    }

    @Test fun examplesUseCslOutputUnlessPreviewUsesApaFallback() {
        assertEquals("CSL parenthetical", citationTileExample(selected, "parenthetical", "Preparing", "CSL parenthetical"))
        assertEquals("Preparing", citationTileExample(selected, "narrative", "Preparing"))
        val fallback = selected.copy(options = CitationOptions(omitAuthor = true))
        assertEquals(fallback.preview(), citationTileExample(fallback, "parenthetical", "Preparing", "CSL parenthetical"))
        assertEquals("CSL narrative", citationTileExample(fallback, "narrative", "Preparing", "CSL narrative"))
    }
}
