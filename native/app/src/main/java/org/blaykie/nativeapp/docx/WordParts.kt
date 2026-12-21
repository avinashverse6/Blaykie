package org.blaykie.nativeapp.docx

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import org.w3c.dom.Element

private const val WORD_NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
private const val REL_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
private const val PACKAGE_NS = "http://schemas.openxmlformats.org/package/2006/relationships"
private const val TYPES_NS = "http://schemas.openxmlformats.org/package/2006/content-types"
private const val SUPPORT_LIMIT = 2 * 1024 * 1024

private fun Element.elements(name: String): List<Element> {
    val nodes = getElementsByTagNameNS(namespaceURI, name)
    return List(nodes.length) { nodes.item(it) as Element }
}

private fun Element.append(name: String, vararg attrs: Pair<String, String>): Element {
    val word = namespaceURI == WORD_NS || namespaceURI == "http://purl.oclc.org/ooxml/wordprocessingml/main"
    val child = ownerDocument.createElementNS(namespaceURI, if (word) "w:$name" else name)
    for ((key, value) in attrs) {
        if (word) child.setAttributeNS(namespaceURI, "w:$key", value) else child.setAttribute(key, value)
    }
    appendChild(child)
    return child
}

private fun ZipFile.root(path: String, name: String, ns: String): Element {
    val entry = getEntry(path)
    val xml = if (entry != null) getInputStream(entry).use { SafeDocumentXml.parse(it, SUPPORT_LIMIT, path).second }
        else SafeDocumentXml.parseSnapshot("""<$name xmlns="$ns"/>""", SUPPORT_LIMIT)
    return xml.documentElement.also { require(it.localName == name && it.namespaceURI == ns) { "Unsupported $path" } }
}

private fun Element.bytes(): ByteArray {
    val bytes = ByteArrayOutputStream()
    TransformerFactory.newInstance().newTransformer().transform(DOMSource(ownerDocument), StreamResult(bytes))
    require(bytes.size() <= SUPPORT_LIMIT) { "Formatting part is too large." }
    return bytes.toByteArray()
}

/** Immutable additions travel with the same undo snapshot as the edited paragraphs. */
internal data class WordParts(
    val firstId: Int = 1,
    val page: PageText = PageText(),
    val pictures: Map<String, InsertedPicture> = emptyMap(),
    val lists: Map<Int, String> = emptyMap(),
    val headings: Set<Int> = emptySet(),
) {
    companion object {
        fun from(zip: ZipFile): WordParts {
            val entry = zip.getEntry("word/numbering.xml") ?: return WordParts()
            return try {
                val root = zip.getInputStream(entry).use { SafeDocumentXml.parse(it, SUPPORT_LIMIT, entry.name).second.documentElement }
                val max = root.elements("num").maxOfOrNull { it.getAttributeNS(root.namespaceURI, "numId").toInt() } ?: 0
                WordParts(if (max in 0..Int.MAX_VALUE - 10001) max + 1 else -1)
            } catch (_: Exception) { WordParts(-1) }
        }
    }

    fun listId(blocks: List<Block>, index: Int, kind: String): Int {
        if (kind == "none") return 0
        require(kind == "bullet" || kind == "decimal")
        if (firstId < 1 || lists.size >= 10000) throw NotEditable("Cannot safely extend this document's numbering.")
        for (i in index downTo index - 1) {
            val xml = blocks.getOrNull(i)?.takeIf { it.tag == "w:p" }?.xml ?: continue
            val id = generatedId.find(xml)?.groupValues?.get(1)?.toIntOrNull()
            if (id != null && lists[id] == kind) return id
        }
        return firstId + lists.size
    }

    fun withEdit(op: WordEdit, id: Int) = when {
        op.tool == WordTool.ListStyle && id > 0 && id !in lists -> copy(lists = lists + (id to op.value))
        op.tool == WordTool.Heading && op.value != "0" -> copy(headings = headings + op.value.toInt())
        else -> this
    }

    fun augment(name: String, original: Element?, ns: String): Element? {
        val styles = name == "styles.xml" && headings.isNotEmpty()
        val numbering = name == "numbering.xml" && lists.isNotEmpty()
        if (!styles && !numbering) return original
        val tag = name.substringBefore('.')
        val root = original ?: SafeDocumentXml.parseSnapshot("""<w:$tag xmlns:w="$ns"/>""", 1024).documentElement
        require(root.localName == tag && root.namespaceURI == ns)
        if (styles) {
            val ids = root.elements("style").map { it.getAttributeNS(ns, "styleId") }.toSet()
            if (original == null) {
                root.append("style", "type" to "paragraph", "default" to "1", "styleId" to "Normal")
                    .append("name", "val" to "Normal")
            }
            for (level in headings) {
                if ("Heading$level" in ids) continue
                val style = root.append("style", "type" to "paragraph", "styleId" to "Heading$level")
                style.append("name", "val" to "heading $level")
                if (original == null || "Normal" in ids) {
                    style.append("basedOn", "val" to "Normal")
                    style.append("next", "val" to "Normal")
                }
                style.append("qFormat")
                val p = style.append("pPr")
                p.append("keepNext")
                p.append("outlineLvl", "val" to (level - 1).toString())
                val r = style.append("rPr")
                r.append("b")
                r.append("bCs")
                val size = listOf("36", "32", "28")[level - 1]
                r.append("sz", "val" to size)
                r.append("szCs", "val" to size)
            }
        } else {
            val used = root.elements("abstractNum").mapTo(mutableSetOf()) { it.getAttributeNS(ns, "abstractNumId").toInt() }
            val existing = root.elements("num")
            val ids = existing.map { it.getAttributeNS(ns, "numId").toInt() }.toSet()
            val last = root.elements("numIdMacAtCleanup").firstOrNull()
            val definitions = lists.values.distinct().associateWith { kind ->
                val key = generateSequence(0) { it + 1 }.first { it !in used }
                used.add(key)
                val def = root.append("abstractNum", "abstractNumId" to key.toString())
                root.insertBefore(def, existing.firstOrNull() ?: last)
                def.append("multiLevelType", "val" to "singleLevel")
                val level = def.append("lvl", "ilvl" to "0")
                level.append("start", "val" to "1")
                level.append("numFmt", "val" to kind)
                level.append("lvlText", "val" to if (kind == "bullet") "•" else "%1.")
                level.append("lvlJc", "val" to "left")
                level.append("pPr").append("ind", "left" to "720", "hanging" to "360")
                key
            }
            for ((id, kind) in lists) {
                require(id !in ids)
                val num = root.append("num", "numId" to id.toString())
                num.append("abstractNumId", "val" to definitions.getValue(kind).toString())
                if (last != null) root.insertBefore(num, last)
            }
        }
        return root
    }

    fun export(zip: ZipFile, document: String): MutableMap<String, ByteArray> {
        val parts = mutableMapOf<String, ByteArray>()
        if (lists.isEmpty() && headings.isEmpty() && page == PageText() && pictures.isEmpty()) return parts
        val ns = if ("http://purl.oclc.org/ooxml/wordprocessingml/main" in document.substringBefore("<w:body"))
            "http://purl.oclc.org/ooxml/wordprocessingml/main" else WORD_NS
        val relBase = if (ns == WORD_NS) REL_NS else "http://purl.oclc.org/ooxml/officeDocument/relationships"
        val relPath = "word/_rels/document.xml.rels"
        val types = zip.root("[Content_Types].xml", "Types", TYPES_NS)
        val rels = zip.root(relPath, "Relationships", PACKAGE_NS)
        for (kind in listOf("styles", "numbering")) {
            if (kind == "styles" && headings.isEmpty() || kind == "numbering" && lists.isEmpty()) continue
            val path = "word/$kind.xml"
            val original = zip.getEntry(path)?.let { zip.root(path, kind, ns) }
            parts[path] = requireNotNull(augment("$kind.xml", original, ns)).bytes()
            val type = "application/vnd.openxmlformats-officedocument.wordprocessingml.$kind+xml"
            val override = types.elements("Override").firstOrNull { it.getAttribute("PartName") == "/$path" }
            if (override == null) types.append("Override", "PartName" to "/$path", "ContentType" to type)
            else require(override.getAttribute("ContentType") == type)
            val relationships = rels.elements("Relationship")
            val current = relationships.firstOrNull { it.getAttribute("Type").endsWith("/$kind") }
            if (current != null) {
                require(current.getAttribute("Target") in setOf("$kind.xml", "/$path", "./$kind.xml") &&
                    !current.getAttribute("TargetMode").equals("External", true)) { "Unsupported $kind relationship" }
            } else {
                val ids = relationships.map { it.getAttribute("Id") }.toSet()
                val id = generateSequence(1) { it + 1 }.first { "rId$it" !in ids }
                rels.append("Relationship", "Id" to "rId$id", "Type" to "$relBase/$kind", "Target" to "$kind.xml")
            }
        }
        for (kind in listOf("header", "footer")) {
            if (!page.active(kind)) continue
            val id = if (kind == "header") HEADER_ID else FOOTER_ID
            val name = "blaykie-$kind.xml"
            require(zip.getEntry("word/$name") == null && rels.elements("Relationship").none { it.getAttribute("Id") == id })
            rels.append("Relationship", "Id" to id, "Type" to "$relBase/$kind", "Target" to name)
            types.append("Override", "PartName" to "/word/$name",
                "ContentType" to "application/vnd.openxmlformats-officedocument.wordprocessingml.$kind+xml")
            parts["word/$name"] = page.xml(kind, ns).toByteArray()
        }
        for (image in pictures.values) {
            require(zip.getEntry(image.path) == null && rels.elements("Relationship").none { it.getAttribute("Id") == image.id })
            rels.append("Relationship", "Id" to image.id, "Type" to "$relBase/image", "Target" to "media/${image.name}")
            types.append("Override", "PartName" to "/${image.path}",
                "ContentType" to if (image.name.endsWith(".png")) "image/png" else "image/jpeg")
        }
        parts[relPath] = rels.bytes()
        parts["[Content_Types].xml"] = types.bytes()
        return parts
    }
}

private val generatedId = Regex("""<w:numPr><w:ilvl w:val="0"/><w:numId w:val="(\d+)"/></w:numPr>""")

internal fun writeEditedPackage(source: java.io.File, target: java.io.File, text: String, bom: Boolean, additions: WordParts) {
    require(Charsets.UTF_8.newEncoder().canEncode(text)) { "Document contains incomplete Unicode characters." }
    val bytes = ((if (bom) "\uFEFF" else "") + text).toByteArray(Charsets.UTF_8)
    require(bytes.size <= DocxSafety.MAX_DOCUMENT_XML_BYTES)
    ZipFile(source).use { input ->
        val parts = additions.export(input, text)
        require(input.size() + additions.pictures.size + parts.keys.count { input.getEntry(it) == null } <= DocxSafety.MAX_ENTRIES)
        val pictures = additions.pictures.values.associate { it.path to pictureFile(source, it.name) }
        require(pictures.values.all { it.isFile && it.length() in 1..16L * 1024 * 1024 }) { "Missing inserted picture." }
        parts["word/document.xml"] = bytes
        ZipOutputStream(target.outputStream().buffered()).use { output ->
            val entries = input.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val copy = ZipEntry(entry.name)
                copy.time = entry.time
                copy.comment = entry.comment
                copy.extra = entry.extra
                output.putNextEntry(copy)
                val replacement = parts.remove(entry.name)
                if (replacement != null) output.write(replacement)
                else input.getInputStream(entry).use { it.copyTo(output) }
                output.closeEntry()
            }
            for ((path, file) in pictures) {
                output.putNextEntry(ZipEntry(path))
                file.inputStream().use { it.copyTo(output) }
                output.closeEntry()
            }
            for ((name, data) in parts) {
                output.putNextEntry(ZipEntry(name))
                output.write(data)
                output.closeEntry()
            }
        }
    }
}
