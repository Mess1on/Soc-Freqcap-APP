// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import org.junit.Assert.*
import org.junit.Test

class EfficiencyTest {
    private val s = fields("""
        alive=1
        health_state=fresh
        snapshot_ms=10001
        screen=on
        state=normal
        control_action=apply
        cpu_0=3532800
        cpu_goal_0=1785600
        cpu_max_khz_0=2227200
        gpu_max=1100000000
        eff_energy=on,15000,30000,600000,57600,4
        eff_axis_0=vote,1785600,2227200,10000,2000,3000,4000
        eff_axis_16=equal,389000000,389000000,0,0,0,0
        eff_events=6,2
        eff_query_0=9,1,300
    """.trimIndent())
    @Test fun recoveryCountsNeverPromoteStaleOrContradictoryFrames(){
        val dark=s+fields("screen=off\ncontrol_action=handoff\nhandoff_pending=1\nhandoff_submitted=1\neff_restore=12,4,27,1\neff_pace=500,21")
        assertEquals(listOf(12L,4L,27L,1L),dark.restoreActivity());assertEquals(listOf(500L,21L),dark.windowWaits())
        assertNull(s.restoreActivity());assertNull(s.windowWaits())
        for(invalid in listOf("eff_restore" to "1,2,3,2","eff_restore" to "1,0,1","eff_restore" to "0,0,0,1",
            "eff_restore" to "1,-1,0,0","health_state" to "stale","screen" to "on","handoff_pending" to "0","handoff_submitted" to "0")){
            assertNull((dark+invalid).restoreActivity())
        }
        assertEquals(0L,(s+("eff_restore" to "3,2,1,0")).restoreActivity()?.last())
        assertNull((dark+("health_state" to "stale")).windowWaits())
    }
    @Test fun routesAreOptionalAndBoundedByTheirSource(){
        val updated=s+("eff_routes" to "1,2,0,6,0,3,1")
        assertEquals(listOf(1L,2L,0L,6L,0L,3L,1L),updated.routeStats());assertNull(s.routeStats())
        assertNull((updated+("health_state" to "stale")).routeStats())
        for (bad in listOf("0,0,1,9,0,0,0","1,2,0,6,0,1,2","0,0,-1,0,0,0,0","0,0,1,0,0,0"))
            assertNull((s+("eff_routes" to bad)).routeStats())
    }
    @Test fun chargeCounterIsNeverScaledTwice(){
        val split=s+fields("eff_charge_mj=12000,57600")
        val f=split.meterFrame()!!
        assertEquals(48000L,f.lit.adjusted(Pack.DUAL).mj)
        assertEquals(30000L,f.lit.adjusted(Pack.SINGLE).mj)
        assertEquals(0.096,f.dark.adjusted(Pack.DUAL).watts!!,0.000001)
        assertEquals(60000L,s.meterFrame()!!.lit.adjusted(Pack.DUAL).mj)
        for(bad in listOf("0,-1","-1,0","30001,0","0,57601","0,0,0","1","x,y")) {
            assertNull((s+("eff_charge_mj" to bad)).meterFrame())
        }
    }
    @Test fun powerUsesOnlyTheCorrespondingCoveredTime() {
        val meter=s.meterFrame()!!
        assertEquals(2.0,meter.lit.watts!!,0.00001)
        assertEquals(0.096,meter.dark.watts!!,0.00001)
        assertEquals(30.0,meter.lit.joules!!,0.00001)
        assertEquals(4L,meter.gaps)
        assertNull(MeterBucket(3000,6000).watts)
        assertNull(MeterBucket(0,0).joules)
    }
    @Test fun noControlOrEnergyClaimsWhenStaleOrPaused() {
        for(row in listOf("paused" to "1","alive" to "0","health_state" to "stale","disabled" to "1","safemode" to "1","snapshot_ms" to "0")) {
            val a=s+row
            assertNull(a.effAxis(0)); assertNull(a.meterFrame()); assertNull(a.queryCost(0)); assertNull(a.eventCounts())
        }
        assertNull((s-"eff_energy").meterFrame())
    }
    @Test fun latencyIsABucketNotAFabricatedPercentile(){
        assertEquals(listOf(21L,56L,351L),(s+("eff_cost" to "21,56,351")).cpuTimes())
        assertNull((s+("eff_cost" to "21,56,185")).cpuTimes())
        assertNull((s+("eff_cost" to "-2,0,0")).cpuTimes())
    }
    @Test fun ownIsNotInferredFromMatchingValues() {
        val a=s.effAxis(0)!!;assertEquals("vote",a.reason);assertEquals(20.0,a.ownedPct!!,0.001)
        val g=s.effAxis(16)!!;assertEquals("equal",g.reason);assertNull(g.ownedPct)
        assertNull((s+("cpu_max_khz_0" to "1785600")).effAxis(0))
        assertNull((s+("control_action" to "handoff")).effAxis(0))
        assertNull((s+("eff_axis_0" to "owned,1785600,2227200,10000,0,0,0")).effAxis(0))
        assertNull((s+("eff_axis_0" to "vote,1785600,2227200,10000,9000,3000,2000")).effAxis(0))
    }
    @Test fun rejectBrokenMetricsButKeepLegacyAndOtherRows() {
        for(v in listOf("on,0,1,0,0,0","on,1,2,-5,0,0","fake,1,2,0,0,0","on,1,2,0,3,0", "on,1,2,0,0,0,0", "on,9999999999999999999999,1,2,3,4"))
            assertNull((s+("eff_energy" to v)).meterFrame())
        assertEquals(listOf(9L,1L,300L),s.queryCost(0));assertEquals(listOf(6L,2L),s.eventCounts())
        assertNull((s+("eff_query_0" to "5,6,7")).queryCost(0));assertNull(s.queryCost(4))
    }

    @Test fun ecoMetricsAreOptionalAndNeverAcceptInventedDomains(){
        val a="65,1,1,1,10,2,4,3,1,55,20,5,1,2,1,0"
        fun frame(domain:String,pair:String)= (s+mapOf("eff_eco" to domain,"eff_pair" to pair)).ecoEvidence()
        assertNull(s.ecoEvidence());assertEquals(19,frame(a,"4,1,0")!!.size)
        assertNull(frame(a,"3,1,0"));assertNull(frame(a,"8,2,3"))
        assertNull(frame(a.replaceFirst("65,","64,"),"4,1,0"));assertNull(frame(a+",4","4,1,0"))
    }
}
