package org.blaykie.nativeapp.citation

import androidx.compose.runtime.Composable

@Composable
internal fun CitationSearchScreen(state: SearchState, controller: CitationSearchController, paragraph: String, onCancel: () -> Unit, onInsert: () -> Unit, onAddKey: () -> Unit,
                                  session: org.blaykie.nativeapp.session.Session? = null,
                                  existingCitations: List<org.blaykie.nativeapp.docx.CitationItem> = emptyList()) {
    CitationForm(state, controller, paragraph, onCancel, onInsert, onAddKey, session = session, existingCitations = existingCitations)
}
