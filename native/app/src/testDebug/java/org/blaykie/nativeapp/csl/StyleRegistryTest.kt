package org.blaykie.nativeapp.csl

import org.junit.Assert.*
import org.junit.Test

class StyleRegistryTest {
    @Test fun readsMetadataFromBundledStyle() {
        val styles = StyleRegistry.load({ requireNotNull(javaClass.classLoader?.getResourceAsStream(it)) })
        assertEquals(listOf(
            "csl/american-sociological-association.csl" to "ASA Style Guide 6th/7th edition",
            "csl/chicago-author-date.csl" to "Chicago Manual of Style 18th edition (author-date)",
            "csl/harvard-cite-them-right.csl" to "Cite Them Right 12th edition (author-date/Harvard)",
            "csl/apa.csl" to "APA Style 7th edition",
        ), styles.map { it.asset to it.title })
        assertTrue(styles.all { it.source == StyleSource.BUNDLED && !it.dependent && it.styleClass == "in-text" && it.citationFormat == "author-date" })
        val choices = styleChoices(styles)
        assertNull(choices.first().id) // APA 7 remains the default.
        assertTrue(choices.all { it.disabledReason == null })
    }

    @Test fun emptyBundledInventoryStillLoadsPrivateStyles() {
        val directory = java.nio.file.Files.createTempDirectory("private-styles").toFile()
        try {
            java.io.File(directory, "example.csl").writeText("""<style xmlns="http://purl.org/net/xbiblio/csl" class="in-text"><info><title>Imported</title><id>example</id><category citation-format="author-date"/></info></style>""")
            val styles = StyleRegistry.load({ error("No bundled asset should be opened") }, directory, bundledAssets = emptyList())
            assertEquals(1, styles.size)
            assertEquals(StyleSource.PRIVATE, styles.single().source)
            assertEquals("example", styles.single().id)
        } finally { directory.deleteRecursively() }
    }

    @Test fun readsOtherMetadataWithoutHardCodedTitles() {
        val xml = """<style xmlns="http://purl.org/net/xbiblio/csl" class="note"><info><title>Example 2nd edition</title><id>example</id></info></style>"""
        val style = StyleRegistry.read("example.csl", xml.byteInputStream())
        assertEquals(StyleMetadata("example.csl", "Example 2nd edition", "example", "note", null, false, StyleSource.BUNDLED), style)
    }

    @Test fun readsPrivateStylesAndDependentMetadata() {
        val directory = java.nio.file.Files.createTempDirectory("styles").toFile()
        try {
            java.io.File(directory, "numeric.csl").writeText("""<style xmlns="http://purl.org/net/xbiblio/csl" class="in-text"><info><title>Numbers</title><id>numeric-id</id><category citation-format="numeric"/></info></style>""")
            java.io.File(directory, "dependent.csl").writeText("""<style xmlns="http://purl.org/net/xbiblio/csl"><info><title>Dependent edition</title><id>dependent-id</id><category citation-format="note"/><link rel="independent-parent" href="https://example.test/parent"/></info></style>""")
            java.io.File(directory, "ignored.txt").writeText("not a style")
            val styles = StyleRegistry.load({ requireNotNull(javaClass.classLoader?.getResourceAsStream(it)) }, directory)
            assertEquals(6, styles.size)
            assertTrue(styles.take(4).all { it.source == StyleSource.BUNDLED })
            assertEquals(StyleMetadata("dependent.csl", "Dependent edition", "dependent-id", null, "note", true, StyleSource.PRIVATE, "https://example.test/parent"), styles[4])
            assertEquals(StyleMetadata("numeric.csl", "Numbers", "numeric-id", "in-text", "numeric", false, StyleSource.PRIVATE), styles[5])
        } finally { directory.deleteRecursively() }
    }

    @Test fun formatIsReadRatherThanInferredFromClass() {
        val xml = """<style xmlns="http://purl.org/net/xbiblio/csl" class="note"><info><title>Test</title><id>test</id><category citation-format="author-date"/></info></style>"""
        assertEquals("author-date", StyleRegistry.read("test.csl", xml.byteInputStream()).citationFormat)
    }

    @Test fun acceptsBundledLocaleAndRejectsUnsafeXml() {
        val locale = requireNotNull(javaClass.classLoader?.getResourceAsStream("csl/locales-en-US.xml"))
        val parsed = locale.use { CslSafeXml.parse(it) }
        assertEquals("locale", parsed.second.documentElement.localName)
        val bad = listOf(
            "<!DOCTYPE style><style/>",
            "<!ENTITY x 'bad'><style/>",
            "<style>" + "x".repeat(CslSafeXml.MAX_BYTES) + "</style>",
            "<style>" + "<x>".repeat(129) + "</x>".repeat(129) + "</style>"
        )
        bad.forEach { xml ->
            try { StyleRegistry.read("bad.csl", xml.byteInputStream()); fail("Unsafe XML accepted") }
            catch (expected: IllegalArgumentException) { }
        }
    }

    @Test fun rejectsMissingMetadataAndDoctype() {
        val invalid = listOf(
            """<style xmlns="http://purl.org/net/xbiblio/csl" class="in-text"><info><title>Example</title></info></style>""",
            """<!DOCTYPE style [<!ENTITY x SYSTEM "file:///etc/passwd">]><style xmlns="http://purl.org/net/xbiblio/csl" class="in-text"><info><title>&x;</title><id>x</id></info></style>"""
        )
        invalid.forEach { xml ->
            try { StyleRegistry.read("invalid.csl", xml.byteInputStream()); fail("Invalid style accepted") }
            catch (expected: Exception) { /* invalid style rejected */ }
        }
    }
}
