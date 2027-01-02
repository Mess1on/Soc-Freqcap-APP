// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import java.util.Locale

/** These fields describe a past, confirmed frame, never a write capability. */
internal data class MeterBucket(val ms:Long,val mj:Long,val chargeMj:Long=0) {
    fun adjusted(pack:Pack):MeterBucket {
        if(pack==Pack.SINGLE || chargeMj==mj)return this
        return copy(mj=chargeMj+(mj-chargeMj)*pack.factor)
    }
    val watts: Double? get() = if (ms >= 10000 && mj > 0) mj.toDouble()/ms else null
    val joules: Double? get() = if(ms>0 && mj>0) mj/1000.0 else null
}
internal data class MeterFrame(val state:String,val lit:MeterBucket,val dark:MeterBucket,val gaps:Long)
internal data class AxisTime(val id:Int,val reason:String,val goal:Long,val actual:Long,
    val validMs:Long,val ownMs:Long,val equalMs:Long,val lowerOrVetoMs:Long) {
    val ownedPct:Double? get()=if(validMs>=10000) 100.0*ownMs/validMs else null
}
internal fun String.counts(n:Int):List<Long>? {
    val parts=split(','); if (parts.size!=n) return null
    return parts.map { v ->
        if(v.isEmpty()||v.length>17||v.any{it !in '0'..'9'})return null
        v.toLongOrNull() ?: return null
    }
}
internal fun Fields.freshStats() = running() && this["health_state"]=="fresh" && number("snapshot_ms")>0L
internal fun Fields.meterFrame():MeterFrame? {
    if(!freshStats()) return null
    val row=get("eff_energy")?:return null
    val state=row.substringBefore(',');if(state !in setOf("on","off","warmup","uncalibrated","charging","gap","unknown"))return null
    val n=row.substringAfter(',').counts(5)?:return null
    if(n[0]==0L&&n[1]!=0L || n[2]==0L&&n[3]!=0L)return null
    val share=if("eff_charge_mj" in this)getValue("eff_charge_mj").counts(2) ?: return null else listOf(0L,0L)
    if(share[0]>n[1] || share[1]>n[3])return null
    return MeterFrame(state,MeterBucket(n[0],n[1],share[0]),MeterBucket(n[2],n[3],share[1]),n[4])
}
internal fun Fields.effAxis(id:Int):AxisTime? {
    if(!freshStats() || id !in 0..16)return null
    val row=get("eff_axis_$id")?:return null
    val kind=row.substringBefore(',');val n=row.substringAfter(',').counts(6)?:return null
    if(n[3]+n[4]+n[5]>n[2])return null
    val applies=this["control_action"]=="apply" && this["screen"]=="on" && this["state"]=="normal"
    if(kind !in setOf("yield","unknown") && (!applies||n[0]==0L||n[1]==0L))return null
    if(id<16) {
        val peak=number("cpu_$id")
        if(peak !in 1..10_000_000L||n[0]>peak||n[1]>peak)return null
        if(kind !in setOf("yield","unknown") && (number("cpu_goal_$id")!=n[0]||number("cpu_max_khz_$id")!=n[1]))return null
    }else if(number("gpu_max")<1L||n[0]>number("gpu_max")||n[1]>number("gpu_max"))return null
    when(kind){
        "owned","equal" -> if(n[0]!=n[1])return null
        "masked","lower" -> if(n[0]<=n[1])return null
        "vote","malformed" -> if(n[0]>=n[1])return null
        "yield","unknown","pending" -> Unit
        else ->return null
    }
    return AxisTime(id,kind,n[0],n[1],n[2],n[3],n[4],n[5])
}
internal fun Fields.queryCost(slot:Int):List<Long>? {
    if(slot !in 0..3||!freshStats())return null
    return get("eff_query_$slot")?.counts(3)?.takeIf{it[1]<=it[0]}
}
internal fun Fields.routeStats():List<Long>? {
    val probes=queryCost(0)?.firstOrNull()?:return null
    return get("eff_routes")?.counts(7)?.takeIf { it[6]<=it[5] && it.take(5).sum()<=probes }
}
/** A pending handback can require many checks but just one accepted store.
 * Only expose well-formed counters from a fresh snapshot. */
internal fun Fields.restoreActivity():List<Long>? {
    if(!freshStats())return null
    val n=get("eff_restore")?.counts(4)?:return null
    if(n[3] !in 0L..1L || (n[0]==0L && n.drop(1).any{it!=0L}))return null
    if(n[3]==1L && (this["handoff_pending"]!="1" || this["screen"]!="off" ||
            this["control_action"]!="handoff" || this["handoff_submitted"]!="1"))return null
    return n
}
internal fun Fields.windowWaits()=if(freshStats())get("eff_pace")?.counts(2) else null
internal fun Fields.eventCounts()=if(freshStats())get("eff_events")?.counts(2) else null
internal fun Fields.cpuTimes()=if(freshStats())get("eff_cost")?.counts(3)?.takeIf{it[2] in listOf(0L,1L,4L,16L,50L,100L,200L,350L,351L)} else null
private fun reasonLabel(reason:String)=when(reason){
    "owned"->R.string.ef_owned
    "equal"->R.string.ef_equal
    "lower"->R.string.ef_lower
    "masked"->R.string.ef_masked
    "vote"->R.string.ef_vote
    "malformed"->R.string.ef_malformed
    "yield"->R.string.ef_yield
    "pending"->R.string.ef_pending
    else->R.string.ef_unknown
}

internal fun MainActivity.energyDiagnostics(m:MeterFrame) {
    val s=status
    fun sec(ms:Long)=String.format(Locale.ROOT,"%.1f s",ms/1000.0)
    val label=when(m.state){
        "on"->R.string.ef_on; "off"->R.string.ef_off; "gap"->R.string.ef_gap
        "charging" ->R.string.ef_charging; "uncalibrated"->R.string.ef_uncalibrated
        "warmup"->R.string.ef_warm; else->R.string.ef_unknown
    }

    section(getString(R.string.ef_meter),getString(label))
    card {
        for((title,raw) in listOf(R.string.ef_daily to m.lit, R.string.ef_dark to m.dark)){
            val b=raw.adjusted(packMode)
            val power=b.watts?.let{String.format(Locale.ROOT,"%.3f W",it)}?:"—"
            val detail=b.joules?.let{String.format(Locale.ROOT,"%.1f J · %s",it,sec(b.ms))}?:getString(R.string.ef_unavailable)
            row(this,getString(title),detail,power)
        }
        row(this,getString(R.string.ef_gaps),getString(R.string.ef_refresh),m.gaps.toString(),icon="refresh",enabled=!busy){ refreshPage() }
    }
    note(getString(R.string.ef_meter_help))
    val rows=(0..16).mapNotNull { s.effAxis(it) }
    if(rows.isNotEmpty()) {
        section(getString(R.string.ef_caps),getString(R.string.ef_target))
        card {
            for(r in rows){
                val cpu=r.id<16
                fun mhz(n:Long)=if(n<=0L)"—" else formatFrequencyMHz(n,if(cpu) FrequencyKind.CPU else FrequencyKind.GPU)
                val name=if(cpu)cpuTierTitles[s["cpukey_${r.id}"]]?.let{getString(it)}?.plus(" · P${r.id}")?:"CPU P${r.id}" else "GPU"
                val freq=if(r.goal>0 && r.actual>0)"${mhz(r.goal)} / ${mhz(r.actual)} MHz" else "—"
                val pct=r.ownedPct?.let{String.format(Locale.ROOT,"%.1f%%",it)}?:"—"
                val detail=if(r.validMs>0) getString(R.string.ef_breakdown,sec(r.validMs),pct,sec(r.equalMs),sec(r.lowerOrVetoMs)) else getString(R.string.ef_unavailable)
                row(this,"$name · ${getString(s.gateInfo(r)?:reasonLabel(r.reason))}","$freq\n$detail")
            }
        }
        note(getString(R.string.ef_caps_help))
    }
    shadowDiagnostics(s)
    s.ecoEvidence()?.let { e ->
        rowEvidence(e)
    }
    val events=s.eventCounts()?:return
    section(getString(R.string.ef_cost),getString(R.string.ef_session))
    card {
        s.cpuTimes()?.let { c->
            row(this,getString(R.string.ef_process),getString(R.string.ef_child,sec(c[1])),sec(c[0]))
            val tail=when(c[2]){0L->"—";351L->">350 ms";else->"≤${c[2]} ms"}
            row(this,getString(R.string.ef_p95),getString(R.string.ef_p95_desc),tail)
        }
        s.restoreActivity()?.let { c ->
            row(this,getString(R.string.ef_restore),getString(R.string.ef_restore_counts,c[0],c[1],c[2]),
                if(c[3]==1L)getString(R.string.ef_restore_hold) else "")
        }
        s.windowWaits()?.let { c->
            row(this,getString(R.string.ef_pace),getString(R.string.ef_pace_counts,c[0],c[1]))
        }
        s.routeStats()?.let { c ->
            row(this,getString(R.string.ef_wm_reason),getString(R.string.ef_wm_counts,c[3],c[0],c[1],c[2],c[4]))
            if(c[5]>0)row(this,getString(R.string.ef_peak),getString(R.string.ef_peak_counts,c[5],c[6]))
        }
        s.wakeFilter()?.let { row(this,getString(R.string.dp_filter),getString(R.string.dp_filter_note),it.toString()) }
        row(this,getString(R.string.ef_merges),getString(R.string.ef_merges_note),events[0].toString())
        row(this,getString(R.string.ef_slow),getString(R.string.ef_slow_note),events[1].toString())
        val ids=listOf(R.string.ef_window,R.string.ef_input,R.string.ef_power,R.string.ef_camera)
        ids.forEachIndexed{i,id->s.queryCost(i)?.let{ c->
            row(this,getString(id),getString(R.string.ef_query,c[0],c[1]),sec(c[2]))
        }}
    }
    note(getString(R.string.ef_cost_help))
}

/** Diagnostic counters never confer control. Accept P6/P7 without this tail. */
internal fun Fields.ecoEvidence():List<Long>? {
    if(!freshStats())return null
    val a=get("eff_eco")?.counts(16)?:return null
    if(a.take(4).any { it>65535 } || (a[2] and a[0])!=a[2] || (a[2] and a[1])!=a[2]
        || (a[3] and a[2])!=a[3] || a[5]>a[4] || a[7]>a[4])return null
    val p=get("eff_pair")?.counts(3)?:return null
    if(p[2]>p[1] || p[1]>p[0]/4)return null
    return a+p
}
private fun MainActivity.rowEvidence(e:List<Long>) {
    fun domains(mask:Long)=(0..15).filter{mask and (1L shl it)!=0L}.joinToString(" / "){"P"+it}.ifEmpty{"—"}
    card {
        row(this,getString(R.string.eco_domains),getString(R.string.eco_model_info,domains(e[2])),domains(e[0]))
        row(this,getString(R.string.eco_guard),getString(R.string.eco_guard_count,e[8],e[12],e[14]))
        row(this,getString(R.string.eco_probe),getString(R.string.eco_probe_count,e[9],e[10],e[11]))
        row(this,getString(R.string.eco_pair),getString(R.string.eco_pair_count,e[16],e[17],e[18]))
    }
}
