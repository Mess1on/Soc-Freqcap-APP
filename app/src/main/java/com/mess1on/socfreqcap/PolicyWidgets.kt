// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

internal fun MainActivity.loadPolicyPreset() {
    if(!ready)return
    fetch("读取芯片预设", { api("preset_get") }) { raw ->
        val p=fields(raw)
        check(p["none"]=="1" || p.keys.any{it.startsWith("bal_") || it.startsWith("sav_")}){"没有可用的预设信息"}
        policyData.preset=p
        render()
    }
}

internal fun MainActivity.loadPolicyKernel() {
    if (!ready || busy || route != "tuning") return
    val data = policyData
    data.kernel = ""
    fetch("读取调速器参数", { api("ktune_info") }) { raw ->
        data.kernel = raw
        render()
        poll()
    }
}
