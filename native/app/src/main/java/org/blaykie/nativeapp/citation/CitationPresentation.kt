package org.blaykie.nativeapp.citation

internal fun citationOptionsSummary(state: SearchState): String {
    val parts = buildList {
        state.page.trim().takeIf { it.isNotEmpty() }?.let { add("${state.options.label.abbreviation} $it") }
        state.prefix.trim().takeIf { it.isNotEmpty() }?.let(::add)
        state.options.suffix.trim().takeIf { it.isNotEmpty() }?.let(::add)
        if (state.options.omitAuthor) add("Omit author")
    }
    return parts.joinToString(" · ").ifEmpty { "Optional" }
}

/** Mirror Preview's per-mode formatting, including its built-in APA fallback. */
internal fun citationTileExample(state: SearchState, mode: String, cslNote: String? = null,
                                 cslExample: String? = null): String {
    if (state.selectedItems().isEmpty()) return if (mode == "narrative") "Author (2020)" else "(Author, 2020)"
    val modeState = state.copy(style = mode)
    return if (cslNote != null && !modeState.savedOptions().needsApa) cslExample ?: cslNote else modeState.preview()
}
