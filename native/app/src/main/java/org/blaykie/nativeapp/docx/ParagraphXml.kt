package org.blaykie.nativeapp.docx

internal val tagPattern = Regex("<(/?)([A-Za-z_][\\w:.\\-]*)((?:[^>\"']|\"[^\"]*\"|'[^']*')*?)(/?)>")
private val textPattern = Regex("<w:t(?:\\s[^>]*)?>(.*?)</w:t>", RegexOption.DOT_MATCHES_ALL)
internal val bookmarkPattern = Regex("w:name=\"BLK_([A-Z0-9]+)_(\\d+)\"")
private val citationBookmark = Regex("""\bw:name\s*=\s*["']BLK_[A-Z0-9]+_\d+["']""")
private val bookmarkId = Regex("""\bw:id\s*=\s*["'](\d+)["']""")
private val emptyBookmarkPattern = Regex("<w:bookmarkStart w:id=\"(\\d+)\" w:name=\"BLK_[A-Z0-9]+_\\d+\"/><w:bookmarkEnd w:id=\"\\1\"/>")
internal fun dropEmptyBookmarks(xml: String): String {
    var result = xml
    while (emptyBookmarkPattern.containsMatchIn(result)) result = emptyBookmarkPattern.replace(result, "")
    return result
}
private const val OBJECT = "\uFFFC"

internal data class XmlChild(val tag: String, val start: Int, val end: Int)
internal fun children(xml: String, lo: Int, hi: Int): List<XmlChild> {
    val result = mutableListOf<XmlChild>()
    var depth = 0
    var start = 0
    var tag = ""
    for (m in tagPattern.findAll(xml, lo)) {
        if (m.range.first >= hi) break
        val closing = m.groupValues[1].isNotEmpty()
        val selfClosing = m.groupValues[4].isNotEmpty()
        if (closing) {
            depth--
            if (depth == 0) result += XmlChild(tag, start, m.range.last + 1)
        } else if (selfClosing) {
            if (depth == 0) result += XmlChild(m.groupValues[2], m.range.first, m.range.last + 1)
        } else {
            if (depth == 0) { start = m.range.first; tag = m.groupValues[2] }
            depth++
        }
    }
    return result
}
private fun unescape(text: String): String = Regex("&(#x[0-9A-Fa-f]+|#\\d+|amp|lt|gt|quot|apos);").replace(text) {
    val value = it.groupValues[1]
    when (value) {
        "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"
        else -> String(Character.toChars(if (value.startsWith("#x")) value.drop(2).toInt(16) else value.drop(1).toInt()))
    }
}
internal fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
internal fun containerText(xml: String) = textPattern.findAll(xml).joinToString("") { unescape(it.groupValues[1]) }
internal fun makeRun(rpr: String, text: String) = if (text.isEmpty()) "" else "<w:r>$rpr<w:t xml:space=\"preserve\">${escape(text)}</w:t></w:r>"

class NotEditable(message: String) : IllegalArgumentException(message)
internal data class Segment(val tag: String, val start: Int, val end: Int, val text: String, val kind: String, val rpr: String, val off0: Int, val off1: Int, val depth: Int, val citation: Boolean)
internal class Paragraph(internal val xml: String) {
    val segments = mutableListOf<Segment>()
    val text: String
    private val innerEnd: Int
    private var finalDepth = 0
    init {
        val open = tagPattern.find(xml) ?: throw IllegalArgumentException("Invalid paragraph")
        innerEnd = if (open.groupValues[4].isNotEmpty()) xml.length else xml.lastIndexOf("</w:p>")
        var offset = 0
        var depth = 0
        val citations = mutableSetOf<String>()
        val metas = setOf("w:pPr", "w:bookmarkStart", "w:bookmarkEnd", "w:proofErr", "w:commentRangeStart", "w:commentRangeEnd", "w:permStart", "w:permEnd", "w:del", "w:moveFrom", "w:moveFromRangeStart", "w:moveFromRangeEnd", "w:moveToRangeStart", "w:moveToRangeEnd", "w:sectPr")
        val all = if (open.groupValues[4].isNotEmpty()) emptyList() else children(xml, open.range.last + 1, innerEnd)
        for (element in all) {
            val fragment = xml.substring(element.start, element.end)
            val citation = citations.isNotEmpty()
            if (element.tag == "w:bookmarkStart") {
                if (citationBookmark.containsMatchIn(fragment)) {
                    bookmarkId.find(fragment)?.let { citations.add(it.groupValues[1]) }
                }
            } else if (element.tag == "w:bookmarkEnd") {
                bookmarkId.find(fragment)?.let { citations.remove(it.groupValues[1]) }
            }
            var kind = "meta"
            var content = ""
            var rpr = ""
            val beforeDepth = depth
            if (element.tag == "w:r") {
                val head = tagPattern.find(fragment)!!
                val end = fragment.lastIndexOf("</w:r>")
                val kids = if (head.groupValues[4].isNotEmpty() || end < 0) emptyList() else children(fragment, head.range.last + 1, end)
                var simple = true
                for (kid in kids) {
                    val part = fragment.substring(kid.start, kid.end)
                    when (kid.tag) {
                        "w:rPr" -> rpr = part
                        "w:fldChar" -> {
                            when (Regex("w:fldCharType=\"(\\w+)\"").find(part)?.groupValues?.get(1)) { "begin" -> depth++; "end" -> depth-- }
                            simple = false
                        }
                        "w:t", "w:lastRenderedPageBreak" -> Unit
                        else -> simple = false
                    }
                }
                kind = if (simple && depth <= 0) "text" else "locked"
                content = kids.joinToString("") { kid ->
                    val part = fragment.substring(kid.start, kid.end)
                    when (kid.tag) {
                        "w:t" -> containerText(part)
                        "w:tab" -> "\t"
                        "w:br", "w:cr" -> "\n"
                        "w:noBreakHyphen" -> "-"
                        "w:sym", "w:drawing", "w:pict", "w:object", "w:footnoteReference", "w:endnoteReference", "w:commentReference", "mc:AlternateContent" -> OBJECT
                        else -> ""
                    }
                }
            } else if (element.tag !in metas) { kind = "locked"; content = containerText(fragment) }
            segments += Segment(element.tag, element.start, element.end, content, kind, rpr, offset, offset + content.length, beforeDepth, citation)
            offset += content.length
        }
        finalDepth = depth
        text = segments.joinToString("") { it.text }
    }

    fun citationRange(number: Int): Pair<Int, Int>? {
        val marker = Regex("w:name=\"BLK_[A-Z0-9]+_${number}\"")
        val id = Regex("w:id=\"(\\d+)\"")
        val starts = segments.filter { it.tag == "w:bookmarkStart" && marker.containsMatchIn(xml.substring(it.start, it.end)) }
        val ids = starts.mapNotNull { id.find(xml.substring(it.start, it.end))?.groupValues?.get(1) }.toSet()
        if (starts.isEmpty() || ids.size != starts.size) return null
        val ends = segments.filter { it.tag == "w:bookmarkEnd" && id.find(xml.substring(it.start, it.end))?.groupValues?.get(1) in ids }
        val from = starts.first().off0
        val to = ends.firstOrNull()?.off0 ?: return null
        return (from to to).takeIf { ends.size == starts.size && starts.all { it.off0 == from } &&
            ends.all { it.off0 == to } && to > from }
    }

    fun format(start: Int, end: Int): String = (segments.firstOrNull {
        end > start && it.kind == "text" && it.off0 <= start && start < it.off1
    } ?: segments.firstOrNull { it.kind == "text" && it.text.isNotEmpty() && it.off0 < start && start <= it.off1 }
        ?: segments.firstOrNull { it.kind == "text" && it.text.isNotEmpty() && it.off0 >= end }
        ?: segments.firstOrNull { it.kind == "text" })?.rpr ?: ""

    fun replace(start: Int, end: Int, replacement: String): String {
        if (start < 0 || end < start || end > text.length) throw NotEditable("Position is outside the paragraph.")
        if (start == end) {
            val seg = segments.firstOrNull { it.kind != "meta" && it.off0 < start && start < it.off1 }
            if (seg != null) {
                if (seg.kind != "text" || seg.citation) throw NotEditable("This spot is protected.")
                return xml.substring(0, seg.start) + makeRun(seg.rpr, seg.text.substring(0, start - seg.off0)) + replacement + makeRun(seg.rpr, seg.text.substring(start - seg.off0)) + xml.substring(seg.end)
            }
            val first = if (segments.firstOrNull()?.tag == "w:pPr") 1 else 0
            val candidate = (first..segments.size).firstOrNull { index ->
                (if (index < segments.size) segments[index].off0 else text.length) == start &&
                    (if (index < segments.size) segments[index].depth else finalDepth) == 0
            } ?: throw NotEditable("This spot is protected.")
            var index = candidate
            while (index < segments.size && segments[index].tag in setOf("w:bookmarkEnd", "w:proofErr", "w:commentRangeEnd") && segments[index].off0 == start) index++
            val pos = if (index < segments.size) segments[index].start else innerEnd
            if (innerEnd == xml.length) {
                return xml.substring(0, xml.length - 2) + ">" + replacement + "</w:p>"
            }
            return xml.substring(0, pos) + replacement + xml.substring(pos)
        }
        val touched = segments.withIndex().filter { it.value.kind != "meta" && it.value.text.isNotEmpty() && it.value.off1 > start && it.value.off0 < end }
        if (touched.isEmpty() || touched.any { it.value.kind != "text" || (it.value.citation && !(start <= it.value.off0 && end >= it.value.off1)) }) throw NotEditable("The selection is protected.")
        val first = touched.first(); val last = touched.last()
        if ((first.index..last.index).any { segments[it].depth != 0 }) throw NotEditable("The selection is inside a field.")
        val left = if (start > first.value.off0) makeRun(first.value.rpr, first.value.text.substring(0, start - first.value.off0)) else ""
        val right = if (end < last.value.off1) makeRun(last.value.rpr, last.value.text.substring(end - last.value.off0)) else ""
        val metas = segments.drop(first.index + 1).take((last.index - first.index - 1).coerceAtLeast(0)).filter { it.kind != "text" }.joinToString("") { xml.substring(it.start, it.end) }
        return xml.substring(0, first.value.start) + left + replacement + right + metas + xml.substring(last.value.end)
    }
}

/** The non-junk SequenceMatcher algorithm used by Python's apply_text_edit. */
private data class Match(val a: Int, val b: Int, val size: Int)
internal data class TextChange(val start: Int, val end: Int, val text: String)
internal fun textChanges(old: String, updated: String): List<TextChange> {
    if (old == updated) return emptyList()
    // Avoid quadratic matching for append, backspace and one contiguous insertion/deletion.
    val splice = inputPatch(old, updated)
    if (splice.start == splice.end || splice.text.isEmpty()) {
        return listOf(TextChange(splice.start, splice.end, splice.text))
    }
    val positions = mutableMapOf<Char, MutableList<Int>>()
    updated.forEachIndexed { index, char -> positions.getOrPut(char) { mutableListOf() }.add(index) }
    data class Range(val a0: Int, val a1: Int, val b0: Int, val b1: Int)
    val queue = mutableListOf(Range(0, old.length, 0, updated.length))
    val matches = mutableListOf<Match>()
    while (queue.isNotEmpty()) {
        val range = queue.removeAt(queue.lastIndex)
        var best = Match(range.a0, range.b0, 0)
        var previous = emptyMap<Int, Int>()
        for (i in range.a0 until range.a1) {
            val current = mutableMapOf<Int, Int>()
            for (j in positions[old[i]].orEmpty()) {
                if (j < range.b0) continue
                if (j >= range.b1) break
                val size = (previous[j - 1] ?: 0) + 1
                current[j] = size
                if (size > best.size) best = Match(i - size + 1, j - size + 1, size)
            }
            previous = current
        }
        // A common high or low surrogate alone must never become a run boundary.
        if (best.size > 0 && old[best.a].isLowSurrogate())
            best = Match(best.a + 1, best.b + 1, best.size - 1)
        if (best.size > 0 && old[best.a + best.size - 1].isHighSurrogate())
            best = best.copy(size = best.size - 1)
        if (best.size > 0) {
            matches += best
            if (range.a0 < best.a && range.b0 < best.b) queue += Range(range.a0, best.a, range.b0, best.b)
            if (best.a + best.size < range.a1 && best.b + best.size < range.b1) queue += Range(best.a + best.size, range.a1, best.b + best.size, range.b1)
        }
    }
    val merged = mutableListOf<Match>()
    for (match in matches.sortedWith(compareBy<Match> { it.a }.thenBy { it.b })) {
        val last = merged.lastOrNull()
        if (last != null && last.a + last.size == match.a && last.b + last.size == match.b) merged[merged.lastIndex] = last.copy(size = last.size + match.size)
        else merged += match
    }
    merged += Match(old.length, updated.length, 0)
    val changes = mutableListOf<TextChange>()
    var a = 0; var b = 0
    for (match in merged) {
        if (a < match.a || b < match.b) {
            val change = TextChange(a, match.a, updated.substring(b, match.b))
            changes += change
        }
        a = match.a + match.size; b = match.b + match.size
    }
    return changes
}

internal data class Block(val tag: String, val gap: String, val xml: String)
