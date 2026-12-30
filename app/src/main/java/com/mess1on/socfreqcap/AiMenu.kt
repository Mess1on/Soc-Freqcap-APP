// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import com.mess1on.socfreqcap.coui.InlineContent
import com.mess1on.socfreqcap.coui.AiChoiceGrid

internal fun MainActivity.aiGrid(values:List<String>,selected:Int,enabled:Boolean,choose:(Int)->Unit){
    val from=epoch
    val tap:(Int)->Unit={i->if(enabled && from==epoch && !busy && i in values.indices)choose(i)}
    if(emitCoui(InlineContent { AiChoiceGrid(values,selected,enabled,tap) }))return
    values.indices.chunked(2).forEach { ids->
        val group=horizontal()
        ids.forEachIndexed{n,i->group.addView(actionLabel(values[i],selected!=i,enabled){tap(i)}.apply{isSelected=selected==i},lp(0,-2,1f).apply{if(n==1)marginStart=dp(8)})}
        page.addView(group,lp().apply{bottomMargin=dp(8)})
    }
}

internal fun MainActivity.aiScopes(s:StudioState){
    val selected=when{
        s.pkg.isNotEmpty()->-1
        s.menuScope!=null->s.menuScope!!.ordinal
        s.aiDomain==TuneDomain.SMART->1
        s.aiDomain==TuneDomain.APP->2
        else->3
    }
    val enabled=!busy && !s.hasRequest && s.domainRequest==null && !s.domainPending && !profileInFlight()
    fun switch(index:Int,target:KinTarget?=null){
        if(!enabled || busy || studio!==s || route!="ai")return
        s.selectScope(TuneScope.entries.getOrElse(index){TuneScope.LEARN})
        s.domainAdvice=null;s.domainRequest=null;s.domainPending=false;s.domainEntry=null;s.domainMessage=""
        s.domainRaw=emptyMap();s.domainStamp="";s.domainAt=0L
        s.menuScope=if(index==0 || target!=null)s.scope else null
        s.domain=when(index){1->TuneDomain.SMART;2->TuneDomain.APP;else->TuneDomain.LIMIT}
        s.aiDomain=if(s.menuScope==null)s.domain else null
        if(target!=null)s.kin.select(target)
        render(false)
        if(s.menuScope!=null && studioReady)refreshStudio(s)
    }
    section(getString(R.string.ai_scopes))
    aiGrid(listOf(R.string.ai_learn,R.string.ai_state,R.string.ai_category,R.string.ai_performance).map{getString(it)},selected,enabled){i->
        if(i!=selected || s.menuScope!=null && i!=0)switch(i)
    }
    if(selected==1 || selected==2){
        val choices=kinTargets.filter{it.kind==if(selected==1)"state" else "category"}
        val t=s.kin.target.takeIf{s.menuScope!=null}
        card{row(this,getString(R.string.ai_current),t?.name?:getString(R.string.ai_whole),getString(R.string.ai_change),"layers",enabled=enabled){
            choose(getString(if(selected==1)R.string.ai_pick_smart else R.string.ai_pick_app),listOf(getString(R.string.ai_whole))+choices.map{it.name},choices.indexOf(t)+1){pick->switch(selected,choices.getOrNull(pick-1))}
        }}
    }
}

internal fun MainActivity.aiPromptsInline(s:StudioState){
    val enabled=!busy && !s.hasRequest && s.domainRequest==null && !s.domainPending
    section(getString(R.string.ai_recommend))
    aiGrid(intentNames,if(s.goal.isBlank())s.preset else -1,enabled){i->
        if(studio===s){s.goal="";s.preset=i;s.discard();s.domainAdvice=null;s.kin.advice=null;render()}
    }
    card {
        row(this,getString(R.string.ai_prompt),s.prompt(),"编辑","sliders",enabled=enabled){
            input(getString(R.string.ai_prompt),"输入调节需求",s.prompt()){raw->
                val value=normalizedGoal(raw)
                if(value==null)toast("内容过长或含不可用字符")else if(studio===s && !s.hasRequest && s.domainRequest==null){
                    s.goal=value;if(value.isBlank())s.preset=0;s.discard();s.domainAdvice=null;s.kin.advice=null;render()
                }
            }
        }
        row(this,getString(R.string.ai_library),"保存在本机",icon="star",enabled=enabled,link=true){go("ai_prompts","调节目标")}
    }
}

internal fun localDomainChanges(d:TuneDomain,raw:Map<String,Int>,dir:Int):Map<String,Int>{
    require(dir==-1 || dir==1)
    val keys=when(d){
        TuneDomain.LIMIT->listOf("CPU_PCT_BIG","CPU_PCT_LITTLE","GPU_PCT")
        TuneDomain.SMART->listOf("FSM_CPU_LIGHT_BIG","FSM_CPU_LIGHT_OTHER","FSM_GPU_LIGHT")
        TuneDomain.APP->listOf("video_cpu_little","video_cpu_big","video_gpu")
    }
    val ranges=domainRanges(d)
    return keys.mapNotNull{k->val v=raw[k]?:return@mapNotNull null
        val next=v+dir*3
        if(v<=0 || v !in ranges.getValue(k) || next !in ranges.getValue(k) || next<35)null else k to next
    }.toMap()
}
