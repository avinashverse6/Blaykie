package org.blaykie.nativeapp

import org.blaykie.nativeapp.document.DocumentView
import org.blaykie.nativeapp.session.EditOperation
import org.junit.Assert.*
import org.junit.Test

class DocumentUiTest {
    @Test fun summaryAndBannerTextUseCorrectSingularAndPlural() {
        assertEquals("1 citation · 1 edit", documentSummary(1, 1))
        assertTrue(legacyBannerText(1).startsWith("1 citation in this file was added"))
        assertTrue(legacyBannerText(3).startsWith("3 citations in this file were added"))
    }

    @Test fun emptyDocumentHasNoSubtitleAndZeroCountsAreOmitted() {
        assertNull(documentSummary(0, 0))
        assertEquals("1 citation", documentSummary(1, 0))
        assertEquals("1 edit", documentSummary(0, 1))
        assertEquals("2 citations", documentSummary(2, 0))
        assertEquals("3 edits", documentSummary(0, 3))
    }

    @Test fun inlineReferencesRequireCurrentOrLegacyCitations() {
        assertFalse(showInlineBibliography(true, 0, 0))
        assertTrue(showInlineBibliography(true, 1, 0))
        assertTrue(showInlineBibliography(true, 0, 1))
        assertFalse(showInlineBibliography(false, 1, 1))
    }

    @Test fun toolbarSwitchesInBothDirections() {
        assertEquals(DocumentView.Print, nextDocumentView(DocumentView.Mobile))
        assertEquals(DocumentView.Mobile, nextDocumentView(DocumentView.Print))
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
