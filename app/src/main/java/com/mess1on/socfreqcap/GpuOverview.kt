// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

/** Confined to MainActivity's single IO executor. No paths or clocks on disk. */
internal class GpuHintCache {
    private var hint:String?=null
    private var since=0L
    private var owner:String?=null
    fun read(path:String,now:Long,refresh:Boolean,query:(List<String>)->Fields):Fields {
        val key=hint?.takeIf { !refresh && path==owner && now-since in 0L until 60_000L }
        val result=query(if(key==null) listOf("status") else listOf("status",key))
        val next=result["gpu_hint"]?.takeIf { it.matches(Regex("[A-Za-z0-9][A-Za-z0-9_,.-]{0,79}")) && ".." !in it }
        if(key==null || key!=next)since=now
        hint=next; owner=path
        return result
    }
}

internal data class GpuInfo(val peakHz:Long, val currentHz:Long?,val limitHz:Long?,val steps:Int,val observed:Boolean)

/** Never copy the supplemental probe into gpu_max, gpufreq or a write receipt. */
internal fun Fields.gpuInfo():GpuInfo? {
    val observed=get("gpu_ok")=="0" && get("gpu_max")=="0" && get("gpu_hint") !in setOf(null,"none","")
    val topKey=if(observed)"gpu_observed_hz" else "gpu_max"
    val peak=number(topKey)
    if(peak !in 1_000_000L..10_000_000_000L || peak.toString()!=get(topKey))return null
    if(!observed && (get("gpu_ok")!="1" || get("gpu_unit")!="Hz"))return null
    val table=frequencyTable(get(if(observed)"gpu_observed_steps" else "gpufreq"),peak,FrequencyKind.GPU)
    val count=if(table.lastOrNull()==peak)table.size else 0
    if(observed && count !in 2..128)return null
    fun hz(key:String)=number(key).takeIf { it in 1_000_000L..peak && it.toString()==get(key) }
    return GpuInfo(peak,hz("gpu_cur_hz"),hz(if(observed)"gpu_observed_limit_hz" else "gpu_limit_hz"),count,observed)
}

internal fun MainActivity.gpuDetail():String {
    val info=status.gpuInfo() ?: return ""
    return listOfNotNull(
        getString(R.string.gpu_live,info.currentHz?.let{formatFrequencyMHz(it,FrequencyKind.GPU)+" MHz"} ?: "—"),
        if(info.steps>0)getString(R.string.gpu_steps,info.steps) else null,
        if(info.observed)getString(R.string.gpu_observed) else null
    ).joinToString("  ·  ")
}
