// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import java.util.Locale
import kotlin.math.roundToInt

internal fun Fields.powerMw():Int? {
    val time=number("stat_on_ms");val e=number("energy_mj")
    return if(running() && !get("stat_power").isNullOrEmpty() && time>0 && e>0)(e*1000.0/time).roundToInt() else null
}
internal fun Fields.standby(key:String):Double? {
    val ms=number("stat_${key}_ms"); val uah=number("stat_${key}_uah")
    return if(running() && get("stat_meter")!="0" && ms>=600000 && uah>0)uah*3600.0/ms else null
}
internal fun MainActivity.drawMonitor(){
    val s=status
    if(route=="energy"){
        powerDashboard()
        val meter=s.meterFrame()
        fun elapsed(key:String):String{
            val sec=s.number("stat_${key}_ms")/1000
            return if(sec<=0)"暂无样本" else if(sec<60)"$sec 秒" else "${sec/60} 分 ${sec%60} 秒"
        }
        val rate=s.powerMw();val live=s.running()
        if(meter==null){
        section("亮屏日用",if(live)"本次运行" else "守护未运行")
        card {
            bodyText(this,rate?.let{"${it*packMode.factor} mW"}?:"暂无有效样本",28,accent)
            row(this,"累计耗电",if(live)elapsed("on") else "—",if(rate!=null)String.format(Locale.ROOT,"%.3f Wh",s.number("energy_mj")*packMode.factor/3600000.0) else "—")
        }
        }
        section("待机耗电","电量计")
        card {
            for((k,name) in listOf("off" to "普通熄屏","idle" to "确认深睡")){
                row(this,name,if(live)elapsed(k) else "—",s.standby(k)?.let{String.format(Locale.ROOT,"%.1f mAh/h",it)}?:"样本不足")
            }
        }
        note("两种状态各需至少 10 分钟有效放电。网络和后台负载不同，差值不代表模块净节电量。")
        card {
            row(this,getString(R.string.ps_diagnostics),value=getString(if(energyDetails) R.string.ps_hide else R.string.ps_show)){
                energyDetails=!energyDetails;render()
            }
        }
        if(!energyDetails)return
        s.dailyPower()?.let { dailyCard(it) }
        if(meter!=null)energyDiagnostics(meter)
        section("调控记录")
        card {for((key,title) in listOf("trials" to "按簇试降","releases" to "提前撤回","sleep_caps" to "深睡降频","gpu_yields" to "GPU Boost 让位")){
            if(!restrictedCpu || key=="gpu_yields")row(this,title,value=if(live)s.unitValue("stat_$key"," 次") else "—")
        }}
        return
    }
    if(route=="readback"){ note("节点回读入口已移除。"); return }
    val live=s.running() && s["strat"]=="1" && s["state"]=="normal"
    val names=listOf("空闲","低负载","中负载","重负载","持续高负载","高 GPU 负载")
    section("调度状态",s.summary())
    card{
        val peak=if(restrictedCpu)s.peak() else if(s.running())corePeak else "—"
        row(this,"实时最高频率",value=if(peak!="—")peak+" GHz" else "—",icon="gauge")
        row(this,"前台应用",s["fg"]?.takeUnless{it=="-"}?:"暂无识别结果",icon="app")
        row(this,"六态判定",value=if(live)names.getOrNull(s.number("fsm").toInt())?:"待确认" else "未生效",icon="layers")
    }
    section("传感器")
    card {
        row(this,"SoC 温度",value=s.unitValue("temp"," °C"),icon=if(coui)"temp" else "")
        row(this,"电量",value=s.unitValue("batt","%"),icon=if(coui)"battery" else "")
        row(this,"电流",value=s["cur"]?.takeUnless{it=="-1"}?.plus(" mA")?:"—")
        if(live)for((k,t,u) in listOf(Triple("smart_cpu","CPU 占用","%"),Triple("smart_gpu","GPU 占用","%"),Triple("smart_temp","决策温度"," °C"),Triple("alpha","省电倾向"," / 1000"),Triple("acnf","学习置信度","")))row(this,t,value=s.unitValue(k,u))
    }
    section("游戏与帧率")
    card {
        row(this,"FAS",value=when {
            !s.running() -> "未确认接管"
            !s.canReportFas() -> if(s["fas_mode"]=="1") "仅观察" else "已关闭"
            s.inFas() -> "调频中"
            s["fas_pending"]=="1" || s["fas_state"]=="pending" -> "待恢复"
            s["fas_mode"]=="0" -> "已关闭"
            s["fas_state"]=="observe" && s["fas_effective"]=="0" -> "仅观察"
            else -> "未确认接管"
        },icon="game")
    }
}
