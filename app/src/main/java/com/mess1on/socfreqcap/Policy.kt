// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import android.widget.LinearLayout
import java.util.WeakHashMap

internal fun MainActivity.drawPolicy() {
    if (restrictedCpu && route == "cfg_learn") {
        note(getString(R.string.ia_not_supported))
        return
    }
    when (history.last().name) {
        "cfg_freq" -> segments("cfg_freq" to R.string.ia_freq, "cfg_limits" to R.string.ia_limits,
            selected = if (route == "cfg_fixed_scene") "cfg_limits" else route)
        "smart_settings" -> if (!restrictedCpu) {
            segments("cfg_learn" to R.string.ia_learn, "cfg_temp" to R.string.ia_temp)
        }
    }
    when (route) {
        "smart", "cfg_state" -> sceneEditor(true)
        "cfg_fixed_scene" -> sceneEditor(false)
        "cfg_learn" -> learnPage()
        "cfg_temp" -> tempPage()
        "global" -> globalPage()
        "cfg_freq" -> frequencyPage()
        "cfg_limits" -> limitsPage()
        "limiter" -> limiterPage()
        "tuning" -> kernelPage()
        "threads" -> threadPage()
        "thread_rules", "rule_edit", "rule_apps" -> threadRulesPage()
        "cfg_threads" -> threadTuning()
        "fas" -> fasPage()
        "cfg_fas" -> fasTuning()
        "categories", "cfg_category" -> categoryPage()
        else -> note("此设置不可用")
    }
}

// Activity 重画时只保留纯数据；切换模块、断连时不复用旧草稿。
internal class PolicyState(val root: String?, val connected: Boolean, val cpuMode: CpuMode) {
    val drafts = mutableMapOf<String, MutableMap<String, String>>()
    var preset: Fields? = null
    var customCaps: Fields? = null
    var manualCaps = false
    var category: Fields? = null
    var categoryBasis = ""
    var ruleBook: RuleBook? = null
    var ruleQuery = ""
    var ruleShown = 32
    var games: Fields? = null
    var gameLabels: Fields = emptyMap()
    var gameQuery = ""
    var count = 32
    var kernel = ""
    var groupRanges: Fields = emptyMap()
    var kernelPreset = 0
    fun hint(page: String) = if (drafts[page].isNullOrEmpty()) "" else "待保存"
    fun clearCategories() {
        category = null
        drafts.keys.filter { it.startsWith("cat:") }.forEach { drafts.remove(it) }
    }
}
private val policies = WeakHashMap<MainActivity, PolicyState>()
internal val MainActivity.policyData: PolicyState get() {
    val s = policies[this]
    val mode = status.cpuMode()
    if (s != null && s.root == rootDir && s.connected == ready && s.cpuMode == mode) return s
    return PolicyState(rootDir, ready, mode).also { policies[this] = it }
}
internal val MainActivity.restrictedCpu get() = !demo && status.restrictedCpu()
internal val MainActivity.downOnlyCpu get() = !demo && status.downOnlyCpu()
internal val MainActivity.capOnly get() = !demo && (restrictedCpu || status["cap_only"] == "1")
internal val MainActivity.frequencyTitle get() = getString(if (status.systemCpu()) R.string.ia_freq_gpu else R.string.ia_freq_all)
internal val MainActivity.pWritable get() = ready && !demo && !busy
internal val MainActivity.pCap get() = conf["STRATEGY"] == "cap" && status["strat"] != "1"
internal val MainActivity.fixedToolsEditable get() = pCap && (!capOnly || status["strat"] == "0") && status.running()
internal val MainActivity.pSmart get() = conf["STRATEGY"] == "smart"

internal fun MainActivity.modeHint(smart: Boolean = false) {
    when {
        !ready || demo -> note("只读预览 · 未连接可写模块")
        smart && !pSmart -> note(getString(R.string.ia_smart_only))
        !smart && !pCap -> note(if (conf["STRATEGY"] == "cap") "等待守护载入固定限频，请刷新状态" else "只读 · 切回固定限频后可调整，设置已保留")
        !active -> note(getString(R.string.ctrl_inactive))
        status["cpu_control"] == "pending" || status["handoff_pending"] == "1" -> note(getString(R.string.ctrl_settling))
        !smart && status["state"] in setOf("game", "full") -> note(getString(R.string.ctrl_suspended))
    }
}

internal fun MainActivity.policyModeSwitch() {
    val selected = conf["STRATEGY"]
    val ids = listOf("cap", "smart")
    val at = ids.indexOf(selected)
    val from = epoch
    val labels = listOf(getString(R.string.ia_fixed_short), getString(R.string.ia_smart_short))
    section(getString(R.string.ia_mode), if (pWritable && at >= 0) "" else getString(R.string.ia_read_only))
    if (at < 0) {
        card { row(this, getString(R.string.ia_mode_hint), value = "—", enabled = false) }
        return
    }
    segmentControl(labels, at, pWritable) { index ->
        if (index !in ids.indices || at == index || !pWritable || epoch != from || route != "features") return@segmentControl
        val id = ids[index]
        val detail = when {
            downOnlyCpu -> R.string.ia_switch_down
            restrictedCpu -> R.string.ia_switch_gpu
            capOnly -> R.string.ia_switch_caps
            id == "smart" -> R.string.ia_switch_smart
            else -> R.string.ia_switch_cap
        }
        ask(getString(R.string.ia_switch_to, labels[index]), getString(detail), getString(R.string.ia_switch)) {
            if (epoch == from && route == "features" && pWritable && conf["STRATEGY"] == selected)
                save(mapOf("STRATEGY" to id)) { policyData.clearCategories() }
        }
    }
}

// 每页一个提交范围。仅保留变更的键，未修改的项始终跟随最新快照。
internal class PolicyForm(
    private val a: MainActivity,
    private val allowed: Boolean,
    private val id: String = a.route,
    private val source: Fields = a.conf
) {
    private val page = a.route
    private val argument = a.args
    private val store = a.policyData
    private val draft = store.drafts.getOrPut(id) { mutableMapOf() }
    val pending get() = draft.isNotEmpty()
    // 可编辑的是偏好草稿；游戏、满血或临时交权不等于停止或不支持。
    val canEdit get() = allowed && a.pWritable && a.status.running() &&
        a.route == page && a.args == argument && a.policyData === store
    val patch: Fields get() = draft.toMap()
    fun value(k: String, fallback: String = "") = draft[k] ?: source[k].orEmpty().ifEmpty { fallback }
    fun n(k: String, default: Int = 0) = value(k).toIntOrNull() ?: default
    fun on(k: String, default: Int = 0) = n(k, default) == 1
    fun put(k: String, v: String, default: String = "") {
        if (!canEdit || k !in source) return
        if (v == source[k].orEmpty().ifEmpty { default }) draft.remove(k) else draft[k] = v
    }
    fun stage(k: String, v: Int, default: Int) {
        put(k, v.toString(), default.toString())
        a.render()
    }
    fun stageStrength(values: Fields, supported: Set<String>) {
        if (!canEdit || !a.pCap || a.restrictedCpu || "PERF_STRENGTH" !in source) return
        draft.keys.retainAll(coreLabels.keys)
        values.forEach { (key, value) -> if (key in supported) put(key, value) }
        val level = values.getValue("PERF_STRENGTH")
        // A caps-only request would reset the linkage, even at the same strength.
        if (pending || level != source["PERF_STRENGTH"]) draft["PERF_STRENGTH"] = level
    }
    fun reset() { draft.clear() }
    fun flag(box: LinearLayout, k: String, title: String, hint: String = "", default: Int = 0, enabled: Boolean = true) {
        a.toggle(box, title, hint, on(k, default), canEdit && enabled && k in source) {
            stage(k, if (it) 1 else 0, default)
        }
    }
    fun bar(box: LinearLayout, k: String, title: String, range: IntRange, default: Int,
            unit: String = "", hint: String = "", enabled: Boolean = true) {
        a.slider(box, title, hint, n(k, default).coerceIn(range), range, unit = unit,
            enabled = canEdit && enabled && k in source) { v -> if (v in range) stage(k, v, default) }
    }
    fun pick(box: LinearLayout, k: String, title: String, options: List<String>, default: Int = 0, hint: String = "") {
        val i = n(k, default)
        if (i in options.indices && a.emitCoui(com.mess1on.socfreqcap.coui.Entry(
                title, hint, enabled = canEdit && k in source, options = options, index = i,
                pick = { if (canEdit && it in options.indices && k in source) stage(k, it, default) },
            ))) return
        a.row(box, title, hint, options.getOrNull(i) ?: "未知", enabled = canEdit && k in source) {
            a.choose(title, options, i) { if (it in options.indices) stage(k, it, default) }
        }
    }
    fun number(box: LinearLayout, k: String, title: String, max: Int, unit: String) {
        val v = n(k, -1)
        a.row(box, title, value = if (v == -1) "跟随预设" else "$v $unit", enabled = canEdit && k in source) {
            a.input(title, "0–$max $unit，-1 跟随预设", v.toString()) {
                val next = it.trim().toIntOrNull()
                if (next == null || next !in -1..max) a.toast("请填写 -1 至 $max 的整数") else stage(k, next, -1)
            }
        }
    }
    fun finish(error: String? = null, confirm: String = "", batch: Fields = patch,
               custom: (() -> Unit)? = null, after: (() -> Unit)? = null) {
        if (!pending) return
        if (error != null) a.note(error)
        val waiting = page.isControlPage() && a.status.controlHandoff()
        if (waiting) a.note(a.getString(R.string.ctrl_retry))
        a.button("保存更改", !waiting && canEdit && error == null && batch.isNotEmpty()) {
            fun submit() {
                if (!canEdit || error != null || !pending) return
                if (custom != null) custom() else a.save(batch) { reset(); after?.invoke() }
            }
            if (confirm.isEmpty()) submit() else a.ask("保存更改？", confirm, "保存") { submit() }
        }
        a.button("撤销更改", !a.busy, true) {
            reset()
            if (page == "cfg_freq") { store.manualCaps = false; store.customCaps = null }
            a.render()
        }
    }
}
