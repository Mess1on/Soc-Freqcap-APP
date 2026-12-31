// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

// No phase, duration or candidate from this protocol confers write permission.
internal data class ShadowFrame(val phase:String,val id:Int,val base:Long,val next:Long,
    val starts:Long,val stable:Long,val rebounds:Long)

private val phases=mapOf(
    "guard" to R.string.sh_guard, "protected" to R.string.sh_protected,
    "conflict" to R.string.sh_conflict, "warmup" to R.string.sh_warmup,
    "pressure" to R.string.sh_pressure, "settling" to R.string.sh_settling,
    "candidate" to R.string.sh_candidate, "rebound" to R.string.sh_rebound,
    "observed" to R.string.sh_observed, "cooldown" to R.string.sh_cooldown,
    "suspended" to R.string.sh_suspended, "missing" to R.string.sh_missing,
    "unowned" to R.string.sh_unowned, "no_step" to R.string.sh_step,
    "low" to R.string.sh_low, "changed" to R.string.sh_changed
)
internal fun Fields.shadowFrame():ShadowFrame? {
    if(meterFrame()==null) return null
    val row=get("eff_shadow")?:return null
    val p=row.split(',');if(p.size!=7||p.first() !in phases)return null
    val n=p.drop(1).map { s-> if(s.isEmpty()||s.length>10||s.any{it !in '0'..'9'})return null
        s.toLongOrNull()?.takeIf{it<=4294967295L}?:return null }
    if(n[0]>15 || n[4]+n[5]>n[3])return null
    if(p.first()=="candidate") {
        val axis=effAxis(n[0].toInt())?:return null
        if(axis.reason!="owned"||axis.actual!=n[1]||n[2] !in 1 until n[1]||n[2]*100<n[1]*90||n[3]<=n[4]+n[5])return null
    } else if(n.take(3).any{it!=0L})return null
    return ShadowFrame(p.first(),n[0].toInt(),n[1],n[2],n[3],n[4],n[5])
}
/** Anonymous process totals only. No package identities and no control path. */
internal data class ObservationTotals(val started:Long,val stable:Long,val busy:Long,val stopped:Long,
    val inspected:Long,val notHeld:Long,val wideOrMissing:Long,val below:Long,val deferred:Long)
internal fun Fields.observationTotals(frame:ShadowFrame):ObservationTotals? {
    if(frame!=shadowFrame())return null
    val values=get("eff_observer")?.split(',')?:return null
    if(values.size!=9)return null
    val n=values.map{raw->
        if(raw.isEmpty()||raw.length>16||raw.any{it !in '0'..'9'})return null
        raw.toLongOrNull()?:return null
    }
    val open=if(frame.phase=="candidate")1L else 0L
    if(n[0]!=n[1]+n[2]+n[3]+open||n[0]<frame.starts||n[1]<frame.stable||n[2]<frame.rebounds||
        n[5]+n[6]+n[7]+n[0]>n[4])return null
    return ObservationTotals(n[0],n[1],n[2],n[3],n[4],n[5],n[6],n[7],n[8])
}
internal fun MainActivity.shadowDiagnostics(s:Fields){
    val x=s.shadowFrame()?:return
    section(getString(R.string.sh_title),getString(R.string.sh_readonly))
    card {
        val detail=if(x.phase=="candidate") {
            val a=formatFrequencyMHz(x.base,FrequencyKind.CPU)
            val b=formatFrequencyMHz(x.next,FrequencyKind.CPU)
            getString(R.string.sh_compare,x.id,a,b)
        } else getString(R.string.sh_info)
        row(this,getString(phases.getValue(x.phase)),detail)
        row(this,getString(R.string.sh_stats),getString(R.string.sh_counts,x.starts,x.stable,x.rebounds))
        s.observationTotals(x)?.let { t ->
            row(this,getString(R.string.sh_total),getString(R.string.sh_total_fmt,t.started,t.stable,t.busy,t.stopped))
            if(t.inspected>0)row(this,getString(R.string.sh_checks,t.inspected),getString(R.string.sh_checks_fmt,t.notHeld,t.wideOrMissing,t.below))
            if(t.deferred>0)row(this,getString(R.string.sh_skip),getString(R.string.sh_skip_note),t.deferred.toString())
        }
    }
}
internal fun Fields.gateInfo(axis:AxisTime):Int? {
    if(axis.id==16||axis.reason!="pending")return null
    return when(get("cpu_gate_${axis.id}")){
        "fqm_expired"->R.string.sh_stale
        "fqm_deferred"->R.string.sh_deferred
        "fqm_mismatch"->R.string.sh_mismatch
        "fqm_conflict","fqm_format"->R.string.sh_bad
        "fqm_missing","fqm_proof","fqm_cluster","fqm_config","fqm_dump"->R.string.sh_unverified
        "stabilizing"->R.string.sh_confirm
        else->null
    }
}
