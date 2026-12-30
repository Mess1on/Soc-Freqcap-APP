// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

/** KT_UP/DN use descending distinct hardware maxima, not the numeric policy id
 * or a fixed CPU tier. The global load key affects every supported governor. */
internal data class KernelTarget(
    val key:String, val cores:List<String>, val samples:List<Int>,
    val policies:List<String>, val editable:Boolean
) {
    val identity get()=listOf(key,cores,policies,editable)
    val limit get()=if(key=="KT_HISPEED")100 else 20000
    val unit get()=if(key=="KT_HISPEED")"%" else "µs"
    val live get()=samples.distinct().singleOrNull()
}

internal fun kernelTargets(status:Fields, raw:String):List<KernelTarget> {
    if(raw.lineSequence().count{it=="ktinfo=2"}!=1)return emptyList()
    val known=status.filterKeys{it.numbered("cpu_")}
    if(known.isEmpty())return emptyList()
    val peaks=known.values.map{it.toLongOrNull()?.takeIf{n->n in 1000L..10000000L}?:return emptyList()}.distinct().sortedDescending()
    val rows=raw.lineSequence().filter{it.startsWith("policy=")}.map{it.substringAfter('=').split('\t')}.toList()
    if(rows.isEmpty() || rows.any{it.size!=5 || !it[0].numbered("policy")} || rows.distinctBy{it[0]}.size!=rows.size)return emptyList()
    val complete=rows.map{it[0].removePrefix("policy")}.toSet()==known.keys.map{it.removePrefix("cpu_")}.toSet()
    data class Sample(val name:String,val value:Int,val policy:String,val writable:Boolean)
    val groups=linkedMapOf<String,MutableList<Sample>>()
    for(cells in rows){
        val id=cells[0].removePrefix("policy")
        val peak=status.number("cpu_$id")
        val rank=peaks.indexOf(peak)
        if(rank<0)continue
        val core=status["cpukey_$id"]?.takeIf{it in cpuTierTitles} ?: "CPU $id"
        val gov=cells[1]
        for(i in 0..2){
            val tuple=cells[i+2].split(',')
            if(tuple.size!=5 || tuple[3] !in setOf("0","1") || tuple[4] !in setOf("0","1"))continue
            val value=tuple[0].toIntOrNull()?.takeIf{it>=0 && it.toString()==tuple[0]}?:continue
            val key=when(i){0->"KT_UP$rank";1->"KT_DN$rank";else->"KT_HISPEED"}
            val editable=complete && (rank<4 || i==2) && gov in setOf("walt","schedutil","sugov_ext") &&
                tuple[4]=="1" && tuple[3]=="0" && value<=(if(i==2)100 else 20000)
            groups.getOrPut(key){mutableListOf()}.add(Sample(core,value,"$id:$gov:$peak",editable))
        }
    }
    return groups.map{(key,samples)->KernelTarget(key,samples.map{it.name},samples.map{it.value},
        samples.map{it.policy},samples.all{it.writable})}.sortedBy{when{
            it.key=="KT_HISPEED"->-1
            else->it.key.drop(5).toInt()*2 + if(it.key.startsWith("KT_DN"))1 else 0
        }}
}

internal fun MainActivity.kernelEditor(form:PolicyForm,raw:String) {
    val targets=kernelTargets(status,raw)
    section(getString(R.string.ia_kernel_custom),getString(R.string.kt_live))
    card {
        if(targets.isEmpty()) row(this,getString(R.string.kt_wait),icon="refresh",enabled=ready && !busy){loadPolicyKernel()}
        for(t in targets){
            fun core(i:Int)=cpuTierTitles[t.cores[i]]?.let{getString(it)} ?: t.cores[i]
            val title=if(t.key=="KT_HISPEED")"hispeed_load" else getString(
                if(t.key.startsWith("KT_UP"))R.string.kt_up else R.string.kt_down,
                t.cores.indices.map{core(it)}.distinct().joinToString(" / "))
            val desired=form.n(t.key,-1)
            val actual=t.live?.let{"$it ${t.unit}"} ?: t.samples.indices.joinToString("\n"){"${core(it)} ${t.samples[it]} ${t.unit}"}
            val hint=when {
                t.key in form.patch -> if(desired<0)getString(R.string.kt_reset_pending) else getString(R.string.kt_pending,"$desired ${t.unit}")
                !t.editable || t.key !in conf -> getString(R.string.ia_read_only)
                desired>=0 && desired!=t.live -> getString(R.string.kt_saved,"$desired ${t.unit}")
                else -> ""
            }
            val editable=form.canEdit && t.editable && t.key in conf
            row(this,title,hint,actual,enabled=editable){
                val initial=if(t.key in form.patch && desired>=0)desired else t.live
                input(title,getString(R.string.kt_enter,t.limit,t.unit),initial?.toString().orEmpty(),numeric=true){v->
                    val next=v.trim().ifEmpty{"-1"}.toIntOrNull()
                    if(next==null || next !in -1..t.limit)toast(getString(R.string.kt_range,t.limit))
                    else if(form.canEdit && kernelTargets(status,policyData.kernel).any{it.identity==t.identity})form.stage(t.key,next,-1)
                }
            }
        }
    }
}
