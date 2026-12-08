package org.blaykie.nativeapp.citation.style

import java.io.File
import org.blaykie.nativeapp.OptionalSelectionState
import org.blaykie.nativeapp.csl.LocaleMetadata
import org.blaykie.nativeapp.csl.StyleMetadata
import org.blaykie.nativeapp.csl.StyleRegistry
import org.blaykie.nativeapp.csl.StyleSource
import org.blaykie.nativeapp.csl.styleChoices
import org.blaykie.nativeapp.csl.styleSelectionId
import org.blaykie.nativeapp.docx.DocxProject
import org.blaykie.nativeapp.export.optionalExportSelection
import org.blaykie.nativeapp.session.Session
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class CustomStylesGateTest {
    @get:Rule val temp = TemporaryFolder()
    private data class FakeHost(val id: Int)
    private fun selected() = Session("content://source", "source.docx", "source.docx", debugCitationStyleId = "example", debugCitationLanguage = "xx-XX", debugCitationLanguageExplicit = true)

    @Test fun availabilityMatrixOpensHostsOnlyWhenBundledOrImportsArePresent() {
        for (bundled in listOf(false, true)) for (imports in listOf(false, true)) {
            var constructions = 0
            val gate = CustomStylesGate<FakeHost> { }
            gate.setEnabled(imports, bundled)
            assertEquals(bundled || imports, gate.enabled)
            assertEquals(bundled || imports, gate.openForStyle("style") { FakeHost(++constructions) } != null)
            assertEquals(if (bundled || imports) 1 else 0, constructions)
        }
        assertTrue(StyleRegistry.hasBundledStyles)
    }

    @Test fun releaseBundledInventoryEnablesGateWithoutImports() {
        val styles = StyleRegistry.load({ requireNotNull(javaClass.classLoader?.getResourceAsStream(it)) })
        val expected = setOf("american-sociological-association.csl", "chicago-author-date.csl", "harvard-cite-them-right.csl")
        assertEquals(expected, styles.map { it.asset.substringAfterLast('/') }.filter { it != "apa.csl" }.toSet())
        assertEquals(if (org.blaykie.nativeapp.BuildConfig.DEBUG) 4 else 3, styles.size)
        val gate = CustomStylesGate<FakeHost> { }
        gate.setEnabled(false, StyleRegistry.hasBundledStyles)
        assertTrue(gate.enabled)
        assertNotNull(gate.openForStyle("http://www.zotero.org/styles/chicago-author-date") { FakeHost(1) })
        assertNull(gate.openForStyle(null) { FakeHost(2) })
    }

    @Test fun selectionsRespectBundledAndImportInventoryMatrix() {
        val bundledStyle = StyleMetadata("bundled.csl", "Bundled", "bundled", "in-text", "author-date", false, StyleSource.BUNDLED)
        val importedStyle = StyleMetadata("private.csl", "Imported", "imported", "in-text", "author-date", false, StyleSource.PRIVATE)
        val locale = LocaleMetadata("fr-FR", "fr.xml")
        val importedId = styleSelectionId(importedStyle)
        for (bundled in listOf(false, true)) for (imports in listOf(false, true)) {
            val styles = (if (bundled) listOf(bundledStyle) else emptyList()) +
                (if (imports) listOf(importedStyle) else emptyList())
            val choices = styleChoices(styles)
            val locales = if (imports) listOf(locale) else emptyList()
            fun effective(id: String): Session = reconcileAvailableSelections(
                OptionalSelectionState(id, "fr-FR", styleInitialized = true), selected(), imports, bundled, choices, locales)
            val builtIn = effective("bundled")
            assertEquals(if (bundled) "bundled" else null, builtIn.debugCitationStyleId)
            assertEquals(if (imports) "fr-FR" else "en-US", builtIn.debugCitationLanguage)
            val imported = effective(importedId)
            assertEquals(if (imports) importedId else null, imported.debugCitationStyleId)
            assertEquals(if (imports) "fr-FR" else "en-US", imported.debugCitationLanguage)
            if (!imports) assertFalse(imported.debugCitationLanguageExplicit)
        }
    }

    @Test fun switchOffRetainsGateForBundledStylesButClosesHostsWithoutThem() {
        val destroyed = mutableListOf<Int>()
        val gate = CustomStylesGate<FakeHost> { destroyed.add(it.id) }
        gate.setEnabled(true, true)
        val host = gate.openForStyle("bundled") { FakeHost(1) }
        gate.setEnabled(false, true)
        assertEquals(host, gate.retainForStyle(host, "bundled", "bundled"))
        assertTrue(destroyed.isEmpty())
        gate.setEnabled(false, false)
        assertEquals(listOf(1), destroyed)
    }

    @Test fun offDocumentAndExportNeverInvokeHostFactory() {
        val source = File(temp.root, "source.docx").apply {
            writeBytes(requireNotNull(this@CustomStylesGateTest.javaClass.classLoader?.getResourceAsStream("m4c/source.docx")).use { it.readBytes() })
        }
        val document = DocxProject(source)
        assertTrue(document.blockCount > 0)
        var constructions = 0
        val gate = CustomStylesGate<FakeHost> { error("No host exists") }
        gate.setEnabled(false)
        val documentHost = gate.open { constructions++; FakeHost(constructions) }
        val previewHost = gate.open { constructions++; FakeHost(constructions) }
        val selection = optionalExportSelection(false, selected()) { constructions++; null }
        assertNull(documentHost); assertNull(previewHost); assertNull(selection)
        assertFalse(citationUsesCsl(selected(), false))
        assertEquals(0, constructions)
    }

    @Test fun sessionHostRequiresEnabledFeatureAndCustomStyle() {
        var constructions = 0
        val destroyed = mutableListOf<Int>()
        val gate = CustomStylesGate<FakeHost> { destroyed.add(it.id) }
        assertNull(gate.openForStyle("custom") { FakeHost(++constructions) })
        assertNull(gate.openForStyle(null) { FakeHost(++constructions) })
        gate.setEnabled(true)
        assertNull(gate.openForStyle(null) { FakeHost(++constructions) })
        assertEquals(0, constructions)
        val active = requireNotNull(gate.openForStyle("custom") { FakeHost(++constructions) })
        assertEquals(1, constructions)
        gate.close(active)
        assertEquals(listOf(1), destroyed)
        assertNull(gate.openForStyle(null) { FakeHost(++constructions) })
        gate.setEnabled(false)
        assertNull(gate.openForStyle("custom") { FakeHost(++constructions) })
        assertEquals(1, constructions)
    }

    @Test fun changingStyleDestroysOldSessionHostBeforeOpeningReplacement() {
        var constructions = 0
        val destroyed = mutableListOf<Int>()
        val gate = CustomStylesGate<FakeHost> { destroyed.add(it.id) }
        gate.setEnabled(true)
        var host = gate.openForStyle("first") { FakeHost(++constructions) }
        assertEquals(host, gate.retainForStyle(host, "first", "first"))
        assertTrue(destroyed.isEmpty())
        host = gate.retainForStyle(host, "first", "second")
        assertNull(host)
        assertEquals(listOf(1), destroyed)
        host = gate.openForStyle("second") { FakeHost(++constructions) }
        assertEquals(2, host?.id)
        host = gate.retainForStyle(host, "second", null)
        assertNull(host)
        assertEquals(listOf(1, 2), destroyed)
        assertNull(gate.openForStyle(null) { FakeHost(++constructions) })
        gate.setEnabled(false)
        assertNull(gate.openForStyle("second") { FakeHost(++constructions) })
        assertEquals(2, constructions)
    }

    @Test fun disablingDestroysActiveAndPreviewHostsAndRestoresBuiltInSession() {
        var constructions = 0
        val destroyed = mutableListOf<Int>()
        val gate = CustomStylesGate<FakeHost> { destroyed.add(it.id) }
        gate.setEnabled(true)
        gate.open { FakeHost(++constructions) }
        gate.open { FakeHost(++constructions) }
        gate.setEnabled(false)
        assertEquals(setOf(1, 2), destroyed.toSet())
        val fallback = builtInSession(selected())
        assertNull(fallback.debugCitationStyleId)
        assertEquals("en-US", fallback.debugCitationLanguage)
        assertFalse(fallback.debugCitationLanguageExplicit)
        assertNull(gate.open { FakeHost(++constructions) })
        assertEquals(2, constructions)
        gate.setEnabled(false)
        assertEquals(2, destroyed.size)
    }
}
