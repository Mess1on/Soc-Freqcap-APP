// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import org.junit.Assert.*
import org.junit.Test

class GpuOverviewTest {
    @Test fun inactiveReferenceDoesNotImplyFullSleepOrShowOldClock(){
        val s=fallback+("gpu_power_state" to "sample_inactive")
        val info=s.gpuInfo()!!
        assertFalse(info.asleep);assertTrue(info.inactive);assertNull(info.currentHz)
        assertEquals("546 / 1716 MHz",s.domains().single().limitText)
        assertFalse(fallback.gpuInfo()!!.inactive)
    }
    @Test fun sleepingGpuKeepsCeilingButNeverDisplaysReferenceClock(){
        val table=(0..62).joinToString(" "){ ((1820L-26*it)*1000000L).toString() }
        val off=fields("gpu_ok=1\ngpu_kind=MTK\ngpu_unit=Hz\ngpu_max=1820000000\ngpufreq=$table\ngpu_limit_hz=1820000000\ngpu_power_state=sample_idle")
        assertEquals(GpuInfo(1820000000,null,1820000000,63,false,true),off.gpuInfo())
        assertEquals("1820 / 1820 MHz",off.domains().single().limitText)
        assertFalse(off.domains().single().actualKnown)
        assertNull((off+("gpu_cur_hz" to "26000000")).gpuInfo()!!.currentHz)
        val unknown=off-"gpu_power_state"
        assertFalse(unknown.gpuInfo()!!.asleep);assertNull(unknown.gpuInfo()!!.currentHz)
        val awake=unknown+("gpu_cur_hz" to "312000000")
        assertEquals(312000000L,awake.gpuInfo()!!.currentHz)
        assertTrue((fallback+("gpu_power_state" to "sample_idle")).gpuInfo()!!.asleep)
    }
    @Test fun stackTelemetryIsDisplayOnlyAndUnconfirmed(){
        val table=(0..62).joinToString(" "){ ((1820L-26*it)*1000000L).toString() }
        val s=fields("gpu_ok=1\ngpu_kind=MTK\ngpu_unit=Hz\ngpu_max=1820000000\ngpufreq=$table\ngpu_limit_hz=546000000\ngpu_cur_hz=312000000")
        assertEquals(GpuInfo(1820000000,312000000,546000000,63,false),s.gpuInfo())
        assertEquals("546 / 1820 MHz",s.domains().single().limitText)
        assertFalse(s.domains().single().actualKnown)
    }
    @Test fun adaptationRejectsTruncationAndNeverCopiesPrivateFields(){
        val s=mapOf("fg" to "private.example", "gpu_max" to "1820000000", "ver" to "R1.0.1 Next", "gpu_cur_hz" to "0\nextra=private")
        val raw="#SOCPKG 2\nro.product.model=example\n=== GPU ===\nmissing\n=== CPU ===\n#END SOCPKG 2\n"
        val text=adaptationText(raw,s,"test")
        assertFalse(text.contains("private"));assertTrue(text.contains("last_ui.gpu_max=1820000000"))
        assertTrue(runCatching { adaptationText(raw.dropLast(4),s,"test") }.isFailure)
    }

    private val fallback=fields("""gpu_ok=0
gpu_max=0
gpu_hint=98000000.mali
gpu_unit=Hz
gpu_observed_steps=1716000000 1380000000 546000000 320000000
gpu_observed_hz=1716000000
gpu_observed_limit_hz=546000000
gpu_cur_hz=320000000""")
    @Test fun discoveryDoesNotGrantAControlDomain() {
        val d=fallback.domains().single()
        assertEquals("546 / 1716 MHz",d.limitText)
        assertFalse(d.actualKnown)
        assertTrue(fallback.frequencyDomains().isEmpty())
        assertNull(fallback.gpuReadback().actualHz)
        assertEquals(GpuInfo(1716000000,320000000,546000000,4,true),fallback.gpuInfo())
    }
    @Test fun currentDoesNotStandInForLimitOrViceVersa() {
        val raw=fallback-"gpu_observed_limit_hz"
        assertEquals("— / 1716 MHz",raw.domains().single().limitText)
        assertNull((fallback-"gpu_cur_hz").gpuInfo()!!.currentHz)
        assertNull((fallback+("gpu_cur_hz" to "1716000001")).gpuInfo()!!.currentHz)
        assertNull((fallback+("gpu_observed_steps" to "1716000000 22x")).gpuInfo())
        assertNull((fallback+("gpu_hint" to "none")).gpuInfo())
    }
    @Test fun officialSnapshotWinsWithoutChangingOldModuleBehaviour() {
        val s=fallback+fields("gpu_max=1100000000\ngpu_ok=1\ngpu_limit_hz=389000000\ngpu_cur_hz=222000000\ngpufreq=1100000000 389000000 222000000 222000000")
        assertEquals("389 / 1100 MHz",s.domains().single().limitText)
        assertEquals(GpuInfo(1100000000,222000000,389000000,3,false),s.gpuInfo())
        assertEquals(1,s.frequencyDomains().size)
        assertNull((s-"gpu_cur_hz").gpuInfo()!!.currentHz)
    }
    @Test fun hintsExpireEvenWhenPollingAndAreNotClockValues() {
        val c=GpuHintCache();val calls=mutableListOf<List<String>>()
        fun load(now:Long,manual:Boolean=false,path:String="p",hint:String="98000000.mali")=
            c.read(path,now,manual){calls.add(it);mapOf("gpu_cur_hz" to now.toString(),"gpu_hint" to hint)}
        load(1000);assertEquals("59000",load(59000)["gpu_cur_hz"]);load(61000);load(62000,true);load(63000,path="other")
        assertEquals(listOf(1,2,1,1,1),calls.map{it.size})
        load(64000,hint="none");load(65000,hint="../dev");assertEquals(listOf("status","none"),calls.last())
        load(66000);assertEquals(listOf("status"),calls.last())
    }
}
