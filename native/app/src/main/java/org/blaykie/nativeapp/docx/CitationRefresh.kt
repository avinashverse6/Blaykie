package org.blaykie.nativeapp.docx

/** Refresh only session-owned APA runs. Each update belongs to the same Undo
 * snapshot as the insertion or removal. Never rewrite CSL or imported text. */
internal fun refreshApaLabels(blocks: MutableList<Block>, operations: MutableList<Citation>) {
    if (operations.isEmpty()) return
    val items = operations.flatMap { it.items }.associateBy { it.key }.toSortedMap().values.toList()
    val labels = CitationFormatting.Labels(items)
    operations.forEachIndexed { index, citation ->
        if (citation.customPreview) return@forEachIndexed
        val fresh = CitationFormatting.citationText(citation.items, citation.style, citation.page,
            citation.prefix, labels, citation.options)
        if (fresh == citation.text) return@forEachIndexed
        val block = blocks[citation.block]
        val p = Paragraph(block.xml)
        val (start, end) = p.citationRange(citation.number)
            ?: throw NotEditable("Could not locate a citation for updating.")
        if (p.text.substring(start, end) != citation.text)
            throw NotEditable("The citation text has changed. Check it before continuing.")
        val xml = p.replace(start, end, makeRun(p.format(start, end), fresh))
        blocks[citation.block] = block.copy(xml = xml)
        operations[index] = citation.revised(citation.block, fresh)
    }
}
