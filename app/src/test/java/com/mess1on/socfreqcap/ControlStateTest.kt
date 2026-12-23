// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import org.junit.Assert.*
import org.junit.Test

class ControlStateTest {
    private val live = fields("alive=1\npid=1234\nsf_options=1\ncap_only=1\ncpu_downonly=1\nstrat=0\ncpu_control=downonly\nhandoff_pending=0\nstate=normal\nscreen=on\nr4_kernel=1\nr4_cpuset=1\nr4_threads=1\nr4_offline=1\nr4_boost=1\nr4_min=1\nr4_limiter=1")
    private val gap = live + fields("cpu_control=pending\nstate=unknown\nreason=focus_wait\nscreen=unknown")
    private val conf = fields("STRATEGY=cap\nKERNEL_TUNE=2\nKT_CPUSET=0\nBIG_OFFLINE=0\nTHREAD_ALLOC=0")
    @Test fun focusGapIsNotMissingHardware() {
        for (key in listOf("r4_kernel", "r4_threads", "r4_cpuset", "r4_offline", "r4_boost", "r4_min", "r4_limiter")) {
            assertTrue(gap.offersControl(key)); assertFalse(gap.r4(key))
            for (bad in listOf(gap - key, gap - "sf_options", gap - "pid", gap + ("disabled" to "1"),
                gap + ("paused" to "1"), gap + ("safemode" to "1"), gap + ("cpu_system" to "1"))) {
                assertFalse(bad.offersControl(key))
            }
        }
        assertTrue(gap.controlHandoff()); assertFalse(gap.restrictedSaveAllowed(conf, groupChange(true)))
        assertFalse(live.controlHandoff()); assertTrue(live.restrictedSaveAllowed(conf, groupChange(true)))
    }
    @Test fun repeatedReturnRecoversEvenWhenOnlyControlChanged() {
        for (route in listOf("tuning", "threads", "cfg_threads", "cfg_limits", "limiter", "features")) {
            assertTrue(route.isControlPage()); assertTrue(gap.controlsChanged(live,route))
            assertTrue(live.controlsChanged(gap,route)); assertFalse(live.controlsChanged(live + ("tick" to "93"),route))
        }
        val full = live + ("state" to "full")
        assertTrue(full.offersControl("r4_kernel")); assertTrue(full.restrictedSaveAllowed(conf, mapOf("THREAD_ALLOC" to "1")))
        assertFalse(full.restrictedSaveAllowed(conf + ("STRATEGY" to "smart"), groupChange(true)))
    }
    @Test fun cpusetRequiresExplicitOptInAndNoOfflineConflict() {
        assertEquals(mapOf("KT_CPUSET" to "1", "KERNEL_TUNE" to "3"),groupChange(true))
        assertFalse(live.restrictedSaveAllowed(conf, mapOf("KT_CPUSET" to "1")))
        assertFalse(live.restrictedSaveAllowed(conf + ("BIG_OFFLINE" to "1"),groupChange(true)))
        assertFalse(live.restrictedSaveAllowed(conf + groupChange(true),mapOf("BIG_OFFLINE" to "1")))
        assertTrue(live.restrictedSaveAllowed(conf + groupChange(true),groupChange(false)))
    }
    @Test fun readbackIsIndependentFromSavedValue() {
        val active = live + fields("kt_cpuset_state=active\nkt_cpuset_active=1")
        assertEquals(GroupEffect.APPLIED,active.groupEffect(3,true,false))
        assertEquals(GroupEffect.WAITING,live.groupEffect(3,true,false))
        assertEquals(GroupEffect.SUSPENDED,gap.groupEffect(3,true,false))
        assertEquals(GroupEffect.SUSPENDED,(active + ("screen" to "off")).groupEffect(3,true,false))
        assertEquals(GroupEffect.OFFLINE,active.groupEffect(3,true,true))
        assertEquals(GroupEffect.BLOCKED,(active + ("kt_cpuset_state" to "blocked")).groupEffect(3,true,false))
        assertEquals(GroupEffect.DISABLED,live.groupEffect(2,false,false))
        assertEquals(mapOf("foreground" to "0-5", "top-app" to "0-7"), parseGroupRanges("foreground=0-5\ntop-app=0-7\nunknown=0-3\nrestricted=bad"))
    }
}
