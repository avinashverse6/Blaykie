package org.blaykie.nativeapp.render

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.InputStream

class FontFileTest {
    @get:Rule val temp = TemporaryFolder()

    private fun face(name: String): File {
        val dir = File("src/main/res/font").takeIf { it.isDirectory } ?: File("native/app/src/main/res/font")
        return File(dir, "tinos_$name.ttf")
    }

    @Test fun nameStyleAndWeightComeFromFontData() {
        val copy = temp.newFile("misleading-name.otf")
        face("regular").inputStream().use { copyFont(it, copy) }
        assertEquals(FontFace("Tinos", 400, false), readFontFace(copy))
        assertEquals(FontFace("Tinos", 700, true), readFontFace(face("bold_italic")))
    }

    @Test fun malformedTablesAndOversizedStreamsAreRejected() {
        val broken = temp.newFile("invalid.ttf")
        broken.writeBytes(face("regular").readBytes().copyOf(512))
        assertThrows(IllegalArgumentException::class.java) { readFontFace(broken) }
        val endless = object : InputStream() {
            override fun read() = 0
            override fun read(buffer: ByteArray, offset: Int, length: Int) = length
        }
        assertThrows(IllegalArgumentException::class.java) { copyFont(endless, broken) }
        assertTrue(broken.length() <= MAX_FONT_BYTES)
    }
}
