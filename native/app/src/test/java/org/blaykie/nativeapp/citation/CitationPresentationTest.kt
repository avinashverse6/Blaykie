package org.blaykie.nativeapp.citation

import org.blaykie.nativeapp.docx.CitationOptions
import org.blaykie.nativeapp.docx.LocatorLabel
import org.junit.Assert.assertEquals
import org.junit.Test

class CitationPresentationTest {
    @Test fun ignoredApaFieldsAreExplainedBeforeInsertion() {
        val narrative = SearchState(style = "narrative", prefix = "see")
        val locator = SearchState(page = "12")
        assertEquals(true, apaOptionRestriction(narrative, 1)?.contains("prefix"))
        assertEquals(true, apaOptionRestriction(locator, 2)?.contains("locator"))
        assertEquals(null, apaOptionRestriction(narrative.copy(prefix = "  "), 1))
        assertEquals(null, apaOptionRestriction(narrative.copy(style = "parenthetical"), 1))
        assertEquals(null, apaOptionRestriction(locator, 1))
    }

    @Test fun optionsSummaryReflectsValuesInOrder() {
        assertEquals("Optional", citationOptionsSummary(SearchState()))
        assertEquals("p. 117", citationOptionsSummary(SearchState(page = " 117 ")))
        assertEquals("p. 117 · see · Omit author", citationOptionsSummary(SearchState(page = "117", prefix = "see", options = CitationOptions(omitAuthor = true))))
        assertEquals("chap. 2 · see · after", citationOptionsSummary(SearchState(page = "2", prefix = "see", options = CitationOptions(suffix = "after", label = LocatorLabel.Chapter))))
        assertEquals("Optional", citationOptionsSummary(SearchState(page = " ", prefix = " ", options = CitationOptions(suffix = "  "))))
    }

}
