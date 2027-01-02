// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap
import org.junit.Test
import org.junit.Assert.*

class FrequencyTest {
    private val device=fields("""alive=1
state=normal
screen=on
handoff_pending=0
cpukey_0=CPU_PCT_LITTLE
cpukey_6=CPU_PCT_BIG
coretier_CPU_PCT_LITTLE=0,1,2,3,4,5
coretier_CPU_PCT_BIG=6,7
coretier_CPU_PCT_MID=
cpu_0=3628800
cpu_6=4608000
policyfreq_0=384000 537600 691200 787200 883200 998400 1113600 1228800 1324800 1440000 1555200 1670400 1785600 1900800 1996800 2112000 2227200 2361600 2496000 2611200 2745600 2899200 3033600 3187200 3302400 3398400 3513600 3628800
policyfreq_6=768000 883200 1017600 1132800 1267200 1382400 1497600 1632000 1747200 1862400 1977600 2112000 2227200 2438400 2668800 2880000 3129600 3398400 3648000 3763200 3859200 3974400 4070400 4185600 4262400 4339200 4396800
gpu_max=1200000000
gpufreq=1200000000 1100000000 1050000000 1000000000 902000000 826000000 726000000 646000000 578000000 500000000 461000000 422000000 382000000 342000000 282000000 222000000 191000000 160000000
gpu_cap=420000000,382000000,1200000000,2,0""")
    @Test fun usesHardwareNotTemplate(){
        val d=device.frequencyDomains();assertEquals(listOf("0","6","gpu"),d.map{it.id})
        assertEquals((0..5).toList(),d[0].sharedCores);assertEquals(listOf(6,7),d[1].sharedCores)
        assertEquals(18,d[2].points.size);assertEquals(1996800L,d[0].project(55));assertEquals(2112000L,d[1].project(46))
        assertEquals(382000000L,d[2].project(35))
    }
    @Test fun downOnlyUsesHardwareNotCurrentMaxAndNeverRoundsUp(){
        val st=device+mapOf("cpu_downonly" to "1", "cpu_control" to "downonly", "cap_only" to "1",
            "cpu_max_khz_6" to "1497600", "cpucur_6" to "1497600", "cpu_min_khz_6" to "768000")
        val rows=FrequencyCatalog().get(st)
        assertEquals(listOf("CPU_PCT_LITTLE","CPU_PCT_BIG","GPU_PCT"),rows.map{it.domain.configKey})
        val big=rows[1].domain
        assertEquals(2112000L,big.project(46))
        assertEquals(1977600L,big.project(45)) // nearest would round up
        assertEquals(4396800L,big.project(100)) // hardware peak is not an OPP
        assertNull(big.project(16));assertNull(big.project(0));assertNull(big.project(101))
        assertEquals(1900800L,rows[0].domain.project(55))
        assertEquals(382000000L,rows.last().domain.project(35));assertNull(rows.last().domain.project(1))
        for((d,choices) in rows){
            val expected=(1..100).mapNotNull { p ->
                val ceiling=d.maxNative*p/100
                val opp=d.points.lastOrNull{it<=ceiling}
                assertEquals(opp,d.project(p));opp
            }.distinct()
            assertEquals(expected,choices.map{it.native})
            for(c in choices){assertTrue(c.fromTable);assertEquals(c.native,d.project(c.percent))}
        }
        assertEquals(46,rows[1].choices.single{it.native==2112000L}.percent)
        assertNull((st-"policyfreq_6").frequencyDomains()[1].project(100))
        assertEquals(4608000L,device.frequencyDomains()[1].project(100)) // legacy
    }
    @Test fun onlyFourMappedGlobalCpuKeysAreAddedToR2(){
        val st=device+mapOf("cpu_downonly" to "1", "cpukey_2" to "CPU_PCT_MID", "cpu_2" to "2800000",
            "cpukey_4" to "CPU_PCT_MID2", "cpu_4" to "3100000")
        for(k in listOf("CPU_PCT_BIG","CPU_PCT_MID2","CPU_PCT_MID","CPU_PCT_LITTLE")){
            assertTrue(k,st.restrictedConfigAllowed(k,"46"))
            for(v in listOf("0","101","-1","01","+5","46%",""," 46"))assertFalse(v,st.restrictedConfigAllowed(k,v))
        }
        assertTrue(st.restrictedConfigAllowed("GPU_PCT","35"))
        for(k in listOf("CPU_PCT_FAKE","CPU_MIN_LOCK","FSM_CPU_MOD_BIG","KERNEL_TUNE","KT_CPUSET","BIG_MIN",
            "THREAD_ALLOC","PERF_STRENGTH","WALT_CAP","GOVERNOR","LIMITER","CAMERA_HOLD_PCT","FAS_OBSERVE"))
            assertFalse(k,st.restrictedConfigAllowed(k,"46"))
        for(bad in listOf(st-"cpu_6",st-"cpukey_6",st+("cpukey_8" to "CPU_PCT_BIG"),st+("cpu_system" to "1"))){
            assertFalse(bad.restrictedConfigAllowed("CPU_PCT_BIG","46"))
            assertFalse(bad.frequencyDomains().any{it.configKey=="CPU_PCT_BIG"})
            assertTrue(bad.restrictedConfigAllowed("GPU_PCT","35"))
        }
    }
    @Test fun everyOfferedOppRoundTrips(){
        for(d in device.frequencyDomains()){
            val picks=mappableFrequencyChoices(d.maxNative,d.points,d.kind)
            assertTrue(picks.size>12)
            for(p in picks){assertEquals(p.native,d.project(p.percent));if(p.fromTable)assertTrue(p.native in d.points)}
        }
    }
    @Test fun zeroPendingFlagIsValidAndReadbackIsNotATarget(){
        val gpu=device.gpuReadback();assertTrue(gpu.mismatch);assertFalse(gpu.confirmed);assertFalse(gpu.pending)
        assertEquals(1200000000L,gpu.actualHz);assertEquals(382000000L,gpu.targetHz)
        assertEquals("1200",device.domains().last().amount)
        for(code in listOf("locked","unconfirmed","rejected","pending","limited","inactive"))
            assertFalse((device+("gpu_result" to code)).gpuReadback().confirmed)
    }
    @Test fun missingEvidenceAndBadUnitsStayUnknown(){
        for(raw in listOf("382000000","1,2,3,1,2","1,2,0,1,0","1,2,3,1,0,0"))
            assertFalse((device+("gpu_cap" to raw)).gpuReadback().hasEvidence)
        assertTrue(frequencyTable("1200 495 160",1200000000,FrequencyKind.GPU).isEmpty())
    }
    @Test fun validConfirmedReadAndInactiveProtection(){
        val live=device+mapOf("gpu_cap" to "420000000,382000000,382000000,2,0","gpu_result" to "matched")
        assertTrue(live.gpuReadback().confirmed)
        assertFalse((live+("alive" to "0")).gpuReadback().confirmed)
        assertFalse((live+("state" to "game")).gpuReadback().confirmed)
    }
    @Test fun kinLearningUsesPreciselyTheConfiguredValues(){
        val cfg=mapOf(BIAS_KEY to "0",HISTORY_KEY to "-1",LEARN_KEY to "80")
        assertEquals(Triple("0",-1,80),kinLearning(cfg))
        assertTrue(runCatching{kinLearning(cfg-LEARN_KEY)}.isFailure)
        assertTrue(runCatching{kinLearning(cfg+(HISTORY_KEY to "-2"))}.isFailure)
    }
    private val fixed = fields("alive=1\ncpu_downonly=1\ncpu_control=downonly\ncap_only=1\nstrat=0")
    @Test fun smartFloorRequiresSpecificRuntimeGrantAndKnownBackend() {
        val st=fixed+mapOf("strat" to "1","r4_boost" to "1","r4_boost_scene" to "1","gbo_src" to "ged")
        val cfg=mapOf("STRATEGY" to "smart","GPU_BOOST_OFF" to "0","BIG_MIN" to "0")
        val update=mapOf("GPU_BOOST_OFF" to "1")
        assertTrue(st.restrictedSaveAllowed(cfg,update))
        for(k in listOf("r4_boost","r4_boost_scene","gbo_src")) assertFalse((st-k).restrictedSaveAllowed(cfg,update))
        assertFalse(st.restrictedSaveAllowed(cfg,update+("BIG_MIN" to "1")))
        assertFalse(st.restrictedSaveAllowed(cfg+("STRATEGY" to "cap"),update))
        assertFalse(st.restrictedImportAllowed("GPU_BOOST_OFF","1"))
    }
    @Test fun r4GrantsAreIndependentAndNeverImported() {
        val groups = mapOf(
            "r4_boost" to "GPU_BOOST_OFF", "r4_min" to "BIG_MIN", "r4_offline" to "BIG_OFFLINE",
            "r4_kernel" to "KERNEL_TUNE KT_HISPEED KT_UP0 KT_DN3", "r4_limiter" to "LIMITER LIMITER_APPS LIMITER_SAMPLE",
            "r4_threads" to "THREAD_ALLOC THREAD_ALLOC_GAME")
        for ((flag, keys) in groups) for (key in keys.split(' ')) {
            val st = fixed + (flag to "1")
            assertTrue(key, st.restrictedConfigAllowed(key, "1"))
            assertFalse(key, st.restrictedImportAllowed(key, "1"))
            for (bad in listOf(st - flag, st - "cap_only", st - "cpu_downonly", st + ("paused" to "1"),
                st + ("cpu_control" to "pending"), st + ("strat" to "1"), st + (flag to "01")))
                assertFalse(key, bad.restrictedConfigAllowed(key, "1"))
        }
        val all = fixed + groups.mapValues { "1" }
        for (key in listOf("KT_CPUSET", "KT_UP4", "KT_DN00", "CPU_MIN_LOCK", "WALT_CAP", "GOVERNOR", "THREAD_IO"))
            assertFalse(key, all.restrictedConfigAllowed(key, "1"))
        val cpuset = all + ("r4_cpuset" to "1")
        val custom = mapOf("STRATEGY" to "cap", "KT_CPUSET" to "0", "KERNEL_TUNE" to "3")
        assertTrue(cpuset.restrictedSaveAllowed(custom, mapOf("KT_CPUSET" to "1")))
        assertFalse(cpuset.restrictedSaveAllowed(custom + ("KERNEL_TUNE" to "1"), mapOf("KT_CPUSET" to "1")))
        assertFalse(cpuset.restrictedImportAllowed("KT_CPUSET", "1"))
        assertFalse((cpuset - "r4_kernel").restrictedConfigAllowed("KT_CPUSET", "1"))
        val tuned = all + ("ta_tune_api" to "1")
        assertTrue(tuned.restrictedConfigAllowed("THREAD_SCAN_SEC", "30"))
        for ((key, v) in mapOf("THREAD_SCAN_SEC" to "1", "THREAD_IO" to "3", "THREAD_DELAY_SEC" to "11",
            "KT_HISPEED" to "101", "KT_UP0" to "20001", "KERNEL_TUNE" to "4", "LIMITER_SAMPLE" to "0", "BIG_MIN" to "01"))
            assertFalse(key, tuned.restrictedConfigAllowed(key, v))
        val config = mapOf("STRATEGY" to "cap", "BIG_MIN" to "1", "BIG_OFFLINE" to "0")
        assertFalse(all.restrictedSaveAllowed(config, mapOf("BIG_OFFLINE" to "1")))
        assertTrue(all.restrictedSaveAllowed(config, mapOf("BIG_OFFLINE" to "1", "BIG_MIN" to "0")))
    }
    @Test fun activeFasRequiresCompleteValidTuning() {
        val st = fixed + mapOf("r4_fas" to "1", "fas_api" to "2", "fas_tune_api" to "2")
        val config = fasDefaults.mapValues { it.value.toString() } + mapOf("STRATEGY" to "cap", "FAS_ENABLED" to "0", "FAS_OBSERVE" to "0")
        val enable = mapOf("FAS_ENABLED" to "1")
        assertTrue(st.restrictedSaveAllowed(config, enable))
        assertFalse(st.restrictedSaveAllowed(config, mapOf("FAS_OBSERVE" to "0")))
        assertTrue(st.restrictedSaveAllowed(config, fasSwitchPatch(true, false)))
        assertTrue(st.restrictedSaveAllowed(config, mapOf("FAS_MARGIN_MHZ" to "-50", "FAS_TARGET_PM" to "10", "FAS_CORRECT" to "2")))
        assertFalse(st.restrictedImportAllowed("FAS_OBSERVE", "0"))
        assertFalse(st.restrictedSaveAllowed(config + ("FAS_CORRECT" to "3"), enable))
        assertFalse(st.restrictedSaveAllowed(config - "FAS_MARGIN_MHZ", fasSwitchPatch(true, false)))
        val old = st - "r4_fas"
        assertFalse(old.restrictedSaveAllowed(config, enable))
        assertTrue(old.restrictedSaveAllowed(config, enable + ("FAS_OBSERVE" to "1")))
    }
}
