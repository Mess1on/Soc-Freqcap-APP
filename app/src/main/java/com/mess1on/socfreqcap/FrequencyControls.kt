// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import android.content.res.ColorStateList
import android.os.Build
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.SeekBar
import com.mess1on.socfreqcap.coui.RangeRow

/** 与运行时相同：预估只读本机实测频点，不把估算值伪装成节点回读。 */
internal fun MainActivity.frequencyEstimate(domain: FrequencyDomain, percent: Int): String {
    if (percent == 0) return "跟随当前策略，不额外下压"
    val hz = domain.project(percent) ?: return if (domain.points.isEmpty()) "尚未读到完整频点，保存后由守护校验" else "低于可用频点，不施加额外上限"
    return "估算上限：${formatFrequencyMHz(hz, domain.kind)} MHz · 非实时读回"
}

private fun MainActivity.frequencySlider(
    box: LinearLayout, title: String, domain: FrequencyDomain, percent: Int,
    range: IntRange, enabled: Boolean, change: (Int) -> Unit,
) {
    val safe = percent.coerceIn(range)
    val editable = enabled && !busy
    fun preview(v: Int) = frequencyEstimate(domain, v)
    if (emitCoui(RangeRow(title, preview(safe), safe, range, 1, "%", editable,
            summaryFor = ::preview,
            change = { if (editable && it in range) change(it) }))) return
    line(box)
    val r = column().apply { setPadding(dp(18), dp(14), dp(18), dp(3)); alpha = if (editable) 1f else .58f }
    val h = horizontal()
    h.addView(label(title, 15, ink, true), lp(0, -2, 1f))
    val valueText = label("$safe%", 15, accent, true)
    h.addView(valueText, lp(-2, -2)); r.addView(h, lp())
    val sub = label(preview(safe), 13, muted)
    r.addView(sub, lp().apply { topMargin = dp(5) })
    val seek = styleSeek().apply {
        max = range.last - range.first
        progress = safe - range.first
        isEnabled = editable
        contentDescription = title
        if (!glass) { progressTintList = ColorStateList.valueOf(accent); thumbTintList = ColorStateList.valueOf(accent) }
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                val value = range.first + p
                valueText.text = "$value%"
                sub.text = preview(value)
                if (Build.VERSION.SDK_INT >= 30) s.stateDescription = valueText.text
                if (editable && fromUser && !tracking) commitLater { change(value) }
            }
            private var tracking = false
            override fun onStartTrackingTouch(s: SeekBar) { tracking = true }
            override fun onStopTrackingTouch(s: SeekBar) {
                tracking = false
                val value = range.first + s.progress
                if (editable) commitLater { change(value) }
            }
        })
    }
    r.addView(seek, lp(-1, dp(48))); box.addView(r, lp())
}

/** 全局限频滑杆，范围与守护 conf_set_many 校验一致。 */
internal fun MainActivity.capSlider(box: LinearLayout, domain: FrequencyDomain, percent: Int,
                                   enabled: Boolean, onChange: (Int) -> Unit) {
    val title = if (domain.kind == FrequencyKind.GPU) "GPU 频率上限" else "${domain.title}封顶"
    frequencySlider(box, title, domain, percent, 1..100, enabled, onChange)
}

/** 场景覆盖滑杆：0 显式表示跟随，1..100 才下压。 */
internal fun MainActivity.sceneSlider(box: LinearLayout, domain: FrequencyDomain, percent: Int,
                                      enabled: Boolean, onChange: (Int) -> Unit) {
    val title = if (domain.kind == FrequencyKind.GPU) "GPU 上限" else "${domain.title}上限"
    frequencySlider(box, title, domain, percent, 0..100, enabled, onChange)
}
