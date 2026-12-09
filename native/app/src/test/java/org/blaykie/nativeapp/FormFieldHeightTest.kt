package org.blaykie.nativeapp

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Form fields must never pin a fixed height again: they keep heightIn(min = 48.dp) so the
 * 48dp touch floor holds while the field grows with the system text size instead of clipping.
 */
class FormFieldHeightTest {
    private val root = listOf(File("../.."), File("."), File("../../.."))
        .first { File(it, "native/app/build.gradle.kts").isFile }
    private fun source(path: String) = File(root, "native/app/src/main/java/org/blaykie/nativeapp/$path").readText()
    private fun section(text: String, start: String, end: String): String {
        check(text.contains(start) && text.substringAfter(start).contains(end))
        return text.substringAfter(start).substringBefore(end)
    }

    @Test fun lineTextFieldOnlySetsAMinimumHeight() {
        val lineField = section(source("VisualComponents.kt"),
            "internal fun LineTextField", "internal fun selectedOptionModifier")
        assertTrue(lineField.contains("heightIn(min = 48.dp)"))
        assertFalse("LineTextField must not pin a fixed height",
            Regex("""\.height\((?!lineThickness)""").containsMatchIn(lineField))
        assertFalse(lineField.contains("IntrinsicSize"))
    }

    @Test fun citationOptionFieldsGrowInsteadOfClipping() {
        val options = source("citation/CitationOptionFields.kt")
        assertTrue(options.contains("LineTextField("))
        assertFalse(options.contains("OutlinedTextField("))
        assertFalse(Regex("""\.height\(48""").containsMatchIn(options))
    }

    @Test fun addFormFieldGrowsInsteadOfClipping() {
        val field = section(source("library/AddItemUi.kt"),
            "internal fun AddFormField", "internal fun AddItemError")
        assertTrue(field.contains("LineTextField("))
        assertFalse(Regex("""\.height\(\d""").containsMatchIn(field))
    }

    @Test fun creatorAndPasteFieldsGrowInsteadOfClipping() {
        val manual = source("library/AddManuallyScreens.kt")
        val paste = section(manual, "private fun PasteSection", "@OptIn(ExperimentalMaterial3Api::class)")
        assertTrue(paste.contains("LineTextField("))
        assertFalse(Regex("""\.height\(\d""").containsMatchIn(paste))
        val creators = manual.substringAfter("private fun CreatorRowEditor")
        assertTrue(creators.contains("LineTextField("))
        assertFalse("Creator name fields must not pin a fixed height",
            Regex("""\.height\(48""").containsMatchIn(creators))
        assertFalse(creators.contains("OutlinedTextField("))
    }

    @Test fun doiEntryFieldGrowsInsteadOfClipping() {
        val doi = section(source("library/AddByDoiScreens.kt"),
            "private fun EnterDoiContent", "private fun ReviewField(")
        assertTrue(doi.contains("LineTextField("))
        assertFalse(Regex("""\.height\(\d""").containsMatchIn(doi))
    }
}
