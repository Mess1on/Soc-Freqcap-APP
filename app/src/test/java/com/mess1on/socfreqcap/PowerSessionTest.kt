// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap
import org.junit.Assert.*
import org.junit.Test

class PowerSessionTest {
    @Test fun dashboardWidthUsesAvailableSpaceAndFontScale(){
        assertEquals(4,summaryColumns(320f,1f))
        assertEquals(2,summaryColumns(260f,1f))
        assertEquals(2,summaryColumns(320f,1.3f))
        assertEquals(4,summaryColumns(440f,1.4f))
    }
    private val raw="""usage_token=42,54899
usage_time=2200000
usage_sensors=3955000,326,65
usage_v=1
usage_span=2100000
usage_curve=0:71:com.demo,1100000:68:-,2100000:65:com.demo
usage_daily=1800000,1800000,450000000,1800000,585000000,348
usage_game=100000,300000,75000000,0,0,-1
usage_row_0=com.demo,daily,900000,900000,225000000,900000,292500000,348
usage_row_1=com.game,game,100000,300000,75000000,0,0,-1"""
    private fun parse(s:String)=parseUsage(s,42,2201000)
    @Test fun chartsAndCellFactorAreReadOnly(){
        val a=parse(raw)!!;assertEquals(5920000L,parse(raw.replace("326,65","326,65,5920000"))!!.fullUah);assertEquals(3,a.curve.size);assertEquals("com.demo",a.curve.first().pkg)
        assertEquals(32.5,a.daily.temp!!,0.0);assertNull(a.game.temp)
        assertEquals(1.0,a.daily.watts(Pack.SINGLE)!!,0.0);assertEquals(2.0,a.daily.watts(Pack.DUAL)!!,0.0)
        assertEquals(500.0,a.daily.current(Pack.DUAL)!!,0.0);assertEquals(2L,a.estimatedMs(5920000,Pack.SINGLE)!!/a.estimatedMs(5920000,Pack.DUAL)!!)
        assertEquals(1800000L,a.daily.mj);assertEquals(348L,a.rows.first().stats.peak)
        assertNull(a.estimatedMs(0,Pack.DUAL));assertEquals(6.0,a.rows.last().stats.watts(Pack.DUAL)!!,0.0)
    }
    @Test fun sessionIdentityAndDiscontinuities(){
        assertNull(parseUsage(raw,43,2201000));assertNull(parseUsage(raw,42,2250000));assertNull(parseUsage(raw,42,2199999))
        assertNull(parse(raw+"\nusage_span=1"));assertNull(parse(raw.replace("65:com.demo","101:com.demo")))
        assertNull(parse(raw.replace("1100000:68", "0:68")));assertNull(parse(raw.replace("com.demo","../bad")))
        assertNull(parse(raw.replace("900000,900000,","1800001,900000,")))
        assertNull(parse(raw.replace("225000000,","-1,")))
    }
    @Test fun missingDataIsNotReportedAsZeroPower(){
        val a=parse(raw.substringBefore("usage_curve=")+"usage_curve=\nusage_daily=0,0,0,0,0,-1\nusage_game=0,0,0,0,0,-1")!!
        assertNull(a.all.watts(Pack.DUAL));assertNull(a.all.current(Pack.SINGLE));assertTrue(a.rows.isEmpty());assertTrue(a.curve.isEmpty())
        assertEquals("1h02m",durationText(3720000));assertEquals("—",durationText(0))
    }
    @Test fun sameWindowCalibrationUsesUnscaledGauge(){
        val d=DailyPower(3043324,2971679,3653272,0,0,71645,1996940,4138844,2091651,11)
        assertTrue(d.mismatch(Pack.SINGLE));assertFalse(d.mismatch(Pack.DUAL));assertEquals(R.string.dp_consistent,d.verdict(Pack.DUAL))
    }

    @Test fun estimateStartsAtOneSecondAndNeverInventsCapacity(){
        val s=parse(raw)!!
        val empty=Drain(0,0,0,0,0,-1)
        val short=s.copy(daily=Drain(1000,1500,375000,0,0,-1),game=empty)
        assertEquals(57600000L,short.estimatedMs(6000000,Pack.SINGLE)!!)
        assertEquals(28800000L,short.estimatedMs(6000000,Pack.DUAL)!!)
        assertNull(short.copy(daily=short.daily.copy(ms=999)).estimatedMs(6000000,Pack.SINGLE))
        assertNull(short.copy(daily=short.daily.copy(maMs=0)).estimatedMs(6000000,Pack.SINGLE))
        assertNull(short.estimatedMs(-1,Pack.SINGLE))
    }
    @Test fun historyNeverInheritsTheCurrentPidOrClock(){
        val id="000001acc1234567000087654321abcd"
        val saved=raw+"\nusage_id=$id\nusage_idle=60000,2000"
        val a=parseArchive(id,saved)!!;assertEquals(60000L,a.idleMs);assertEquals(2000L,a.idleUah)
        assertNull(parseUsage(saved,42,3000000));assertNull(parseArchive("b".repeat(32),saved))
        assertNull(parseArchive(id,saved+"\nusage_id=$id"));assertNull(parseArchive("../delete",saved))
        assertNull(parseArchive(id,saved.replace("60000,2000","2200000,2000")))
        assertEquals(id,historyEntries("$id,2100000\n").single().first)
        assertTrue(runCatching{historyEntries("$id,1\n$id,1")}.isFailure)
        assertTrue(runCatching{historyEntries("../games,1")}.isFailure)
    }
    @Test fun historyReturnsToLivePageBeforeLeavingStats(){
        val n=Navigation();n.open("features");n.open("energy");n.open("energy_record")
        assertEquals("energy_record",n.route);assertEquals("energy",n.backTarget)
        assertTrue(n.back());assertEquals("energy",n.route);assertTrue(n.back());assertEquals("features",n.route)
    }
}
