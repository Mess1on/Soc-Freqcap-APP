// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import android.os.SystemClock

// A legacy selector can only be turned off. No target picker, edits or cloud requests.
internal fun Fields.legacyTarget() = get("kin_profile")?.takeIf { it in profileNames }
internal class LegacyRecovery(val before: ProfileInput, val at: Long) {
    init {
        require(before.target in profileNames && before.active == before.target && before.loaded == before.active)
    }
    fun change() = before.activate(false)
    fun checkFresh() = check(SystemClock.elapsedRealtime() - at in 0L until 300000L) { "快照已过期，请刷新。" }
}

// The app picker and scope changes must also invalidate an uncommitted preview.
internal fun MainActivity.invalidateProfile() { studio.recovery = null }
internal fun MainActivity.profileInFlight() = studio.recovery != null

private fun MainActivity.readLegacyTarget(id: String): ProfileInput {
    val st = fields(api("status"))
    val mode = conf["STRATEGY"]
    check(st.legacyTarget() == id && st.cpuMode() == status.cpuMode() && st.kinEnabled(mode)) {
        "额外上限、模式或授权已变化，请刷新。"
    }
    if (mode == "smart") check(st.learningMatches(conf)) { "学习参数尚未同步，请刷新。" }
    val f = requireKinFrame(st, studioFields(api(*profilePrepare(id))), mode)
    return profileInput(id, mode, f, st).also {
        check(it.active == id && it.loaded == id) { "旧版额外上限尚未同步，请刷新。" }
    }
}

internal fun MainActivity.legacyRecovery(s: StudioState) {
    val preview = s.recovery
    val id = preview?.before?.target ?: status.legacyTarget() ?: return
    val from = epoch
    fun available() = started && studioReady && epoch == from && studio === s && s.aiEntry === history.last() &&
        route == s.aiEntry?.name && !s.hasRequest && s.pkg.isEmpty() && s.recovery === preview &&
        status.legacyTarget() == id && status.kinEnabled(s.strategy) && (!pSmart || status.learningMatches(conf))
    val enabled = available()
    if (preview == null) {
        if (!ready || demo) return
        card {
            row(this, "关闭旧版额外上限", if (enabled) "先核对当前上限，确认后才会关闭" else "当前只读，请在守护授权后刷新",
                icon = "shield", enabled = enabled) {
                if (!available()) return@row
                val at = SystemClock.elapsedRealtime()
                var snapshot: LegacyRecovery? = null
                fetch("核对旧版额外上限", {
                    snapshot = LegacyRecovery(readLegacyTarget(id), at)
                    ""
                }) {
                    if (available()) s.recovery = snapshot
                    render(false)
                }
            }
        }
        return
    }
    val detail = "仅关闭旧版全局额外上限，恢复跟随原策略。保留各项保存值，不切换调度模式。"
    section("关闭旧版额外上限 · 预览")
    note(detail)
    if (!enabled) note("状态或授权已变化，请取消并刷新。")
    button("关闭额外上限", enabled) {
        if (!available()) return@button
        ask("确认关闭？", detail, "关闭") {
            if (!available()) return@ask
            // Consume once, before any IO. Never replay an ambiguous write.
            invalidateProfile()
            s.discard(); s.current = null; s.kin.clear(); s.kin.hardware = null
            undo = null
            render(false)
            submitRecovery(preview)
        }
    }
    button("取消", !busy, true) {
        if (studio === s && s.recovery === preview && !busy) { invalidateProfile(); render(false) }
    }
}

private fun MainActivity.submitRecovery(preview: LegacyRecovery) {
    val b = preview.before
    val change = preview.change()
    var saved: Triple<Fields, Fields, ProfileInput>? = null
    fetch("提交并复核保存值", {
        preview.checkFresh()
        b.verify(readLegacyTarget(b.target))
        val command = change.command()
        preview.checkFresh()
        try {
            change.verifyReceipt(studioFields(api(*command)))
        } catch (e: Exception) {
            error(kinError(e.message ?: "回执无效。") + " 结果未确认，请刷新，不要重复提交。")
        }
        val deadline = SystemClock.elapsedRealtime() + 5500L
        saved = profileReadback(change) { delayMs ->
            if (SystemClock.elapsedRealtime() + delayMs > deadline) return@profileReadback null
            if (delayMs > 0L) Thread.sleep(delayMs)
            val f = studioFields(api(*profilePrepare(b.target)))
            val cfg = fields(api("conf_get"))
            val st = fields(api("status"))
            requireKinFrame(st, f, cfg["STRATEGY"])
            check(st["kin_profile"] == "off")
            Triple(cfg, st, profileInput(b.target, cfg["STRATEGY"], f, st))
        }
        ""
    }) {
        val result = saved
        if (result == null) toast("模块已确认保存，尚未核实守护加载。请刷新，不要重复提交。")
        else {
            conf = result.first; status = result.second
            toast("已关闭旧版额外上限，守护读回一致。")
        }
        render(false)
    }
}
