package org.blaykie.nativeapp.docx

import org.blaykie.nativeapp.render.readPageSetup

internal val sectionOrder = ("headerReference footerReference footnotePr endnotePr type pgSz pgMar paperSrc " +
    "pgBorders lnNumType pgNumType cols formProt vAlign noEndnote titlePg textDirection bidi rtlGutter docGrid printerSettings sectPrChange").split(' ')

internal val WordTool.pageTool: Boolean get() = when (this) {
    WordTool.Layout, WordTool.Header, WordTool.Footer, WordTool.PageNumber -> true
    else -> false
}

internal data class PageText(val header: String = "", val footer: String = "", val numbers: Boolean = false) {
    fun active(kind: String) = if (kind == "header") header.isNotEmpty() else footer.isNotEmpty() || numbers
    fun xml(kind: String, ns: String): String {
        val top = kind == "header"
        val tag = if (top) "hdr" else "ftr"
        val text = if (top) header else footer
        val content = makeRun("", text + if (!top && numbers && text.isNotEmpty()) "   " else "")
        val page = if (!top && numbers) """<w:fldSimple w:instr=" PAGE "><w:r><w:t>1</w:t></w:r></w:fldSimple>""" else ""
        val alignment = if (top) "left" else "center"
        return """<w:$tag xmlns:w="$ns"><w:p><w:pPr><w:jc w:val="$alignment"/></w:pPr>$content$page</w:p></w:$tag>"""
    }
}

internal const val HEADER_ID = "rIdBlaykieHeader"
internal const val FOOTER_ID = "rIdBlaykieFooter"

internal data class PageChange(val section: String, val text: PageText)

internal fun editLayout(blocks: List<Block>, previous: PageText, op: WordEdit, strict: Boolean): PageChange {
    val last = blocks.lastOrNull()?.takeIf { it.tag == "w:sectPr" }
    if (blocks.any { it !== last && "<w:sectPr" in it.xml } || last?.xml?.contains("<w:sectPrChange") == true)
        throw NotEditable("Page layout changes are available for single-section documents.")
    var xml = last?.xml ?: "<w:sectPr/>"
    if (xml.endsWith("/>")) xml = xml.dropLast(2) + "></w:sectPr>"
    val value = op.value
    if (op.tool == WordTool.Layout) {
        val word = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
        val rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        // Read only dimensions. Vendor extensions elsewhere in sectPr can use prefixes
        // declared at the document root, and must survive layout changes verbatim.
        val settings = children(xml, tagPattern.find(xml)!!.range.last + 1, xml.lastIndexOf("</w:sectPr>"))
            .filter { it.tag == "w:pgSz" || it.tag == "w:pgMar" }
            .joinToString("") { xml.substring(it.start, it.end) }
        val setup = try {
            val parsed = SafeDocumentXml.parseSnapshot("""<w:sectPr xmlns:w="$word" xmlns:r="$rel">$settings</w:sectPr>""", 65536)
            readPageSetup(parsed.documentElement)
        } catch (_: Exception) { throw NotEditable("This file uses unsupported page settings.") }
        if (value in setOf("narrow", "normal", "wide")) {
            val side = when (value) { "narrow" -> 720; "wide" -> 2880; else -> 1440 }
            val edge = minOf(side, 1440)
            if (side * 2 + 720 > setup.widthTwips || edge * 2 + 720 > setup.heightTwips)
                throw NotEditable("Margins leave too little space on this paper size.")
            val margins = mutableMapOf("top" to edge.toString(), "bottom" to edge.toString(),
                "left" to side.toString(), "right" to side.toString())
            if ("<w:pgMar" !in xml) margins.putAll(mapOf("header" to "720", "footer" to "720", "gutter" to "0"))
            xml = property(xml, "sectPr", "pgMar", margins)
        } else {
            require(value in setOf("portrait", "landscape", "a4", "letter"))
            val landscape = when (value) {
                "portrait" -> false
                "landscape" -> true
                else -> setup.landscape
            }
            val (short, long) = when (value) {
                "a4" -> 11906 to 16838
                "letter" -> 12240 to 15840
                else -> minOf(setup.widthTwips, setup.heightTwips) to maxOf(setup.widthTwips, setup.heightTwips)
            }
            val (width, height) = if (landscape) long to short else short to long
            if (width < setup.leftTwips + setup.rightTwips + 720 || height < setup.topTwips + setup.bottomTwips + 720)
                throw NotEditable("Choose smaller margins first.")
            xml = property(xml, "sectPr", "pgSz", mapOf("w" to width.toString(), "h" to height.toString(),
                "orient" to if (landscape) "landscape" else "portrait"), setOf("code"))
        }
        return PageChange(xml, previous)
    }
    require(value.length <= 200 && value.none { it.isISOControl() || it == '\uFFFE' || it == '\uFFFF' } &&
        Charsets.UTF_8.newEncoder().canEncode(value))
    val next = when (op.tool) {
        WordTool.Header -> previous.copy(header = value)
        WordTool.Footer -> previous.copy(footer = value)
        WordTool.PageNumber -> previous.copy(numbers = value.toBooleanStrict())
        else -> error("Invalid page edit")
    }
    val kind = if (op.tool == WordTool.Header) "header" else "footer"
    val id = if (kind == "header") HEADER_ID else FOOTER_ID
    val rel = if (strict) "http://purl.oclc.org/ooxml/officeDocument/relationships"
        else "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    val ref = """<w:${kind}Reference w:type="default" xmlns:r="$rel" r:id="$id"/>"""
    if (previous.active(kind)) xml = xml.replace(ref, "")
    if ("<w:${kind}Reference" in xml)
        throw NotEditable("This file already has a $kind. Its original layout is protected.")
    if (next.active(kind)) {
        val children = children(xml, tagPattern.find(xml)!!.range.last + 1, xml.lastIndexOf("</w:sectPr>"))
        val at = children.firstOrNull { kind == "header" || it.tag != "w:headerReference" }?.start ?: xml.lastIndexOf("</w:sectPr>")
        xml = xml.replaceRange(at, at, ref)
    }
    return PageChange(xml, next)
}
