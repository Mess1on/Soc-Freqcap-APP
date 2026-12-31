// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap
import org.junit.Assert.*
import org.junit.Test
class ShadowTest {
    private val good=fields("""
        alive=1
        health_state=fresh
        snapshot_ms=10001
        screen=on
        state=normal
        control_action=apply
        cpu_6=3000000
        cpu_goal_6=1800000
        cpu_max_khz_6=1800000
        eff_energy=on,15000,30000,600000,57600,4
        eff_axis_6=owned,1800000,1800000,10000,10000,0,0
        eff_shadow=candidate,6,1800000,1700000,1,0,0
    """.trimIndent())
    @Test fun preservesEvidenceAndNeverAssumesAWrite(){
        val row=good.shadowFrame()!!
        assertEquals(6,row.id);assertEquals(1700000L,row.next)
        assertEquals(1800000L,good.effAxis(6)!!.actual)
        assertNull((good-"eff_shadow").shadowFrame())
        for(change in listOf("paused" to "1","health_state" to "stale","eff_axis_6" to "equal,1800000,1800000,5000,0,5000,0","screen" to "off"))assertNull((good+change).shadowFrame())
    }
    @Test fun rejectMismatchedStepOrStaleCounters(){
        for(v in listOf("candidate,6,1800000,1500000,1,0,0","candidate,6,1800000,1800000,1,0,0","candidate,6,1700000,1600000,2,0,0","candidate,6,1800000,1700000,2,2,0","cooldown,0,0,0,2,1,2","bad,0,0,0,0,0,0"))assertNull((good+("eff_shadow" to v)).shadowFrame())
        assertEquals(1L,(good+("eff_shadow" to "cooldown,0,0,0,2,1,1")).shadowFrame()!!.rebounds)
    }
    @Test fun staleProofIsNotOwnership(){
        val p=good+mapOf("cpu_gate_6" to "fqm_expired","eff_axis_6" to "pending,1800000,1800000,5000,0,0,0")
        assertEquals(R.string.sh_stale,p.gateInfo(p.effAxis(6)!!));assertNull(p.shadowFrame());assertNull(p.gateInfo(good.effAxis(6)!!))
    }
}
