// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import android.os.SystemClock

internal data class DomainUndo(val domain:TuneDomain,val stamp:String,val expected:Map<String,Int>,
    val restore:Map<String,Int>,val at:Long) {
    fun valid(fresh:Pair<String,Map<String,Int>>,now:Long):Boolean = now-at in 0L until 300000L &&
        stamp==fresh.first && expected==fresh.second && restore.isNotEmpty() && restore.all{(k,v)->
            k in domainRanges(domain) && domainValueOk(k,v) && expected[k]!=null && expected[k]!=v
        }
}

internal fun MainActivity.domainExtras(s:StudioState){
    if(s.hasRequest)return
    val domain=s.domain
    if(s.domainRaw.isNotEmpty() && s.domainAdvice==null){
        section(getString(R.string.ai_local),when(domain){TuneDomain.LIMIT->"CPU / GPU";TuneDomain.SMART->"轻度使用"; TuneDomain.APP->"视频"})
        aiGrid(listOf(getString(R.string.ai_saver),getString(R.string.ai_responsive)),-1,studioReady){i->
            if(studio!==s || !studioReady || s.domain!=domain || s.hasRequest)return@aiGrid
            if(SystemClock.elapsedRealtime()-s.domainAt !in 0L until 300000L)return@aiGrid toast("基线已过期，请重新读取。")
            val changes=localDomainChanges(domain,s.domainRaw,if(i==0)-1 else 1)
            if(changes.isEmpty())return@aiGrid toast(getString(R.string.ai_nochange))
            s.domainAdvice=DomainAdvice(getString(R.string.ai_local_info),changes);render()
        }
    }
    val u=s.lastDomain
    if(u!=null && u.domain==domain && s.domainAdvice==null){
        button(getString(R.string.ai_undo),studioReady,true){
            ask(getString(R.string.ai_undo),getString(R.string.ai_undo_info)+"\n"+u.restore.entries.joinToString("\n"){(k,v)->domainLabel(k)+" → "+domainDisplay(k,v)},"恢复"){
                if(!started || !studioReady || route!="ai" || studio!==s || s.lastDomain!==u || s.domain!=domain || s.hasRequest)return@ask
                s.lastDomain=null
                var cfg:Fields?=null
                fetch(getString(R.string.ai_undo),{
                    val fresh=domainSnapshot(domain)
                    check(u.valid(fresh,SystemClock.elapsedRealtime())){getString(R.string.ai_undo_fail)}
                    api("ai_mode")
                    val words=mutableListOf("ai_domain_apply",domain.key,u.stamp)
                    for((k,v) in u.restore)words.add("$k=${u.expected.getValue(k)}:$v")
                    val result=api(*words.toTypedArray())
                    check(result.lineSequence().any{it.trim()=="OK ${u.restore.size}"} && domainSnapshot(domain).second==u.expected+u.restore){getString(R.string.ai_undo_fail)}
                    if(domain!=TuneDomain.APP)cfg=fields(api("conf_get"))
                    ""
                }){
                    cfg?.let{conf=it};undo=null;policyData.category=null
                    s.domainMessage=getString(R.string.ai_undo_done);s.domainStamp="";s.domainRaw=emptyMap();s.domainAt=0L
                    readDomain(s);toast(getString(R.string.ai_undo_done))
                }
            }
        }
    }
    if(s.domainAdvice==null){
        card{row(this,getString(R.string.ai_single),"只读取你选择的应用，不发送应用列表",icon="app",enabled=studioReady,link=true){
            s.filter="";s.shown=24;go("ai_pick","选择应用")
        }}
    }
}
