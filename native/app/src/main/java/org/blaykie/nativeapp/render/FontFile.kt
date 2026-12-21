package org.blaykie.nativeapp.render

import org.blaykie.nativeapp.docx.validFamilyName
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile

internal const val MAX_FONT_BYTES = 16 * 1024 * 1024
internal data class FontFace(val family: String, val weight: Int, val italic: Boolean)

internal fun copyFont(input: InputStream, file: File, limit: Int = MAX_FONT_BYTES) {
    require(limit in 1..MAX_FONT_BYTES)
    file.outputStream().use { out ->
        val buffer = ByteArray(16384)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            require(total <= limit)
            out.write(buffer, 0, count)
        }
        out.fd.sync()
    }
}

/** Read the family stored in the SFNT name table, never the provider's filename.
 * Restrict the importer to single-face TrueType/OpenType files and bounded Unicode records.
 */
internal fun readFontFace(file: File): FontFace = RandomAccessFile(file, "r").use { input ->
    val length = input.length()
    require(length in 12L..MAX_FONT_BYTES.toLong())
    val signature = input.readInt()
    require(signature == 0x00010000 || signature == 0x4f54544f)
    val count = input.readUnsignedShort()
    require(count in 1..256)
    input.seek(12)
    data class Table(val offset: Long, val size: Int)
    val tables = mutableMapOf<String, Table>()
    repeat(count) {
        val tag = ByteArray(4).also { input.readFully(it) }.toString(Charsets.US_ASCII)
        input.readInt()
        val offset = input.readInt().toLong()
        val size = input.readInt()
        require(offset >= 12 + 16 * count && size >= 0 && offset + size <= length)
        require(tables.put(tag, Table(offset, size)) == null)
    }
    require("cmap" in tables && "maxp" in tables && ("glyf" in tables || "CFF " in tables || "CFF2" in tables))
    val head = tables.getValue("head")
    require(head.size >= 54)
    input.seek(head.offset + 12)
    require(input.readInt() == 0x5f0f3cf5)
    input.seek(head.offset + 44)
    val style = input.readUnsignedShort()
    val os = tables["OS/2"]
    val weight = if (os != null && os.size >= 6) {
        input.seek(os.offset + 4)
        input.readUnsignedShort().coerceIn(1, 1000)
    } else if (style and 1 != 0) 700 else 400

    val names = tables.getValue("name")
    require(names.size >= 6)
    input.seek(names.offset)
    require(input.readUnsignedShort() <= 1)
    val records = input.readUnsignedShort()
    val strings = input.readUnsignedShort()
    require(records in 1..4096 && strings in (6 + 12 * records)..names.size)
    var best = -1
    var family: String? = null
    repeat(records) { i ->
        input.seek(names.offset + 6 + 12 * i)
        val platform = input.readUnsignedShort()
        val encoding = input.readUnsignedShort()
        val language = input.readUnsignedShort()
        val id = input.readUnsignedShort()
        val size = input.readUnsignedShort()
        val offset = input.readUnsignedShort() + strings
        if (platform != 0 && !(platform == 3 && encoding in setOf(0, 1, 10))) return@repeat
        if (id != 1 && id != 16) return@repeat
        if (size !in 2..200 || size % 2 != 0 || offset + size > names.size) return@repeat
        val score = (if (id == 16) 2 else 0) + (if (language == 0x409) 1 else 0)
        if (score <= best) return@repeat
        input.seek(names.offset + offset)
        val value = ByteArray(size).also { input.readFully(it) }.toString(Charsets.UTF_16BE).trim()
        if (validFamilyName(value) && '\uFFFD' !in value) {
            best = score
            family = value
        }
    }
    FontFace(requireNotNull(family), weight, style and 2 != 0)
}
