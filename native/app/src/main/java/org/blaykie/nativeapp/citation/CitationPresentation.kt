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


/** Preserve legacy journal formatting while preventing new edits with ignored fields. */
internal fun apaOptionRestriction(state: SearchState, itemCount: Int): String? = when {
    state.style == "narrative" && state.prefix.isNotBlank() ->
        "For narrative APA citations, type the prefix in your paragraph and clear the Prefix field."
    itemCount > 1 && state.page.isNotBlank() ->
        "APA locators need one reference. Clear the locator or cite the reference separately."
    else -> null
}
