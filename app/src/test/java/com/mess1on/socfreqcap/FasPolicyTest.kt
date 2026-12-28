package com.mess1on.socfreqcap

import org.junit.Assert.*
import org.junit.Test

class FasPolicyTest {
    @Test fun oneTapDoesNotOverwriteAdvancedChoices() {
        assertEquals(mapOf("FAS_ENABLED" to "1", "FAS_OBSERVE" to "0"), fasSwitchPatch(true, false))
        assertEquals(mapOf("FAS_ENABLED" to "0"), fasSwitchPatch(false, false))
        assertEquals(mapOf("FAS_ENABLED" to "1", "FAS_OBSERVE" to "1"), fasSwitchPatch(true, true))
    }
    @Test fun threeIndependentControlsHaveSignedBounds() {
        assertEquals(mapOf("FAS_TARGET_PM" to 0, "FAS_CORRECT" to 1, "FAS_MARGIN_MHZ" to 0), fasDefaults)
        val base = fasDefaults.mapValues { it.value.toString() }
        for ((key, range) in mapOf("FAS_TARGET_PM" to -50..10, "FAS_CORRECT" to 0..2, "FAS_MARGIN_MHZ" to -50..100)) {
            for (n in (range.first-1)..(range.last+1)) assertEquals(n in range, validFas(base + (key to n.toString())))
            assertFalse(validFas(base - key))
            assertFalse(validFas(base + (key to "-0")))
        }
    }
    @Test fun gameAndThreadPagesRefreshWhenControlMoves() {
        val base = fields("fas_exclusive=0\nfas_reason=baseline\nfas_actual=0")
        assertTrue(base.controlsChanged(base + ("fas_exclusive" to "1"), "threads"))
        assertTrue(base.controlsChanged(base + ("fas_reason" to "queue"), "fas"))
        assertTrue(base.controlsChanged(base + ("fas_actual" to "2457600"), "fas"))
    }
}
