package org.blaykie.nativeapp.export

import org.junit.Assert.*
import org.junit.Test

class OptionalExportSwitchTest {
    @Test fun omissionsRequireAChoiceBeforeOpeningThePicker() {
        val state = ExportState(phase = ExportPhase.CHOOSE)
        assertEquals(state, state.reviewMissing())
        val prompt = state.copy(omitted = 1).reviewMissing()
        assertEquals(ExportPhase.REVIEW, prompt.phase)
        assertFalse(mayStartExport(prompt.phase))
        assertFalse(prompt.canShare)
    }

    @Test fun cancellationKeepsLineSettingAndClearsStaleProcessorDetails() {
        val pending = ExportState(phase = ExportPhase.PREPARING, line = "double",
            languageSummary = "English", styleTitle = "Earlier", omitted = 2)
        assertEquals(ExportState(line = "double", message = "Export cancelled."), pending.cancelledExport())
    }

    @Test fun disablingOnlyCancelsPendingOptionalWork() {
        for (phase in listOf(ExportPhase.PREPARING, ExportPhase.FALLBACK, ExportPhase.REVIEW, ExportPhase.CHOOSE, ExportPhase.WAITING)) {
            assertTrue(shouldCancelOptionalExport(true, phase))
            assertFalse(shouldCancelOptionalExport(false, phase))
        }
        for (phase in listOf(ExportPhase.IDLE, ExportPhase.WRITING, ExportPhase.DONE)) {
            assertFalse(shouldCancelOptionalExport(true, phase))
        }
    }
}
