// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

// 瞬态交权只影响当前执行权，不应该让设备已经声明的开关消失。
// 仅用于展示、编辑草稿；提交仍要拿新快照重新走 restrictedSaveAllowed。
internal fun Fields.offersControl(flag: String): Boolean = r4(flag) || (
    running() && downOnlyCpu() && this["cap_only"] == "1" && this["sf_options"] == "1" &&
        this["cpu_control"] == "pending" && this[flag] == "1" && number("pid") > 1
    )

internal fun Fields.controlHandoff() = this["cpu_control"] == "pending" || this["handoff_pending"] == "1"

internal fun String.isControlPage() = when (this) {
    "features", "global", "cfg_freq", "cfg_limits", "threads", "tuning", "limiter", "fas", "cfg_fas" -> true
    else -> false
}

private val controls = listOf("alive", "paused", "disabled", "safemode", "pid", "strat", "cap_only", "sf_options",
    "cpu_control", "cpu_system", "cpu_downonly", "handoff_pending", "r4_charge", "r4_kernel", "r4_cpuset", "kt_cpuset_presets", "r4_boost",
    "r4_min", "r4_offline", "r4_threads", "r4_limiter", "r4_dynamic", "ta_tune_api", "ta_rules_api", "ta_profile_api", "ta_bind_api", "r4_fas", "fas_api", "fas_tune_api")

internal fun Fields.controlsChanged(next: Fields, page: String): Boolean {
    if (controls.any { this[it] != next[it] }) return true
    if ((this["state"] in setOf("full", "game")) != (next["state"] in setOf("full", "game"))) return true
    val keys = when (page) {
        "tuning" -> listOf("kt_active", "kt_cpuset_state", "kt_cpuset_active", "ta_pending", "screen", "state")
        "threads" -> listOf("ta_scene", "ta_state", "ta_why", "ta_custom", "ta_rules_count", "state",
            "ta_active", "ta_candidates", "ta_pending", "ta_maint", "ta_io", "ta_render", "ta_work", "fas_exclusive")
        "cfg_freq" -> listOf("r4_min_state", "r4_offline_state", "gbo", "gbo_detail", "gbo_src", "r4_boost_scene")
        "limiter" -> listOf("lim", "lmwhy", "lmsrc")
        "fas" -> listOf("fas_state", "fas_reason", "fas_effective", "fas_pending", "fas_policy", "fas_actual",
            "fas_fps", "fas_last_pkg", "fas_last_avg", "fas_last_low", "fas_last_applied")
        else -> return false
    }
    return keys.any { this[it] != next[it] }
}

internal enum class GroupEffect { DISABLED, CUSTOM_REQUIRED, OFFLINE, SUSPENDED, BLOCKED, APPLIED, WAITING }
internal fun Fields.groupEffect(mode: Int, requested: Boolean, offline: Boolean) = when {
    !requested -> GroupEffect.DISABLED
    mode !in 1..3 -> GroupEffect.SUSPENDED
    mode != 3 && !presetCpuset() -> GroupEffect.CUSTOM_REQUIRED
    offline -> GroupEffect.OFFLINE
    !running() || this["state"] != "normal" || this["screen"] != "on" || this["handoff_pending"] == "1" ||
        this["cpu_control"] == "pending" || number("ta_pending") > 0 -> GroupEffect.SUSPENDED
    this["kt_cpuset_state"] == "blocked" -> GroupEffect.BLOCKED
    this["kt_cpuset_state"] == "active" && this["kt_cpuset_active"] == "1" -> GroupEffect.APPLIED
    else -> GroupEffect.WAITING
}

internal val groupNames = listOf("foreground", "background", "system-background", "restricted", "top-app")
internal val CPUSET_READ = """
    for group in ${groupNames.joinToString(" ")}; do
        if read -r cpus < "/dev/cpuset/${'$'}group/cpus"; then
            printf '%s=%s\n' "${'$'}group" "${'$'}cpus"
        fi
    done
""".trimIndent()
private val mask = Regex("[0-9]+(-[0-9]+)?(,[0-9]+(-[0-9]+)?)*")
internal fun parseGroupRanges(raw: String): Fields = fields(raw).filter { (k, v) ->
    k in groupNames && v.length <= 128 && v.matches(mask)
}

// 只在提交离线请求时联动关闭 cpuset；不写入草稿，取消离线不会留下隐式更改。
internal fun Fields.presetCpuset() = get("kt_cpuset_presets")=="1" && offersControl("r4_cpuset") && offersControl("r4_kernel")
internal fun Fields.usesTuningCpuset() = this["KERNEL_TUNE"] in setOf("1","2","3") && this["KT_CPUSET"] == "1"
internal fun frequencyBatch(config: Fields, draft: Fields): Fields =
    if (draft["BIG_OFFLINE"] == "1" && config.usesTuningCpuset()) draft + ("KT_CPUSET" to "0") else draft

internal fun groupChange(on: Boolean): Fields = mapOf("KT_CPUSET" to if (on) "1" else "0")
