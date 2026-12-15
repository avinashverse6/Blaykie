package org.blaykie.nativeapp.library

import org.junit.Assert.*
import org.junit.Test

class SharedReferenceTest {
    @Test fun shareRequiresBoundedPublicWebLinkOrRecognisedId() {
        assertNull(sharedReference("file:///private/document", null))
        assertNull(sharedReference("content://private/document", null))
        assertNull(sharedReference("https://person:pass@example.org", null))
        assertNull(sharedReference("a".repeat(9000), null))
        val web = sharedReference("Paper title\nhttps://example.org/paper", null)!!
        assertFalse(web.identifier)
        assertEquals("Paper title", web.draft().title)
        assertEquals("https://example.org/paper", web.draft().fields["url"])
        assertTrue(sharedReference("https://doi.org/10.1000/xyz", null)!!.identifier)
        assertTrue(sharedReference("9780306406157", null)!!.identifier)
    }
}