// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import java.util.Locale
import kotlin.math.abs

/** Matched intervals only. This projection must never authorize tuning. */
internal data class DailyPower(val on:Long,val valid:Long,val mj:Long,val high:Long,
    val game:Long,val uncertain:Long,val paired:Long,val gaugeMj:Long,val pairMj:Long,val gaps:Long) {
    val watts get() = if(valid>=10_000 && mj>0) mj.toDouble()/valid else null
    fun mismatch(pack:Pack) = paired>=60_000 && abs(gaugeMj-pairMj.toDouble()*pack.factor)>gaugeMj*0.15
    fun verdict(pack:Pack):Int = when {
        valid<1_800_000 -> R.string.dp_short
        valid*10 < on*9 -> R.string.dp_partial
        paired < 300_000 || paired*2 < valid -> R.string.dp_nopair
        mismatch(pack) -> R.string.dp_mismatch
        else -> R.string.dp_consistent
    }
}
internal fun Fields.dailyPower():DailyPower? {
    if(!freshStats()) return null
    val v=this["eff_daily"]?.counts(10)?:return null
    val b=DailyPower(v[0],v[1],v[2],v[3],v[4],v[5],v[6],v[7],v[8],v[9])
    if(b.valid+b.uncertain>b.on || b.high>b.valid || (b.high>0L && b.mj==0L) || b.paired>b.valid || b.pairMj>b.mj)return null
    if(b.paired in 1L..59_999L || (b.valid==0L && b.mj!=0L) || (b.paired==0L && (b.gaugeMj!=0L||b.pairMj!=0L)))return null
    if(b.paired>0L && (b.gaugeMj==0L||b.pairMj==0L) || b.valid>=10_000L && b.mj==0L)return null
    if(b.mj > b.valid*120.0 || b.pairMj > b.paired*120.0 || b.gaugeMj > b.paired*120.0)return null
    return b
}
internal fun Fields.wakeFilter():Long? {
    if(!freshStats()) return null
    val c=get("eff_watch")?.counts(2) ?: return null
    if(c[0]>65535 || c[1]>number("tick") || c[0]!=0L && c[1]==0L) return null
    return c[1]
}
internal fun MainActivity.dailyCard(d:DailyPower) {
    fun time(ms:Long)=String.format(Locale.ROOT,"%d:%02d",ms/60_000,(ms/1000)%60)
    fun pct(n:Long,t:Long)=if(t>0)String.format(Locale.ROOT,"%.1f%%",100.0*n/t)else "—"
    fun w(p:Double)=String.format(Locale.ROOT,"%.3f W",p)
    section(getString(R.string.dp_title),getString(d.verdict(packMode)))
    card {
        row(this,getString(R.string.dp_average),getString(R.string.dp_time,time(d.valid),time(d.on)),d.watts?.let{w(it*packMode.factor)}?:"—")
        row(this,getString(R.string.dp_coverage),getString(R.string.dp_unknown,time(d.uncertain),d.gaps),pct(d.valid,d.on))
        val pair=if(d.paired>0)getString(R.string.dp_cross,w(d.gaugeMj.toDouble()/d.paired),w(d.pairMj.toDouble()*packMode.factor/d.paired)) else getString(R.string.ef_unavailable)
        row(this,getString(R.string.dp_gauge),pair,time(d.paired))
    }
    note(getString(R.string.dp_note))
}
