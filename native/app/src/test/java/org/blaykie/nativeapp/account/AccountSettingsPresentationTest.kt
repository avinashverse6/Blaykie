package org.blaykie.nativeapp.account

import org.blaykie.nativeapp.zotero.KeyPermissions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountSettingsPresentationTest {
    private val permissions = KeyPermissions(true, false, false, false, false)
    private val signedIn = AccountSummary(42, "1234", permissions, username = "alice")
    private val keyOnly = AccountSummary(42, "1234", permissions)

    @Test fun accountRowSummaryUsesOnlyAccountMetadata() {
        assertEquals("Signed in as alice", accountSupportingLine(signedIn))
        assertEquals("Using an API key", accountSupportingLine(keyOnly))
        assertEquals("Using an API key", accountSupportingLine(keyOnly.copy(username = "  ")))
        assertEquals("Not signed in", accountSupportingLine(null))
    }

    @Test fun signInEntriesOnlyAppearWithoutAStoredAccount() {
        assertTrue(accountSignInEntries(signedIn, true).isEmpty())
        assertTrue(accountSignInEntries(keyOnly, false).isEmpty())
        assertEquals(listOf("Sign in with Zotero", "Use an API key instead (Advanced)", "Add key"), accountSignInEntries(null, true))
        assertEquals(listOf("Add key"), accountSignInEntries(null, false))
    }
}
