// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import java.util.Locale

internal typealias Fields = Map<String,String>
internal fun fields(raw:String):Fields = buildMap {
    for(line in raw.lineSequence()) {
        val i=line.indexOf('='); if(i>0) put(line.substring(0,i).trim(),line.substring(i+1).trim())
    }
}
internal fun Fields.number(key:String) = get(key)?.toLongOrNull() ?: -1L
internal fun Fields.unitValue(key:String,unit:String) = get(key)?.takeIf { (it.toDoubleOrNull() ?: -1.0)>=0 }?.plus(unit) ?: "—"
internal fun Fields.running() = get("alive")=="1" && get("disabled")!="1" && get("safemode")!="1" && get("paused")!="1"

/** ktinfo=2 repeats policy= rows. Each parameter tuple starts with the live value. */
internal data class KernelReading(val policy: String, val governor: String, val up: String, val down: String, val load: String)
internal fun kernelReadings(raw: String): List<KernelReading> {
    if (raw.lineSequence().none { it == "ktinfo=2" }) return emptyList()
    return raw.lineSequence().filter { it.startsWith("policy=") }.mapNotNull { line ->
        val cells = line.substringAfter('=').split('\t')
        if (cells.size != 5 || !cells[0].numbered("policy")) return@mapNotNull null
        fun live(i: Int) = cells[i].substringBefore(',').toIntOrNull()?.takeIf { it >= 0 }?.toString() ?: "—"
        KernelReading(cells[0], cells[1], live(2), live(3), live(4))
    }.toList()
}

/** Native export already runs dump_cores(0). Require the full ID set, not just one core. */
internal fun Fields.hasCompleteCoreSample():Boolean {
    val count=get("ncores")?.toIntOrNull() ?: return false
    if(count !in 1..64) return false
    val ids=get("coredet")?.split(',') ?: return false
    if(ids.size!=count) return false
    var seen=0L
    for(raw in ids){
        val id=raw.toIntOrNull() ?: return false
        if(id !in 0..63 || id.toString()!=raw) return false
        val bit=1L shl id
        if(seen and bit != 0L) return false
        seen=seen or bit
        val hz=number("corehz_$raw")
        if(hz !in 0L..10_000_000L || (hz==0L && get("coreonline_$raw")!="0")) return false
    }
    return keys.count { it.numbered("corehz_") } == count
}
internal inline fun Fields.liveCores(legacy:()->Fields):Fields = when {
    !running() -> emptyMap()
    restrictedCpu() || hasCompleteCoreSample() -> this
    else -> legacy()
}

/** cap_only alone also exists on R1. Only the R3 export grants manual Max edits,
 * even when stopped; conflicting R2 signals and a lone pending flag fail closed. */
internal enum class CpuMode { LEGACY, SYSTEM, DOWN_ONLY }
internal fun Fields.cpuMode(): CpuMode {
    val control = get("cpu_control")
    return when {
        get("cpu_system") == "1" || control == "system" -> CpuMode.SYSTEM
        get("cpu_downonly") == "1" -> CpuMode.DOWN_ONLY
        control == "pending" || control == "downonly" -> CpuMode.SYSTEM
        else -> CpuMode.LEGACY
    }
}
internal fun Fields.systemCpu() = cpuMode() == CpuMode.SYSTEM
internal fun Fields.downOnlyCpu() = cpuMode() == CpuMode.DOWN_ONLY
internal fun Fields.restrictedCpu() = cpuMode() != CpuMode.LEGACY

/** R4 grants are independent and expire with the running down-only snapshot. */
internal fun Fields.r4(flag: String) = running() && downOnlyCpu() && get("cpu_control") == "downonly" &&
    get("cap_only") == "1" && get(flag) == "1"
internal fun Fields.r4Fas() = r4("r4_fas") && get("fas_api") == "2" && get("fas_tune_api") == "2"
internal fun Fields.canReportFas() = (!restrictedCpu() && get("cap_only") != "1") || r4Fas()

/** Shared R2/R3 manual surface, including the importer. R3 adds mapped CPU_PCT only. */
private val gpuSettings = setOf(
    "STRATEGY", "GPU_PCT", "SCREEN_POLICY", "APP_PROFILE", "FAS_ENABLED", "FAS_OBSERVE",
    "FSM_GPU_DEEP", "FSM_GPU_LIGHT", "FSM_GPU_MOD", "FSM_GPU_HEAVY", "FSM_GPU_SUSTAIN", "FSM_GPU_GAME",
    "FSM_TEMP_IN", "FSM_TEMP_OUT", "AUTO_BATT", "BATT_LOW", "BATT_CRIT", "BATT_LOW_CUT", "BATT_CRIT_CUT",
    "QUIET_NIGHT", "QUIET_NIGHT_S", "QUIET_NIGHT_START", "QUIET_NIGHT_END", "LOG_VERBOSE", "FG_ACC", "PROBE_CADENCE"
)
internal fun gpuConfigAllowed(k:String, v:String) = k in gpuSettings && (k!="FAS_OBSERVE" || v=="1")
private fun Fields.cpuPending() = get("cpu_control") == "pending" || get("min_control") == "pending"
private fun Fields.downOnlyReady() = get("cap_only") == "1" && get("cpu_control") == "downonly" && get("min_control") == "system"
internal fun Fields.cpuSummary(): String = when {
    !running() || !restrictedCpu() -> "未确认"
    cpuPending() || (downOnlyCpu() && get("handoff_pending") == "1") -> "交权待确认"
    downOnlyCpu() && !downOnlyReady() -> "未确认"
    inFas() -> "FAS 调频中"
    r4Fas() && (get("fas_pending") == "1" || get("fas_state") == "pending") -> "FAS 等待恢复"
    r4Fas() && get("state") == "game" && get("fas_effective") == "1" -> "FAS 待复核"
    downOnlyCpu() && get("state") == "normal" -> "Max 只降 · Min 系统管理"
    downOnlyCpu() && get("state") in listOf("game", "full") -> if (get("handoff_pending") == "0") "系统接管" else "交权待确认"
    get("cpu_control") == "system" && get("min_control") == "system" -> "系统接管"
    else -> "未确认"
}
internal fun Fields.waltSummary(): String = when {
    !running() || get("cap_only") != "1" -> "未确认"
    get("walt_cap_pending") == "1" -> "等待恢复"
    restrictedCpu() -> if (get("walt_cap_pending") == "0" && get("walt_cap_active") == "0") "系统接管" else "未确认"
    get("walt_cap_pending") != "0" || number("walt_cap_active") !in 0L..4L -> "未确认"
    number("walt_cap_active") == 0L -> "未同步"
    get("state") != "normal" || get("screen") != "on" -> "待复核"
    else -> "已同步 ${number("walt_cap_active")} 簇"
}
internal fun Fields.inFas():Boolean {
    if (!canReportFas() || !running() || get("state")!="game" || get("reason")!="game" || get("screen")!="on" || get("strat")!="0" ||
        get("fas_api")!="2" || get("fas_mode")!="1" || get("fas_effective")!="1" || get("fas_pending")!="0" ||
        get("fas_exclusive")!="1" || get("handoff_pending")!="0" || get("fas_state") !in listOf("hold","trial") ||
        number("fas_fps") !in 24L..240L) return false
    val policy=get("fas_policy")?.takeIf { Regex("policy(0|[1-9][0-9]*)").matches(it) } ?: return false
    val t=get("fas_target") ?: return false
    if(!listOf(t,get("fas_base").orEmpty()).all { Regex("[1-9][0-9]{0,9}").matches(it) } ||
        t.toLong()>=number("fas_base") || t!=get("fas_actual") || t!=get("cpucur_${policy.drop(6)}")) return false
    val f=filterKeys{it.matches(Regex("cpu_cap[0-9]+"))}.values.map{it.split(',')}.singleOrNull{it.getOrNull(4)=="fas"} ?: return false
    return f.size==7 && f[0] in listOf("0","1","2","3") && f[1]==t && f[2]==t && f[3]==t && f[5]=="0" && (f[6].toLongOrNull()?:0L)>=number("fas_base")
}
internal fun Fields.summary():String = when {
    get("disabled")=="1" -> "模块已停用"
    get("safemode")=="1" -> "安全模式"
    get("paused")=="1" -> if(get("alive")=="1") "正在停止" else "已暂停"
    get("alive")=="0" -> "守护未运行"
    !running() -> "状态未知"
    canReportFas() && (get("fas_pending")=="1" || get("fas_state")=="pending") -> "FAS 等待恢复"
    inFas() -> "FAS 调频中"
    get("handoff_pending")=="1" -> "正在交还系统"
    downOnlyCpu() && cpuPending() -> "CPU 交权待确认"
    downOnlyCpu() && get("state")=="normal" -> when {
        !downOnlyReady() -> "CPU 控制待确认"
        get("screen")=="deep" -> "深睡 · 只降策略"
        get("screen")=="off" -> "熄屏 · 只降策略"
        get("strat")=="1" -> "智能策略 · 只降"
        get("strat")=="0" -> "固定策略 · 只降"
        else -> "CPU / GPU 只降策略"
    }
    get("state")=="normal" && systemCpu() -> when {
        get("screen")=="deep" -> "深睡 · CPU 只读"
        get("screen")=="off" -> "熄屏 · CPU 只读"
        get("strat")=="1" -> "GPU 智能策略"
        else -> "GPU 固定策略"
    }
    get("state")=="normal" -> when {
        get("screen")=="deep" -> "深睡封顶中"
        get("screen")=="off" -> "熄屏封顶中"
        get("strat")=="1" -> "智能调度中"
        else -> "常态限频中"
    }
    canReportFas() && get("state")=="game" && (get("fas_effective")=="1" || values.any{it.contains(",fas,")}) -> "FAS 待复核"
    get("state") in listOf("game","full") && get("handoff_pending")!="0" -> "交权待确认"
    get("state")=="full" && get("reason")=="charging" -> "充电 · 系统调度"
    downOnlyCpu() && get("state")=="game" -> "游戏 · 系统调度"
    downOnlyCpu() && get("state")=="full" && get("reason")!="camera" -> when(get("reason")) {
        "boot" -> "开机满血 · 系统调度"
        "screen" -> "熄屏 · 系统调度"
        else -> "满血 · 系统调度"
    }
    get("state") in listOf("game","full") -> when(get("reason")) {
        "game" -> "游戏 · 系统调度"
        "camera" -> "相机 · 系统调度"
        "boot" -> "开机满血 · 系统调度"
        "screen" -> "熄屏 · 系统调度"
        else -> "已交还系统"
    }
    else -> "等待守护上报"
}
internal fun Fields.strategy() = when(get("strat")){"0"->"固定限频";"1"->"智能调度";else->"—"}
internal data class Domain(
    val name:String,
    val khz:Long,
    val maxKHz:Long,
    val source:String,
    val targetKHz:Long = 0L,
    val actualKnown:Boolean = true,
    val result:String = "",
    val competitor:Boolean = false,
    val minKHz:Long = -1L,
    val curKHz:Long = -1L
) {
    // khz is the node's Max readback, not its hardware peak or instantaneous clock.
    val limitText get() = "$amount / ${if (maxKHz > 0) String.format(Locale.ROOT, "%.0f", maxKHz / 1000.0) else "—"} MHz"
    // A lower external ceiling or a transient handback is not a failed write.
    val limitAlert get() = if (source == "GPU") result == "locked" || result == "rejected"
        else result in listOf("floor", "locked", "rejected")
    val cpuMHz get() = listOf(khz,minKHz,curKHz).map { formatFrequencyMHz(it,FrequencyKind.CPU) }
    val pct get()= if(khz<=0 || maxKHz<=0) 0f else (khz.toFloat()/maxKHz).coerceIn(0f,1f)
    val amount get()= if(khz<=0) "—" else String.format(Locale.ROOT,"%.0f",khz/1000.0)
}
private fun Fields.policyKHz(key:String, peak:Long):Long {
    val n=number(key)
    return if(peak in 1_000L..10_000_000L && n in 1_000L..peak && n.toString()==get(key)) n else -1L
}

/** Max/Min/Cur are current export samples even in game. Goals and results belong
 * to the daemon, so never substitute cpucur, a configured percentage or old cap rows. */
private fun Fields.livePolicyKHz(id:String,peak:Long):Long {
    val current=policyKHz("cpu_cur_khz_$id",peak)
    val max=policyKHz("cpu_max_khz_$id",peak)
    if(max<0 || current in 1000L..max)return current
    // Older modules may expose a stale hardware peak in cpuinfo_cur_freq.
    // Only consider independent, mapped online core samples from this same frame.
    if(!hasCompleteCoreSample())return -1L
    return getValue("coredet").split(',').asSequence().filter { core ->
        this["corepol_$core"]==id && this["coreonline_$core"]=="1" &&
            policyKHz("coremax_$core",peak)==peak && policyKHz("coretgt_$core",peak)==max
    }.map { policyKHz("corehz_$it",peak) }.filter { it in 1000L..max }.maxOrNull() ?: -1L
}

/** One explicit status call, no polling or extra permissions. A missing
 * hardware floor is not the first entry in the frequency list. */
internal fun Fields.cpuFloorSummary():String {
    val rows=(0..15).mapNotNull { id ->
        val peak=number("cpu_$id")
        if(peak !in 1_000L..10_000_000L)return@mapNotNull null
        val hw=policyKHz("cpu_hw_min_khz_$id",peak)
        val min=policyKHz("cpu_min_khz_$id",peak)
        val max=policyKHz("cpu_max_khz_$id",peak)
        val cur=policyKHz("cpu_cur_khz_$id",peak)
        fun pretty(n:Long)=if(n>0) formatFrequencyMHz(n,FrequencyKind.CPU)+" MHz" else "—"
        val note=when {
            min<0 || max<0 -> "读数不全"
            min>max || hw>min -> "读数不一致，请刷新"
            hw<0 -> "硬件最低未上报"
            min>hw -> "系统下限较高"
            else -> "与硬件最低一致"
        }
        "policy$id · $note\n硬件最低 ${pretty(hw)}　系统下限 ${pretty(min)}\n当前上限 ${pretty(max)}　实时 ${pretty(cur)}"
    }
    if(rows.isEmpty())return "当前设备没有可核验的 CPU 频域。"
    return rows.joinToString("\n\n")+"\n\n下限是驱动允许的最低频率，不是实时频率。R1 只管理 CPU 上限。触摸、应用启动、充电或其他调度策略都可能改变下限；单次读数无法定位来源。"
}

private fun Fields.cpuDomain(id:String,name:String,peak:Long):Domain {
    val max=policyKHz("cpu_max_khz_$id",peak)
    val min=policyKHz("cpu_min_khz_$id",peak)
    val cur=livePolicyKHz(id,peak)
    val base=Domain(name,max,peak,"policy$id",actualKnown=max>0,minKHz=min,curKHz=cur)
    if(!downOnlyCpu())return base
    if(get("fas_policy")=="policy$id" && inFas()) {
        val target=number("fas_target")
        return base.copy(targetKHz=target,result=if(max==target) "fas" else "unconfirmed")
    }
    if(!running() || get("state")!="normal" || get("handoff_pending")=="1")return base.copy(result="inactive")
    if(cpuPending())return base.copy(result="pending")
    if(!downOnlyReady() || get("handoff_pending")!="0")return base.copy(result="unconfirmed")
    val raw=get("cpu_result_$id").orEmpty()
    if(raw=="inactive")return base.copy(result="inactive")
    val goal=policyKHz("cpu_goal_$id",peak).coerceAtLeast(0L)
    val agrees=max>0 && min in 1L..max && number("cpucur_$id")==max
    val result=when(raw){
        "matched" -> if(agrees && max==goal) "matched" else "unconfirmed"
        "lower" -> if(agrees && max<goal) "lower" else "unconfirmed"
        "pending", "floor", "locked", "rejected" -> raw
        else -> "unconfirmed"
    }
    return base.copy(targetKHz=goal,result=result)
}

internal fun Domain.cpuTargetSummary():String {
    val text=when(result){
        "fas" -> "FAS 调频中"
        "matched" -> "Max 与目标相同"
        "lower" -> "系统 Max 更低，不抬升"
        "pending" -> "等待确认"
        "floor" -> "下限不可达，不压到最低档"
        "locked" -> "节点已锁定"
        "rejected" -> "写入被拒绝"
        "inactive" -> "未启用"
        else -> "未确认"
    }
    val target=if(targetKHz>0) formatFrequencyMHz(targetKHz,FrequencyKind.CPU)+" MHz" else "—"
    return "目标 $target · $text"
}

internal fun Fields.domains():List<Domain> {
    val names=mapOf("BIG" to "超大核", "MID2" to "次大核", "MID" to "中核", "LITTLE" to "小核")
    val system=restrictedCpu()
    val cpu=keys.filter{it.numbered("cpu_")}.map { k ->
        val i=k.drop(4); val n=get("cpukey_$i")?.removePrefix("CPU_PCT_")
        val name=names[n] ?: "CPU $i"
        if(system) cpuDomain(i,name,number(k))
        else Domain(name,number("cpucur_$i"),number(k),"policy$i")
    }.sortedByDescending{it.maxKHz}
    // Discovery-only GPU information is not a writable frequency domain.
    val observed=gpuInfo()?.takeIf { it.observed }
    if(observed!=null)return cpu+Domain("GPU",(observed.limitHz?:0)/1000,observed.peakHz/1000,"GPU",
        actualKnown=false,result="unconfirmed")
    val readback = gpuReadback()
    val peak=number("gpu_max")
    if (peak !in 1_000_000L..10_000_000_000L) return cpu
    // The scalar gpu_cap is a projected goal, NOT a node measurement. Never
    // display the peak, an old receipt or the current clock as a substitute.
    val measured=if (containsKey("gpu_limit_hz")) {
        number("gpu_limit_hz").takeIf { this["gpu_ok"]=="1" && this["gpu_unit"]=="Hz" &&
            it in 1_000_000L..peak && it.toString()==this["gpu_limit_hz"] }
    } else readback.actualHz?.takeIf { readback.result!="inactive" && it in 1_000_000L..peak }
    val relevant=readback.result!="inactive" && (!containsKey("health_state") || this["health_state"]=="fresh")
    val agrees=measured!=null && measured==readback.actualHz
    return cpu+Domain("GPU", (measured ?: 0L)/1000, peak/1000, "GPU",
        if(relevant)(readback.targetHz ?: 0L)/1000 else 0L,
        actualKnown=relevant && agrees && readback.confirmed,
        result=when {
            !relevant -> "inactive"
            readback.result=="matched" && !agrees -> "unconfirmed"
            else -> readback.result
        }, competitor=readback.competitor)
}
/** Keep chart samples in kHz. On R2/R3 only policy Cur is live, never Max or Goal. */
internal fun Fields.peakKHz():Long {
    var top=0L
    val system=restrictedCpu()
    val key=if(system) "cpu_" else "corehz_"
    for((k,v) in this) if(k.numbered(key)) {
        val khz=if(system) livePolicyKHz(k.removePrefix(key),number(k)) else v.toLongOrNull() ?: continue
        if(khz in 1L..10_000_000L && khz>top)top=khz
    }
    return top
}
internal fun Fields.peak():String {
    val top=peakKHz()
    return if(top>0) String.format(Locale.ROOT,"%.2f",top/1e6) else "—"
}

internal fun List<Domain>.traceCeilingGHz(): Float =
    (maxOfOrNull { if (it.source != "GPU") it.maxKHz else 0L } ?: 0L).coerceAtLeast(0L) / 1e6f

/** Report only the backend selected by the live daemon, never a compiled capability. */
internal fun Fields.capEventBackend():String = when {
    !downOnlyCpu() || !running() -> "未确认"
    else -> when(get("cap_events")) {
        "ebpf" -> "eBPF"
        "perf" -> "perf"
        "poll" -> "轮询兜底"
        "off" -> "已关闭"
        else -> "未确认"
    }
}
internal fun Fields.capEventValue(metric:String):String {
    if(capEventBackend()=="未确认")return "—"
    val raw=when(metric){
        "count" -> get("cap_event_count")
        "lost" -> get("cap_event_lost")
        "errno" -> get("cap_event_errno")
        "wakes" -> get("cap_event_wakes")
        "checks" -> get("cap_event_checks") ?: get("cap_checks")
        "cpu_writes" -> get("cap_event_cpu_writes") ?: get("cap_cpu_writes")
        "gpu_writes" -> get("cap_event_gpu_writes") ?: get("cap_gpu_writes")
        else -> null
    } ?: return "—"
    val n=raw.toLongOrNull() ?: return "—"
    if(n.toString()!=raw)return "—"
    return if(metric=="errno") {
        if(raw.toIntOrNull()!=null) raw else "—"
    } else if(n>=0L) raw else "—"
}

internal fun List<Domain>.sameShape(other:List<Domain>):Boolean {
    if (size!=other.size) return false
    for(i in indices) if(this[i].source!=other[i].source || this[i].name!=other[i].name ||
        this[i].maxKHz!=other[i].maxKHz) return false
    return true
}
