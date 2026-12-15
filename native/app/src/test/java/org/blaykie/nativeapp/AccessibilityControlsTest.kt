package org.blaykie.nativeapp

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Source-level guards; semantics and touch behavior still need a device. */
class AccessibilityControlsTest {
    private val root = listOf(File("../.."), File("."), File("../../.."))
        .first { File(it, "native/app/build.gradle.kts").isFile }
    private fun source(path: String) = File(root, "native/app/src/main/java/org/blaykie/nativeapp/$path").readText()

    @Test fun updateAnnouncementIsConditionalOnTheSettingsTab() {
        val bar = source("RootNavigation.kt").substringAfter("internal fun RootNavigationBar(")
        assertTrue(bar.contains("tab == RootTab.SETTINGS && updateAvailable) Modifier.semantics { stateDescription = \"update available\" } else Modifier"))
        assertTrue(bar.contains("Text(tab.label,"))
    }

    @Test fun exportSpacingRowsHaveRadioSemanticsAndA48DpTouchTarget() {
        val export = source("export/ExportScreen.kt")
        assertTrue(export.contains("Column(Modifier.selectableGroup())"))
        assertTrue(export.contains("heightIn(min = 48.dp).selectable(selected = state.line == value"))
        assertTrue(export.contains("enabled = idle, role = Role.RadioButton, onClick = { controller.setLine(value) }"))
        assertTrue(export.contains("Icons.Filled.Check, contentDescription = null"))
        assertTrue(export.contains("contentDescription = \"Back\""))
        assertTrue(export.contains("liveRegion = LiveRegionMode.Polite"))
    }
}
