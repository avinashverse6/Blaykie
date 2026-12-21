package org.blaykie.nativeapp.docx

import kotlinx.serialization.Serializable

/** Exact IME replacement, in UTF-16 offsets relative to the preceding draft. */
@Serializable
data class TextPatch(val start: Int, val end: Int, val text: String,
                     val style: Map<WordTool, String> = emptyMap())

/** Prefer the actual range over a diff when inserting among identical characters. */
internal fun inputPatch(old: String, fresh: String, low: Int = -1, high: Int = -1,
                        caretAfter: Int = -1): TextPatch {
    // Backspace and Delete inside a run of identical letters have the same string diff.
    // Use the two cursor positions only when they reproduce the exact IME result.
    if (low == high && fresh.length < old.length && caretAfter in 0..fresh.length) {
        val end = caretAfter + (old.length - fresh.length)
        if ((low == caretAfter || low == end) && old.boundary(caretAfter) && old.boundary(end) &&
            fresh.boundary(caretAfter) && fresh.regionMatches(0, old, 0, caretAfter) &&
            fresh.regionMatches(caretAfter, old, end, old.length - end))
            return TextPatch(caretAfter, end, "")
    }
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

internal fun withStyleProperties(base: String, style: Map<WordTool, String>, text: String): String =
    style.entries.fold(base) { result, (tool, value) ->
        require(tool.characterStyle)
        runProperties(result, WordEdit(tool, 0, 0, value), text)
    }

/** Older session files contain plain draft text without a list of replacements. */
internal fun draftPatches(original: String, draft: String) =
    textChanges(original, draft).asReversed().map { TextPatch(it.start, it.end, it.text) }

/**
 * Only called after normal application was refused. A partial citation deletion followed
 * by a correction must not erase the styles of unrelated typing. Replay the valid prefix,
 * skip an exactly reversed sequence, and keep the remaining IME offsets intact. If the
 * user completed a replacement instead, revalidate its net effect against the same XML.
 */
internal fun correctedDraftPatches(source: String, expected: String, patches: List<TextPatch>): List<TextPatch>? {
    if (patches.size < 2) return null
    val result = mutableListOf<TextPatch>()
    var xml = source
    var accepted = Paragraph(xml).text
    var pending = accepted
    var refused: TextPatch? = null
    for (patch in patches) {
        if (patch.start !in 0..patch.end || patch.end > pending.length) return null
        val prior = refused
        pending = pending.replaceRange(patch.start, patch.end, patch.text)
        if (prior != null && (patch.end < prior.start || patch.start > prior.start + prior.text.length)) {
            // Apply disjoint typing to the last valid XML. Offsets after the damaged
            // range need translating, while typing before it moves the repair site.
            val before = patch.end < prior.start
            val shift = if (before) 0 else prior.end - prior.start - prior.text.length
            val mapped = patch.copy(start = patch.start + shift, end = patch.end + shift)
            if (mapped.start < 0 || mapped.end > accepted.length) return null
            val next = accepted.replaceRange(mapped.start, mapped.end, mapped.text)
            xml = try { editedText(xml, next, listOf(mapped)).xml } catch (_: NotEditable) { return null }
            result += mapped
            accepted = next
            if (before) {
                val delta = patch.text.length - (patch.end - patch.start)
                refused = prior.copy(start = prior.start + delta, end = prior.end + delta)
            }
            continue
        }
        if (prior != null && pending == accepted) {
            refused = null
            continue
        }
        // A correction may also be coalesced with the next word by the keyboard.
        val candidate = if (prior == null) patch else {
            val start = minOf(prior.start, patch.start)
            val end = maxOf(prior.end, patch.end + (prior.end - prior.start) - prior.text.length)
            val replacement = pending.substring(start, pending.length - (accepted.length - end))
            val change = inputPatch(accepted.substring(start, end), replacement)
            TextPatch(start + change.start, start + change.end, change.text, patch.style)
        }
        try {
            xml = editedText(xml, pending, listOf(candidate)).xml
            result += candidate
            accepted = pending
            refused = null
        } catch (_: NotEditable) {
            refused = candidate
        }
    }
    return result.takeIf { refused == null && accepted == expected && it.size < patches.size }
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
        val properties = withStyleProperties(p.format(patch.start, patch.end), patch.style, patch.text)
        val replacement = makeRun(properties, patch.text)
        val hitsCitation = patch.start < patch.end && p.segments.any {
            it.citation && it.kind == "text" && it.off0 < patch.end && it.off1 > patch.start
        }
        xml = if (hitsCitation) {
            // Remove the whole marker before inserting ordinary text, or the new text
            // would still be a live citation on the next refresh.
            val cleared = dropEmptyBookmarks(p.replace(patch.start, patch.end, ""))
            if (bookmarkPattern.findAll(cleared).count() >= bookmarkPattern.findAll(xml).count())
                throw NotEditable("Select the entire citation before replacing it.")
            if (replacement.isEmpty()) cleared
            else Paragraph(cleared).replace(patch.start, patch.start, replacement)
        } else p.replace(patch.start, patch.end, replacement)
        removed += patch.end - patch.start
        added += patch.text.length
    }
    if (Paragraph(xml).text != expected) throw NotEditable("That change could not be applied exactly.")
    return EditedText(xml, removed, added)
}
