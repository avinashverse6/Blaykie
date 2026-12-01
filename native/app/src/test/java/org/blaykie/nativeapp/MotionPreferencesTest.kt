package org.blaykie.nativeapp

import androidx.datastore.preferences.core.mutablePreferencesOf
import org.junit.Assert.*
import org.junit.Test

class MotionPreferencesTest {
    @Test fun animationRequiresUserAndSystemPermission() {
        assertTrue(animationsEnabled(true, 1f))
        assertFalse(animationsEnabled(true, 0f))
        assertFalse(animationsEnabled(false, 1f))
        assertFalse(animationsEnabled(false, 0f))
        assertTrue(animationsEnabled(true, null))
        assertFalse(animationsEnabled(false, null))
    }
    @Test fun preferenceDefaultsAndSavedValues() {
        val prefs = mutablePreferencesOf()
        assertEquals(true to false, readMotionSettings(prefs))
        prefs[animationsKey] = false; prefs[vibrationKey] = true
        assertEquals(false to true, readMotionSettings(prefs))
        prefs[animationsKey] = true; prefs[vibrationKey] = false
        assertEquals(true to false, readMotionSettings(prefs))
    }
    @Test fun hapticOnlyAllowedForEnabledSuccessEvents() {
        assertEquals(setOf(HapticEvent.CITATION_SAVED, HapticEvent.ITEM_SAVED), HapticEvent.entries.toSet())
        HapticEvent.entries.forEach { event ->
            assertFalse(shouldVibrate(false, event)); assertTrue(shouldVibrate(true, event))
        }
    }
}
