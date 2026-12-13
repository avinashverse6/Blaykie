package org.blaykie.nativeapp

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardBorderTest {
    private val root = listOf(File("../.."), File("."), File("../../.."))
        .first { File(it, "native/app/build.gradle.kts").isFile }
    private fun source(path: String) = File(root, "native/app/src/main/java/org/blaykie/nativeapp/$path").readText()
    private fun section(text: String, start: String, end: String): String {
        check(text.contains(start) && text.substringAfter(start).contains(end))
        return text.substringAfter(start).substringBefore(end)
    }

    @Test fun decorativeTokenDoesNotReplaceInteractiveBoundaries() {
        assertEquals(0xFFECE9E2, lightPalette.cardBorder)
        assertEquals(0xFF2E323C, darkPalette.cardBorder)
        assertEquals(0xFF747984, lightPalette.outline)

        val citation = source("citation/CitationForm.kt")
        val options = source("citation/CitationOptionFields.kt")
        val manual = source("library/AddManuallyScreens.kt")
        val library = source("library/LibraryScreens.kt")
        val settings = source("SettingsUi.kt")
        val components = source("VisualComponents.kt")
        assertTrue(manual.contains("private fun CreatorRowEditor"))
        val controls = listOf(
            section(citation, "private fun CitationStyleControl", "private fun ReferenceCard"),
            section(citation, "private fun ReferenceCard", "private fun ReferenceText"),
            options,
            manual.substringAfter("private fun CreatorRowEditor"),
            section(library, "private fun LibraryFilterChip(", "private fun LibraryFilterChips"),
            section(settings, "internal fun SettingsSwitchRow", "internal fun SettingsPickerSheet"),
            section(settings, "internal fun SettingsChoiceRow", "internal fun "),
            section(components, "internal fun AppSecondaryButton", "internal fun AppTextButton"),
        )
        controls.forEach { assertFalse("Interactive controls must not use cardBorder", it.contains("cardBorder()")) }
        // Restyled citation fields: line fields (outline underline, primary when focused) replace OutlinedTextField.
        assertTrue(options.contains("LineTextField("))
        val lineField = section(components, "internal fun LineTextField", "internal fun selectedOptionModifier")
        assertTrue(lineField.contains("heightIn(min = 48.dp)"))
        assertTrue(lineField.contains("else -> colors.outline"))
        assertTrue(lineField.contains("focused -> colors.primary"))
        assertTrue(components.contains("unfocusedBorderColor = MaterialTheme.colorScheme.outline"))
        assertTrue(controls[0].contains("Role.RadioButton"))
        // Reference results are plain rows: no card border or grey fill — a leading check and
        // a light primary tint mark the selection instead of the radio circle.
        assertFalse(controls[1].contains("OutlinedCard"))
        assertFalse(controls[1].contains("BorderStroke"))
        assertTrue(controls[1].contains("colors.primary.copy(alpha = 0.08f)"))
        assertTrue(controls[1].contains("Icons.Filled.Check"))
        // Creators are plain rows now: a role dialog replaces the bordered FilterChip role row
        // and the Person/Single name selector.
        assertTrue(controls[3].contains("CreatorRoleDialog("))
        assertTrue(controls[3].contains("creatorRoleSelected(row, role)"))
        assertFalse(controls[3].contains("FilterChip"))
        assertFalse(controls[3].contains("BorderStroke("))
        assertTrue(controls[4].contains("BorderStroke(1.dp, colors.outline)"))
        assertTrue(controls[7].contains("OutlinedButton(onClick = onClick"))
        assertTrue(section(settings, "internal fun SettingsDivider", "private val settingsIcons")
            .contains("MaterialTheme.colorScheme.outlineVariant else cardBorder()"))
    }
}
