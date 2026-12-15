package org.blaykie.nativeapp.library

import com.google.zxing.BarcodeFormat
import com.google.zxing.oned.EAN13Writer
import org.junit.Assert.*
import org.junit.Test

class IdentifierLookupTest {
    @Test fun detectsChecksumsAndDistinguishesSources() {
        assertEquals("0306406152", identify("ISBN 0-306-40615-2")?.value)
        assertEquals("080442957X", identify("0-8044-2957-X")?.value)
        assertNull(identify("9780306406158"))
        assertNull(identify("4006381333931"))
        assertEquals(IdSource.PMID, identify("PMID: 12345678")?.source)
        assertEquals(IdSource.ARXIV, identify("https://arxiv.org/pdf/2401.12345v2.pdf")?.source)
        assertEquals(IdSource.DOI, identify("https://doi.org/10.1000/Example")?.source)
        assertNull(identify("https://unrelated.example/1234"))
    }

    @Test fun localScannerReadsBothAxesAndRejectsGroceryCodes() {
        for (code in listOf("9780306406157", "4006381333931")) {
            val bits = EAN13Writer().encode(code, BarcodeFormat.EAN_13, 360, 48)
            val pixels = IntArray(360 * 48) { if (bits[it % 360, it / 360]) 0xff000000.toInt() else -1 }
            val expected = code.takeIf { it.startsWith("978") }
            assertEquals(expected, decodeBookPixels(pixels, 360, 48))
            val rotated = IntArray(pixels.size) { pixels[(it % 48) * 360 + it / 48] }
            assertEquals(expected, decodeBookPixels(rotated, 48, 360))
        }
    }

    @Test fun providerFixturesPreserveIdentifiersAndUnicode() {
        val book = parseMetadata(identify("9780306406157")!!,
            """{"ISBN:9780306406157":{"title":"ગુજરાત","authors":[{"name":"लेखक"}]}}""")!!
        assertEquals("ગુજરાત", book.title)
        assertEquals("लेखक", book.creators.single().name)
        assertEquals("9780306406157", book.fields["ISBN"])
        val paper = """{"resultList":{"result":[{"id":"12345","source":"MED","title":"Paper","doi":"10.1000/a"}]}}"""
        assertEquals("10.1000/a", parseMetadata(identify("12345")!!, paper)?.fields?.get("DOI"))
        assertNull(parseMetadata(identify("12346")!!, paper))
        val feed = """<feed xmlns="http://www.w3.org/2005/Atom"><entry><id>http://arxiv.org/abs/2203.12345v2</id><title>Paper</title><author><name>M. Patel</name></author></entry></feed>"""
        assertEquals("Paper", parseMetadata(identify("2203.12345")!!, feed)?.title)
        assertNull(parseMetadata(identify("2203.12345v1")!!, feed))
        assertThrows(IllegalArgumentException::class.java) { parseMetadata(identify("2203.12345")!!, "<!DOCTYPE feed>$feed") }
    }
}