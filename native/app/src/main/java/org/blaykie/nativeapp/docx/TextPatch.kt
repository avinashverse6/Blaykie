package org.blaykie.nativeapp.docx

import kotlinx.serialization.Serializable

/** Exact IME replacement, in UTF-16 offsets relative to the preceding draft. */
@Serializable
data class TextPatch(val start: Int, val end: Int, val text: String,
                     val style: Map<WordTool, String> = emptyMap())

/** Prefer the actual range over a diff when inserting among identical characters. */
internal fun inputPatch(old: String, fresh: String, low: Int = -1, high: Int = -1): TextPatch {
    val stop = fresh.length - (old.length - high)
    if (low in 0..high && high <= old.length && stop in low..fresh.length &&
        old.boundary(low) && old.boundary(high) && fresh.boundary(low) && fresh.boundary(stop) &&
        fresh.regionMatches(0, old, 0, low) && fresh.regionMatches(stop, old, high, old.length - high))
        return TextPatch(low, high, fresh.substring(low, stop))

    var a = 0
    val shortest = minOf(old.length, fresh.length)
    while (a < shortest && old[a] == fresh[a]) a++
    while (a > 0 && (!old.boundary(a) || !fresh.boundary(a))) a--
    var tail = 0
    while (tail < shortest - a && old[old.lastIndex - tail] == fresh[fresh.lastIndex - tail]) tail++
    while (tail > 0 && (!old.boundary(old.length - tail) || !fresh.boundary(fresh.length - tail))) tail--
    return TextPatch(a, old.length - tail, fresh.substring(a, fresh.length - tail))
}

internal fun List<TextPatch>.appendPatch(next: TextPatch): List<TextPatch> {
    val last = lastOrNull() ?: return listOf(next)
    // Collapse consecutive keystrokes and composing-word rewrites into one replacement.
    if (last.style == next.style && next.start >= last.start && next.end <= last.start + last.text.length) {
        val combined = last.text.replaceRange(next.start - last.start, next.end - last.start, next.text)
        val prefix = dropLast(1)
        return if (combined.isEmpty() && last.start == last.end) prefix else prefix + last.copy(text = combined)
    }
    return this + next
}

internal val WordTool.characterStyle: Boolean get() = when (this) {
    WordTool.Bold, WordTool.Italic, WordTool.Underline, WordTool.Font, WordTool.Size,
    WordTool.Colour, WordTool.Highlight -> true
    else -> false
}

internal fun withStyleProperties(base: String, style: Map<WordTool, String>): String =
    style.entries.fold(base) { result, (tool, value) ->
        require(tool.characterStyle)
        runProperties(result, WordEdit(tool, 0, 0, value))
    }

internal data class EditedText(val xml: String, val removed: Int, val added: Int)

internal fun editedText(source: String, expected: String, patches: List<TextPatch>): EditedText {
    var xml = source
    var removed = 0
    var added = 0
    for (patch in patches) {
        val p = Paragraph(xml)
        if (patch.start > patch.end || !p.text.boundary(patch.start) || !p.text.boundary(patch.end) ||
            patch.text.any { it < ' ' || it == '\uFFFE' || it == '\uFFFF' } ||
            !Charsets.UTF_8.newEncoder().canEncode(patch.text))
            throw NotEditable("That change contains an unsupported character.")
        val properties = withStyleProperties(p.format(patch.start, patch.end), patch.style)
        xml = dropEmptyBookmarks(p.replace(patch.start, patch.end, makeRun(properties, patch.text)))
        removed += patch.end - patch.start
        added += patch.text.length
    }
    if (Paragraph(xml).text != expected) throw NotEditable("That change could not be applied exactly.")
    return EditedText(xml, removed, added)
}
