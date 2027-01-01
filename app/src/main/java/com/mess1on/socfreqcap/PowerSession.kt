// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import java.util.Locale
import kotlin.math.abs

internal enum class Pack(val factor:Int) { SINGLE(1), DUAL(2) }
internal data class Drain(val ms:Long,val mj:Long,val maMs:Long,val tempMs:Long,val tempSum:Long,val peak:Long) {
    fun watts(pack:Pack)=if(ms>=1000 && mj>0) mj.toDouble()*pack.factor/ms else null
    fun current(pack:Pack)=if(ms>=1000 && maMs>0)maMs.toDouble()*pack.factor/ms else null
    val temp get()=if(tempMs>0)tempSum/10.0/tempMs else null
    operator fun plus(d:Drain)=Drain(ms+d.ms,mj+d.mj,maMs+d.maMs,tempMs+d.tempMs,tempSum+d.tempSum,maxOf(peak,d.peak))
}
internal data class AppDrain(val pkg:String,val game:Boolean,val stats:Drain)
internal data class Level(val ms:Long,val pct:Int,val pkg:String?)
internal data class PowerSession(val pid:Long,val token:String,val at:Long,val span:Long,val volts:Double?,val temperature:Double?,val pct:Int?,val daily:Drain,val game:Drain,val rows:List<AppDrain>,val curve:List<Level>,val fullUah:Long=0L,val id:String?=null,val idleMs:Long=0,val idleUah:Long=0) {
    val all get()=daily+game
    fun estimatedMs(fullUah:Long,pack:Pack):Long? {
        val current=all.current(pack)?:return null
        if(fullUah !in 300000..30000000 || all.ms<1000 || current<1)return null
        return (fullUah*3600.0/current).toLong().takeIf{it in 1..1_209_600_000}
    }
}
internal fun durationText(v:Long):String=when {
    v<=0 -> "—"
    v<60_000 -> "${v/1000}s"
    v<3600000 -> "${v/60000}m${v/1000%60}s"
    else -> String.format(Locale.ROOT,"%dh%02dm",v/3600000,v/60000%60)
}
private val appNamePattern=Regex("[a-zA-Z][a-zA-Z0-9_]*(?:\\.[a-zA-Z][a-zA-Z0-9_]*)*")
private fun validPackage(s:String)=s.length in 1..64 && appNamePattern.matches(s)
internal fun parseUsage(raw:String,expected:Long,now:Long):PowerSession?=runCatching {
    require(raw.length in 1..48256 && raw.count{it=='\n'}<=76)
    val lines=raw.trimEnd('\n').lines();val f=fields(raw);require(f.size==lines.size && f["usage_v"]=="1")
    val token=f.getValue("usage_token");require(token.matches(Regex("[0-9]{1,10},[0-9]{1,20}")) && token.substringBefore(',').toLong()==expected && expected>1)
    val at=f.number("usage_time");val span=f.number("usage_span");require(at in 1..now && now-at<=45000 && span in 0..at)
    val sensors=f.getValue("usage_sensors").split(',').map{it.toLong()};require(sensors.size in 3..4)
    val volts=sensors[0].takeIf{it in 2500000..10000000}?.div(1e6)
    val temp=sensors[1].takeIf{it in 0..850}?.div(10.0)
    val pct=sensors[2].takeIf{it in 0..100}?.toInt()
    fun drain(v:String):Drain {
        val n=v.split(',').map{it.toLong()};require(n.size==6)
        val s=Drain(n[0],n[1],n[2],n[3],n[4],n[5]);with(s){
            require(ms in 0..span && span<100_000_000_000L && mj in 0..ms*120 && maMs in 0..ms*20000)
            require(tempMs in 0..span && tempSum in -300*tempMs..1100*tempMs)
            require(if(tempMs==0L)peak == -1L else peak in -300..1100 && tempSum<=peak*tempMs)
        };return s
    }
    val daily=drain(f.getValue("usage_daily"));val game=drain(f.getValue("usage_game"));require(daily.ms+game.ms<=span)
    val id=f["usage_id"]?.also{require(it.matches(Regex("[a-f0-9]{32}")))}
    val idle=f["usage_idle"]?.counts(2)
    if(id!=null)require(idle!=null && idle[0]<=span && idle[1]<=idle[0]*10+2000)
    else require("usage_idle" !in f)
    val rows=List((f.size-(if(id!=null)10 else 8)).also{require(it in 0..64)}){i->
        val (pkg,kind,values)=f.getValue("usage_row_$i").split(',',limit=3)
        require(validPackage(pkg) && kind in setOf("daily","game"));AppDrain(pkg,kind=="game",drain(values))
    };require(rows.distinctBy{it.pkg to it.game}.size==rows.size)
    for(g in listOf(false,true)){
        val group=if(g)game else daily;val apps=rows.filter{it.game==g}
        require(apps.sumOf{it.stats.ms}<=group.ms && apps.sumOf{it.stats.mj}<=group.mj)
    }
    val data=f.getValue("usage_curve");require(data.length<=18000)
    val pts=if(data.isEmpty())emptyList() else data.split(',').map{line->
        val p=line.split(':');require(p.size==3);val m=p[0].toLong();val lv=p[1].toInt()
        require(m in 0..span && lv in 0..100 && (p[2]=="-" || validPackage(p[2])))
        Level(m,lv,p[2].takeUnless{it=="-"})
    };require(pts.size<=180 && pts.zipWithNext().all{it.first.ms<it.second.ms})
    PowerSession(expected,token,at,span,volts,temp,pct,daily,game,rows.filter{it.stats.ms>0},pts,sensors.getOrNull(3)?.takeIf{it in 300000..30000000}?:0L,id,idle?.get(0)?:0,idle?.get(1)?:0)
}.getOrNull()
