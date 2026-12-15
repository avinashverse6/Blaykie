package org.blaykie.nativeapp.account

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class KeyScreenStateTest {
    @Test fun connectRequiresNonBlankKeyAndIdleState() {
        assertFalse(canConnectKey("", false, false))
        assertFalse(canConnectKey("  \n", false, false))
        assertTrue(canConnectKey("some-key", false, false))
        assertFalse(canConnectKey("some-key", true, false))
        assertFalse(canConnectKey("some-key", false, true))
    }

    @Test fun welcomeOnlyHidesEmptySubmitWhenOAuthIsOffered() {
        assertFalse(showKeySubmit(firstRun = true, hasOAuth = true, key = "  "))
        assertTrue(showKeySubmit(firstRun = true, hasOAuth = true, key = "pasted-key"))
        assertTrue(showKeySubmit(firstRun = true, hasOAuth = false, key = ""))
        assertTrue(showKeySubmit(firstRun = false, hasOAuth = false, key = ""))
    }

    @Test fun cancellingBroadAccessWarningStaysOnWelcome() {
        val warning = AccountState(route = AccountRoute.FIRST_RUN, warning = true, message = "warning")
        val dismissed = cancelKeyEntry(warning, fromFirstRun = false)
        assertEquals(AccountRoute.FIRST_RUN, dismissed.route)
        assertFalse(dismissed.warning)
        assertTrue(dismissed.message.isEmpty())
        val settings = warning.copy(route = AccountRoute.KEY)
        assertEquals(AccountRoute.APP, cancelKeyEntry(settings, fromFirstRun = false).route)
        assertEquals(AccountRoute.FIRST_RUN, cancelKeyEntry(settings, fromFirstRun = true).route)
    }

    @Test fun visibilityToggleAlternates() {
        assertTrue(nextKeyVisibility(false))
        assertFalse(nextKeyVisibility(true))
    }

    @Test fun keyFieldUsesNonSaveableMemoryAndClearsOnDisposal() {
        val root = listOf(File("../.."), File("."), File("../../.."))
            .first { File(it, "native/app/build.gradle.kts").isFile }
        val source = File(root, "native/app/src/main/java/org/blaykie/nativeapp/account/AccountScreens.kt").readText()
        val firstRun = source.substringAfter("AccountRoute.FIRST_RUN ->").substringBefore("AccountRoute.KEY ->")
        assertTrue(firstRun.contains("BackHandler(enabled = state.checking)"))
        assertTrue(firstRun.contains("controller.skip()"))
        assertTrue(firstRun.contains("KeyScreen(state, firstRun = true"))
        assertTrue(firstRun.contains("if (controller.oauthAvailable)"))
        assertTrue(firstRun.contains("controller.startOAuth()"))
        assertFalse(firstRun.contains("controller.openKey("))
        val screen = source.substringAfter("private fun KeyScreen(").substringBefore("internal fun AccountSection")
        assertTrue(screen.contains("var key by remember { mutableStateOf(\"\") }"))
        assertFalse(screen.contains("rememberSaveable"))
        assertTrue(screen.contains("onDispose { key = \"\" }"))
        assertTrue(screen.contains("visible = nextKeyVisibility(visible)"))
    }
}
