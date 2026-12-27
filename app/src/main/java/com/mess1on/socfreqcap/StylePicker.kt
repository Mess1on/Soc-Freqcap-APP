// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

/** 与 COUI 外观页相同：首行说明目标与当前风格，下一行控制本风格材质。 */
internal fun MainActivity.stylePicker() {
    card {
        row(this, "切换到 COUI 风格", "当前风格：液态玻璃", enabled = !busy) {
            ask("切换到 COUI 风格", "要切换到 COUI 17 界面吗？将保留液态玻璃的外观偏好。", "切换") {
                chooseStyle("coui")
            }
        }
        val lowRam = isLowRam()
        toggle(this, "全液态玻璃卡片", if (lowRam) "低内存设备不启用卡片折射" else "为页面卡片启用透明、折射、高光和柔和阴影", prefs.getBoolean("fullGlassCards", false), !lowRam) {
            prefs.edit().putBoolean("fullGlassCards", it).apply()
            redress()
        }
    }
}
