package com.mess1on.socfreqcap

import org.junit.Assert.*
import org.junit.Test

class FasPolicyTest {
    @Test fun oneTapDoesNotOverwriteAdvancedChoices() {
        assertEquals(mapOf("FAS_ENABLED" to "1"), fasSwitchPatch(true, false))
        assertEquals(mapOf("FAS_ENABLED" to "0"), fasSwitchPatch(false, false))
        assertEquals(mapOf("FAS_ENABLED" to "1", "FAS_OBSERVE" to "1"), fasSwitchPatch(true, true))
    }
    @Test fun budgetMatchesNativeScaleAndClamps() {
        assertEquals(59.0, fasBudget(60, 10, 0), 0.0001)
        assertEquals(88.5, fasBudget(90, 10, 0), 0.0001)
        assertEquals(118.6, fasBudget(120, 10, 5), 0.0001)
        assertEquals(228.0, fasBudget(240, 30, -50), 0.0001)
        assertEquals(144.0, fasBudget(144, 0, 10), 0.0001)
    }
    @Test fun gameAndThreadPagesRefreshWhenControlMoves() {
        val base = fields("fas_exclusive=0\nfas_reason=baseline\nfas_actual=0")
        assertTrue(base.controlsChanged(base + ("fas_exclusive" to "1"), "threads"))
        assertTrue(base.controlsChanged(base + ("fas_reason" to "queue"), "fas"))
        assertTrue(base.controlsChanged(base + ("fas_actual" to "2457600"), "fas"))
    }
}
