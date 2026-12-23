// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import org.junit.Assert.*
import org.junit.Test

class SliderGateTest {
    @Test fun longHoldCoalescesRefreshes() {
        val gate = SliderGate()
        val gesture = gate.begin()
        repeat(20) { assertTrue(gate.defer()); assertFalse(gate.consume()) }
        assertTrue(gate.end(gesture))
        assertFalse(gate.active)
        assertTrue(gate.consume()); assertFalse(gate.consume())
    }
    @Test fun staleReleaseCannotUnlockNewDrag() {
        val gate = SliderGate()
        val first = gate.begin()
        val next = gate.begin()
        gate.defer()
        assertFalse(gate.end(first)); assertFalse(gate.end(first))
        assertTrue(gate.active); assertTrue(gate.end(next))
        val fresh = gate.begin()
        assertFalse(gate.consume()); assertTrue(gate.end(fresh))
        assertTrue(gate.consume())
        assertFalse(gate.end(gate.begin()))
    }
}
