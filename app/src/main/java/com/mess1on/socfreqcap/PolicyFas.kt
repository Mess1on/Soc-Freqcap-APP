// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import java.util.Locale

internal val MainActivity.fasSupported get() = status["fas_api"] == "2" && conf["FAS_ENABLED"]?.let { it == "0" || it == "1" } == true
internal val MainActivity.observeOnly get() = capOnly && !status.r4FasTuning(conf)
internal val MainActivity.fasModeEditable get() = pCap && (!capOnly || observeOnly || status["strat"] == "0")
private val MainActivity.fasAdvanced get() = !observeOnly && fasSupported && status["fas_tune_api"] == "2" && validFas(conf)

internal fun MainActivity.fasPage() {
    modeHint()
    val observe = observeOnly
    val f = PolicyForm(this, fasModeEditable && fasSupported)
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
        f.pending -> "待保存"
        label == "已关闭" -> "可提前选择参与的游戏"
        label == "调频中" -> "${s["fas_fps"]} 帧档 · ${s["fas_policy"]} · ${s.number("fas_actual") / 1000} MHz"
        else -> ""
    }
    card {
        toggle(this, getString(R.string.ia_fas), if (observe) "自动识别帧档，仅观察帧率，不接管游戏调频。" else "自动识别帧档，掉帧时撤回调频。",
            f.on("FAS_ENABLED"), f.canEdit, icon = "pulse") { f.stage("FAS_ENABLED", if (it) 1 else 0, 0) }
        row(this, label, value = detail)
    }
    f.finish(batch = if (observe && f.on("FAS_ENABLED")) f.patch + ("FAS_OBSERVE" to "1") else f.patch)
    val advanced = getString(R.string.ia_advanced)
    card {
        row(this, advanced, value = if (observe) "仅观察" else policyData.hint("cfg_fas"), link = true) { go("cfg_fas", advanced) }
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
    val margin = f.n("FAS_MARGIN_60_X10", 10)
    val low = f.n("FAS_LOW_FPS")
    section("均帧保护线")
    card {
        f.bar(this, "FAS_MARGIN_60_X10", "帧率余量", 0..30, 10, " 格", "每格 0.1 FPS · 60 帧档放宽 ${margin / 10.0} FPS")
        f.bar(this, "FAS_TARGET_PM", "目标微调", -50..10, 0, "‰", "正值收紧，负值放宽")
        row(this, "1% Low 目标", "高于保护线时不试降", if (low == 0) "自动" else "$low FPS", enabled = f.canEdit) {
            input("1% Low 目标", "0 自动，或 5–240 FPS", low.toString(), true) {
                val n = it.trim().toIntOrNull()
                if (n != null && (n == 0 || n in 5..240)) f.stage("FAS_LOW_FPS", n, 0) else toast("请输入 0 或 5 至 240")
            }
        }
    }
    val ratio = (3 * (1000 + f.n("FAS_TARGET_PM")) - 5 * margin).coerceIn(2850, 3000)
    val samples = listOf(60, 90, 120).joinToString("\n") { fps ->
        val line = fps * ratio / 3000.0
        String.format(Locale.ROOT, "%d 帧档 → %.3f FPS", fps, line) + if (low > line) " · 不试降" else ""
    }
    note("均帧保护线示例，并非锁帧\n$samples")
    card {
        f.flag(this, "FAS_CORRECT", "实时修正", "短窗掉帧时提前撤回，关闭仍保留严重掉帧保护", 1)
        f.flag(this, "FAS_OBSERVE", "仅观察", "只采集呈现帧，不写 CPU 上限")
    }
    button("恢复推荐值", f.canEdit, true) {
        fasDefaults.forEach { (key, value) -> f.put(key, value.toString()) }; render()
    }
    f.finish(if (validFas(batch)) null else "调节值超出范围", batch = batch)
}
