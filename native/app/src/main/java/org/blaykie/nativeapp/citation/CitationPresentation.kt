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
