package org.blaykie.nativeapp

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The root box must take the larger of the system-bar and keyboard insets per side;
 * stacking systemBarsPadding() on imePadding() leaves a navigation-bar-high strip above
 * Gboard. The citation sheet keeps owning its own IME inset while it is open.
 */
class RootInsetsTest {
    private val root = listOf(File("../.."), File("."), File("../../.."))
        .first { File(it, "native/app/build.gradle.kts").isFile }

    @Test fun rootTakesTheLargerInsetInsteadOfStacking() {
        for (variant in listOf("csl", "release")) {
            val source = File(root, "native/app/src/$variant/java/org/blaykie/nativeapp/MainActivity.kt").readText()
            assertTrue("$variant root unions systemBars with the IME",
                source.contains("windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.ime))"))
            assertFalse("$variant no stacked systemBarsPadding().imePadding()",
                source.contains("systemBarsPadding().imePadding()"))
            assertTrue("$variant the citation sheet still owns its IME inset",
                source.contains("systemBarsPadding()"))
        }
        val form = File(root, "native/app/src/main/java/org/blaykie/nativeapp/citation/CitationForm.kt").readText()
        assertTrue("the sheet lifts itself above the keyboard",
            form.contains("align(Alignment.BottomCenter).imePadding()"))
    }
}
