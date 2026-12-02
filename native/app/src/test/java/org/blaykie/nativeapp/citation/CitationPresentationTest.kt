package org.blaykie.nativeapp.citation

import org.blaykie.nativeapp.docx.CitationOptions
import org.blaykie.nativeapp.docx.LocatorLabel
import org.junit.Assert.assertEquals
import org.junit.Test

class CitationPresentationTest {
    @Test fun optionsSummaryReflectsValuesInOrder() {
        assertEquals("Optional", citationOptionsSummary(SearchState()))
        assertEquals("p. 117", citationOptionsSummary(SearchState(page = " 117 ")))
        assertEquals("p. 117 · see · Omit author", citationOptionsSummary(SearchState(page = "117", prefix = "see", options = CitationOptions(omitAuthor = true))))
        assertEquals("chap. 2 · see · after", citationOptionsSummary(SearchState(page = "2", prefix = "see", options = CitationOptions(suffix = "after", label = LocatorLabel.Chapter))))
        assertEquals("Optional", citationOptionsSummary(SearchState(page = " ", prefix = " ", options = CitationOptions(suffix = "  "))))
    }

    @Test fun segmentedLabelsUseExistingStyleValues() {
        assertEquals(listOf("parenthetical" to "In brackets", "narrative" to "In your sentence"), citationStyleSegments)
    }
}
