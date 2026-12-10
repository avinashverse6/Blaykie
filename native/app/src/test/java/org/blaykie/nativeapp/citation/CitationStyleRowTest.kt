package org.blaykie.nativeapp.citation

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sheet's Style row offers exactly the four bundled styles and stores the Settings choice. */
class CitationStyleRowTest {
    private val root = listOf(File("../.."), File("."), File("../../.."))
        .first { File(it, "native/app/build.gradle.kts").isFile }
    private fun source(path: String) = File(root, "native/app/src/$path").readText()
    private fun section(text: String, start: String, end: String): String {
        check(text.contains(start) && text.substringAfter(start).contains(end))
        return text.substringAfter(start).substringBefore(end)
    }

    @Test fun onlyTheFourBundledStylesAppear() {
        assertEquals(listOf("APA 7", "ASA", "Chicago (author-date)", "Harvard (Cite Them Right)"),
            citationStyleOptions.map { it.second })
        assertEquals(listOf(null,
            "http://www.zotero.org/styles/american-sociological-association",
            "http://www.zotero.org/styles/chicago-author-date",
            "http://www.zotero.org/styles/harvard-cite-them-right"),
            citationStyleOptions.map { it.first })
        // No import entries and no language row.
        assertTrue(citationStyleOptions.none { (it.first ?: "").contains("imported") })
        val form = source("main/java/org/blaykie/nativeapp/citation/CitationForm.kt")
        val row = section(form, "private fun CitationStyleRow", "private fun CitationStyleControl")
        assertFalse(row.contains("Import"))
        assertFalse(row.contains("anguage"))
        assertTrue(row.contains("\"Style\""))
        assertTrue(row.contains("RadioButton"))
    }

    @Test fun theRowSitsUnderTheInBracketsControl() {
        val form = source("main/java/org/blaykie/nativeapp/citation/CitationForm.kt")
        val content = form.substringAfter("LazyColumn(Modifier.weight(1f)").substringBefore("CitationActions(editing")
        val styleControl = content.indexOf("item { CitationStyleControl(state, controller) }")
        val styleRow = content.indexOf("item { CitationStyleRow(")
        val options = content.indexOf("CitationOptionsToggle(state, details)")
        assertTrue(styleControl in 0 until styleRow)
        assertTrue(styleRow in 0 until options)
    }

    @Test fun choosingWritesTheSameStoredSettingsChoice() {
        val main = source("csl/java/org/blaykie/nativeapp/MainActivity.kt")
        // Both sheet entry points persist through the Settings store Settings uses.
        val writes = Regex("""settingsStore\.setStyleId\(id\)""").findAll(main).count()
        assertEquals(2, writes)
        assertTrue(main.contains("styleOptions = citationStyleOptions, currentStyleId = settings.styleId"))
        // The style change reaches this insertion through the existing settings effect.
        assertTrue(main.contains("LaunchedEffect(settings.styleId"))
        assertTrue(main.contains("configuredStyle = selected"))
    }
}
