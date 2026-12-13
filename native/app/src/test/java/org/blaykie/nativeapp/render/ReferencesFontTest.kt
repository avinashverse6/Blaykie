package org.blaykie.nativeapp.render

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * References entries carry no font of their own, so both views must derive the family from
 * the body runs (device face for Times-like names, otherwise the metric-compatible fallback
 * such as Tinos) and keep the body's size and line height.
 */
class ReferencesFontTest {
    private val root = listOf(File("../.."), File("."), File("../../.."))
        .first { File(it, "native/app/build.gradle.kts").isFile }
    private fun source(path: String) = File(root, "native/app/src/main/java/org/blaykie/nativeapp/$path").readText()
    private fun section(text: String, start: String, end: String): String {
        check(text.contains(start) && text.substringAfter(start).contains(end))
        return text.substringAfter(start).substringBefore(end)
    }

    @Test fun mobileReferencesTakeTheBodyRunFamily() {
        val style = section(source("render/MobileDocumentScreen.kt"),
            "val referencesStyle = remember", "val lightPageAvailable")
        assertTrue(style.contains("firstOrNull { it.format.font != null }"))
        assertTrue(style.contains("availableFont(name)"))
        assertTrue(style.contains("fontFamily = family"))
        assertTrue(style.contains("lineHeight = paragraph.lineHeightPoints(defaultSize).sp"))
        assertFalse("the old hardcoded sans family is gone",
            style.contains("fontFamily = FontFamily.SansSerif"))
    }

    @Test fun printReferencesMatchBodyFamilySizeAndLine() {
        val print = source("render/PrintDocument.kt")
        val style = section(print, "val referencesStyle = remember", "val referenceSize =")
        assertTrue(style.contains("firstOrNull { it.format.font != null }"))
        assertTrue(style.contains("availableFont(name)"))
        assertTrue(style.contains("fontFamily = family"))
        // Line height comes from the body's own measured first line, in points, back to sp.
        assertTrue(style.contains(".height(0, 1) / fontScale"))
        assertFalse("the old hardcoded sans family is gone", style.contains("fontFamily = FontFamily.SansSerif"))
        // Pagination measures the entries with the same family the drawer uses.
        assertTrue(print.contains("referenceSize, referenceLine, referenceFamily"))
        assertTrue(print.contains("family: FontFamily = FontFamily.SansSerif"))
        assertTrue(print.contains("TextStyle(fontFamily = family, fontSize = size.sp"))
    }
}
