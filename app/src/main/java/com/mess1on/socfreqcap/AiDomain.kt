// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal enum class TuneDomain(val key: String, val text: String, val hint: String) {
    LIMIT("limit", "限频策略", "CPU / GPU 上限、整体强度、熄屏与核心控制"),
    SMART("smart", "智能策略", "学习、六态上限、温控与智能设置"),
    APP("app", "应用策略", "应用分类上限（视频 / 社交 / 阅读 / 新闻 / 音频）"),
}

internal data class DomainAdvice(val summary: String, val changes: Map<String, Int>)

private val domainStates = linkedMapOf(
    "DEEP" to "深度空闲", "LIGHT" to "轻度使用", "MOD" to "中度负载",
    "HEAVY" to "高负载", "SUSTAIN" to "持续高载", "GAME" to "游戏",
)
private val domainCategories = linkedMapOf(
    "video" to "视频", "social" to "社交", "reading" to "阅读", "news" to "新闻", "audio" to "音频",
)

private val domainLabels: Map<String, String> = buildMap {
    put("CPU_PCT_BIG", "超大核上限"); put("CPU_PCT_MID2", "次高频簇上限")
    put("CPU_PCT_MID", "中核上限"); put("CPU_PCT_LITTLE", "小核上限")
    put("GPU_PCT", "GPU 上限"); put("PERF_STRENGTH", "整体强度")
    put("SCREEN_POLICY", "熄屏保持封顶"); put("GPU_BOOST_OFF", "禁止 GPU Boost")
    put("BIG_MIN", "超大核最低频"); put("BIG_OFFLINE", "超大核离线")
    put("FSM_BATTERY_BIAS", "省电倾向偏移"); put("FSM_LEARN_PROGRESS", "历史权重")
    put("FSM_LEARN_RATE", "学习速度"); put("FSM_BOUNDS", "CPU 频阶包络")
    put("FSM_LEARN", "会话学习"); put("FSM_ALPHA", "固定省电偏向")
    put("FSM_TEMP_IN", "开始压频温度"); put("FSM_TEMP_OUT", "恢复温度")
    put("COOL_PERF", "低温性能"); put("CHARGE_SAVER", "充电时也省电")
    put("DRAIN_HIGH", "高耗电判定")
    for ((state, name) in domainStates) {
        put("FSM_CPU_${state}_BIG", "$name · 超大核")
        put("FSM_CPU_${state}_OTHER", "$name · 其余核心")
        put("FSM_GPU_$state", "$name · GPU")
    }
    for ((cat, name) in domainCategories) {
        put("${cat}_cpu_little", "$name · 小核")
        put("${cat}_cpu_big", "$name · 超大核")
        put("${cat}_gpu", "$name · GPU")
    }
}

internal fun domainRanges(domain: TuneDomain): LinkedHashMap<String, IntRange> = when (domain) {
    TuneDomain.LIMIT -> linkedMapOf(
        "CPU_PCT_BIG" to 35..100, "CPU_PCT_MID2" to 35..100, "CPU_PCT_MID" to 35..100,
        "CPU_PCT_LITTLE" to 35..100, "GPU_PCT" to 30..100, "PERF_STRENGTH" to 0..100,
        "SCREEN_POLICY" to 0..1, "GPU_BOOST_OFF" to 0..1, "BIG_MIN" to 0..1, "BIG_OFFLINE" to 0..1,
    )
    TuneDomain.SMART -> linkedMapOf<String, IntRange>().apply {
        put("FSM_BATTERY_BIAS", 0..1000); put("FSM_LEARN_PROGRESS", -1..1000)
        put("FSM_LEARN_RATE", 0..1000); put("FSM_BOUNDS", 0..1); put("FSM_LEARN", 0..1)
        put("FSM_ALPHA", 0..1000); put("FSM_TEMP_IN", 45..80); put("FSM_TEMP_OUT", 40..70)
        put("COOL_PERF", 0..1); put("CHARGE_SAVER", 0..1); put("DRAIN_HIGH", 5..40)
        for (state in domainStates.keys) {
            put("FSM_CPU_${state}_BIG", 0..100); put("FSM_CPU_${state}_OTHER", 0..100)
            put("FSM_GPU_$state", 0..100)
        }
    }
    TuneDomain.APP -> linkedMapOf<String, IntRange>().apply {
        for (cat in domainCategories.keys) {
            put("${cat}_cpu_little", 0..100); put("${cat}_cpu_big", 0..100); put("${cat}_gpu", 0..100)
        }
    }
}

internal fun domainLabel(key: String): String = domainLabels[key] ?: key

internal fun domainValueOk(key: String, value: Int): Boolean {
    val range = listOf(TuneDomain.LIMIT, TuneDomain.SMART, TuneDomain.APP)
        .asSequence().map { domainRanges(it) }.firstNotNullOfOrNull { it[key] } ?: return false
    if (value !in range) return false
    if (key == "PERF_STRENGTH") return value == 0 || value in 30..100
    return true
}

// A device preset can be lower than the minimum a model may propose. Keep the
// actual baseline for display and CAS. Never clamp it or grant another axis.
internal fun domainBaselineOk(d:TuneDomain,key:String,value:Int):Boolean {
    if(key !in domainRanges(d))return false
    if(d==TuneDomain.LIMIT && (key=="GPU_PCT" || key.startsWith("CPU_PCT_")))return value in 1..100
    return domainValueOk(key,value)
}
internal fun domainPromptValues(d:TuneDomain,raw:Map<String,Int>):Map<String,Int> =
    raw.filter { (key,n)-> key in domainRanges(d) && domainValueOk(key,n) }

internal fun domainDisplay(key: String, value: Int): String = when (key) {
    "SCREEN_POLICY", "GPU_BOOST_OFF", "BIG_MIN", "BIG_OFFLINE", "FSM_BOUNDS",
    "FSM_LEARN", "COOL_PERF", "CHARGE_SAVER" -> if (value == 1) "开启" else "关闭"
    "PERF_STRENGTH" -> if (value == 0) "手动" else "$value%"
    "FSM_LEARN_PROGRESS" -> if (value == -1) "自动" else "$value / 1000"
    "FSM_LEARN_RATE" -> if (value == 0) "暂停" else "$value / 1000"
    "FSM_BATTERY_BIAS", "FSM_ALPHA" -> "$value / 1000"
    "FSM_TEMP_IN", "FSM_TEMP_OUT" -> "$value ℃"
    "DRAIN_HIGH" -> "$value %/时"
    else -> if (key.endsWith("_gpu") && value == 0) "不限" else "$value%"
}

internal fun StudioState.domainPrompt(domain: TuneDomain): String {
    if (goal.isNotBlank()) return goal
    val base = when (domain) {
        TuneDomain.LIMIT -> "整体调整限频策略的全部参数，兼顾续航、温控与稳定，不切换调度模式。"
        TuneDomain.SMART -> "整体调整智能调度策略的全部参数，兼顾学习、温控、续航与流畅，不切换调度模式。"
        TuneDomain.APP -> "整体调整各应用分类上限，兼顾日常流畅、游戏与续航。"
    }
    return base + listOf(
        "兼顾轻载续航、启动和滑动响应，不因一次空闲就加大限制。",
        "阅读和聊天时间长，希望温和省电，保留扫码与输入余量。",
        "优先保证滑动和启动流畅，避免过度限频，也不全局拉满。",
        "结合持续负载和温度减少发热，不干预系统热管理。"
    )[preset.coerceIn(0, 3)]
}

internal fun MainActivity.domainGoalCard(s: StudioState) {
    card {
        row(this, "调节目标", s.prompt(), if (s.goal.isBlank()) intentNames[s.preset] else "自定义", "spark",
            enabled = !busy && !s.pending && !s.domainPending, link = true) { go("ai_prompts", "调节目标") }
    }
}

internal fun MainActivity.domainSnapshot(domain: TuneDomain): Pair<String, Map<String, Int>> {
    return parseDomainSnapshot(api("ai_domain_get", domain.key),domain)
}

internal fun parseDomainSnapshot(raw:String, domain:TuneDomain):Pair<String,Map<String,Int>> {
    val f=studioFields(raw)
    check(f["domain"] == domain.key) { "调节域不匹配，请刷新。" }
    val stamp = f["stamp"].orEmpty()
    check(stamp.matches(Regex("[a-f0-9]{64}"))) { "参数指纹无效，请刷新。" }
    val allowed = domainRanges(domain)
    val values = linkedMapOf<String, Int>()
    for ((k, v) in f) if (k.startsWith("current_")) {
        val key = k.removePrefix("current_")
        val n = v.toIntOrNull()
        check(allowed.containsKey(key) && n != null && n.toString()==v && domainBaselineOk(domain,key,n)) { "参数不完整：$key" }
        values[key] = n
    }
    check(values.isNotEmpty()) { "未读取到${domain.text}参数" }
    return stamp to values
}

internal fun MainActivity.readDomain(s: StudioState) {
    if (!studioReady || s !== studio || busy || s.domainPending || s.domainRequest != null) return
    val d = s.domain
    var snap: Pair<String, Map<String, Int>>? = null
    val at = SystemClock.elapsedRealtime()
    fetch("读取${d.text}", {
        snap = domainSnapshot(d)
        ""
    }) {
        val got = snap ?: return@fetch
        if (s !== studio || s.domain != d) return@fetch
        s.domainStamp = got.first
        s.domainRaw = got.second
        s.domainAt = at
        s.domainRequest = null
        s.domainPending = false
        s.domainAdvice = null
        s.domainMessage = ""
        render(false)
    }
}

internal fun MainActivity.drawAiDomain(s: StudioState) {
    val d = s.domain
    s.aiDomain = d
    if (s.domainEntry !== history.last()) {
        s.domainEntry = history.last()
        s.domainMessage = ""
        main.post {
            if (started && route == "ai" && studio === s && studioReady && !s.domainPending) readDomain(s)
        }
    }
    // 页首保留当前配置参数：运行模式、刷新与已读到的参数放在同一张卡。
    val mode = when (status["strat"]) { "1" -> "智能调度"; "0" -> "固定限频"; else -> "未确认" }
    card {
        row(this, "当前配置参数", when {
            demo -> "演示数据，不会写入"
            !active -> "请先连接并启动配套模块"
            s.domainRaw.isEmpty() -> "未读取"
            else -> "已读取"
        }, "刷新", "refresh", enabled = studioReady && !busy && !s.domainPending && s.domainRequest == null) { readDomain(s) }
        row(this, "运行模式", value = mode)
        if (s.domainRaw.isEmpty()) bodyText(this, "读取后可查看${d.text}全部参数。", 13)
        else {
            val shown=s.domainRaw.entries.toList()
            for ((k,v) in if(s.expanded)shown else shown.take(3)) row(this,domainLabel(k),value=domainDisplay(k,v))
            if(shown.size>3)row(this,getString(if(s.expanded)R.string.ai_hide else R.string.ai_show),value=shown.size.toString(),icon="layers"){s.expanded=!s.expanded;render()}
        }
    }
    if (domainPromptValues(d,s.domainRaw).size<s.domainRaw.size) note(getString(R.string.ai_low_baseline))
    aiServiceCard()
    aiScopes(s)
    note(d.hint)
    aiPromptsInline(s)
    if (s.domainMessage.isNotBlank()) note(s.domainMessage)
    if (s.domainAdvice!=null){
        domainPreview(s)
    } else if (s.domainRaw.isEmpty()) {
        button("读取${d.text}", studioReady && !busy && !s.domainPending) { readDomain(s) }
    } else if (s.domainRequest != null) {
        button(if (s.domainPending) "按原请求重试" else "查看待发送数据", !busy) { go("ai_domain_review", "发送前核对") }
    } else {
        button("AI 调节", studioReady && !busy && !s.domainPending && canAdvise(false)) { domainSample(s) }
        if (!canAdvise(false)) note("今日建议额度已用完。")
        else note(aiPrivacy("先在本机采集负载，核对后再发送。建议需要预览并确认才会写入。"))
    }
    domainExtras(s)
}

internal fun MainActivity.domainSample(s: StudioState) {
    if (!studioReady || s !== studio || busy || s.domainPending || s.domainRequest != null || !canAdvise(false)) return
    val d = s.domain
    val raw = s.domainRaw
    if (raw.isEmpty()) return toast("请先读取${d.text}参数。")
    if (SystemClock.elapsedRealtime() - s.domainAt !in 0L until 300000L) return toast("基线已过期，请重新读取。")
    val goal = s.prompt()
    ask("采集当前负载？", "读取整机负载与参数快照；仅在本机核对，发送后先生成预览。", "开始") {
        if (!started || !studioReady || studio !== s || s.domain != d || s.domainPending || s.domainRequest != null) return@ask
        val at = s.domainAt
        var request = ""
        var snap: Pair<String, Map<String, Int>>? = null
        fetch("读取设备负载", {
            check(SystemClock.elapsedRealtime() - at in 0L until 300000L) { "基线已过期，请重新读取。" }
            val fresh = domainSnapshot(d)
            check(fresh.first == s.domainStamp && fresh.second == raw) { "配置已变化，请重新读取。" }
            snap = fresh
            val ctxFields = studioFields(api("ai_domain_context"))
            val device = domainDevice(ctxFields)
            val metrics = studioMetrics(api("ai_snapshot"), "")
            val telemetry = JSONObject()
            for (k in metrics.keys()) if (k in setOf("cpuLoadPct", "gpuLoadPct", "temperatureC", "batteryPct")) {
                val v = metrics.opt(k) as? Number ?: continue
                telemetry.put(k, v)
            }
            val config = JSONObject()
            val permitted=domainPromptValues(d,raw)
            check(permitted.isNotEmpty()) { "当前参数没有可安全调节的项目。" }
            for ((k, v) in permitted) config.put(k, v)
            request = JSONObject().put("requestId", UUID.randomUUID().toString().replace("-", ""))
                .put("preference", s.preference()).put("goal", goal).put("domain", d.key)
                .put("telemetry", telemetry)
                .put("context", JSONObject().put("device", device).put("config", config)).toString()
            ""
        }) {
            if (studio === s && s.domain == d && s.domainRaw == raw && snap?.second == raw) {
                s.domainRequest = request
                s.domainMessage = ""
                go("ai_domain_review", "发送前核对")
            }
        }
    }
}

internal fun MainActivity.domainReview(s: StudioState) {
    val d = s.aiDomain ?: s.domain
    val raw = s.domainRequest ?: return note("请返回重新采样。")
    val payload = JSONObject(raw)
    val values = payload.getJSONObject("telemetry")
    val goal = payload.optString("goal", "")
    section(d.text, "发送前核对")
    card {
        if (goal.isNotBlank()) row(this, "调节目标", goal)
        for ((k, info) in studioMetrics) if (values.has(k)) row(this, info.first, value = values.get(k).toString() + info.second)
        row(this, "完整请求", "不包含安装随机标识", icon = "log") { showText("发送数据", payload.toString(2)) }
    }
    note(aiPrivacy("发送至 AI 服务：${d.text}的可调参数、设备与负载快照。另附安装随机标识计额。建议不会自动写入。"))
    if (s.domainMessage.isNotBlank()) note(s.domainMessage)
    if (!canAdvise(s.domainPending)) note("今日额度已用完，北京时间 00:00 重置。")
    button(if (s.domainPending) "按原请求重试" else "发送并生成建议", studioReady && canAdvise(s.domainPending)) {
        if (!canAdvise(s.domainPending)) { render(); return@button }
        val at = s.domainAt
        val stamp = s.domainStamp
        val before = s.domainRaw
        fetch("核对参数与采样", {
            check(SystemClock.elapsedRealtime() - at in 0L until 300000L) { "基线已过期，请重新读取。" }
            val fresh = domainSnapshot(d)
            check(fresh.first == stamp && fresh.second == before) { "配置已变化，请重新读取。" }
            ""
        }) {
            if (studio !== s || s.domainRequest != raw || s.domain != d || !started || route != "ai_domain_review" || !canAdvise(s.domainPending)) return@fetch
            s.domainPending = true
            guestTune(payload) { r ->
                if (studio !== s || s.domainRequest != raw || s.domain != d) return@guestTune
                if (!r.optBoolean("ok")) {
                    val code = r.optString("error")
                    s.domainPending = canRetryGuest(code)
                    s.domainMessage = guestError(code) + if (s.domainPending) " 重试沿用原请求。" else ""
                    if (s.domainPending) render() else { s.domainRequest = null; back() }
                } else {
                    val advice = runCatching { parseDomainAdvice(r.getJSONObject("recommendation"), d, before) }.getOrNull()
                    s.domainRequest = null
                    s.domainPending = false
                    if (advice == null) {
                        s.domainMessage = "建议格式或参数范围不匹配，没有写入。"
                        back()
                    } else {
                        s.domainAdvice = advice
                        s.domainMessage = ""
                        back()
                    }
                }
            }
        }
    }
    button("放弃本次请求", !busy, true) { s.domainRequest = null; s.domainPending = false; s.domainMessage = ""; back() }
}

internal fun parseDomainAdvice(r: JSONObject, domain: TuneDomain, current: Map<String, Int>): DomainAdvice? {
    if (r.optString("domain") != domain.key) return null
    val summary = r.optString("summary")
    if (summary.isBlank() || summary.length > 640) return null
    val obj = r.optJSONObject("changes") ?: return null
    val allowed = domainRanges(domain)
    val changes = linkedMapOf<String, Int>()
    for (key in obj.keys()) {
        val range = allowed[key] ?: return null
        val value = obj.opt(key)
        val n = value as? Int ?: return null
        if (n !in range || !domainValueOk(key, n)) return null
        val old = current[key]?.takeIf { domainValueOk(key,it) } ?: return null
        if (n == old) continue
        if (key == "FSM_BATTERY_BIAS" && kotlin.math.abs(n - old) > 500) return null
        changes[key] = n
    }
    if (changes.isEmpty()) return null
    if (domain == TuneDomain.SMART) {
        val tin = changes["FSM_TEMP_IN"] ?: current["FSM_TEMP_IN"]
        val tout = changes["FSM_TEMP_OUT"] ?: current["FSM_TEMP_OUT"]
        if (tin != null && tout != null && tout >= tin) return null
    }
    if (domain == TuneDomain.LIMIT) {
        val bm = changes["BIG_MIN"] ?: current["BIG_MIN"] ?: 0
        val bo = changes["BIG_OFFLINE"] ?: current["BIG_OFFLINE"] ?: 0
        if (bm == 1 && bo == 1) return null
    }
    return DomainAdvice(summary, changes)
}

internal fun MainActivity.domainPreview(s: StudioState) {
    val d = s.aiDomain ?: s.domain
    val advice = s.domainAdvice ?: return note("预览无效，请返回重新采样。")
    val before = s.domainRaw
    section(getString(R.string.ai_preview),d.text)
    card {
        bodyText(this, advice.summary)
        for ((k, next) in advice.changes) {
            val old = before[k] ?: continue
            row(this, domainLabel(k), domainDisplay(k, old) + " → " + domainDisplay(k, next))
        }
    }
    note("将写入 ${d.text}；实际生效仍受守护调度、温控和系统策略约束。")
    if(!active) note(getString(R.string.ai_owner_needed))
    button(getString(R.string.ai_apply), studioReady && active) {
        ask("提交 ${advice.changes.size} 项更改？", "将写入 ${d.text}。参数在提交前发生变化会拒绝写入。", "应用") {
            if (!started || !studioReady || route !in setOf("ai_domain_preview","ai") || studio !== s || s.domain != d || s.domainAdvice !== advice) return@ask
            val stamp = s.domainStamp
            val old = s.domainRaw
            val at = s.domainAt
            var updated:Fields?=null
            var receipt:DomainUndo?=null
            s.domainAdvice = null
            s.domainRequest = null
            s.domainMessage = "已发起提交，结果未确认前请重新读取。"
            fetch("写入并核对", {
                check(SystemClock.elapsedRealtime() - at in 0L until 300000L) { "快照已过期，请重新读取。" }
                val fresh = domainSnapshot(d)
                check(fresh.first == stamp && fresh.second == old) { "参数已变化，请重新读取。" }
                api("ai_mode") // Recheck even when paired with an older module.
                val words = mutableListOf("ai_domain_apply", d.key, stamp)
                for ((k, v) in advice.changes) words.add("$k=${old.getValue(k)}:$v")
                val reply = api(*words.toTypedArray())
                check(reply.lineSequence().any { it.trim() == "OK ${advice.changes.size}" }) { "保存结果未确认，请刷新核对。" }
                val after = domainSnapshot(d)
                for ((k, v) in advice.changes) check(after.second[k] == v) { "保存值未确认：$k" }
                if(d!=TuneDomain.APP) updated=fields(api("conf_get"))
                if(after.second==old+advice.changes)receipt=DomainUndo(d,after.first,after.second,old.filterKeys{it in advice.changes},SystemClock.elapsedRealtime())
                ""
            }) {
                updated?.let{conf=it};s.lastDomain=receipt;undo=null
                policyData.category = null
                s.domainStamp = ""; s.domainRaw = emptyMap(); s.domainAt = 0; s.domainEntry = null
                s.domainMessage = "${d.text}已应用 ${advice.changes.size} 项，回读一致。"
                if(route=="ai")render() else back()
            }
        }
    }
    button("放弃建议", !busy, true) { s.domainAdvice = null; if(route=="ai")render() else back() }
}
