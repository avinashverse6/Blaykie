package org.blaykie.nativeapp.debugdiag

import org.junit.Assert.*
import org.junit.Test

class EvidenceLogTest {
    @Test fun formatCapacityAndPrivacy() {
        assertEquals("123 PID=45 search started", evidenceLine(123, 45, "search started"))
        assertEquals((51..250).map { it.toString() }, evidenceTail((1..250).map { it.toString() }))
        assertTrue(safeEvidenceEvent("search finished count=3"))
        assertFalse(safeEvidenceEvent("search started private typed words"))
        assertFalse(safeEvidenceEvent("route secret document title"))
    }
    @Test fun watchdogThreshold() {
        assertFalse(watchdogBlocked(1500))
        assertTrue(watchdogBlocked(1501))
    }
}
