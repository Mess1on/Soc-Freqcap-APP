// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import org.junit.Assert.*
import org.junit.Test

class DeviceReportTest {
    private val sample=fields("""cpu_downonly=1
cpu_7=4210000
cpu_cur_khz_7=4210000
cpu_max_khz_7=2600000
corehz_7=1820000
coremax_7=4210000
corepol_7=7
coreonline_7=1
coretgt_7=2600000
coredet=7
ncores=1""")
    @Test fun capAndInstantAreNotTheSameQuantity(){
        assertEquals("1.82",sample.peak())
        val d=sample.domains().single()
        assertEquals(1820000L,d.curKHz)
        assertEquals("2600 / 4210 MHz",d.limitText)
        assertEquals(1550000L,(sample+("cpu_cur_khz_7" to "1550000")).peakKHz())
    }
    @Test fun inconsistentClocksNeverUseTheTargetOrHardwarePeak(){
        for (bad in listOf("corepol_7=0","coreonline_7=0","coretgt_7=3000000","corehz_7=4210000","ncores=8","coremax_7=4200000")){
            val f=sample+fields(bad)
            assertEquals(bad,0L,f.peakKHz());assertEquals("—",f.domains().single().cpuMHz.last())
            assertEquals(1450000L,(f+fields("cpu_0=2700000\ncpu_cur_khz_0=1450000\ncpu_max_khz_0=1600000")).peakKHz())
        }
    }
    private val head="domain=limit\nstamp="+"a".repeat(64)+"\ncurrent_CPU_PCT_BIG=50\n"
    @Test fun shippedMtkPresetsKeepTheirRealBaselineWithoutNewWritePermission(){
        for(pct in listOf(25,26,27,29,30,33)){
            val raw=parseDomainSnapshot(head+"current_GPU_PCT=$pct",TuneDomain.LIMIT).second
            assertEquals(pct,raw["GPU_PCT"])
            val safe=domainPromptValues(TuneDomain.LIMIT,raw)
            assertEquals(50,safe["CPU_PCT_BIG"])
            assertEquals(pct>=30,safe.containsKey("GPU_PCT"))
            assertEquals(pct>=30,domainValueOk("GPU_PCT",pct))
            if(pct<30)assertFalse(localDomainChanges(TuneDomain.LIMIT,raw,1).containsKey("GPU_PCT"))
        }
    }
    @Test fun malformedBaselinesRemainRejected(){
        for(x in listOf("GPU_PCT=0","GPU_PCT=-1","GPU_PCT=101","GPU_PCT=3.0","GPU_PCT=27\ncurrent_GPU_PCT=30","SECRET=1","PERF_STRENGTH=25"))
            assertTrue(x,runCatching { parseDomainSnapshot(head+"current_$x",TuneDomain.LIMIT) }.isFailure)
        assertFalse(kinError("E/AI_INACTIVE").contains("E/"))
    }
    @Test fun gpuEffectiveCeilingIsNotAProofOfControl(){
        val st=fields("gpu_limit_hz=546000000\ngpu_max=1716000000\ngpu_kind=MTK\ngpu_unit=Hz\ngpu_ok=1\ngpu_cap=0,0,0,3,0\ngpu_result=unconfirmed")
        assertEquals("546 / 1716 MHz",st.domains().single().limitText)
        assertFalse(st.domains().single().actualKnown)
    }
}
