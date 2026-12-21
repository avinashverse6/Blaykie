package org.blaykie.nativeapp.render

/**
 * Snaps [offset] to the nearest word end in [text]: a tap inside or at the start of a word
 * moves forward to the end of that word, a tap already on whitespace or at the paragraph
 * end stays put. Pure so the tap path is testable on the JVM.
 */
internal fun snapToWordEnd(text: String, offset: Int): Int {
    val at = offset.coerceIn(0, text.length)
    var end = at
    while (end < text.length && !text[end].isWhitespace()) end++
    return end
}

/**
 * Converts a tap on the rendered paragraph text (which carries the list label prefix for
 * list items) into an insertion position in the block's own text.
 */
internal fun paragraphTapPosition(rendered: CharSequence, listLabelLength: Int, rawOffset: Int): Int {
    val prefix = listLabelLength.coerceIn(0, rendered.length)
    val at = rawOffset.coerceIn(prefix, rendered.length)
    val safe = if (at > prefix && at < rendered.length && rendered[at].isLowSurrogate()) at - 1 else at
    return safe - prefix
}

/** End-of-paragraph fallback for taps without a character offset (screen-reader activation). */
internal fun paragraphEndPosition(rendered: CharSequence, listLabelLength: Int): Int =
    (rendered.length - listLabelLength).coerceAtLeast(0)
