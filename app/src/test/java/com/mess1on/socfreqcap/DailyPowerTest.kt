// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap
import org.junit.Assert.*
import org.junit.Test
class DailyPowerTest {
    private val base=fields("alive=1\nhealth_state=fresh\nsnapshot_ms=1000\ntick=500\neff_watch=65,21\n")
    private fun make(v:String)=(base+("eff_daily" to v)).dailyPower()
    @Test fun consistencyIsIndependentOfMeanPower() {
        val r=make("2000000,1800000,3600000,1800000,30000,200000,1200000,2400000,2400000,5")!!
        assertEquals(2.0,r.watts!!,1e-8);assertEquals(R.string.dp_mismatch,r.verdict(Pack.DUAL));assertEquals(R.string.dp_consistent,r.verdict(Pack.SINGLE))
        assertEquals(R.string.dp_consistent,r.copy(mj=3450000,high=0,gaugeMj=2200000,pairMj=2250000).verdict(Pack.SINGLE))
        assertEquals(R.string.dp_consistent,r.copy(mj=3500000,high=10000).verdict(Pack.SINGLE))
    }
    @Test fun coverageCannotBeReplacedByATinyQuietWindow(){
        val d=make("2100000,1800000,1800000,0,0,300000,1200000,1200000,1200000,0")!!
        assertEquals(R.string.dp_partial,d.verdict(Pack.SINGLE))
        assertEquals(R.string.dp_short,d.copy(valid=1799999).verdict(Pack.SINGLE))
        assertEquals(R.string.dp_nopair,d.copy(on=1800000,paired=500000).verdict(Pack.SINGLE))
        assertEquals(R.string.dp_mismatch,d.copy(on=1800000,gaugeMj=2400000).verdict(Pack.SINGLE))
    }
    @Test fun neverConvertDamagedOrOlderFramesIntoSuccessfulMeasurements(){
        assertNull(base.dailyPower());assertEquals(21L,base.wakeFilter())
        assertNull((base+("eff_watch" to "65536,1")).wakeFilter());assertNull((base+("eff_watch" to "0,999")).wakeFilter())
        for(v in listOf("5,8,3,0,0,0,0,0,0,0","500,500,0,5,0,0,0,0,0,0","50000,50000,52100,0,0,0,45000,54000,50000,0","0,0,0,0,0,0,0,1,0,0","1,1,1,-2,0,0,0,0,0,0"))assertNull(make(v))
        assertNull((base+mapOf("paused" to "1","eff_daily" to "10000,10000,20000,0,0,0,0,0,0,0")).dailyPower())
    }
}
