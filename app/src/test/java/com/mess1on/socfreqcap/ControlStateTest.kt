// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import org.junit.Assert.*
import org.junit.Test

class ControlStateTest {
    private val live = fields("alive=1\npid=1234\nsf_options=1\ncap_only=1\ncpu_downonly=1\nstrat=0\ncpu_control=downonly\nhandoff_pending=0\nstate=normal\nscreen=on\nr4_kernel=1\nr4_cpuset=1\nkt_cpuset_presets=1\nr4_threads=1\nr4_offline=1\nr4_boost=1\nr4_min=1\nr4_limiter=1")
    private val gap = live + fields("cpu_control=pending\nstate=unknown\nreason=focus_wait\nscreen=unknown")
    private val conf = fields("STRATEGY=cap\nKERNEL_TUNE=2\nKT_CPUSET=0\nBIG_OFFLINE=0\nTHREAD_ALLOC=0")
    @Test fun gpuBoostChangesRefreshTheCurrentFrequencyPage(){
        val first=live+mapOf("gbo" to "checking","gbo_detail" to "settling","gbo_src" to "kgsl")
        for (s in listOf("transient","yielded","blocked","active")) {
            assertTrue(first.controlsChanged(first+("gbo" to s),"cfg_freq"))
        }
        assertTrue(first.controlsChanged(first+("gbo_detail" to "external"),"cfg_freq"))
        assertFalse(first.controlsChanged(first,"cfg_freq"))
    }
    @Test fun retiredSleepSwitchCannotBeWrittenOrImported() {
        val key = "DEEP_SLEEP_FREQ"
        for ((id, strategy) in listOf("0" to "cap", "1" to "smart")) {
            val cfg = mapOf("STRATEGY" to strategy, key to "0")
            val st = live + fields("standby_enabled=0\nstrat=$id")
            for (v in listOf("0", "1")) {
                assertFalse(st.restrictedSaveAllowed(cfg, mapOf(key to v)))
                assertFalse(st.restrictedImportAllowed(key, v))
            }
            assertFalse(live.restrictedSaveAllowed(cfg, mapOf(key to "1")))
            assertFalse(st.restrictedSaveAllowed(cfg, mapOf(key to "01")))
            assertFalse((st + ("paused" to "1")).restrictedSaveAllowed(cfg, mapOf(key to "1")))
        }
    }

    @Test fun chargeReleaseIsGlobalAndRequiresCapableDaemon() {
        assertTrue("global".isControlPage())
        val toggle=mapOf("CHG_UNCAP" to "0")
        for ((id, strategy) in listOf("0" to "cap", "1" to "smart")) {
            val cfg=mapOf("STRATEGY" to strategy,"CHG_UNCAP" to "1","QUIET_NIGHT_S" to "300")
            val st=live + fields("r4_charge=1\nstrat=$id\nstate=full\nreason=charging")
            assertEquals("充电 · 系统调度", st.summary())
            assertTrue(st.restrictedSaveAllowed(cfg, toggle + ("QUIET_NIGHT_S" to "600")))
            assertFalse((st - "r4_charge").restrictedSaveAllowed(cfg, toggle))
            assertFalse(st.restrictedSaveAllowed(cfg, mapOf("CHG_UNCAP" to "2")))
            assertFalse(st.restrictedSaveAllowed(cfg - "CHG_UNCAP", toggle))
            assertFalse(st.restrictedImportAllowed("CHG_UNCAP","1"))
        }
    }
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
        for (route in listOf("tuning", "threads", "cfg_limits", "limiter", "features")) {
            assertTrue(route.isControlPage()); assertTrue(gap.controlsChanged(live,route))
            assertTrue(live.controlsChanged(gap,route)); assertFalse(live.controlsChanged(live + ("tick" to "93"),route))
        }
        val full = live + ("state" to "full")
        assertTrue(full.offersControl("r4_kernel")); assertTrue(full.restrictedSaveAllowed(conf, mapOf("THREAD_ALLOC" to "1")))
        assertFalse(full.restrictedSaveAllowed(conf + ("STRATEGY" to "smart"), groupChange(true)))
    }
    @Test fun cpusetRequiresExplicitOptInAndNoOfflineConflict() {
        assertEquals(mapOf("KT_CPUSET" to "1"),groupChange(true))
        assertFalse((live - "kt_cpuset_presets").restrictedSaveAllowed(conf, mapOf("KT_CPUSET" to "1")))
        assertFalse(live.restrictedSaveAllowed(conf + ("BIG_OFFLINE" to "1"),groupChange(true)))
        assertFalse(live.restrictedSaveAllowed(conf + groupChange(true),mapOf("BIG_OFFLINE" to "1")))
        assertTrue(live.restrictedSaveAllowed(conf + groupChange(true),groupChange(false)))
    }
    @Test fun offlineSwitchIncludesOnlyTheActiveGroupAndPreservesFrequencyDraft() {
        val current = conf + groupChange(true) + fields("CPU_PCT_BIG=49\nBIG_MIN=1\nGPU_BOOST_OFF=1")
        val device = live + fields("cpukey_6=CPU_PCT_BIG\ncpu_6=4320000")
        val draft = mapOf("BIG_OFFLINE" to "1", "BIG_MIN" to "0", "CPU_PCT_BIG" to "45")
        val batch = frequencyBatch(current, draft)
        assertEquals(draft + ("KT_CPUSET" to "0"), batch)
        assertTrue(device.restrictedSaveAllowed(current, batch))
        assertFalse(device.restrictedSaveAllowed(current, draft))
        assertFalse((device - "r4_cpuset").restrictedSaveAllowed(current, batch))
        assertFalse(gap.restrictedSaveAllowed(current, batch))
        assertFalse((device + ("strat" to "1")).restrictedSaveAllowed(current, batch))
        assertEquals("2", (current + batch)["KERNEL_TUNE"])
        assertEquals("1", (current + batch)["GPU_BOOST_OFF"])
        assertFalse("KT_CPUSET" in draft)
    }
    @Test fun cancellingOfflineDoesNotSilentlyDisableCpuset() {
        val current = conf + groupChange(true)
        val draft = mapOf("BIG_OFFLINE" to "1")
        assertEquals(draft + ("KT_CPUSET" to "0"), frequencyBatch(current, draft))
        assertTrue(frequencyBatch(current, emptyMap()).isEmpty())
        for (other in listOf("GPU_BOOST_OFF", "BIG_MIN", "GPU_PCT")) {
            val only = mapOf(other to "1")
            assertEquals(only, frequencyBatch(current, only))
        }
        assertEquals(draft, frequencyBatch(current + ("KERNEL_TUNE" to "0"), draft))
        assertEquals(draft, frequencyBatch(conf, draft))
        assertEquals(groupChange(false), frequencyBatch(current, groupChange(false)))
    }
    @Test fun coreUpdatesRefreshFrequencyOnly() {
        val changed = live + ("r4_offline_state" to "offline")
        assertTrue(live.controlsChanged(changed, "cfg_freq"))
        assertFalse(live.controlsChanged(changed, "cfg_limits"))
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

    @org.junit.Test fun dynamicStateRequiresConfirmedReadback() {
        val a=fields("lim=1\nlmwhy=matched")
        org.junit.Assert.assertEquals(R.string.dc_running,a.dynamicCaption(true))
        org.junit.Assert.assertEquals(R.string.dc_off,a.dynamicCaption(false))
        org.junit.Assert.assertEquals(R.string.dc_wait,fields("lim=0\nlmwhy=matched").dynamicCaption(true))
        org.junit.Assert.assertEquals(R.string.dc_base,fields("lim=0\nlmwhy=no_step").dynamicCaption(true))
        org.junit.Assert.assertEquals(R.string.dc_pause,fields("lim=0\nlmwhy=touch").dynamicCaption(true))
        org.junit.Assert.assertTrue(live.controlsChanged(live+("r4_dynamic" to "1"),"limiter"))
    }
}
