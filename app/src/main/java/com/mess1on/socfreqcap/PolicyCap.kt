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
    sceneEditor(false)
    section("场景保护")
    card {
        if(restrictedCpu)row(this,"游戏与满血应用",if(status.r4Fas())"撤回日常上限，FAS 参与游戏时由其接管" else if(downOnlyCpu)"仅撤回模块持有的 CPU / GPU 上限" else "撤回日常 GPU 上限，交还系统调度",icon="game")
        else row(this,"名单游戏","默认撤回日常限频，保留温控",value = "游戏名单",icon="game",link=true) { go("fas", getString(R.string.ia_fas)) }
    }
    f.finish()
}

internal val coreLabels = mapOf(
    "GPU_BOOST_OFF" to R.string.core_boost_off,
    "BIG_OFFLINE" to R.string.core_offline,
    "BIG_MIN" to R.string.core_min,
    "KT_CPUSET" to R.string.core_cpuset,
)

internal val MainActivity.boostEditable get()=fixedToolsEditable ||
    (pSmart && status["strat"]=="1" && status.offersControl("r4_boost") && status["r4_boost_scene"]=="1" &&
        status["gbo_src"] in setOf("kgsl","ged","devfreq"))

private fun MainActivity.boostSummary(): String {
    val src=when(status["gbo_src"]){"kgsl"->"KGSL";"devfreq"->"devfreq";"ged"->"GED";else->null}
    val hint=getString(R.string.boost_scope)
    if(src==null || conf["GPU_BOOST_OFF"]!="1") return hint
    val detail=when(status["gbo"]){
        "active"->if(status["gbo_detail"]=="held") R.string.boost_held else R.string.boost_low
        "checking"->R.string.boost_checking
        "transient"->R.string.boost_transient
        "yielded"->R.string.boost_yielded
        "blocked"->R.string.boost_conflict
        else->R.string.boost_idle
    }
    return "$src · ${getString(detail)}\n$hint"
}
internal fun MainActivity.coreControls(f: PolicyForm) {
    section(getString(R.string.core_title), when {pCap->"";boostEditable->getString(R.string.boost_smart);else->getString(R.string.ia_fixed_only)})
    val boost = !capOnly || status.offersControl("r4_boost")
    val offline = !capOnly || status.offersControl("r4_offline")
    val minimum = !capOnly || status.offersControl("r4_min")
    card {
        fun control(key: String, detail: String, supported: Boolean, other: String? = null) {
            val title = getString(coreLabels.getValue(key))
            if (!supported) {
                row(this, title, detail, value = "系统管理")
                return
            }
            val switching = key == "BIG_OFFLINE" && conf[key] != "1" && conf.usesTuningCpuset()
            val canSwitch = !switching || !capOnly ||
                (status.offersControl("r4_kernel") && status.offersControl("r4_cpuset"))
            val hint = when {
                !canSwitch -> getString(R.string.core_group_unavailable)
                switching -> getString(R.string.core_group_switch)
                else -> detail
            }
            toggle(this, title, hint, f.on(key), canSwitch && f.canEdit && (if(key=="GPU_BOOST_OFF") boostEditable else fixedToolsEditable) && key in conf) { on ->
                if (on && other != null) f.put(other, "0", "0")
                f.stage(key, if (on) 1 else 0, 0)
            }
        }
        control("GPU_BOOST_OFF", boostSummary(), boost)
        control("BIG_OFFLINE", "日常关闭超大核，游戏或满血时恢复在线。", offline, "BIG_MIN".takeIf { minimum })
        control("BIG_MIN", "保持核心在线，将超大核上限限制到最低可用频点。", minimum, "BIG_OFFLINE".takeIf { offline })
        if (capOnly && !boost && !offline && !minimum) body(this, "当前守护不接管 Boost、核心在线状态或最低频率。旧配置不会生效。")
        else row(this, "CPU 下限", value = "系统管理")
    }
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
    section(getString(R.string.ia_kernel_title))
    card {
        body(this, when {
            !supported -> "本机调速器由系统管理。守护只读取升降频间隔和 hispeed_load，不写入内核。"
            capOnly -> "可调整升降频间隔和 hispeed_load，不切换调速器。"
            else -> getString(R.string.kt_help)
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
                if(index!=2 && f.on("KT_CPUSET") && !status.presetCpuset()) {
                    toast(getString(R.string.group_custom)); return@segmentControl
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
            mode == 0 -> R.string.kt_disabled
            mode != 3 && !status.presetCpuset() -> R.string.group_custom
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
        toggle(this, "自适配 cpuset", getString(hint), requested,
            editable && canGroup && (requested || (mode > 0 && !offline && (mode == 3 || status.presetCpuset())))) { on ->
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
    if (mode == 3) kernelEditor(f,data.kernel)
    section("预设说明", if (!supported) "仅供参考" else "")
    card {
        row(this, labels[0], "WALT 与 sugov_ext 的升频间隔为 500 µs，保留原降频间隔。")
        row(this, labels[1], getString(R.string.kt_saver))
    }
}

internal val Fields.threadBinding get() = this["ta_bind_api"] == "1"
internal val Fields.threadDefaults get() = if (threadBinding) mapOf("THREAD_SCAN_SEC" to 8, "THREAD_DELAY_SEC" to 0) else threadPlans.first()

internal val MainActivity.threadSupported get() = !capOnly || status.offersControl("r4_threads")
internal val MainActivity.threadAdvanced get() = threadSupported && status["ta_tune_api"] == "1" && status.threadDefaults.keys.all { it in conf }

internal fun MainActivity.threadPage() {
    val data = policyData
    val from = epoch
    val switches = listOf("THREAD_ALLOC", "THREAD_ALLOC_GAME").filter { it in conf }
    if (switches.isEmpty()) return note(getString(R.string.tr_unavailable))
    card {
        for (key in switches) {
            val game = key == "THREAD_ALLOC_GAME"
            val checked = conf[key] == "1"
            val enabled = pWritable && fixedToolsEditable && threadSupported &&
                status.threadSwitchChange(conf, key, !checked) != null
            toggle(this, getString(if (game) R.string.tr_game else R.string.tr_daily),
                getString(when {
                    game && status["fas_exclusive"] == "1" -> R.string.fas_thread_yield
                    game && status.r4Fas() -> R.string.fas_priority
                    status.threadBinding -> if (game) R.string.bind_game else R.string.bind_daily
                    game -> R.string.tm_game_hint
                    else -> R.string.tm_daily_hint
                }), checked,
                enabled, icon = if (game) "game" else "app") { on ->
                if (from != epoch || route != "threads" || !pWritable || data !== policyData) return@toggle
                val patch = status.threadSwitchChange(conf, key, on) ?: return@toggle render()
                val oldGrant = status.ruleGrant(conf, draft = true)
                save(patch) {
                    // 仅同步本次确认的开关；外部改动或重启仍需重新载入，不能给旧草稿续权。
                    val book = data.ruleBook
                    val fresh = status.ruleGrant(conf, draft = true)
                    if (book != null && book.grant == oldGrant && oldGrant != null && fresh != null &&
                        fresh == (if (game) oldGrant.copy(game = patch.getValue(key)) else oldGrant.copy(daily = patch.getValue(key)))) {
                        data.ruleBook = book.copy(grant = fresh)
                    }
                }
            }
        }
    }
    if (!threadSupported) note(getString(R.string.tr_unavailable))
    else if (status.controlHandoff()) note(getString(R.string.ctrl_retry))
    else if (!status.threadBinding || !fixedToolsEditable || !ready || demo) modeHint()
    note(getString(if (status.threadBinding) R.string.bind_hint else R.string.tr_auto_hint))
}

internal fun MainActivity.threadTuning(f: PolicyForm) {
    val supported = threadAdvanced
    val threadDefaults = status.threadDefaults
    if (status.threadBinding) {
        if (!supported) return
        section(getString(R.string.bind_timing), if (fixedToolsEditable) "" else getString(R.string.ia_read_only))
        val seconds = " " + getString(R.string.bind_seconds)
        card {
            f.bar(this, "THREAD_SCAN_SEC", getString(R.string.bind_scan), 2..30, 8, seconds)
            f.bar(this, "THREAD_DELAY_SEC", getString(R.string.bind_delay), 0..10, 0, seconds)
        }
        f.finish(confirm = getString(R.string.bind_confirm), batch = f.patch.filterKeys { it in threadDefaults })
        return
    }
    val builtin = threadDefaults.all { (k, v) -> conf[k]?.toIntOrNull() == v }
    section(getString(R.string.tr_advanced), when {
        !supported || !fixedToolsEditable -> getString(R.string.ia_read_only)
        builtin -> getString(R.string.tr_builtin_active)
        else -> getString(R.string.ia_custom)
    })
    if (!supported) note("守护未提供线程高级调节接口。下方显示保存值，缺失项显示推荐值。")
    card {
        row(this, getString(R.string.tr_builtin_plan), getString(R.string.tr_builtin_desc), icon = "layers")
    }
    card {
        f.bar(this, "THREAD_SCAN_SEC", "新线程扫描间隔", 2..30, 8, " 秒", "缩短发现更快，也增加扫描开销")
        f.bar(this, "THREAD_DELAY_SEC", "前台分配延迟", 0..10, 0, " 秒", "只影响首次分配，不延迟撤回")
    }
    card {
        f.pick(this, "THREAD_MAINT", "日常维护线程", listOf("自动", "非峰值区", "系统"))
        f.pick(this, "THREAD_IO", "日常读写线程", listOf("自动", "低算力区", "系统"))
        f.pick(this, "THREAD_RENDER", "游戏图形提交", listOf("自动", "优先峰值区", "系统"))
        f.pick(this, "THREAD_WORK", "游戏轻量作业", listOf("自动", "优先中间区", "系统"))
    }
    note(getString(R.string.tr_fallback))
    note(getString(R.string.tr_safe_hint))
    note(getString(R.string.tr_plan_hint))
    f.finish(confirm = "高级调节只改变线程角色和扫描节奏，不开启日常或游戏分配。",
        batch = threadDefaults.mapValues { (key, value) -> f.value(key, value.toString()) })
}
