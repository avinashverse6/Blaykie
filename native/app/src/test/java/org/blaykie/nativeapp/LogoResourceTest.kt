package org.blaykie.nativeapp

import java.io.File
import java.io.DataInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.*
import org.junit.Test

class LogoResourceTest {
    private fun root() = listOf(File("../.."), File("."), File("../../.."))
        .first { File(it, "native/app/build.gradle.kts").isFile }
    private fun res(path: String) = File(root(), "native/app/src/main/res/$path")
    private val android = "http://schemas.android.com/apk/res/android"
    private fun xml(path: String) = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        .newDocumentBuilder().parse(res(path))

    @Test fun suppliedVectorsAndAdaptiveIconsAreUsed() {
        val logo = xml("drawable/blaykie_logo.xml")
        val original = xml("drawable/ic_launcher_foreground_b.xml")
        val foreground = xml("drawable/ic_launcher_glyph.xml")
        val mono = xml("drawable/ic_launcher_glyph_monochrome.xml")
        assertEquals("100", logo.documentElement.getAttributeNS(android, "viewportWidth"))
        for (doc in listOf(foreground, mono)) assertEquals("108", doc.documentElement.getAttributeNS(android, "viewportWidth"))
        assertEquals("#264ECE", logo.getElementsByTagName("path").item(0).attributes.getNamedItemNS(android, "fillColor").nodeValue)
        assertEquals("evenOdd", logo.getElementsByTagName("path").item(1).attributes.getNamedItemNS(android, "fillType").nodeValue)
        val originalB = original.getElementsByTagName("path").item(1).attributes.getNamedItemNS(android, "pathData").nodeValue
        for (doc in listOf(foreground, mono)) {
            assertEquals(1, doc.getElementsByTagName("path").length)
            val path = doc.getElementsByTagName("path").item(0).attributes
            assertEquals("#FFFFFF", path.getNamedItemNS(android, "fillColor").nodeValue)
            assertEquals("evenOdd", path.getNamedItemNS(android, "fillType").nodeValue)
            assertEquals(originalB, path.getNamedItemNS(android, "pathData").nodeValue)
            val group = doc.getElementsByTagName("group").item(0).attributes
            assertEquals("0.88", group.getNamedItemNS(android, "scaleX").nodeValue)
            assertEquals("0.88", group.getNamedItemNS(android, "scaleY").nodeValue)
            assertEquals("0.6", group.getNamedItemNS(android, "translateX").nodeValue)
            assertEquals("-4", group.getNamedItemNS(android, "translateY").nodeValue)
        }
        assertEquals("#264ECE", xml("values/launcher_icon.xml").getElementsByTagName("color").item(0).textContent)
        for (name in listOf("ic_launcher", "ic_launcher_round")) {
            for (version in listOf("26", "33")) {
                val icon = xml("mipmap-anydpi-v$version/$name.xml")
                assertEquals("@color/launcher_icon_blue", icon.getElementsByTagName("background").item(0).attributes.getNamedItemNS(android, "drawable").nodeValue)
                assertEquals("@drawable/ic_launcher_glyph", icon.getElementsByTagName("foreground").item(0).attributes.getNamedItemNS(android, "drawable").nodeValue)
                assertEquals(if (version == "33") 1 else 0, icon.getElementsByTagName("monochrome").length)
                if (version == "33") assertEquals("@drawable/ic_launcher_glyph_monochrome", icon.getElementsByTagName("monochrome").item(0).attributes.getNamedItemNS(android, "drawable").nodeValue)
            }
        }
    }

    @Test fun legacyLaunchersExistAtEveryDensity() {
        for ((density, size) in listOf("mdpi" to 48, "hdpi" to 72, "xhdpi" to 96, "xxhdpi" to 144, "xxxhdpi" to 192)) {
            for (name in listOf("ic_launcher", "ic_launcher_round")) {
                DataInputStream(res("mipmap-$density/$name.png").inputStream()).use { stream ->
                    assertEquals(0x89504E470D0A1A0AuL.toLong(), stream.readLong())
                    assertEquals(13, stream.readInt())
                    assertEquals(0x49484452, stream.readInt())
                    assertEquals(size, stream.readInt())
                    assertEquals(size, stream.readInt())
                }
            }
        }
    }
}
