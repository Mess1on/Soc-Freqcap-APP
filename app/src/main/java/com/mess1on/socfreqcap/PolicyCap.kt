// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

internal fun MainActivity.presetSummary(values: Fields = conf): String {
    val preset = policyData.preset ?: return getString(R.string.ia_load_preset)
    val keys = frequencyCatalog.get(status).map { it.domain.configKey }.filter { it in values }.toSet()
    if (keys.isEmpty()) return "—"
    return getString(when (presetSelection(preset, values, keys)) {
        0 -> R.string.ia_saver
        1 -> R.string.ia_balanced
        else -> R.string.ia_custom
    })
}

/** The preset and the domain controls intentionally share the cfg_freq draft and save action. */
internal fun MainActivity.strengthCard(f: PolicyForm, supported: Set<String>) {
    val preset = policyData.preset
    val strength = if (f.pending && "PERF_STRENGTH" !in f.patch) 0 else f.n("PERF_STRENGTH")
    val enabled = pCap && f.canEdit && supported.isNotEmpty()
    section("性能强度", if (pCap) presetSummary(conf + f.patch) else getString(R.string.ia_fixed_only))
    card {
        if (preset == null) {
            row(this, "读取芯片预设", "载入后可联动调节各簇", icon = "refresh", enabled = pWritable) { loadPolicyPreset() }
            return@card
        }
        val generic = preset["none"] == "1"
        val opts = if (generic) listOf("通用省电") else listOf("省电", "均衡")
        row(this, "应用预设", if (generic) "当前芯片使用通用省电档" else "选择省电或均衡", icon = "leaf", enabled = enabled && !f.pending) {
            choose("应用预设", opts, presetSelection(preset, conf, supported)) { i ->
                ask("应用${opts[i]}预设？", "本次更改会覆盖手动强度和上限。", "应用") {
                    if (!pCap || !f.canEdit || f.pending || policyData.preset !== preset) return@ask
                    if (generic) save(genericSaver + mapOf("STRATEGY" to "cap", "PERF_STRENGTH" to "30")) { policyData.clearCategories() }
                    else mutate("应用预设", "preset_apply", if (i == 0) "sav" else "bal") { policyData.clearCategories() }
                }
            }
        }
        slider(this, "整体强度", if (strength == 0) "当前为手动，拖动后开始联动" else "30 省电 · 60 均衡 · 100 峰值",
            if (strength in 30..100) strength else 60, 30..100, unit = "%", enabled = enabled && "PERF_STRENGTH" in conf) { v ->
            if (pCap && f.canEdit) runCatching { strengthLimits(v, preset, conf, status) }.fold(onSuccess = { values ->
                f.stageStrength(values, supported)
                render()
            }, onFailure = { toast(it.message ?: "预设不可用") })
        }
    }
}

internal fun MainActivity.limitsPage() {
    modeHint()
    val f=PolicyForm(this,pCap)
    section("场景")
    card {
        toggle(this,"熄屏保持封顶","关闭后交还系统",f.value("SCREEN_POLICY","cap")!="uncap",f.canEdit && "SCREEN_POLICY" in conf){
            f.put("SCREEN_POLICY",if(it)"cap" else "uncap","cap");render()
        }
        if(restrictedCpu)row(this,"游戏与满血应用",if(status.r4Fas())"撤回日常上限，参与游戏的 FAS 调频以读回为准" else if(downOnlyCpu)"仅撤回模块持有的 CPU / GPU 上限" else "撤回日常 GPU 上限，交还系统调度",icon="game")
        else row(this,"名单游戏","默认撤回日常限频，保留温控",icon="game")
    }
    section("核心控制")
    val boost = !capOnly || status.offersControl("r4_boost")
    val offline = !capOnly || status.offersControl("r4_offline")
    val minimum = !capOnly || status.offersControl("r4_min")
    card {
        fun control(key: String, title: String, detail: String, supported: Boolean, other: String? = null, state: String? = null) {
            if (!supported) {
                row(this, title, detail, value = "系统管理")
                return
            }
            val readback = state?.takeIf { capOnly }?.let { "\n当前回读 · ${status[it].orEmpty().ifBlank { "—" }}" }.orEmpty()
            val conflict = key == "BIG_OFFLINE" && !f.on(key) && f.on("KT_CPUSET") && f.n("KERNEL_TUNE") == 3
            val hint = if (conflict) getString(R.string.group_offline) else detail + readback
            toggle(this, title, hint, f.on(key), !conflict && f.canEdit && fixedToolsEditable && key in conf) { on ->
                if (on && other != null) f.put(other, "0", "0")
                f.stage(key, if (on) 1 else 0, 0)
            }
        }
        control("GPU_BOOST_OFF", "禁止 GPU Boost", "抑制低负载抬频，游戏、满血和熄屏时交还系统。", boost)
        if (active && boost && status.containsKey("gbo")) row(this, "Boost 读回", status["gbo_detail"].orEmpty(), status["gbo"].orEmpty())
        control("BIG_OFFLINE", "超大核离线", "日常关闭超大核，游戏或满血时恢复在线。", offline, "BIG_MIN".takeIf { minimum }, "r4_offline_state")
        control("BIG_MIN", "超大核最低频", "保持核心在线，将超大核上限限制到最低可用频点。", minimum, "BIG_OFFLINE".takeIf { offline }, "r4_min_state")
        if (capOnly && !boost && !offline && !minimum) body(this, "当前守护不接管 Boost、核心在线状态或最低频率。旧配置不会生效。")
        else row(this, "CPU 下限", value = "系统管理")
    }
    f.finish()
}

internal fun MainActivity.kernelPage() {
    val supported = !capOnly || status.offersControl("r4_kernel")
    if (supported) modeHint()
    val data = policyData
    val f = PolicyForm(this, fixedToolsEditable && supported)
    val labels = listOf(R.string.ia_kernel_balanced, R.string.ia_kernel_saver, R.string.ia_kernel_custom).map { getString(it) }
    val mode = f.n("KERNEL_TUNE").takeIf { it in 1..3 } ?: 0
    val selected = if (mode > 0) mode else data.kernelPreset.takeIf { it in 1..3 } ?: 1
    val editable = f.canEdit && "KERNEL_TUNE" in conf
    val live = kernelReadings(data.kernel)
    section(getString(R.string.ia_kernel_title))
    card {
        body(this, when {
            !supported -> "本机调速器由系统管理。守护只读取升降频间隔和 hispeed_load，不写入内核。"
            capOnly -> "可调整升降频间隔和 hispeed_load，不切换调速器。"
            else -> "按机型调整升降频节奏。自定义可设置 hispeed_load 和 cpuset，关闭后还原。"
        })
        toggle(this, getString(R.string.ia_kernel_title), when {
            !supported && mode > 0 -> "未接管 · 已保存${labels[mode - 1]}档"
            !supported -> "未接管 · 仅读取"
            capOnly -> (if (f.pending) "待保存 · " else "") + when (status["kt_active"]) {
                "1" -> "调优中"
                "0" -> "未生效"
                else -> "当前回读 · ${status["kt_active"].orEmpty().ifBlank { "—" }}"
            }
            mode == 0 -> "已关闭"
            f.pending -> "待保存"
            status["kt_active"] == "1" -> "调优中"
            else -> "已配置 · ${labels[mode - 1]}"
        }, supported && mode > 0, editable) { on ->
            data.kernelPreset = selected
            f.stage("KERNEL_TUNE", if (on) selected else 0, 0)
        }
        segmentControl(labels, selected - 1, editable && mode > 0, this) { index ->
            if (index in labels.indices) {
                if (index != 2 && f.on("KT_CPUSET") && (!capOnly || status.offersControl("r4_cpuset"))) {
                    f.put("KT_CPUSET", "0", "0")
                }
                f.stage("KERNEL_TUNE", index + 1, 0)
            }
        }
    }
    val canGroup = supported && (!capOnly || status.offersControl("r4_cpuset")) && "KT_CPUSET" in conf
    val offline = f.on("BIG_OFFLINE")
    val requested = f.on("KT_CPUSET")
    val effect = status.groupEffect(mode, requested, offline)
    card {
        val hint = when {
            !canGroup -> R.string.group_unsupported
            offline -> R.string.group_offline
            "KT_CPUSET" in f.patch || (requested && "KERNEL_TUNE" in f.patch) -> R.string.group_draft
            else -> when (effect) {
                GroupEffect.DISABLED -> R.string.group_enable
                GroupEffect.CUSTOM_REQUIRED -> R.string.group_custom
                GroupEffect.OFFLINE -> R.string.group_offline
                GroupEffect.SUSPENDED -> R.string.group_pause
                GroupEffect.BLOCKED -> R.string.group_blocked
                GroupEffect.APPLIED -> R.string.group_active
                GroupEffect.WAITING -> R.string.group_wait
            }
        }
        toggle(this, "自适配 cpuset", getString(hint), requested && mode == 3,
            editable && canGroup && (!offline || (requested && mode == 3))) { on ->
            groupChange(on).forEach { (key,value) -> f.put(key,value,"0") }
            render()
        }
    }
    f.finish(if (effect == GroupEffect.OFFLINE) getString(R.string.group_offline) else null)
    if (data.groupRanges.isNotEmpty()) {
        section(getString(R.string.group_live))
        card {
            for (name in groupNames) data.groupRanges[name]?.let { policyReading(this, name, it) }
        }
    }
    if (mode == 3) {
        section("自定义", if (!supported) "已保存 · 只读" else "−1 跟随预设")
        card {
            if ("KT_HISPEED" in conf) f.number(this, "KT_HISPEED", "hispeed_load", 100, "%")
            for (rank in 0..3) {
                if ("KT_UP$rank" in conf) f.number(this, "KT_UP$rank", "簇 $rank 升频", 20000, "µs")
                if ("KT_DN$rank" in conf) f.number(this, "KT_DN$rank", "簇 $rank 降频", 20000, "µs")
            }
        }
    }
    section("预设说明", if (!supported) "仅供参考" else "")
    card {
        row(this, labels[0], "WALT 与 sugov_ext 的升频间隔为 500 µs，保留原降频间隔。")
        row(this, labels[1], "WALT 最低频簇为 750 µs，其余簇为 1000 µs；sugov_ext 为 1000 µs。")
    }
    section("本机读回", "升频 / 降频（µs）")
    card {
        for (item in live) {
            val load = if (item.load == "—") "" else " · hispeed_load ${item.load}%"
            policyReading(this, item.policy, "${item.up} / ${item.down}", item.governor + load)
        }
        row(this, if (live.isEmpty()) "读取本机参数" else "刷新本机参数", icon = "refresh", enabled = ready && !busy) { loadPolicyKernel() }
        if (data.kernel.isNotEmpty()) row(this, "查看原始读回", icon = "info") { showText("内核能力", data.kernel) }
    }
}

private val threadDefaults = mapOf("THREAD_MAINT" to 0, "THREAD_IO" to 0, "THREAD_RENDER" to 0,
    "THREAD_WORK" to 0, "THREAD_SCAN_SEC" to 8, "THREAD_DELAY_SEC" to 0)

private val MainActivity.threadSupported get() = !capOnly || status.offersControl("r4_threads")
private val MainActivity.threadAdvanced get() = threadSupported && status["ta_tune_api"] == "1" && threadDefaults.keys.all { it in conf }

internal fun MainActivity.threadPage() {
    if (threadSupported) modeHint()
    val f = PolicyForm(this, fixedToolsEditable && threadSupported)
    val game = status["ta_scene"] == "game" || status["state"] == "game"
    val scene = if (game) "游戏场景" else "日常场景"
    val advanced = getString(R.string.ia_advanced)
    val summary = when {
        !threadSupported -> "当前守护未开放线程分配。"
        capOnly -> listOfNotNull(status["ta_state"], status["ta_why"]).filterNot { it.isBlank() || it == "-" }
            .joinToString(" · ").ifBlank { "等待守护上报分配状态。" }
        status.inFas() -> "FAS 接管时暂停本游戏的线程分配，原设置保留。"
        !pCap -> "智能调度下暂停线程分配。"
        !f.on(if (game) "THREAD_ALLOC_GAME" else "THREAD_ALLOC") -> "${scene}未开启，线程由系统调度。"
        !status["ta_state"].isNullOrBlank() -> listOfNotNull(status["ta_state"], status["ta_why"]?.takeUnless { it.isBlank() || it == "-" }).joinToString(" · ")
        else -> "等待守护上报分配状态。"
    }
    card {
        policyReading(this, getString(R.string.ia_threads), scene, icon = if (coui) "threads" else "cpu")
        f.flag(this, "THREAD_ALLOC", "日常应用", "轻载维护和读写避开峰值核心，不动主线程与渲染。")
        f.flag(this, "THREAD_ALLOC_GAME", "游戏应用", "仅限游戏名单。按负载分配图形提交和轻量工作线程，FAS 接管时暂停。")
        line(this)
        body(this, summary)
    }
    f.finish()
    val tag = when {
        !threadAdvanced || !fixedToolsEditable -> "只读"
        policyData.hint("thread-tuning").isNotEmpty() -> "待保存"
        threadDefaults.all { (k, v) -> f.n(k, v) == v } -> "推荐"
        else -> "自定义"
    }
    card { row(this, advanced, value = tag, link = true) { go("cfg_threads", advanced) } }
    section("分配原则")
    card {
        row(this, "按任务选择算力", "轻任务尽量不占峰值核心。按在线核心和实际负载分配，不固定绑定单核。")
        row(this, "负载上升时让回系统", "切换应用、熄屏或前台不确定时撤回。保留系统已有的更窄范围，不修改线程优先级。")
    }
}

internal fun MainActivity.threadTuning() {
    val supported = threadAdvanced
    val f = PolicyForm(this, fixedToolsEditable && supported, "thread-tuning")
    section("线程高级调节", if (supported && fixedToolsEditable) "" else "只读")
    if (!supported) note("守护未提供线程高级调节接口。下方显示保存值，缺失项显示推荐值。") else modeHint()
    card {
        f.bar(this, "THREAD_SCAN_SEC", "新线程扫描间隔", 2..30, 8, " 秒", "缩短发现更快，也增加扫描开销")
        f.bar(this, "THREAD_DELAY_SEC", "前台分配延迟", 0..10, 0, " 秒", "只影响首次分配，不延迟撤回")
    }
    card {
        f.pick(this, "THREAD_MAINT", "日常维护线程", listOf("自动", "非峰值区", "系统"))
        f.pick(this, "THREAD_IO", "日常读写线程", listOf("自动", "低算力区", "系统"))
        f.pick(this, "THREAD_RENDER", "游戏图形提交", listOf("自动", "峰值区", "系统"))
        f.pick(this, "THREAD_WORK", "游戏轻量作业", listOf("自动", "中间区", "系统"))
    }
    note("系统表示不干预此类线程。自动模式按本机拓扑和负载选择可用核心。")
    if (supported) button("恢复推荐值", f.canEdit, true) {
        threadDefaults.forEach { (key, value) -> f.put(key, value.toString()) }
        render()
    }
    f.finish(confirm = "高级调节只改变线程角色和扫描节奏，不开启日常或游戏分配。",
        batch = threadDefaults.mapValues { (key, value) -> f.value(key, value.toString()) })
}
