// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

internal fun MainActivity.limiterPage() {
    val supported = !capOnly || status.offersControl("r4_limiter")
    if (supported) modeHint()
    val f = PolicyForm(this, fixedToolsEditable && supported)
    card {
        toggle(this, getString(R.string.ia_limiter), "持续轻载且频率偏高时，尝试降低一个频率档位。",
            supported && f.on("LIMITER") && f.on("LIMITER_APPS", 1), f.canEdit && "LIMITER" in conf, icon = "gauge") { on ->
            f.put("LIMITER", if (on) "1" else "0", "0")
            if (on) f.put("LIMITER_APPS", "1", "1")
            render()
        }
        if (!supported) body(this, "当前守护未开放辅助调速器。下方为保存的采样设置。")
        else if (capOnly) row(this, "当前回读", listOfNotNull(status["lmsrc"], status["lmwhy"]).joinToString(" · "), status["lim"].orEmpty().ifBlank { "—" })
        else if (!status["lim"].isNullOrBlank()) row(this, "当前回读", status["lmwhy"].orEmpty(), status["lmsrc"] ?: status["lim"].orEmpty())
    }
    if (supported && status.ecoEvidence()!=null) note(getString(R.string.eco_limit_help))
    section("采样方式")
    val samples = listOf("整簇平均", "最忙单核", "perf 事件")
    segmentControl(samples, (f.n("LIMITER_SAMPLE", 3) - 1).coerceIn(0, 2), f.canEdit && "LIMITER_SAMPLE" in conf) {
        if (it in samples.indices) f.stage("LIMITER_SAMPLE", it + 1, 3)
    }
    note("perf 不可用时回退到最忙单核。游戏、相机、智能调度或充电时暂停，负载回升时撤回额外限制。")
    f.finish()
}

internal fun MainActivity.globalPage() {
    val f = PolicyForm(this, ready && !demo)
    val smart = conf["STRATEGY"] == "smart"
    if (status["r4_charge"] == "1" && "CHG_UNCAP" in conf) card {
        f.flag(this, "CHG_UNCAP", getString(R.string.charge_release), getString(R.string.charge_hint), 1)
    }
    section("场景保护")
    card {
        val keepCaps = f.value("SCREEN_POLICY", "cap") != "uncap"
        toggle(this, "熄屏保持封顶", "关闭后交还系统", keepCaps,
            f.canEdit && "SCREEN_POLICY" in conf) { on ->
            f.put("SCREEN_POLICY", if (on) "cap" else "uncap", "cap")
            render()
        }
    }
    if (smart) {
        section("低电保护", "仅智能调度")
        card {
            f.flag(this, "AUTO_BATT", "低电自动省电", "按电量阈值收紧封顶", 1)
            f.bar(this, "BATT_LOW", "低电阈值", 5..30, 20, "%", "电量低于此值开始省电")
            f.bar(this, "BATT_CRIT", "极低电阈值", 1..20, 10, "%", "必须低于低电阈值")
            f.bar(this, "BATT_CRIT_CUT", "极低电收紧", 0..30, 10, "%", "叠加收紧，受总闸限制")
        }
    } else note("低电自动省电与阈值仅在智能调度下可调。")
    section("夜间巡检")
    note("夜间安静默认开启，以下只调整巡检间隔与起止时段。")
    card {
        f.bar(this, "QUIET_NIGHT_S", "夜间巡检间隔", 60..1800, 300, " 秒")
        f.bar(this, "QUIET_NIGHT_START", "夜间开始", 0..23, 0, " 时")
        f.bar(this, "QUIET_NIGHT_END", "夜间结束", 0..23, 7, " 时")
    }
    if (!capOnly) section("系统优化")
    if (!capOnly) card {
        f.flag(this, "SYS_TUNE", "WiFi / 网络 / 内存调优", "默认关闭，使用原厂设置", 0)
        f.flag(this, "BOOT_TRIM", "开机精简", "停调试与遥测服务，减少后台扫描", 0)
        f.flag(this, "BG_TRIM", "后台内存回收", "定期释放页缓存，不杀进程", 0)
        f.bar(this, "BG_TRIM_INTERVAL", "回收间隔", 30..600, 90, " 秒")
    }
    f.finish(if(smart && f.n("BATT_CRIT",10)>=f.n("BATT_LOW",20)) "极低电阈值必须小于低电阈值" else null)
}

