// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

internal data class SleepAxis(val domain: FrequencyDomain, val saver: Long?, val auto: Long?, val manual: Int) {
    fun target(percent: Int) = if (percent == 0) auto else domain.project(percent)
}

private val sleepIds = (0..15).map { it.toString() } + "gpu"

internal fun Fields.sleepAxes(): List<SleepAxis> {
    if (get("sleep_api") != "1") return emptyList()
    return sleepIds.mapNotNull { id ->
        val a = get("sleep_axis_$id")?.split(',') ?: return@mapNotNull null
        if (a.size != 5 || a[0] !in listOf("big", "mid2", "mid", "little", "gpu") ||
            (a[0] == "gpu") != (id == "gpu")) return@mapNotNull null
        val kind = if (id == "gpu") FrequencyKind.GPU else FrequencyKind.CPU
        val max = a[1].toLongOrNull() ?: return@mapNotNull null
        val points = frequencyTable(get("sleep_points_$id"), max, kind)
        if (points.isEmpty()) return@mapNotNull null
        val saver = a[2].toLongOrNull()?.takeIf { it in points }
        val auto = a[3].toLongOrNull()?.takeIf { it in points && saver != null && it < saver }
        val manual = a[4].toIntOrNull()?.takeIf { it in 0..100 } ?: return@mapNotNull null
        SleepAxis(FrequencyDomain(kind, id, id, a[0], max, points, downOnly = true), saver, auto, manual)
    }
}

/** Keep overrides for temporarily offline policies when editing a different slider. */
internal fun sleepPatch(saved: String, patch: Fields): String? {
    val values = mutableMapOf<String, String>()
    if (saved != "auto") for (pair in saved.split(',')) {
        val id = pair.substringBefore(':')
        val v = pair.substringAfter(':', "")
        if (id !in sleepIds || v.toIntOrNull() !in 1..100 || v.toInt().toString() != v || values.put(id, v) != null) return null
    }
    for ((id, v) in patch) {
        if (id !in sleepIds || v.toIntOrNull() !in 0..100 || v.toInt().toString() != v) return null
        if (v == "0") values.remove(id) else values[id] = v
    }
    return sleepIds.filter { it in values }.joinToString(",") { "$it:${values[it]}" }.ifEmpty { "auto" }
}

internal fun MainActivity.drawSleepCaps(ds: Fields, fresh: Boolean, blocked: Boolean) {
    val enabled = ds["enable"] == "1"
    val uncap = conf["SCREEN_POLICY"] == "uncap"
    val linked = ds["sleep_linked"] == "1"
    section(getString(R.string.sleep_limits), getString(R.string.sleep_limits_hint))
    val axes = ds.sleepAxes()
    val saved = ds["sleep_saved"].orEmpty()
    val form = PolicyForm(this, fresh && enabled && !blocked && !uncap && ds["paused"] == "0",
        "sleep-caps:$saved", axes.associate { it.domain.id to it.manual.toString() })
    card {
        if (axes.isEmpty()) body(this, getString(R.string.sleep_empty))
        for (axis in axes) {
            val d = axis.domain
            val title = when (d.title) {
                "gpu" -> "GPU"
                "big" -> getString(R.string.sleep_big, d.id)
                "mid2" -> getString(R.string.sleep_mid2, d.id)
                "mid" -> getString(R.string.sleep_mid, d.id)
                else -> getString(R.string.sleep_little, d.id)
            }
            appCapSlider(this, form, d.id, title, d, axis.manual) { pct ->
                val target = axis.target(pct)
                if (target == null) getString(R.string.sleep_skip) else {
                    val label = getString(if (pct == 0) R.string.sleep_auto else R.string.sleep_manual, formatFrequencyMHz(target, d.kind))
                    label + (axis.saver?.let { getString(R.string.sleep_saver, formatFrequencyMHz(it, d.kind)) } ?: "")
                }
            }
        }
    }
    when {
        blocked -> note(getString(R.string.sleep_external))
        !enabled || uncap -> note(getString(R.string.sleep_wait))
        !linked -> note(getString(R.string.sleep_migrate))
    }
    val next = sleepPatch(saved, form.patch)
    val invalid = axes.any { form.n(it.domain.id) != 0 && it.target(form.n(it.domain.id)) == null && it.domain.id in form.patch }
    form.finish(error = if (invalid || next == null) getString(R.string.sleep_invalid) else null, custom = {
        if (next != null && form.canEdit && !invalid) mutate(getString(R.string.sleep_limits), "ds_set", "caps", next) { form.reset() }
    })
    note(getString(R.string.sleep_advice))
}
