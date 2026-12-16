package org.blaykie.nativeapp.docx

import java.io.File

private val imageKey = Regex("[a-f0-9]{32}\\.(png|jpg)")

internal fun pictureFile(source: File, name: String): File {
    require(imageKey.matches(name))
    return File(File(source.parentFile, "inserted-images"), name)
}

/** Only a private random file name and dimensions enter the journal, never a path or a picker URI. */
internal data class InsertedPicture(val name: String, val width: Int, val height: Int) {
    init { require(imageKey.matches(name) && width in 1..32768 && height in 1..32768) }
    val id get() = "rIdImg" + name.substringBefore('.')
    val path get() = "word/media/$name"
    val value get() = "$name:$width:$height"
    companion object {
        fun parse(value: String): InsertedPicture {
            val parts = value.split(':', limit = 3)
            require(parts.size == 3)
            return InsertedPicture(parts[0], parts[1].toInt(), parts[2].toInt())
        }
    }

    fun paragraph(): String {
        val scale = minOf(9525.0, 4800000.0 / width, 6200000.0 / height)
        val w = (width * scale).toLong()
        val h = (height * scale).toLong()
        val docId = name.take(7).toInt(16) + 1
        val ns = "http://schemas.openxmlformats.org"
        val pic = "$ns/drawingml/2006/picture"
        return """<w:p><w:r><w:drawing xmlns:wp="$ns/drawingml/2006/wordprocessingDrawing" xmlns:a="$ns/drawingml/2006/main" xmlns:r="$ns/officeDocument/2006/relationships" xmlns:pic="$pic">
            <wp:inline><wp:extent cx="$w" cy="$h"/><wp:docPr id="$docId" name="Picture $docId"/>
            <a:graphic><a:graphicData uri="$pic"><pic:pic>
            <pic:nvPicPr><pic:cNvPr id="0" name="Picture"/><pic:cNvPicPr/></pic:nvPicPr>
            <pic:blipFill><a:blip r:embed="$id"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>
            <pic:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="$w" cy="$h"/></a:xfrm>
            <a:prstGeom prst="rect"><a:avLst/></a:prstGeom></pic:spPr>
            </pic:pic></a:graphicData></a:graphic></wp:inline>
            </w:drawing></w:r></w:p>""".trimIndent()
    }
}
