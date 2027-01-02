// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

// Same order as the daemon's cpu_cap tier IDs. Never infer tiers from policy numbers.
internal val cpuTierTitles: Map<String, Int> = linkedMapOf(
    "CPU_PCT_BIG" to R.string.ia_cpu_prime,
    "CPU_PCT_MID2" to R.string.ia_cpu_big,
    "CPU_PCT_MID" to R.string.ia_cpu_mid,
    "CPU_PCT_LITTLE" to R.string.ia_cpu_little,
)

/** 受限核心不能调用会改变温控和调度模式的 preset_apply；只暂存已映射的频率上限。 */
private fun MainActivity.capPresets(f: PolicyForm, keys: Set<String>, audit: List<FrequencyDomain> = emptyList()) {
    val data = policyData
    val preset = data.preset
    val label = getString(R.string.ia_cap_preset)
    section(label, preset?.get("soc").orEmpty())
    if (preset == null || preset.isEmpty() || preset["unavailable"] == "1") {
        card { row(this, getString(R.string.ia_load_preset), icon = "refresh", enabled = pWritable) { loadPolicyPreset() } }
        return
    }
    val current = (conf + f.patch).filterKeys { it in keys }
    val match = presetSelection(preset, current, keys)
    val selected = if (match < 0 || data.manualCaps) 2 else match
    val labels = listOf(R.string.ia_saver, R.string.ia_balanced, R.string.ia_custom).map { getString(it) }
    segmentControl(labels, selected, f.canEdit && pCap && keys.isNotEmpty()) { i ->
        if (!f.canEdit || !pCap || data.preset !== preset || i !in labels.indices) return@segmentControl
        val caps = if (i == 2) data.customCaps?.takeIf { it.keys == keys } ?: current
            else presetCaps(preset, i, keys) ?: return@segmentControl toast(getString(R.string.ia_freq_invalid))
        if (selected == 2) data.customCaps = current
        data.manualCaps = i == 2
        caps.forEach { (key, value) -> f.put(key, value) }
        render()
    }
    presetAuditCard(preset, audit)
}

internal fun MainActivity.frequencyPage() {
    val st = status
    // The catalog validates cpukey_* and excludes system-managed CPU domains.
    val domains = frequencyCatalog.get(st).map { it.domain }
    val cpuDomains = cpuTierTitles.mapNotNull { (key, title) ->
        domains.singleOrNull { it.kind == FrequencyKind.CPU && it.configKey == key }
            ?.copy(title = getString(title))
    }
    val gpu = domains.singleOrNull { it.kind == FrequencyKind.GPU && it.configKey == "GPU_PCT" }
    val allDomains = cpuDomains + listOfNotNull(gpu)
    val supported = allDomains.map { it.configKey }.filter { it in conf }.toSet()
    val matching = when (conf["STRATEGY"]) {
        "smart" -> st["strat"] == "1"
        "cap" -> st["strat"] == "0"
        else -> false
    }
    val f = PolicyForm(this, matching)

    if (!restrictedCpu) strengthCard(f, supported)
    fun manual(domain: FrequencyDomain, percent: Int) {
        val key = domain.configKey
        if (!f.canEdit || key !in supported || key !in conf || percent !in 1..100) return
        if (domain.kind == FrequencyKind.CPU && status["cpukey_${domain.id}"] != key) {
            render()
            return
        }
        if (percent == f.n(key, 100)) return
        f.put(key, percent.toString(), "100")
        if (downOnlyCpu) {
            policyData.manualCaps = true
            policyData.customCaps = (conf + f.patch).filterKeys { it in supported }
        }
        // conf_set_many cancels strength linkage. Drop any staged level, never write it on restricted cores.
        if (!restrictedCpu) f.put("PERF_STRENGTH", conf["PERF_STRENGTH"].orEmpty())
        render()
    }

    val hint = when {
        !ready || demo -> R.string.ia_freq_preview
        !st.running() -> R.string.ctrl_inactive
        !matching -> R.string.ia_freq_refresh
        st.controlHandoff() -> R.string.ctrl_settling
        st["state"] in setOf("game", "full") -> R.string.ctrl_suspended
        downOnlyCpu -> R.string.ia_switch_down
        restrictedCpu -> R.string.ia_switch_gpu
        else -> null
    }
    if (hint != null) note(getString(hint))
    if (allDomains.isEmpty()) note(getString(R.string.ia_freq_empty))
    if (cpuDomains.isNotEmpty()) {
        if (downOnlyCpu) capPresets(f, supported, allDomains.filter { it.configKey in supported })
        section(getString(R.string.ia_freq_cpu))
        card {
            cpuDomains.forEach { domain ->
                val key = domain.configKey
                capSlider(this, domain, f.n(key, 100).coerceIn(1, 100), f.canEdit && key in supported) {
                    manual(domain, it)
                }
            }
        }
    }
    if (gpu != null) {
        val key = gpu.configKey
        card {
            capSlider(this, gpu, f.n(key, 100).coerceIn(1, 100), f.canEdit && key in supported) {
                manual(gpu, it)
            }
        }
        val read = st.gpuReadback()
        if (read.competitor) note(getString(R.string.ia_freq_competitor))
        if (read.result in setOf("locked", "rejected")) note(getString(R.string.ia_freq_locked))
    }

    coreControls(f)
    if (f.pending) {
        val patch = frequencyBatch(conf, f.patch)
        val capsChanged = patch.keys.any { it !in coreLabels }
        val valid = patch.all { (key, value) ->
            when (key) {
                "GPU_BOOST_OFF" -> boostEditable && key in conf && value in setOf("0","1")
                in coreLabels -> fixedToolsEditable && key in conf && value in setOf("0", "1") &&
                    (key != "KT_CPUSET" || (value == "0" && patch["BIG_OFFLINE"] == "1"))
                "PERF_STRENGTH" -> pCap && !restrictedCpu && key in conf && value.toIntOrNull() in 30..100
                else -> key in supported && value.toIntOrNull() in 1..100
            }
        } && (!restrictedCpu || st.controlHandoff() || st.restrictedSaveAllowed(conf, patch))
        val msg = patch.entries.joinToString("\n") { (key, value) ->
            val core = coreLabels[key]
            if (core != null) {
                fun state(v: String?) = getString(if (v == "1") R.string.core_on else R.string.core_off)
                getString(R.string.ia_freq_change, getString(core), state(conf[key]), state(value))
            } else {
                val label = if (key == "PERF_STRENGTH") getString(R.string.ia_freq_strength)
                else allDomains.firstOrNull { it.configKey == key }?.title ?: key
                getString(R.string.ia_freq_change, label, conf[key].orEmpty() + "%", "$value%")
            }
        }
        val explain = when {
            !capsChanged -> null
            "PERF_STRENGTH" in patch -> R.string.ia_linked
            downOnlyCpu && patch.keys.any { it in coreLabels } -> null
            downOnlyCpu -> R.string.ia_freq_down_save
            restrictedCpu -> R.string.ia_switch_gpu
            else -> R.string.ia_freq_manual_save
        }
        f.finish(
            if (valid) null else getString(R.string.ia_freq_invalid),
            listOfNotNull(msg, explain?.let { getString(it) }).joinToString("\n"),
            batch = patch,
            after = { if (capsChanged) policyData.clearCategories() },
        )
    }
}
