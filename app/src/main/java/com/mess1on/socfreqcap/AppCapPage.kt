package com.mess1on.socfreqcap

import android.content.res.ColorStateList
import android.os.Build
import android.widget.LinearLayout
import android.widget.SeekBar

internal fun MainActivity.drawAppCapPage(pkg:String) {
    val current = AppCapDraft.parse(appsState.appModes[pkg])
    val domains = frequencyCatalog.get(status).map { it.domain }
    val otherDomain = domains.firstOrNull { it.kind == FrequencyKind.CPU && it.configKey == "CPU_PCT_LITTLE" }
        ?: domains.firstOrNull { it.kind == FrequencyKind.CPU && it.configKey != "CPU_PCT_BIG" }
    val bigDomain = domains.firstOrNull { it.kind == FrequencyKind.CPU && it.configKey == "CPU_PCT_BIG" }
    val gpuDomain = domains.firstOrNull { it.kind == FrequencyKind.GPU }
    val values = mapOf(
        "cpu_other" to current.other.toString(),
        "cpu_big" to current.big.toString(),
        "gpu" to current.gpu.toString(),
    )
    section("独立限频", "仅对该应用生效；0% 表示跟随全局设置")
    card { row(this, "应用", value = pkg, icon = "app") }
    val f = PolicyForm(this, true, "app-cap:$pkg", values)
    section("CPU 簇上限", "0% 不启用该簇的独立限频，1–100% 越低限制越强")
    card {
        otherDomain?.let { domain ->
            appCapSlider(this, f, "cpu_other", "大核 / 中核 / 小核", domain, current.other)
        }
        bigDomain?.let { domain ->
            appCapSlider(this, f, "cpu_big", "超大核", domain, current.big)
        }
        gpuDomain?.let { domain ->
            appCapSlider(this, f, "gpu", "GPU", domain, current.gpu)
        }
        if (otherDomain == null && bigDomain == null && gpuDomain == null) {
            body(this, "尚未读到本机频点，无法显示估算上限；刷新模块状态后重试。")
        }
    }
    note("应用独立限频优先于游戏放权；充电自动放开时仍由充电场景统一交还限频。")
    f.finish(custom = {
        val big = f.value("cpu_big").toIntOrNull()?.coerceIn(0,100) ?: 0
        val other = f.value("cpu_other").toIntOrNull()?.coerceIn(0,100) ?: 0
        val gpu = f.value("gpu").toIntOrNull()?.coerceIn(0,100) ?: 0
        val draft = AppCapDraft(big > 0 || other > 0 || gpu > 0, big, other, gpu)
        val encoded = draft.encode()
        if (encoded.isEmpty()) {
            mutate("关闭应用独立限频", "modes_del", pkg) { f.reset() }
        } else {
            mutate("保存应用独立限频", "modes_set", pkg, encoded) { f.reset() }
        }
    })
    card { row(this, "关闭应用独立限频", value="恢复游戏/分类策略", icon="close", enabled=f.canEdit) {
        mutate("关闭应用独立限频", "modes_del", pkg) { f.reset() }
    } }
}

internal fun MainActivity.appCapSlider(
    box: LinearLayout,
    f: PolicyForm,
    key: String,
    title: String,
    domain: FrequencyDomain,
    current: Int,
    summary: ((Int) -> String)? = null,
) {
    // Render from the staged value so dragging one slider does not snap back
    // to the daemon snapshot while the page is re-rendered.
    val safe = f.n(key, current).coerceIn(0, 100)
    fun estimate(percent: Int): String = summary?.invoke(percent) ?:
        if (percent == 0) "跟随全局设置，不额外下压" else frequencyEstimate(domain, percent)
    if (emitCoui(com.mess1on.socfreqcap.coui.RangeRow(
            title, estimate(safe), safe, 0..100, 1, "%", f.canEdit,
            summaryFor = ::estimate,
            change = { if (it in 0..100) f.stage(key, it, 0) }
        ))) return
    line(box)
    val row = column().apply { setPadding(dp(18), dp(14), dp(18), dp(3)); alpha = if (f.canEdit) 1f else .58f }
    val header = horizontal()
    header.addView(label(title, 15, ink, true), lp(0, -2, 1f))
    val value = label("$safe%", 15, accent, true)
    header.addView(value, lp(-2, -2)); row.addView(header, lp())
    val sub = label(estimate(safe), 13, muted)
    row.addView(sub, lp().apply { topMargin = dp(5) })
    val seek = styleSeek().apply {
        max = 100
        progress = safe
        isEnabled = f.canEdit && !busy
        contentDescription = title
        if (!glass) { progressTintList = ColorStateList.valueOf(accent); thumbTintList = ColorStateList.valueOf(accent) }
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            private var tracking = false
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                value.text = "$p%"
                sub.text = estimate(p)
                if (Build.VERSION.SDK_INT >= 30) s.stateDescription = value.text
                if (f.canEdit && !tracking && fromUser) commitLater { f.stage(key, p, 0) }
            }
            override fun onStartTrackingTouch(s: SeekBar) { tracking = true }
            override fun onStopTrackingTouch(s: SeekBar) {
                tracking = false
                if (f.canEdit) commitLater { f.stage(key, s.progress, 0) }
            }
        })
    }
    row.addView(seek, lp(-1, dp(48))); box.addView(row, lp())
}
