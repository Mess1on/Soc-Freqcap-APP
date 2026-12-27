// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

data class AppCapDraft(val enabled:Boolean=false,val big:Int=0,val other:Int=0,val gpu:Int=0) {
    fun encode():String = if (!enabled) "" else "$other:${if(gpu>0) gpu else ""}"
    companion object {
        fun parse(raw:String?):AppCapDraft {
            val s=raw?.trim().orEmpty(); if(s.isEmpty())return AppCapDraft()
            if(s.equals("full",true))return AppCapDraft(true,100,100,100)
            val cpu=s.substringBefore(':'); val gpu=s.substringAfter(':',"").toIntOrNull()?.coerceIn(0,100) ?: 0
            val p=cpu.split('/'); val b=p.getOrNull(0)?.toIntOrNull()?.coerceIn(1,100) ?: 0
            val o=p.getOrNull(1)?.toIntOrNull()?.coerceIn(1,100) ?: b
            return AppCapDraft(b>0,b,o,gpu)
        }
    }
}
internal fun appCapLabel(d:AppCapDraft):String = if(!d.enabled) "未启用独立限频" else "独立限频：超大核 ${d.big}% · 其余核心 ${d.other}% · GPU ${if(d.gpu>0) "${d.gpu}%" else "跟随全局"}"
