// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import org.junit.Assert.*
import org.junit.Test

class LimitReadingTest {
    private val gpu=fields("alive=1\nscreen=on\nstate=normal\ncpu_downonly=1\ngpu_ok=1\ngpu_unit=Hz\ngpu_max=1100000000\ngpu_limit_hz=389000000\ngpu_cap=396000000,389000000,389000000,1,0\ngpu_result=matched")
    @Test fun liveReadbackSurvivesHandbackAndNeverClaimsControl(){
        for(k in listOf("state=full", "state=game", "state=unknown", "screen=off", "handoff_pending=1", "alive=0", "health_state=stale")){
            val d=(gpu+fields(k+"\ngpu_cap=0,0,1100000000,1,0")).domains().single()
            assertEquals("389 / 1100 MHz",d.limitText);assertFalse(d.limitAlert);assertFalse(d.actualKnown);assertEquals(0L,d.targetKHz)
        }
    }
    @Test fun missingOrInvalidReadIsNeverPeakOrStaleReceipt(){
        for(v in listOf("0","-1","389","389000","1100000001","00389000000","bad"))
            assertEquals("—",(gpu+("gpu_limit_hz" to v)).domains().single().amount)
        assertEquals("—",(gpu+("gpu_ok" to "0")).domains().single().amount)
        assertEquals("—",(gpu+("gpu_unit" to "MHz")).domains().single().amount)
        assertEquals("389",(gpu-"gpu_cap").domains().single().amount)
    }
    @Test fun downOnlyAndTransientAreNotErrors(){
        val different=gpu+fields("gpu_cap=396000000,389000000,342000000,1,0\ngpu_limit_hz=342000000")
        for(s in listOf("lower","pending","matched","floor","unconfirmed","limited")){
            val d=(different+("gpu_result" to s)).domains().single()
            assertEquals("342",d.amount);assertFalse(d.actualKnown);assertFalse(d.limitAlert)
        }
        for(s in listOf("locked","rejected"))assertTrue((different+("gpu_result" to s)).domains().single().limitAlert)
    }
    private val status=fields("cpu_0=3532800\ncpukey_0=CPU_PCT_LITTLE\ncpu_6=4320000\ncpukey_6=CPU_PCT_BIG")
    private val kt="ktinfo=2\npolicy=policy0\twalt\t500,0,0,0,1\t0,0,0,0,1\t90,90,90,0,1\npolicy=policy6\twalt\t0,0,0,0,1\t50,50,50,0,1\t90,90,90,0,1\n"
    @Test fun policyNumbersAreNotIndicesAndZeroIsLive(){
        val rows=kernelTargets(status,kt)
        assertEquals(listOf("KT_HISPEED","KT_UP0","KT_DN0","KT_UP1","KT_DN1"),rows.map{it.key})
        assertEquals(listOf(90,0,50,500,0),rows.map{it.live});assertTrue(rows.all{it.editable})
        assertEquals(listOf("CPU_PCT_BIG"),rows[1].cores);assertEquals(listOf("CPU_PCT_LITTLE"),rows[3].cores)
    }
    @Test fun omittedNodeDoesNotInventAControlOrRenumberRanks(){
        val partial=kernelTargets(status,kt.substringBefore("policy=policy6").replace("0,0,0,0,1\t90","-\t90"))
        assertTrue(partial.any{it.key=="KT_UP1"});assertFalse(partial.any{it.key.startsWith("KT_DN") || it.editable})
        assertTrue(kernelTargets(status,kt+kt).isEmpty());assertTrue(kernelTargets(status,"").isEmpty())
    }
    @Test fun differentHispeedValuesAndSharedNodesAreNotMisrepresented(){
        val rows=kernelTargets(status,kt.replaceFirst("90,90,90,0,1","85,90,90,1,1"))
        val load=rows.first();assertNull(load.live);assertEquals(listOf(85,90),load.samples);assertFalse(load.editable)
    }
    @Test fun independentCpusetRequiresBothCapabilitiesAndActiveMode(){
        val frame=fields("alive=1\nstrat=0\ncpu_downonly=1\ncpu_control=downonly\ncap_only=1\nr4_kernel=1\nr4_cpuset=1\nkt_cpuset_presets=1")
        val cfg=fields("STRATEGY=cap\nKT_CPUSET=0\nBIG_OFFLINE=0")
        for(mode in listOf("1","2","3")){
            val base=cfg+("KERNEL_TUNE" to mode)
            assertTrue(frame.restrictedSaveAllowed(base,groupChange(true)))
            assertEquals(mode,(base+groupChange(true))["KERNEL_TUNE"])
            assertFalse((frame-"r4_cpuset").restrictedSaveAllowed(base,groupChange(true)))
            assertFalse(frame.restrictedSaveAllowed(base+("BIG_OFFLINE" to "1"),groupChange(true)))
        }
        assertFalse(frame.restrictedSaveAllowed(cfg+("KERNEL_TUNE" to "0"),groupChange(true)))
        assertFalse((frame-"kt_cpuset_presets").restrictedSaveAllowed(cfg+("KERNEL_TUNE" to "1"),groupChange(true)))
    }
}
