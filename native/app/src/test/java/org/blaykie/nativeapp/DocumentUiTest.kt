package org.blaykie.nativeapp

import org.blaykie.nativeapp.session.EditOperation
import org.junit.Assert.*
import org.junit.Test

class DocumentUiTest {
    @Test fun summaryAndBannerTextUseCorrectSingularAndPlural() {
        assertEquals("1 citation · 1 edit", documentSummary(1, 1))
        assertEquals("0 citations · 0 edits", documentSummary(0, 0))
        assertTrue(legacyBannerText(1).startsWith("1 citation in this file was added"))
        assertTrue(legacyBannerText(3).startsWith("3 citations in this file were added"))
    }

    @Test fun olderCitationWarningRequiresAnActualMarkerAndCanBeDismissed() {
        assertFalse(showLegacyBanner(0, false))
        assertTrue(showLegacyBanner(1, false))
        assertFalse(showLegacyBanner(1, true))
    }

    @Test fun summaryAndMarkersUseExistingOperations() {
        assertEquals("2 citations · 3 edits", documentSummary(2, 3))
        val markers = documentMarkers(listOf(
            EditOperation(block = 2, type = "edit", text = "Changed"),
            EditOperation(block = 2, type = "citation"),
            EditOperation(block = 2, type = "citation"),
            EditOperation(block = 3, type = "edit", text = "Other"),
        ))
        assertEquals(DocumentMarker(edited = true, citations = 2), markers[2])
        assertEquals(DocumentMarker(edited = true, citations = 0), markers[3])
        assertNull(markers[4])
        assertTrue(documentMarkers(emptyList()).isEmpty())
    }
}
