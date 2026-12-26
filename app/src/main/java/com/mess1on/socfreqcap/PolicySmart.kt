// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

internal fun MainActivity.learnPage() {
    modeHint(true)
    val f = PolicyForm(this, pSmart)
    val bounds = f.on("FSM_BOUNDS", 1)
    val learn = f.on("FSM_LEARN", 1)
    section("CPU 曲线")
    card {
        f.flag(this, "FSM_BOUNDS", "CPU 频阶包络", "关闭后使用各档的 CPU 百分比", 1)
        f.flag(this, "FSM_LEARN", "会话学习", "根据亮屏会话更新偏向，不清除历史", 1, bounds)
    }
    if (bounds) {
        section(if (learn) "学习参数" else "固定参数")
        card {
            if (learn) {
                f.bar(this, "FSM_BATTERY_BIAS", "省电倾向偏移", 0..1000, 0, hint = "在学习结果上增加偏向，不改写历史")
                f.bar(this, "FSM_LEARN_PROGRESS", "历史权重", -1..1000, -1, hint = "−1 自动，0 忽略历史，1000 完全采用")
                f.bar(this, "FSM_LEARN_RATE", "学习速度", 0..1000, 80, hint = "0 暂停更新，保留已有经验")
            } else f.bar(this, "FSM_ALPHA", "固定省电偏向", 0..1000, 0, hint = "0 均衡，1000 省电")
        }
    }
    section("场景")
    card {
        f.flag(this, "COOL_PERF", "低温性能", "凉快且轻载时略微放宽", 1)
        if (status["r4_charge"] != "1" || conf["CHG_UNCAP"] == "0")
            f.flag(this, "CHARGE_SAVER", "充电时也省电")
        f.bar(this, "DRAIN_HIGH", "高耗电判定", 5..40, 14, "%/小时")
    }
    f.finish()
}

internal fun MainActivity.tempPage() {
    modeHint(true)
    val f = PolicyForm(this, pSmart)
    section("智能温控")
    card {
        f.bar(this, "FSM_TEMP_IN", "开始压频", 45..80, 54, "℃")
        f.bar(this, "FSM_TEMP_OUT", "恢复温度", 40..70, 48, "℃")
    }
    if (f.value("FSM_TEMP_IN").isEmpty() || f.value("FSM_TEMP_OUT").isEmpty())
        note("未配置的温度以参考值显示，不改动则继续沿用内置阈值。")
    f.finish(if (f.n("FSM_TEMP_OUT", 48) >= f.n("FSM_TEMP_IN", 54)) "恢复温度应低于开始压频温度" else null)
}
