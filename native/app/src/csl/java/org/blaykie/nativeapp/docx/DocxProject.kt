package org.blaykie.nativeapp.docx

import java.io.File
import java.util.zip.ZipFile

data class Citation(val number: Int, val keys: List<String>, val text: String) {
    internal var items: List<CitationItem> = emptyList()
    internal var style = "parenthetical"
    internal var page = ""
    internal var prefix = ""
    internal var options = CitationOptions()
    internal var block = -1
    internal var position = 0
    internal var leadingSpace = false
    internal var trailingSpace = false
    internal var customPreview = false
}
/** Immutable inputs for a document-wide citation processor pass. */
internal data class CitationExportInput(
    val items: List<CitationItem>,
    val clusters: List<org.blaykie.nativeapp.citation.processor.CitationCluster>,
    val legacyCount: Int,
)
private data class Snapshot(
    val blocks: List<Block>, val items: Map<String, CitationItem>, val nextCitation: Int,
    val nextBookmark: Int, val citations: List<Citation>, val removed: Int, val added: Int, val parts: WordParts,
)

class DocxProject private constructor(private val source: File, preview: DocxProject?) {
    constructor(source: File) : this(source, null)

    internal fun copyForBibliographyPreview(): DocxProject = DocxProject(source, this)
    private val prefix: String
    private val suffix: String
    private val tail: String
    private val bom: Boolean
    private val originalXml: String
    private val sourceMarkers: Set<String>
    private val importedMarkers: org.blaykie.nativeapp.session.ImportedMarkers
    private val blocks: MutableList<Block>
    private val history = mutableListOf<Snapshot>()
    private var parts = WordParts()
    private var known = linkedMapOf<String, CitationItem>()
    private var citationOperations = mutableListOf<Citation>()
    private var removed = 0
    private var added = 0
    private var nextCitation: Int
    private var nextBookmark: Int
    init {
        if (preview != null) {
            parts = preview.parts
            prefix = preview.prefix; suffix = preview.suffix; tail = preview.tail
            bom = preview.bom; originalXml = preview.originalXml
            blocks = preview.blocks.mapTo(mutableListOf()) { it.copy() }
            known = LinkedHashMap(preview.known)
            citationOperations = preview.citationOperations.toMutableList()
            nextCitation = preview.nextCitation; nextBookmark = preview.nextBookmark
            sourceMarkers = preview.sourceMarkers
            importedMarkers = preview.importedMarkers
        } else {
            DocxSafety.checkArchive(source)
            val bytes = ZipFile(source).use { zip ->
                DocxSafety.readDocument(zip).also { parts = WordParts.from(zip) }
            }
            bom = bytes.size >= 3 && bytes[0] == 0xef.toByte() && bytes[1] == 0xbb.toByte() && bytes[2] == 0xbf.toByte()
            val xml = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
            originalXml = xml
            val body = Regex("<w:body\\b[^>]*>").find(xml) ?: throw IllegalArgumentException("This file has no document body.")
            val lo = body.range.last + 1; val hi = xml.lastIndexOf("</w:body>")
            require(hi >= lo) { "This file has no document body." }
            prefix = xml.substring(0, lo); suffix = xml.substring(hi)
            blocks = mutableListOf()
            var cursor = lo
            for (e in children(xml, lo, hi)) { blocks += Block(e.tag, xml.substring(cursor, e.start), xml.substring(e.start, e.end)); cursor = e.end }
            tail = xml.substring(cursor, hi)
            nextBookmark = (Regex("<w:bookmarkStart\\b[^>]*\\bw:id=\"(\\d+)\"").findAll(xml).map { it.groupValues[1].toInt() }.maxOrNull() ?: 0) + 1
            sourceMarkers = presentKeys()
            importedMarkers = org.blaykie.nativeapp.session.ImportedMarkers(sourceMarkers)
            nextCitation = (bookmarkPattern.findAll(xml).map { it.groupValues[2].toInt() }.maxOrNull() ?: 0) + 1
        }
    }
    internal fun renderInput(onlyBlock: Int? = null) = org.blaykie.nativeapp.render.DocumentRenderInput(source, buildList {
        add(prefix)
        if (onlyBlock == null) blocks.forEach { add(it.gap); add(it.xml) }
        else add(blocks[onlyBlock].xml)
        add(tail); add(suffix)
    }, parts)
    internal fun paragraphMarkup(index: Int): String = blocks[index].xml
    internal fun followingTable(index: Int): String? = blocks.getOrNull(index + 1)
        ?.takeIf { it.tag == "w:tbl" }?.let { editableGrid(it.xml) }
    internal val pictureSource get() = source
    internal val pageText get() = parts.page
    val blockCount get() = blocks.size
    fun blockText(index: Int): String {
        val block = blocks[index]
        return when (block.tag) {
            "w:p" -> Paragraph(block.xml).text
            "w:tbl" -> Regex("<w:tc\\b.*?</w:tc>", RegexOption.DOT_MATCHES_ALL).findAll(block.xml).joinToString(" | ") { containerText(it.value) }
            else -> containerText(block.xml)
        }
    }
    fun blockKind(index: Int): String {
        val block = blocks[index]
        if (block.tag == "w:tbl") return "table"
        if (block.tag != "w:p") return "other"
        val style = Regex("<w:pStyle w:val=\"([^\"]+)\"").find(block.xml)?.groupValues?.get(1)
        val heading = style?.let { Regex("^heading\\s*(\\d)", RegexOption.IGNORE_CASE).find(it) }
        if (heading != null) return "heading${heading.groupValues[1]}"
        if (style != null && Regex("^(title|subtitle)", RegexOption.IGNORE_CASE).containsMatchIn(style)) return "heading1"
        val paragraph = Paragraph(block.xml)
        val runs = paragraph.segments.filter { it.kind == "text" && it.text.isNotBlank() }
        if (paragraph.text.trim().isNotEmpty() && paragraph.text.trim().length < 90 && runs.isNotEmpty() && runs.all { Regex("<w:b/>|<w:b w:val=\"(1|true)\"").containsMatchIn(it.rpr) }) return "heading2"
        return "paragraph"
    }
    private fun paragraph(index: Int): Paragraph {
        if (index !in blocks.indices || blocks[index].tag != "w:p") throw NotEditable("Blaykie can only edit paragraphs.")
        return Paragraph(blocks[index].xml)
    }
    internal val citationCount: Int get() = citationOperations.size
    fun citations(): List<Citation> = citationOperations.toList()
    /** Older BLK bookmarks carry an operation number but not the options needed to rebuild the citation. */
    fun legacyCitationCount(): Int {
        val sessionNumbers = citationOperations.map { it.number.toString() }.toSet()
        return blocks.flatMap { block -> bookmarkPattern.findAll(block.xml).map { it.groupValues[2] }.toList() }
            .filterNot { it in sessionNumbers }.toSet().size
    }
    /** Resolve active session operations in document order, rather than insertion order. */
    internal fun citationExportInput(allowMissing: Boolean = false): CitationExportInput {
        val items = bibliographyItems(allowMissing)
        require(items.map { it.key }.distinct().size == items.size) { "Ambiguous reference identifiers." }
        val operations = citationOperations.associateBy { it.number.toString() }
        val order = linkedMapOf<String, MutableList<String>>()
        blocks.forEach { block -> bookmarkPattern.findAll(block.xml).forEach { match ->
            val number = match.groupValues[2]
            if (number in operations) order.getOrPut(number) { mutableListOf() }.add(match.groupValues[1])
        } }
        val clusters = order.map { (number, markers) ->
            val citation = operations.getValue(number)
            require(markers == citation.items.map(::itemKey)) { "A session citation's bookmarks have changed." }
            require(citation.items.all { it.key in items.map(CitationItem::key) }) { "A session citation's reference is missing." }
            org.blaykie.nativeapp.citation.processor.CitationCluster(number, citation.items.map { it.key }, citation.style,
                citation.page, citation.prefix, citation.options.label.name.lowercase(), citation.options.suffix, citation.options.omitAuthor)
        }
        return CitationExportInput(items, clusters, legacyCitationCount())
    }
    fun editSummary(): Pair<Int, Int> = removed to added
    private fun snapshot() = Snapshot(blocks.toList(), known.toMap(), nextCitation, nextBookmark, citationOperations.toList(), removed, added, parts)
    private fun change(index: Int, xml: String, previous: Snapshot, refresh: Boolean = false) {
        blocks[index] = blocks[index].copy(xml = xml)
        if (citationOperations.any { it.block == index }) {
            val present = bookmarkPattern.findAll(xml).map { it.groupValues[2] }.toSet()
            citationOperations.removeAll { it.block == index && it.number.toString() !in present }
        }
        history += previous
        if (refresh) {
            try {
                refreshApaLabels(blocks, citationOperations)
            } catch (failure: Exception) {
                undo()
                throw failure
            }
        }
    }
    fun insertCitation(block: Int, start: Int, end: Int, items: List<CitationItem>, style: String = "parenthetical", page: String = "", prefix: String = "", previewText: String? = null, options: CitationOptions = CitationOptions(), documentApa: Boolean = true): Int {
        val chosen = items.distinctBy { it.key }.map(importedMarkers::allocate)
        require(chosen.isNotEmpty()) { "Choose at least one reference." }
        val para = paragraph(block)
        if (start < 0 || end < start || end > para.text.length) throw NotEditable("Position is outside the paragraph.")
        val before = para.text.getOrNull(start - 1); val after = para.text.getOrNull(end)
        val lead = if (before != null && !before.isWhitespace() && before !in "([{\u201c\u2018\"'/\u2014") " " else ""
        val trail = if (after != null && (after.isLetterOrDigit() || after in "([{\u201c\u2018")) " " else ""
        val ids = chosen.indices.map { nextBookmark + it }
        val rpr = para.format(start, end)
        val marks = chosen.zip(ids).joinToString("") { (item, id) -> "<w:bookmarkStart w:id=\"$id\" w:name=\"BLK_${itemKey(item)}_$nextCitation\"/>" }
        if (previewText != null) require(previewText.isNotBlank() && previewText.length <= 100_000) { "Invalid citation preview" }
        val locator = citationField(page, 64).trim()
        val leadIn = citationField(prefix, 160).trim()
        val extra = options.normalized(style, locator)
        val citationText = previewText ?: CitationFormatting.citationText(chosen, style, locator, leadIn, options = extra)
        val replacement = makeRun(rpr, lead) + marks + makeRun(rpr, citationText) + ids.reversed().joinToString("") { "<w:bookmarkEnd w:id=\"$it\"/>" } + makeRun(rpr, trail)
        val newXml = para.replace(start, end, replacement)
        val old = snapshot(); chosen.forEach { known[itemKey(it)] = it }; val number = nextCitation++
        citationOperations.add(Citation(number, chosen.map { it.key }, citationText).apply {
            customPreview = previewText != null
            this.items = chosen; this.style = style; this.page = locator; this.prefix = leadIn; this.options = extra
            this.block = block; position = start; leadingSpace = lead.isNotEmpty(); trailingSpace = trail.isNotEmpty()
        })
        nextBookmark += chosen.size
        change(block, newXml, old, refresh = documentApa)
        return number
    }
    internal fun citationPosition(block: Int, number: Int): Int? = paragraph(block).citationRange(number)?.first

    internal fun editCitation(block: Int, number: Int, style: String, page: String, prefix: String,
                              options: CitationOptions, previewText: String? = null, documentApa: Boolean = true): String {
        val index = citationOperations.indexOfFirst { it.block == block && it.number == number }
        if (index < 0) throw NotEditable("The original citation options are unavailable.")
        val prior = citationOperations[index]
        val para = paragraph(block)
        val (start, end) = para.citationRange(number) ?: throw NotEditable("This citation cannot be edited safely.")
        val locator = citationField(page, 64).trim()
        val lead = citationField(prefix, 160).trim()
        val extra = options.normalized(style, locator)
        if (previewText != null) require(previewText.isNotBlank() && previewText.length <= 100_000) { "Invalid citation preview" }
        val text = previewText ?: CitationFormatting.citationText(prior.items, style, locator, lead, options = extra)
        val newXml = para.replace(start, end, makeRun(para.format(start, end), text))
        val previous = snapshot()
        citationOperations[index] = Citation(number, prior.keys, text).apply {
            customPreview = previewText != null
            items = prior.items; this.style = style; this.page = locator; this.prefix = lead; this.options = extra
            this.block = block; position = start; leadingSpace = prior.leadingSpace; trailingSpace = prior.trailingSpace
        }
        change(block, newXml, previous, refresh = documentApa)
        return citationOperations[index].text
    }

    /** Remove the complete tagged citation, never a guessed substring of paragraph text. */
    internal fun removeCitation(block: Int, number: Int, documentApa: Boolean = true) {
        val para = paragraph(block)
        val (start, end) = para.citationRange(number) ?: throw NotEditable("This citation cannot be removed safely.")
        val inserted = citationOperations.firstOrNull { it.number == number && it.block == block }
        val from = if (inserted?.leadingSpace == true && para.text.getOrNull(start - 1) == ' ') start - 1 else start
        val to = if (inserted?.trailingSpace == true && para.text.getOrNull(end) == ' ') end + 1 else end
        deleteRange(block, from, to, tidy = inserted == null, documentApa = documentApa)
        citationOperations.removeAll { it.number == number && it.block == block }
    }
    fun deleteRange(block: Int, start: Int, end: Int, tidy: Boolean = true, documentApa: Boolean = true) {
        val para = paragraph(block)
        var from = start
        if (tidy && from > 0 && from <= para.text.length && para.text[from - 1] == ' ' && (end == para.text.length || (end in para.text.indices && para.text[end] in " .,;:!?)"))) from--
        val updated = if (from == end) blocks[block].xml else para.replace(from, end, "")
        val cleaned = dropEmptyBookmarks(updated)
        val old = snapshot()
        removed += end - from
        change(block, cleaned, old, refresh = documentApa && bookmarkPattern.containsMatchIn(old.blocks[block].xml))
    }
    /** Atomically apply all paragraph changes as one undoable operation. */
    fun applyTextEdit(block: Int, newText: String, patches: List<TextPatch> = emptyList(), documentApa: Boolean = true): Boolean {
        val original = paragraph(block).text
        if (original == newText && patches.isEmpty()) return false
        val steps = patches.ifEmpty {
            textChanges(original, newText).asReversed().map { TextPatch(it.start, it.end, it.text) }
        }
        val result = editedText(blocks[block].xml, newText, steps)
        if (result.xml == blocks[block].xml) return false
        val old = snapshot()
        removed += result.removed
        added += result.added
        change(block, result.xml, old, refresh = documentApa &&
            bookmarkPattern.findAll(old.blocks[block].xml).count() != bookmarkPattern.findAll(result.xml).count())
        return true
    }
    fun replaceText(block: Int, start: Int, end: Int, text: String) {
        require(!text.any { it == '\n' || it == '\r' || it == '\t' })
        val para = paragraph(block)
        val xml = para.replace(start, end, makeRun(para.format(start, end), text))
        val old = snapshot()
        removed += end - start; added += text.length
        change(block, xml, old)
    }
    internal fun searchSnapshot(): List<Block> = blocks.toList()

    internal fun applyWordEdit(index: Int, op: WordEdit): Boolean {
        if (op.tool == WordTool.Picture || op.tool == WordTool.InsertTable || op.tool == WordTool.EditTable) {
            val change = objectChange(blocks, index, op)
            if (change.replace && blocks[index + 1] == change.block) return false
            val next = if (op.tool == WordTool.Picture) {
                val image = InsertedPicture.parse(op.value)
                require(image.id !in parts.pictures)
                parts.copy(pictures = parts.pictures + (image.id to image))
            } else parts
            history += snapshot()
            parts = next
            if (change.replace) blocks[index + 1] = change.block else {
                blocks.add(index + 1, change.block)
                if (change.trailingParagraph) blocks.add(index + 2, Block("w:p", "", "<w:p/>"))
                citationOperations = citationOperations.mapTo(mutableListOf()) { it.shiftedAfter(index, change.delta) }
            }
            return true
        }
        if (op.tool.pageTool) {
            val change = editLayout(blocks, parts.page, op, "http://purl.oclc.org/ooxml/wordprocessingml/main" in prefix)
            val last = blocks.lastOrNull()?.takeIf { it.tag == "w:sectPr" }
            if (change.section == last?.xml && change.text == parts.page) return false
            history += snapshot()
            if (last != null) blocks[blocks.lastIndex] = last.copy(xml = change.section)
            else blocks += Block("w:sectPr", "", change.section)
            parts = parts.copy(page = change.text)
            return true
        }
        val id = if (op.tool == WordTool.ListStyle) parts.listId(blocks, index, op.value) else 0
        val result = wordChange(blocks, index, op, id)
        if (result.consumed == result.paragraphs.size &&
            result.paragraphs.indices.all { result.paragraphs[it] == blocks[index + it].xml }) return false
        val previous = snapshot()
        parts = parts.withEdit(op, id)
        val delta = result.paragraphs.size - result.consumed
        val gaps = blocks.subList(index, index + result.consumed).map { it.gap }
        blocks.subList(index, index + result.consumed).clear()
        blocks.addAll(index, result.paragraphs.mapIndexed { i, xml -> Block("w:p", gaps.getOrNull(i).orEmpty(), xml) })
        if (delta != 0) citationOperations = citationOperations.afterParagraphEdit(index, delta, result)
        if (op.tool == WordTool.Replace || op.tool == WordTool.Break) {
            removed += op.end - op.start
            added += op.value.length
        }
        history += previous
        return true
    }

    fun undo(): Boolean {
        if (history.isEmpty()) return false
        val snap = history.removeAt(history.lastIndex)
        parts = snap.parts
        blocks.clear(); blocks.addAll(snap.blocks)
        known = LinkedHashMap(snap.items); nextCitation = snap.nextCitation; nextBookmark = snap.nextBookmark
        citationOperations = snap.citations.toMutableList(); removed = snap.removed; added = snap.added
        return true
    }
    fun presentKeys(): Set<String> = blocks.flatMap { bookmarkPattern.findAll(it.xml).map { m -> m.groupValues[1] }.toList() }.toSet()
    private fun itemKey(item: CitationItem) = item.key.replace(Regex("[^A-Za-z0-9]"), "").uppercase().take(12).ifEmpty { "ITEM" }
    fun existingReferenceHeadings(): List<Int> {
        val names = setOf("references", "reference list", "bibliography", "works cited")
        return blocks.indices.filter { blocks[it].tag == "w:p" && blockText(it).trim().lowercase() in names }
    }
    fun hasBlaykieBibliography(): Boolean = originalXml.contains("BLK_BIBLIOGRAPHY")
    fun hasTrackedChanges(): Boolean = Regex("<w:(ins|del)\\b").containsMatchIn(originalXml)
    fun hasZoteroFields(): Boolean = Regex("ZOTERO_ITEM|ZOTERO_BIBL|CSL_CITATION|CSL_BIBLIOGRAPHY").containsMatchIn(originalXml)
    fun missingKeys(): Set<String> = presentKeys() - known.keys
    fun registerItems(items: List<CitationItem>) { items.forEach { known[itemKey(it)] = it } }
    private fun bodyRuns(): List<Pair<Block, Segment>> = blocks.filter { it.tag == "w:p" }.flatMap { block ->
        Paragraph(block.xml).segments.filter { it.kind == "text" && it.text.codePointCount(0, it.text.length) >= 30 }.map { block to it }
    }
    private fun lineSpacing(line: String): Int = when (line) {
        "match" -> bodyRuns().mapNotNull { (block, _) -> Regex("<w:spacing\\b[^>]*\\bw:line=\"(\\d+)\"").find(block.xml)?.groupValues?.get(1)?.toIntOrNull() }
            .groupingBy { it }.eachCount().entries.maxByOrNull { it.value }?.key ?: 240
        "1.5" -> 360
        "double" -> 480
        else -> throw IllegalArgumentException("Invalid line spacing")
    }
    internal fun bibliographyPreview() = apaReferenceList(bibliographyItems(false))

    private fun bibliographyItems(allowMissing: Boolean): List<CitationItem> {
        val present = presentKeys()
        require(allowMissing || present.all { it in known }) { "References for existing citations are needed." }
        return present.sorted().mapNotNull { known[it] }
    }

    private fun bibliography(section: BibliographySection, bookmark: Int, line: String): String {
        val spacing = "<w:spacing w:before=\"0\" w:after=\"0\" w:line=\"${lineSpacing(line)}\" w:lineRule=\"auto\"/>"
        val base = bodyRuns().firstOrNull()?.second?.rpr.orEmpty()
        val fonts = Regex("<w:rFonts\\b[^>]*/>").find(base)?.value.orEmpty()
        val size = Regex("<w:sz\\b[^>]*/>").find(base)?.value.orEmpty() + Regex("<w:szCs\\b[^>]*/>").find(base)?.value.orEmpty()
        fun run(text: String, italic: Boolean = false, bold: Boolean = false) = makeRun("<w:rPr>$fonts${if (bold) "<w:b/>" else ""}${if (italic) "<w:i/>" else ""}$size</w:rPr>", text)
        val heading = "<w:p><w:pPr><w:pageBreakBefore/>$spacing<w:jc w:val=\"center\"/></w:pPr>${run(section.heading, bold = true)}</w:p>"
        val entries = section.references.entries.joinToString("") { entry ->
            val runs = entry.joinToString("") { part ->
                val properties = "<w:rPr>$fonts${if (part.bold) "<w:b/>" else ""}${if (part.italic) "<w:i/>" else ""}${if (part.underline) "<w:u w:val=\"single\"/>" else ""}${if (part.smallCaps) "<w:smallCaps/>" else ""}$size</w:rPr>"
                makeRun(properties, part.text)
            }
            val indent = if (section.references.hangingIndent) "<w:ind w:left=\"720\" w:hanging=\"720\"/>" else ""
            val entrySpacing = section.references.entrySpacing
            if (entrySpacing != null) require(entrySpacing.isFinite() && entrySpacing in 0.0..100.0) { "Invalid bibliography spacing" }
            // CSL entry-spacing is a count of line-heights; the user's line choice wins.
            // afterLines preserves a relative measure; after is a 12pt-compatible fallback.
            val after = entrySpacing?.let { (it * lineSpacing(line)).toInt() } ?: 0
            val afterLines = entrySpacing?.takeIf { it > 0.0 }?.let { " w:afterLines=\"${(it * lineSpacing(line) * 100 / 240).toInt()}\"" }.orEmpty()
            val entryProperties = "<w:spacing w:before=\"0\" w:after=\"$after\"$afterLines w:line=\"${lineSpacing(line)}\" w:lineRule=\"auto\"/>"
            "<w:p><w:pPr>$entryProperties$indent</w:pPr>$runs</w:p>"
        }
        return "<w:bookmarkStart w:id=\"$bookmark\" w:name=\"BLK_BIBLIOGRAPHY\"/>$heading$entries<w:bookmarkEnd w:id=\"$bookmark\"/>"
    }
    fun buildXml(line: String = "match", allowMissing: Boolean = false, options: BibliographyOptions = BibliographyOptions()): String = buildXmlInternal(line, allowMissing, null, options)
    internal fun buildXmlWithProcessor(line: String, allowMissing: Boolean, result: org.blaykie.nativeapp.citation.processor.BibliographyResult, options: BibliographyOptions = BibliographyOptions()): String = buildXmlInternal(line, allowMissing, result, options)
    private fun buildXmlInternal(line: String, allowMissing: Boolean, result: org.blaykie.nativeapp.citation.processor.BibliographyResult?, options: BibliographyOptions): String {
        val input = if (result != null) citationExportInput(allowMissing || !options.enabled) else null
        if (input != null) {
            require(result!!.citations.map { it.id } == input.clusters.map { it.id }) { "Citation results do not match the document." }
            val ids = result.entries.flatMap { it.itemIds }
            require(ids.size == input.items.size && ids.toSet() == input.items.map { it.key }.toSet()) { "Bibliography results do not match the document." }
        }
        val items = bibliographyItems(allowMissing || !options.enabled)
        val labels = CitationFormatting.Labels(items)
        var joined = prefix + blocks.joinToString("") { it.gap + it.xml } + tail + suffix
        for (citation in citationOperations) {
            val first = citation.items.firstOrNull() ?: continue
            val name = "BLK_${itemKey(first)}_${citation.number}"
            val pattern = Regex("(<w:bookmarkStart w:id=\"\\d+\" w:name=\"${Regex.escape(name)}\"/>(?:<w:bookmarkStart [^>]*/>)*<w:r>(?:<w:rPr>.*?</w:rPr>)?<w:t xml:space=\"preserve\">)(.*?)(</w:t></w:r>)", RegexOption.DOT_MATCHES_ALL)
            val replacement = result?.citations?.firstOrNull { it.id == citation.number.toString() }
            if (result != null && replacement == null) continue
            val fresh = escape(replacement?.text ?: CitationFormatting.citationText(citation.items, citation.style, citation.page, citation.prefix, labels, citation.options))
            val matches = pattern.findAll(joined).toList()
            if (result != null) require(matches.size == 1 && replacement!!.text.isNotBlank()) { "Cannot safely replace a session citation." }
            matches.firstOrNull()?.let { match ->
                joined = joined.replaceRange(match.range, match.groupValues[1] + fresh + match.groupValues[3])
            }
        }
        val section = if (options.enabled) (result?.referenceList() ?: apaReferenceList(items)).section(options) else null
        if (section == null) {
            if (!joined.contains("BLK_BIBLIOGRAPHY")) return joined
            // Preserve the earlier list when lookup failed or the source had no
            // markers. A deliberate removal of the last citation clears our list.
            if (options.enabled && (sourceMarkers.isEmpty() || presentKeys().isNotEmpty())) return joined
        }
        val bodyOpen = Regex("<w:body\\b[^>]*>").find(joined) ?: throw IllegalArgumentException("Missing body")
        val lo = bodyOpen.range.last + 1; val hi = joined.lastIndexOf("</w:body>")
        val rebuilt = mutableListOf<Block>(); var cursor = lo
        for (element in children(joined, lo, hi)) {
            rebuilt += Block(element.tag, joined.substring(cursor, element.start), joined.substring(element.start, element.end))
            cursor = element.end
        }
        val tailGap = joined.substring(cursor, hi)
        val maxId = Regex("<w:bookmarkStart\\b[^>]*\\bw:id=\"(\\d+)\"").findAll(joined).map { it.groupValues[1].toInt() }.maxOrNull() ?: 0
        val bibliography = section?.let { bibliography(it, maxId + 1, line) }.orEmpty()
        val body = replaceBibliography(rebuilt.map { BibliographyBlock(it.tag, it.gap, it.xml) }, bibliography)
        return joined.substring(0, lo) + body + tailGap + joined.substring(hi)
    }
    fun export(target: File, line: String = "match", allowMissing: Boolean = false, options: BibliographyOptions = BibliographyOptions()) = exportInternal(target, line, allowMissing, null, options)
    internal fun exportWithProcessor(target: File, line: String, allowMissing: Boolean, result: org.blaykie.nativeapp.citation.processor.BibliographyResult, options: BibliographyOptions = BibliographyOptions()) = exportInternal(target, line, allowMissing, result, options)
    private fun exportInternal(target: File, line: String, allowMissing: Boolean, result: org.blaykie.nativeapp.citation.processor.BibliographyResult?, options: BibliographyOptions) {
        require(source.canonicalFile != target.canonicalFile) { "Choose a different file name. The original is never changed." }
        if (target.exists()) {
            // Reflection keeps java.nio.file (API 26) optional on Android 24/25.
            val sameFile = try {
                val pathClass = Class.forName("java.nio.file.Path")
                val toPath = File::class.java.getMethod("toPath")
                val files = Class.forName("java.nio.file.Files")
                files.getMethod("isSameFile", pathClass, pathClass).invoke(null, toPath.invoke(source), toPath.invoke(target)) as Boolean
            } catch (_: Exception) { true } // Fail closed when identity cannot be verified.
            require(!sameFile) { "Choose a different file name. The original is never changed." }
        }
        val text = buildXmlInternal(line, allowMissing, result, options)
        writeEditedPackage(source, target, text, bom, parts)
    }
}
