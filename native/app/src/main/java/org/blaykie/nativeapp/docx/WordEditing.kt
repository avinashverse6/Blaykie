package org.blaykie.nativeapp.docx

import kotlinx.serialization.Serializable

@Serializable
enum class WordTool { Bold, Italic, Underline, Font, Size, Colour, Highlight, Alignment, Spacing, Replace, Break, Join, Heading, ListStyle, Layout, Header, Footer, PageNumber, InsertTable, EditTable, Picture }

/** Offsets use the same UTF-16 coordinates as the Android editor. Never journal raw XML. */
@Serializable
data class WordEdit(val tool: WordTool, val start: Int, val end: Int, val value: String = "",
                    val plainNext: Boolean = false,
                    // Additional source paragraphs. Offsets count one LF between paragraphs.
                    val span: Int = 0,
                    val typing: Map<WordTool, String> = emptyMap())

internal data class WordResult(val paragraphs: List<String>, val consumed: Int = 1)
internal data class WordMatch(val block: Int, val start: Int, val end: Int)

private fun reject(): Nothing = throw NotEditable("Choose plain text outside citations, fields and other protected content.")

private val paragraphOrder = "pStyle keepNext keepLines pageBreakBefore framePr widowControl numPr suppressLineNumbers pBdr shd tabs suppressAutoHyphens kinsoku wordWrap overflowPunct topLinePunct autoSpaceDE autoSpaceDN bidi adjustRightInd snapToGrid spacing ind contextualSpacing mirrorIndents suppressOverlap jc textDirection textAlignment textboxTightWrap outlineLvl divId cnfStyle rPr sectPr pPrChange".split(' ')
private val runOrder = "rStyle rFonts b bCs i iCs caps smallCaps strike dstrike outline shadow emboss imprint noProof snapToGrid vanish webHidden color spacing w kern position sz szCs highlight u effect bdr shd fitText vertAlign rtl cs em lang eastAsianLayout specVanish oMath rPrChange".split(' ')

// Only touch direct properties. Nested change history and unrelated attributes must survive.
internal fun property(xml: String, container: String, name: String, attrs: Map<String, String>, remove: Set<String> = emptySet(), inner: String? = null): String {
    val source = xml.ifEmpty { "<w:$container/>" }
    val open = tagPattern.find(source) ?: reject()
    val expanded = if (open.groupValues[4].isEmpty()) source else source.dropLast(2) + "></w:$container>"
    val from = tagPattern.find(expanded)!!.range.last + 1
    val until = expanded.lastIndexOf("</w:$container>")
    if (until < from) reject()
    val nodes = children(expanded, from, until)
    val existing = nodes.firstOrNull { it.tag == "w:$name" }
    val order = when (container) {
        "pPr" -> paragraphOrder
        "sectPr" -> sectionOrder
        else -> runOrder
    }
    val pos = existing?.start ?: nodes.firstOrNull {
        order.indexOf(it.tag.removePrefix("w:")) > order.indexOf(name)
    }?.start ?: until
    val end = existing?.end ?: pos
    val previous = expanded.substring(pos, end)
    val extra = tagPattern.find(previous)?.groupValues?.get(3).orEmpty()
    val kept = Regex("""\s+([\w:.-]+)\s*=\s*(?:"[^"]*"|'[^']*')""").findAll(extra)
        .filterNot { it.groupValues[1].removePrefix("w:") in attrs.keys + remove }
        .joinToString("") { it.value }
    val updated = attrs.entries.joinToString("") { (key, value) ->
        " w:$key=\"" + escape(value).replace("\"", "&quot;") + "\""
    }
    val node = if (inner == null) "<w:$name$kept$updated/>" else "<w:$name$kept$updated>$inner</w:$name>"
    return expanded.replaceRange(pos, end, node)
}

// Devanagari and Gujarati use the complex-script font slot in Word.
internal fun Char.isIndicEditorScript() = this in '\u0900'..'\u097f' || this in '\u0a80'..'\u0aff'

internal fun runProperties(before: String, op: WordEdit, text: String): String {
    val value = op.value
    fun set(name: String, v: String, original: String = before): String =
        property(original, "rPr", name, mapOf("val" to v),
            if (name == "color") setOf("themeColor", "themeShade", "themeTint") else emptySet())
    return when (op.tool) {
        WordTool.Font -> {
            require(validFamilyName(value))
            val fonts = mutableMapOf("ascii" to value, "hAnsi" to value)
            val themes = mutableSetOf("asciiTheme", "hAnsiTheme")
            if (text.any { it.isIndicEditorScript() }) {
                fonts["cs"] = value
                themes += "cstheme"
                themes += "csTheme"
            }
            property(before, "rPr", "rFonts", fonts, themes)
        }
        WordTool.Bold, WordTool.Italic -> {
            require(value == "1" || value == "0")
            val name = if (op.tool == WordTool.Bold) "b" else "i"
            set(name + "Cs", value, set(name, value))
        }
        WordTool.Underline -> set("u", value.also { require(it == "single" || it == "none") })
        WordTool.Size -> {
            val points = value.toInt()
            require(points in 6..96)
            val half = (2 * points).toString()
            set("szCs", half, set("sz", half))
        }
        WordTool.Colour -> set("color", value.also { require(it == "auto" || it.matches(Regex("[0-9A-F]{6}"))) })
        WordTool.Highlight -> set("highlight", value.also { require(it in setOf("yellow", "green", "cyan", "magenta", "none")) })
        else -> reject()
    }
}

internal fun validFamilyName(name: String): Boolean =
    name.isNotBlank() && name.length <= 100 && name.none {
        it.isISOControl() || it in "<>\"/\\\uFFFE\uFFFF" || it.isSurrogate() || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069'
    }

private fun layout(xml: String, para: Paragraph, op: WordEdit, listId: Int): String {
    val opened = if (xml.endsWith("/>")) xml.dropLast(2) + "></w:p>" else xml
    val props = para.segments.firstOrNull { it.tag == "w:pPr" }
    val start = props?.start ?: (tagPattern.find(opened)!!.range.last + 1)
    val end = props?.end ?: start
    val old = opened.substring(start, end)
    val value = op.value
    val next = when (op.tool) {
        WordTool.Heading -> {
            require(value in setOf("0", "1", "2", "3"))
            val style = if (value == "0") "Normal" else "Heading$value"
            val outline = if (value == "0") "9" else (value.toInt() - 1).toString()
            val styled = property(old, "pPr", "pStyle", mapOf("val" to style))
            property(styled, "pPr", "outlineLvl", mapOf("val" to outline))
        }
        WordTool.ListStyle -> {
            if ("<w:numberingChange" in old || "<w:ins" in old || "<w:pPrChange" in old) reject()
            require(value in setOf("none", "bullet", "decimal") && (value == "none") == (listId == 0))
            property(old, "pPr", "numPr", emptyMap(), inner =
                """<w:ilvl w:val="0"/><w:numId w:val="$listId"/>""")
        }
        WordTool.Alignment -> {
            require(value in setOf("left", "center", "right", "both"))
            property(old, "pPr", "jc", mapOf("val" to value))
        }
        else -> {
            require(value in setOf("240", "276", "360", "480"))
            property(old, "pPr", "spacing", mapOf("line" to value, "lineRule" to "auto"))
        }
    }
    return opened.replaceRange(start, end, next)
}

internal fun String.boundary(i: Int) = i in 0..length && (i == length || !this[i].isLowSurrogate())

private fun Paragraph.checkedRuns(start: Int, end: Int): List<Segment> {
    val runs = segments.filter { it.off1 > start && it.off0 < end && it.text.isNotEmpty() }
    if (runs.isEmpty() || runs.any { it.kind != "text" || it.citation || it.depth != 0 }) reject()
    return runs
}

private fun formatRuns(xml: String, p: Paragraph, op: WordEdit): String {
    if (p.text.isEmpty()) {
        p.plainRuns()
        val empty = p.segments.firstOrNull { it.kind == "text" }
        val marker = "<w:r>" + runProperties(empty?.rpr.orEmpty(), op, "") + "<w:t/></w:r>"
        return if (empty == null) p.replace(0, 0, marker) else xml.replaceRange(empty.start, empty.end, marker)
    }
    val runs = p.checkedRuns(op.start, op.end)
    return buildString {
        var cursor = 0
        for (r in runs) {
            append(xml, cursor, r.start)
            val a = maxOf(0, op.start - r.off0)
            val b = minOf(r.text.length, op.end - r.off0)
            append(makeRun(r.rpr, r.text.substring(0, a)))
            val selected = r.text.substring(a, b)
            append(makeRun(runProperties(r.rpr, op, selected), selected))
            append(makeRun(r.rpr, r.text.substring(b)))
            cursor = r.end
        }
        append(xml, cursor, xml.length)
    }
}

private fun Paragraph.plainRuns(): List<Segment> {
    if (segments.any { it.tag != "w:pPr" && (it.kind != "text" || it.citation || it.depth != 0) }) reject()
    return segments.filter { it.kind == "text" }
}

private fun Paragraph.slice(start: Int, end: Int): String = buildString {
    for (r in plainRuns()) {
        val a = maxOf(start, r.off0)
        val b = minOf(end, r.off1)
        if (a < b) {
            if (a == r.off0 && b == r.off1) append(xml, r.start, r.end)
            else append(makeRun(r.rpr, r.text.substring(a - r.off0, b - r.off0)))
        }
    }
}

/** A split may move whole Blaykie citations. Reject other bookmarks, fields,
 * incomplete pairs and any selection cutting into a protected range. */
private fun Paragraph.splitSlices(op: WordEdit): Pair<String, String> {
    val left = StringBuilder()
    val right = StringBuilder()
    val open = mutableMapOf<String, Int>()
    val id = Regex("""\bw:id="(\d+)"""")
    for (s in segments) {
        if (s.depth != 0) reject()
        when (s.tag) {
            "w:pPr" -> continue
            "w:bookmarkStart", "w:bookmarkEnd" -> {
                val fragment = xml.substring(s.start, s.end)
                val key = id.find(fragment)?.groupValues?.get(1) ?: reject()
                if (s.tag == "w:bookmarkStart") {
                    if (!bookmarkPattern.containsMatchIn(fragment) || open.put(key, s.off0) != null) reject()
                } else {
                    val from = open.remove(key) ?: reject()
                    if (from >= s.off0) reject()
                    val target = when {
                        s.off0 <= op.start -> left
                        from >= op.end -> right
                        else -> reject()
                    }
                    target.append(fragment)
                    continue
                }
                when {
                    s.off0 < op.start -> left.append(fragment)
                    s.off0 >= op.end -> right.append(fragment)
                    else -> reject()
                }
            }
            else -> {
                if (s.kind != "text") reject()
                when {
                    s.off1 <= op.start -> left.append(xml, s.start, s.end)
                    s.off0 >= op.end -> right.append(xml, s.start, s.end)
                    else -> {
                        if (s.citation) reject()
                        if (s.off0 < op.start) left.append(makeRun(s.rpr, s.text.take(op.start - s.off0)))
                        if (s.off1 > op.end) right.append(makeRun(s.rpr, s.text.drop(op.end - s.off0)))
                    }
                }
            }
        }
    }
    if (open.isNotEmpty()) reject()
    return left.toString() to right.toString()
}

private fun split(xml: String, p: Paragraph, op: WordEdit): WordResult {
    if (op.value.length > 200_000 || op.value.count { it == '\n' } !in 1..499)
        throw NotEditable("Paste up to 500 paragraphs at a time.")
    if ("<w:sectPr" in xml || "<w:pPrChange" in xml) reject()
    val props = p.segments.firstOrNull { it.tag == "w:pPr" }?.let { xml.substring(it.start, it.end) }.orEmpty()
    if (op.plainNext) {
        require(op.value == "\n" && op.start == op.end && op.end == p.text.length)
        return WordResult(listOf(xml, "<w:p/>"))
    }
    val style = withStyleProperties(p.format(op.start, op.end), op.typing, op.value)
    val lines = op.value.split('\n')
    if ((props.length.toLong() + style.length) * lines.size > 1024 * 1024)
        throw NotEditable("Too much formatting to copy. Paste fewer paragraphs.")
    val keepFirst = op.start == p.text.length && lines.first().isEmpty()
    val slices = if (!keepFirst && bookmarkPattern.containsMatchIn(xml)) p.splitSlices(op) else null
    val first = if (keepFirst) xml else {
        val head = tagPattern.find(xml)!!.value.removeSuffix("/>").let { if (it.endsWith('>')) it else "$it>" }
        head + props + (slices?.first ?: p.slice(0, op.start)) + makeRun(style, lines.first()) + "</w:p>"
    }
    val tail = slices?.second ?: if (op.end == p.text.length) "" else p.slice(op.end, p.text.length)
    return WordResult(buildList {
        add(first)
        for (i in 1..lines.lastIndex) {
            val rest = if (i == lines.lastIndex) tail else ""
            val body = makeRun(style, lines[i]) + rest
            val empty = if (body.isEmpty() && style.isNotEmpty()) "<w:r>$style<w:t/></w:r>" else ""
            add("<w:p>" + props + body + empty + "</w:p>")
        }
    })
}

internal fun wordChange(blocks: List<Block>, index: Int, op: WordEdit, listId: Int = 0): WordResult {
    val xml = blocks.getOrNull(index)?.takeIf { it.tag == "w:p" }?.xml ?: reject()
    val p = Paragraph(xml)
    if (op.value.any { it < ' ' && it != '\n' || it == '\uFFFE' || it == '\uFFFF' } ||
        !Charsets.UTF_8.newEncoder().canEncode(op.value)) reject()
    if (op.span != 0) return editParagraphRange(blocks, index, op, listId)
    if (op.start > op.end || !p.text.boundary(op.start) || !p.text.boundary(op.end)) reject()
    val updated = when (op.tool) {
        WordTool.Break -> return split(xml, p, op)
        WordTool.Join -> {
            val next = blocks.getOrNull(index + 1)?.takeIf { it.tag == "w:p" }?.xml ?: reject()
            if ("<w:sectPr" in xml || "<w:sectPr" in next || "<w:pPrChange" in next) reject()
            p.plainRuns()
            val other = Paragraph(next)
            return WordResult(listOf(p.replace(p.text.length, p.text.length, other.slice(0, other.text.length))), 2)
        }
        WordTool.Heading, WordTool.ListStyle, WordTool.Alignment, WordTool.Spacing -> layout(xml, p, op, listId)
        WordTool.Replace -> {
            if ('\n' in op.value || op.start == op.end) reject()
            val runs = p.checkedRuns(op.start, op.end)
            if (p.segments.any { it.start > runs.first().start && it.start < runs.last().start && it.kind != "text" }) reject()
            p.replace(op.start, op.end, makeRun(runs.first().rpr, op.value))
        }
        else -> formatRuns(xml, p, op)
    }
    return WordResult(listOf(updated))
}

/** Validate every paragraph before publishing one undoable selection operation. */
private fun editParagraphRange(blocks: List<Block>, index: Int, op: WordEdit, id: Int): WordResult {
    if (op.span !in 1..499 || index !in 0 until blocks.size - op.span) reject()
    val source = (index..index + op.span).map { i ->
        val block = blocks[i]
        if (block.tag != "w:p" || "<w:sectPr" in block.xml || "<w:pPrChange" in block.xml) reject()
        Paragraph(block.xml).also { it.plainRuns() }
    }
    val first = source.first()
    val last = source.last()
    val end = op.end - source.dropLast(1).sumOf { it.text.length + 1 }
    if (!first.text.boundary(op.start) || !last.text.boundary(end)) reject()
    if (op.tool != WordTool.Replace) {
        if (!op.tool.characterStyle && op.tool !in setOf(WordTool.Alignment, WordTool.Spacing, WordTool.Heading, WordTool.ListStyle))
            reject()
        val formatted = source.mapIndexed { i, paragraph ->
            val a = if (i == 0) op.start else 0
            val b = if (i == source.lastIndex) end else paragraph.text.length
            if (a == b && op.tool.characterStyle) paragraph.xml
            else wordChange(blocks, index + i, op.copy(start = a, end = b, span = 0), id).paragraphs.single()
        }
        return WordResult(formatted, source.size)
    }
    if (op.value.length > 200_000 || op.value.count { it == '\n' } >= 500) reject()
    val lines = op.value.split('\n')
    val style = withStyleProperties(first.format(op.start, first.text.length), op.typing, op.value)
    val tail = last.slice(end, last.text.length)
    fun properties(p: Paragraph) = p.segments.firstOrNull { it.tag == "w:pPr" }
        ?.let { p.xml.substring(it.start, it.end) }.orEmpty()
    val head = tagPattern.find(first.xml)!!.value.replace("/>", ">")
    val props = properties(first)
    if ((props.length.toLong() + style.length) * lines.size > 1024 * 1024) reject()
    val result = lines.mapIndexed { i, line ->
        val prefix = when (i) {
            0 -> head + props + first.slice(0, op.start)
            lines.lastIndex -> "<w:p>" + properties(last)
            else -> "<w:p>$props"
        }
        prefix + makeRun(style, line) + (if (i == lines.lastIndex) tail else "") + "</w:p>"
    }
    return WordResult(result, source.size)
}

/** Called on a background dispatcher with immutable blocks, never on a live project. */
internal fun searchParagraphs(blocks: List<Block>, query: String, from: Int, offset: Int): WordMatch? {
    if (query.isBlank()) return null
    var wrapped: WordMatch? = null
    for (step in blocks.indices) {
        val i = (from + step) % blocks.size
        if (blocks[i].tag != "w:p") continue
        val text = Paragraph(blocks[i].xml).text
        val start = if (step == 0) offset else 0
        val pos = text.indexOf(query, start, ignoreCase = true)
        if (pos >= 0) return WordMatch(i, pos, pos + query.length)
        if (step == 0 && offset > 0) {
            val first = text.indexOf(query, ignoreCase = true)
            if (first >= 0) wrapped = WordMatch(i, first, first + query.length)
        }
    }
    return wrapped
}

internal fun List<Citation>.afterParagraphEdit(index: Int, delta: Int, result: WordResult): MutableList<Citation> {
    val moved = if (delta > 0 && result.consumed == 1)
        bookmarkPattern.findAll(result.paragraphs.last()).map { it.groupValues[2] }.toSet()
    else emptySet()
    return mapTo(mutableListOf()) {
        if (it.block == index && it.number.toString() in moved) it.shiftedAfter(index - 1, delta)
        else it.shiftedAfter(index, delta)
    }
}

/** A prior undo snapshot owns the original object and its block number. */
internal fun Citation.shiftedAfter(index: Int, delta: Int): Citation {
    if (block <= index) return this
    return revised(block + delta, text)
}

internal fun Citation.revised(newBlock: Int, newText: String): Citation {
    val moved = copy(text = newText)
    moved.customPreview = customPreview
    moved.items = items
    moved.style = style
    moved.page = page
    moved.prefix = prefix
    moved.options = options
    moved.block = newBlock
    moved.position = position
    moved.leadingSpace = leadingSpace
    moved.trailingSpace = trailingSpace
    return moved
}
