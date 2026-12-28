// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

internal val MainActivity.fasSupported get() = status["fas_api"] == "2" && conf["FAS_ENABLED"]?.let { it == "0" || it == "1" } == true
internal val MainActivity.observeOnly get() = capOnly && !status.r4FasTuning(conf)
internal val MainActivity.fasModeEditable get() = pCap && (!capOnly || observeOnly || status["strat"] == "0")
private val MainActivity.fasAdvanced get() = !observeOnly && fasSupported && status["fas_tune_api"] == "2" && validFas(conf)

internal fun fasSwitchPatch(on: Boolean, observationOnly: Boolean): Fields = when {
    !on -> mapOf("FAS_ENABLED" to "0")
    observationOnly -> mapOf("FAS_ENABLED" to "1", "FAS_OBSERVE" to "1")
    else -> mapOf("FAS_ENABLED" to "1", "FAS_OBSERVE" to "0")
}

private fun MainActivity.frameReason(reason: String?): String {
    val id = when (reason) {
        "cadence" -> R.string.fas_cadence
        "threads", "scan_budget" -> R.string.fas_threads
        "affinity" -> R.string.fas_affinity
        "queue" -> R.string.fas_queue
        "safety", "evidence" -> R.string.fas_guard
        "no_headroom", "topology" -> R.string.fas_no_room
        "burst", "frame_debt", "average", "low" -> R.string.fas_debt
        "external", "readback" -> R.string.fas_external
        "tuning" -> R.string.fas_tuning_invalid
        "stale", "no_frames", "sequence", "timeout" -> R.string.fas_stale
        else -> return ""
    }
    return getString(id)
}

internal fun MainActivity.fasPage() {
    modeHint()
    val observe = observeOnly
    val from = epoch
    val s = status
    val label = when {
        !fasSupported -> "未检测到 FAS 接口"
        !active -> "守护未运行或已暂停"
        restrictedCpu && s["handoff_pending"] == "1" -> "正在交还系统"
        observe && restrictedCpu && (s["fas_pending"] == "1" || s["fas_state"] == "pending") -> "交权待确认"
        s["fas_pending"] == "1" || s["fas_state"] == "pending" -> "等待恢复 CPU 上限"
        !pCap -> "已暂停"
        s["fas_mode"] != conf["FAS_ENABLED"] -> "等待守护确认"
        s["fas_mode"] == "0" -> "已关闭"
        s.inFas() -> "调频中"
        s["fas_state"]?.let { it == "trial" || it == "hold" } == true || s["fas_effective"] == "1" -> "等待回读复核"
        s["fas_state"] == "observe" && s["fas_exclusive"] == "0" && s["fas_effective"] == "0" &&
            s["fas_pending"] == "0" && s["handoff_pending"] == "0" && s["fas_tune_api"] == "2" &&
            s["state"] == "game" && s["reason"] == "game" && s["strat"] == "0" && s["screen"] == "on" &&
            s["fas_policy"] == "-" && listOf("fas_actual", "fas_base", "fas_target").all { s[it] == "0" } -> "仅观察"
        s["fas_state"]?.let { it == "warmup" || it == "baseline" } == true -> "采样中"
        s["fas_state"] == "waiting" -> if (s["fas_reason"] == "excluded") "已排除此游戏" else "等待参与游戏"
        s["fas_state"] == "cooldown" -> "冷却中"
        s["fas_state"] == "blocked" -> if (observe) "观察暂停" else "暂不调频"
        else -> "等待确认"
    }
    val detail = when {
        label == "冷却中" || label == "采样中" || s["fas_state"] == "blocked" -> frameReason(s["fas_reason"])
        label == "已关闭" -> "可提前选择参与的游戏"
        label == "调频中" -> "${s["fas_fps"]} 帧档 · ${s["fas_policy"]} · ${s.number("fas_actual") / 1000} MHz"
        else -> ""
    }
    card {
        val readOnly = observe || (conf["FAS_ENABLED"] == "1" && conf["FAS_OBSERVE"] == "1")
        toggle(this, getString(R.string.ia_fas), getString(if (readOnly) R.string.fas_observer else R.string.fas_auto),
            conf["FAS_ENABLED"] == "1", pWritable && fasModeEditable && fasSupported && s.running() && !s.controlHandoff(), icon = "pulse") { on ->
            if (from == epoch && route == "fas" && pWritable && fasModeEditable && fasSupported &&
                status.running() && !status.controlHandoff() && status["pid"] == s["pid"]) {
                save(fasSwitchPatch(on, observeOnly))
            } else render()
        }
        row(this, label, value = detail)
    }
    if (!observe) note(getString(R.string.fas_priority))
    val advanced = getString(R.string.ia_advanced)
    card {
        row(this, advanced, value = if (observe) "仅观察" else policyData.hint("cfg_fas"), link = true) { go("cfg_fas", advanced) }
    }
    val previous = s["fas_last_pkg"]?.takeIf { it.isNotBlank() && it != "-" }
    if (previous != null && !observe && s.running()) {
        section(getString(R.string.fas_previous), policyData.gameLabels[previous] ?: previous)
        card {
            fun rate(key: String) = s[key]?.takeIf { it.toDoubleOrNull()?.let { n -> n > 0 && n <= 1000 } == true }?.plus(" FPS") ?: "—"
            row(this, getString(R.string.fas_average), value = rate("fas_last_avg"))
            row(this, "1% Low", value = rate("fas_last_low"))
            row(this, getString(R.string.fas_confirmed), value = getString(if (s["fas_last_applied"] == "1") R.string.fas_yes else R.string.fas_unconfirmed))
        }
    }
    fasGames()
}

internal fun MainActivity.fasTuning() {
    if (observeOnly) {
        section("帧率观察", "不写入频率")
        card {
            row(this, "仅观察", "当前守护采集呈现帧，不执行试降频率或实时修正。", icon = "pulse")
            row(this, "采样状态", value = when (status["fas_state"]) {
                "off" -> "已关闭"
                "waiting" -> "等待游戏"
                "observe" -> "采样中"
                "smart" -> "智能模式暂停"
                "cooldown" -> "冷却中"
                else -> "—"
            })
        }
        val last = status["fas_last_pkg"]?.takeUnless { it.isBlank() || it == "-" }
        section("上次游戏", last?.let { policyData.gameLabels[it] ?: it }.orEmpty())
        card {
            fun rate(key: String) = status[key]?.takeIf { it.toDoubleOrNull()?.let { n -> n > 0 && n <= 1000 } == true }?.plus(" FPS") ?: "—"
            row(this, "识别帧档", value = rate("fas_last_fps"))
            row(this, "平均帧率", value = rate("fas_last_avg"))
            row(this, "1% Low", value = rate("fas_last_low"))
            row(this, "采样帧数", value = status.number("fas_last_frames").takeIf { it > 0 }?.toString() ?: "—")
        }
        if (last == null) note("尚无有效游戏样本。开启观察并运行参与的游戏后，返回查看。")
        return
    }
    modeHint()
    if (!fasAdvanced) note("模块尚未提供有效的高级调节参数，仅供查看。")
    val f = PolicyForm(this, fasModeEditable && fasAdvanced)
    val batch = fasDefaults.mapValues { (k, v) -> f.value(k, v.toString()) }
    card {
        f.bar(this, "FAS_TARGET_PM", getString(R.string.fas_trim), -50..10, 0, "‰", getString(R.string.fas_trim_hint))
        f.pick(this, "FAS_CORRECT", getString(R.string.fas_correct),
            listOf(R.string.fas_correct_off, R.string.fas_delay, R.string.fas_temperature).map { getString(it) },
            1, getString(R.string.fas_correct_hint))
        f.bar(this, "FAS_MARGIN_MHZ", getString(R.string.fas_margin), -50..100, 0, " MHz", getString(R.string.fas_margin_hint))
    }
    button(getString(R.string.fas_reset), f.canEdit, true) {
        fasDefaults.forEach { (key, value) -> f.put(key, value.toString()) }; render()
    }
    f.finish(if (validFas(batch)) null else getString(R.string.fas_tuning_invalid), batch = batch)
}
