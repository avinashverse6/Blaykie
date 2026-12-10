package org.blaykie.nativeapp.library

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Source-level guards for the Zotero-style form rows: the creator role picker, the
 * single-field/two-field switch, plain white sections and the no-fixed-height rule.
 */
class CreatorRowLayoutTest {
    private val root = listOf(File("../.."), File("."), File("../../.."))
        .first { File(it, "native/app/build.gradle.kts").isFile }
    private fun source(path: String) = File(root, "native/app/src/main/java/org/blaykie/nativeapp/$path").readText()
    private fun section(text: String, start: String, end: String): String {
        check(text.contains(start) && text.substringAfter(start).contains(end))
        return text.substringAfter(start).substringBefore(end)
    }

    @Test fun creatorRowUsesRoleDialogAndModeLinkInsteadOfChipsAndSelector() {
        val manual = source("library/AddManuallyScreens.kt")
        val creators = manual.substringAfter("private fun CreatorRowEditor")
        assertTrue(creators.contains("CreatorRoleDialog("))
        assertTrue(creators.contains("schema.creatorTypes"))
        assertTrue(creators.contains("creatorRoleSelected(row, role)"))
        assertTrue(creators.contains("creatorNameModeSelected(row, !row.singleField)"))
        assertTrue(creators.contains("\"Switch to single field\""))
        assertTrue(creators.contains("\"Switch to two fields\""))
        assertFalse("role chips are gone", creators.contains("FilterChip"))
        assertFalse("Person/Single name selector is gone", creators.contains("CreatorNameModeOption"))
        assertFalse("no fixed-height name container", Regex("""\.height\(\d""").containsMatchIn(creators))
        assertFalse(creators.contains("OutlinedTextField("))
        // Move up/down only while there is more than one creator.
        assertTrue(creators.contains("if (reorderable)"))
    }

    @Test fun roleChoiceAndModeSwitchKeepTheDataModel() {
        val row = ManualCreatorRow(role = "author", lastName = "Thorat")
        val changedRole = creatorRoleSelected(row, "editor")
        assertEquals("editor", changedRole.role)
        assertEquals("Thorat", changedRole.lastName)
        val single = creatorNameModeSelected(row, true)
        assertTrue(single.singleField)
        assertEquals("Thorat", single.lastName)
        val two = creatorNameModeSelected(single, false)
        assertFalse(two.singleField)
        assertEquals("Thorat", two.lastName)
    }

    @Test fun sectionsArePlainWhiteBlocksWithPageGaps() {
        val ui = source("library/AddItemUi.kt")
        val addSection = section(ui, "internal fun AddItemSection(", "internal fun CollapsibleItemSection(")
        assertFalse(addSection.contains("RoundedCornerShape"))
        assertFalse(addSection.contains("BorderStroke"))
        assertFalse(addSection.contains("cardBorder()"))
        val collapsible = section(ui, "internal fun CollapsibleItemSection(", "internal fun AddFormField(")
        assertFalse(collapsible.contains("RoundedCornerShape"))
        assertFalse(collapsible.contains("cardBorder()"))
        val manual = source("library/AddManuallyScreens.kt")
        assertTrue("12dp gaps between sections", manual.contains("Arrangement.spacedBy(12.dp)"))
        assertTrue("page-coloured sheet behind the white blocks",
            manual.contains("containerColor = MaterialTheme.colorScheme.background"))
        assertTrue(source("library/AddByDoiScreens.kt").contains("containerColor = MaterialTheme.colorScheme.background"))
    }

    @Test fun longFieldsKeepTheLabelAboveAndShortFieldsAreRows() {
        val manual = source("library/AddManuallyScreens.kt")
        assertTrue(manual.contains("val longField = field.name == \"title\" || isAbstract || field.name == \"extra\""))
        assertTrue(manual.contains("labelAbove = longField"))
        val paste = section(manual, "private fun PasteSection", "@OptIn(ExperimentalMaterial3Api::class)")
        assertTrue(paste.contains("labelAbove = true"))
        val doi = source("library/AddByDoiScreens.kt")
        assertTrue(doi.contains("val longField = label == \"Title\" || label == \"Abstract\""))
        assertTrue(doi.contains("FormRow(\"Item Type\""))
        assertTrue(source("library/AddItemUi.kt").contains("internal fun FormRow("))
    }

    @Test fun fieldRowKeepsTheFourEightTouchFloor() {
        val row = section(source("VisualComponents.kt"), "internal fun LineTextField", "internal fun selectedOptionModifier")
        assertTrue(row.contains("heightIn(min = 48.dp)"))
        assertTrue("row mode: label on the left", row.contains("fillMaxWidth(0.35f)"))
        assertTrue(row.contains("labelAbove: Boolean = false"))
        assertFalse("never a fixed height", Regex("""\.height\((?!lineThickness)""").containsMatchIn(row))
        assertFalse(row.contains("IntrinsicSize"))
    }
}
