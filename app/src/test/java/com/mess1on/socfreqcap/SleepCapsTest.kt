package com.mess1on.socfreqcap

import org.junit.Assert.*
import org.junit.Test

class SleepCapsTest {
    @Test fun independentPoliciesAndUnits() {
        val ds = fields("""sleep_api=1
            |sleep_axis_0=little,3532800,1996800,1785600,0
            |sleep_points_0=1785600 1996800 3532800
            |sleep_axis_4=mid,3000000,2000000,1500000,50
            |sleep_points_4=1500000 2000000 3000000
            |sleep_axis_6=mid2,3000000,2000000,1400000,0
            |sleep_points_6=1400000 2000000 3000000
            |sleep_axis_7=big,4320000,1689600,1401600,0
            |sleep_points_7=1401600 1689600 4320000
            |sleep_axis_gpu=gpu,1100000000,389000000,342000000,36
            |sleep_points_gpu=342000000 389000000 1100000000""".trimMargin())
        val axes = ds.sleepAxes()
        assertEquals(5, axes.size)
        assertTrue(axes.all { it.target(0)!! < it.saver!! })
        assertEquals(1500000L, axes[1].target(50))
        assertEquals(1400000L, axes[2].target(50))
        assertEquals(389000000L, axes.last().target(36))
        assertNull(axes.last().target(10))
        assertTrue((ds - "sleep_api").sleepAxes().isEmpty())
        assertEquals(4, (ds + ("sleep_points_0" to "1000000 bad")).sleepAxes().size)
    }
    @Test fun saveRetainsUnavailableAxesAndZeroMeansAuto() {
        assertEquals("0:30,6:41,gpu:33", sleepPatch("6:41", mapOf("gpu" to "33", "0" to "30")))
        assertEquals("auto", sleepPatch("6:41", mapOf("6" to "0")))
        for (bad in listOf("0:00", "gpu:101", "0:20,0:40", "-1:1", "16:1")) assertNull(sleepPatch(bad, emptyMap()))
    }
}
