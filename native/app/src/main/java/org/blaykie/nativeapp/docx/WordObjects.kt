package org.blaykie.nativeapp.docx

internal const val MAX_TABLE_ROWS = 20
internal const val MAX_TABLE_COLUMNS = 6
internal const val MAX_CELL_TEXT = 500

/** Tabs and line breaks delimit cells. Only single-line text is accepted from the grid. */
internal fun tableXml(value: String): String {
    require(value.length <= MAX_TABLE_ROWS * MAX_TABLE_COLUMNS * (MAX_CELL_TEXT + 1))
    val rows = value.split('\n').map { it.split('\t') }
    val columns = rows.first().size
    require(rows.size in 1..MAX_TABLE_ROWS && columns in 1..MAX_TABLE_COLUMNS)
    val width = 9000 / columns
    return buildString {
        append("""<w:tbl><w:tblPr><w:tblW w:w="5000" w:type="pct"/><w:tblBorders>""")
        for (side in listOf("top", "left", "bottom", "right", "insideH", "insideV"))
            append("""<w:$side w:val="single" w:sz="4" w:color="808080"/>""")
        append("</w:tblBorders></w:tblPr><w:tblGrid>")
        repeat(columns) { append("""<w:gridCol w:w="$width"/>""") }
        append("</w:tblGrid>")
        for (row in rows) {
            require(row.size == columns)
            append("<w:tr>")
            for (cell in row) {
                require(cell.length <= MAX_CELL_TEXT && cell.none { it.isISOControl() || it == '\uFFFE' || it == '\uFFFF' } &&
                    Charsets.UTF_8.newEncoder().canEncode(cell))
                append("""<w:tc><w:tcPr><w:tcW w:w="${5000 / columns}" w:type="pct"/></w:tcPr><w:p>""")
                append(makeRun("", cell))
                append("</w:p></w:tc>")
            }
            append("</w:tr>")
        }
        append("</w:tbl>")
    }
}

/** Never flatten imported tables containing styles, merged cells, bookmarks or embedded objects. */
internal fun editableGrid(xml: String): String? {
    if (xml.length > 400000 || !xml.startsWith("<w:tbl><w:tblPr>")) return null
    val rows = xml.split("<w:tr>", limit = MAX_TABLE_ROWS + 2).drop(1)
    if (rows.size !in 1..MAX_TABLE_ROWS) return null
    val value = rows.joinToString("\n") { row ->
        row.split("<w:tc>", limit = MAX_TABLE_COLUMNS + 2).drop(1)
            .joinToString("\t") { cell -> containerText(cell.substringBefore("</w:tc>")) }
    }
    return value.takeIf { runCatching { tableXml(it) }.getOrNull() == xml }
}

internal data class ObjectChange(val block: Block, val replace: Boolean, val trailingParagraph: Boolean) {
    val delta get() = if (replace) 0 else if (trailingParagraph) 2 else 1
}

internal fun objectChange(blocks: List<Block>, index: Int, op: WordEdit): ObjectChange {
    val anchor = blocks.getOrNull(index)
    if (anchor?.tag != "w:p" || "<w:sectPr" in anchor.xml) throw NotEditable("Choose a paragraph within a section.")
    val following = blocks.getOrNull(index + 1)
    val replace = op.tool == WordTool.EditTable
    if (replace && (following?.tag != "w:tbl" || editableGrid(following.xml) == null))
        throw NotEditable("This table contains features the simple grid cannot edit.")
    if (op.tool == WordTool.Picture) {
        val image = InsertedPicture.parse(op.value)
        return ObjectChange(Block("w:p", "", image.paragraph()), false, following?.tag != "w:p")
    }
    val block = Block("w:tbl", if (replace) following!!.gap else "", tableXml(op.value))
    return ObjectChange(block, replace, following?.tag != "w:p")
}
