// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import android.content.pm.ApplicationInfo

// 线程分配只有一个一级页面，页面顶部四个标签只切换本页内容，不再有子页面或折叠菜单。
internal fun MainActivity.loadThreadManager() {
    if (!pWritable || route != "threads") return
    val data = policyData
    val ui = data.manager
    var catalog = emptyList<ThreadPackage>()
    var games: Set<String>? = null
    var config: Fields = emptyMap()
    var st: Fields = emptyMap()
    var snap: RuleSnapshot? = null
    var profileWire: ThreadProfileWire? = null
    fetch(getString(R.string.tm_loading), {
        config = fields(api("conf_sync")); st = fields(api("status"))
        check(config["STRATEGY"] in listOf("cap", "smart") && st["alive"] in setOf("0","1")) { getString(R.string.tr_invalid) }
        snap = if (st["ta_rules_api"] == "1") parseThreadRules(api("thread_rules_get")) ?: error(getString(R.string.tr_invalid)) else null
        profileWire = if (st["ta_profile_api"] == "1") parseThreadProfileWire(api("thread_profile_get")) ?: error(getString(R.string.tp_invalid, 0)) else null
        games = runCatching { api("games_list", "all").lineSequence().map { it.trim().substringBefore(':') }
            .filter(::studioTarget).toSet() }.getOrNull()
        val pm = packageManager
        catalog = pm.getInstalledApplications(0).map { app ->
            ThreadPackage(app.packageName, runCatching { app.loadLabel(pm).toString() }.getOrDefault(app.packageName),
                app.flags and ApplicationInfo.FLAG_SYSTEM != 0, app.packageName in games.orEmpty())
        }.sortedBy { it.label.lowercase() }
        ""
    }) {
        if (data !== policyData || route != "threads") { toast(getString(R.string.tr_invalid)); render(); return@fetch }
        val changedDuringLoad = conf.isNotEmpty() && conf != config
        if (changedDuringLoad && (data.ruleBook?.dirty == true || data.ruleBook?.editing == true || st["pid"] != status["pid"])) {
            toast(getString(R.string.tr_discard)); return@fetch
        }
        ui.packages = catalog.associateBy { it.pkg }
        ui.games = games.orEmpty(); ui.gamesKnown = games != null
        ui.loaded = true; ui.catalogCount = catalog.size; ui.text.reset(); ui.leaveSelection()
        if (!ui.gamesKnown) { ui.apps.filterBy(0); ui.rules.filterBy(0) }
        data.ruleBook = snap?.let { RuleBook(it, st.ruleGrant(config, draft = true)) }
        profileWire?.let { ui.profile.load(it) } ?: ui.profile.clear()
        ui.topology = snap
        if (conf != config) { undo = null; data.clearCategories(); data.preset = null }
        status = st; conf = config
        installed = catalog.filter { studioTarget(it.pkg) }.map { it.pkg to it.label }
        appIcons.clear()
        render(false)
    }
}

internal fun PolicyState.hasThreadDraft() =
    ruleBook?.let { it.dirty || it.editing || manager.text.dirty(it) } == true ||
        manager.profile.dirty || drafts["thread-tuning"]?.isNotEmpty() == true

internal fun MainActivity.reloadThreadManager() {
    val data = policyData
    val b = data.ruleBook
    if (data.hasThreadDraft()) ask(getString(R.string.tr_discard), getString(R.string.tr_discard_hint), getString(R.string.tr_reload)) {
        if (data.ruleBook === b) {
            data.drafts["thread-tuning"]?.clear(); data.manager.text.reset(); data.manager.leaveSelection()
            data.manager.profile.discard()
            loadThreadManager()
        }
    } else loadThreadManager()
}

internal fun MainActivity.leaveThreadPage() {
    val data = policyData
    val ui = data.manager
    ui.loaded = false; ui.tab = "threads"; ui.resetView()
    ui.profile.discard()
    data.ruleBook = null
    data.drafts["thread-tuning"]?.clear()
}

internal fun MainActivity.interceptRuleBack(): Boolean {
    if (busy) return true
    if (route != "threads") return false
    val data = policyData
    val ui = data.manager
    val b = data.ruleBook
    val from = epoch
    // 页内顶部标签按一级导航处理：在非首页按返回先回到「分配」标签。
    if (ui.tab != "threads") {
        if (ui.tab == "thread_text" && ui.profile.dirty) {
            ask(getString(R.string.tr_discard), getString(R.string.tm_text_dirty), getString(R.string.tr_discard)) {
                if (from == epoch) { ui.profile.discard(); ui.tab = "threads"; ui.leaveSelection(); render(false) }
            }
            return true
        }
        ui.tab = "threads"; ui.leaveSelection(); render(false)
        return true
    }
    if (ui.tab == "thread_apps" || ui.tab == "thread_rules") {
        if (ui.expandedPackage != null) { ui.leaveSelection(); render(false); return true }
    }
    if (ui.tab == "thread_text" && ui.profile.dirty) {
        ask(getString(R.string.tr_discard), getString(R.string.tm_text_dirty), getString(R.string.tr_discard)) {
            if (from == epoch) { ui.profile.discard(); render(false) }
        }
        return true
    }
    val editing = b != null && b.editing
    val hasTuning = data.drafts["thread-tuning"]?.isNotEmpty() == true
    if (editing || hasTuning) {
        ask(getString(R.string.tr_discard), getString(R.string.tr_discard_hint), getString(R.string.tr_discard)) {
            if (from != epoch || data !== policyData || data.ruleBook !== b) return@ask
            if (editing) data.ruleBook = b?.copy(index = -1, item = ThreadRule())
            if (hasTuning) data.drafts["thread-tuning"]?.clear()
            ui.leaveSelection(); render()
        }
        return true
    }
    val dirty = b?.dirty == true || (b != null && ui.text.dirty(b))
    if (dirty) {
        ask(getString(R.string.tr_discard), getString(R.string.tr_discard_hint), getString(R.string.tr_discard)) {
            if (from == epoch && data.ruleBook === b) { leaveThreadPage(); back() }
        }
        return true
    }
    leaveThreadPage()
    return false
}

internal fun MainActivity.commitThreadDraft(book: RuleBook, rows: List<ThreadRule>) {
    val data = policyData
    val next = book.copy(rows = rows)
    val grant = book.grant ?: return toast(getString(R.string.tr_unavailable))
    if (!next.dirty || !book.base.accepts(rows)) return toast(getString(R.string.tr_bad))
    if (status.ruleGrant(conf) != grant) return toast(getString(R.string.ctrl_retry))
    val from = epoch
    val delta = "+${(rows - book.base.rules.toSet()).size}  −${(book.base.rules - rows.toSet()).size}"
    ask(getString(R.string.tr_apply, rows.size), "$delta\n" + getString(if (status.threadBinding) R.string.bind_warning else R.string.tr_warning) + "\n" + getString(R.string.tr_notice), getString(R.string.tr_save)) {
        if (!started || from != epoch || !pWritable || data !== policyData || data.ruleBook !== book || status.ruleGrant(conf) != grant) return@ask
        var result: RuleSnapshot? = null
        fetch(getString(R.string.tr_save), { result = next.commit { api(*it.toTypedArray()) }; "" }) {
            val saved = result
            if (saved == null) toast(getString(R.string.tr_invalid)) else {
                data.ruleBook = RuleBook(saved, grant); data.manager.text.reset(); data.manager.leaveSelection()
                toast(getString(R.string.tr_saved))
            }
            render()
        }
    }
}

private fun MainActivity.threadDraftTools(book: RuleBook, editable: Boolean) {
    if (!book.dirty) return
    val data = policyData
    if (status.controlHandoff()) note(getString(R.string.ctrl_retry))
    threadTools(listOf(getString(R.string.tr_save) + " · ${book.rows.size}", getString(R.string.tr_discard))) { i ->
        if (i == 0) commitThreadDraft(book, book.rows) else ask(getString(R.string.tr_discard), getString(R.string.tr_discard_hint), getString(R.string.tr_discard)) {
            if (data.ruleBook === book) {
                data.ruleBook = RuleBook(book.base, book.grant); data.manager.text.reset(); render()
            }
        }
    }
}

internal fun MainActivity.threadManager() {
    // 规则标签已移除：应用页只读展示 thread_profile.conf 的包规则。
    val data = policyData
    val ui = data.manager
    val book = data.ruleBook
    if (ui.tab !in threadTabs) ui.tab = "thread_text"
    val labels = resources.getStringArray(R.array.tm_tabs).toMutableList().let { listOf(it[0], it[1], it[3]) }
    val displayLabels = labels.toMutableList()
    if (data.hint("thread-tuning").isNotEmpty()) displayLabels[0] += " *"
    val from = epoch
    segmentControl(displayLabels, threadTabs.indexOf(ui.tab), !busy) { i ->
        if (i !in threadTabs.indices || from != epoch || busy || threadTabs[i] == ui.tab) return@segmentControl
        val target = threadTabs[i]
        if (ui.tab == "thread_text" && ui.profile.dirty) {
            ask(getString(R.string.tr_discard), getString(R.string.tm_text_dirty), getString(R.string.tr_discard)) {
                if (from == epoch) {
                    ui.profile.discard(); ui.tab = target; ui.leaveSelection(); render(false)
                }
            }
        } else { ui.tab = target; ui.leaveSelection(); render(false) }
    }
    val editable = false // 所有绑定配置统一使用配置文件编辑，不再提供重复手动规则系统。
    when (ui.tab) {
        "threads" -> {
            threadPage()
            if (status.running() && "ta_state" in status) {
                val scene = when (status["ta_scene"]) {
                    "game" -> getString(R.string.tr_game)
                    "daily" -> getString(R.string.tr_daily)
                    else -> "—"
                }
                val why = listOfNotNull(status["ta_state"], status["ta_why"]).distinct().filterNot { it.isBlank() || it == "-" }.joinToString(" · ")
                fun count(key: String) = status[key]?.toIntOrNull()?.takeIf { it >= 0 }?.toString() ?: "—"
                card {
                    row(this, getString(R.string.tr_runtime), if (why.isBlank()) scene else why, icon = if (coui) "threads" else "cpu")
                    val binding = status.threadBinding
                    if (binding) body(this, getString(R.string.bind_groups,
                        if (status["ta_scene"] == "both") getString(R.string.bind_both) else scene))
                    row(this, getString(if (binding) R.string.bind_total else R.string.tr_counts, count("ta_active")),
                        getString(R.string.tr_candidates, count("ta_candidates"), count("ta_pending")))
                    if (binding) body(this, getString(R.string.bind_sources, count("ta_custom"), count("ta_rules_count")))
                    else body(this, getString(R.string.tr_roles, count("ta_maint"), count("ta_io"), count("ta_render"), count("ta_work")))
                    policyReading(this, getString(R.string.tm_owner), status["pid"] ?: "—", status["ver"].orEmpty())
                }
                ui.topology?.let { snap ->
                    val zoneLabels = resources.getStringArray(R.array.tr_targets)
                    val available = ruleZones.filter { snap.available(it) }
                    section(getString(R.string.tr_builtin), "CPU ${snap.online.cpuText()}")
                    card {
                        if (available.isEmpty()) body(this, getString(if (status.threadBinding) R.string.bind_zones else R.string.tr_homogeneous))
                        else for (key in available) policyReading(this, zoneLabels[ruleZones.indexOf(key)], "CPU ${snap.zones[key]}")
                    }
                }
            }
            threadAdvancedSection()
        }
        "thread_apps" -> {
            if (book == null) {
                note(if (ui.loaded || !ready) getString(R.string.tr_unavailable) else getString(R.string.tm_load_hint))
                if (pWritable) button(getString(R.string.tr_reload)) { loadThreadManager() }
                return
            }
            note(getString(R.string.bind_profile_readonly))
            threadDirectory(book, false, false)
        }
        "thread_text" -> {
            if (ui.profile.text.isEmpty() && !busy) {
                note(getString(R.string.tp_loading))
                if (ready) button(getString(R.string.tr_reload)) { loadThreadManager() }
            } else threadProfilePage(ui.profile, threadProfileEditable())
        }
    }
}

// 高级参数直接平铺在「分配」标签内，不再提供二级菜单或折叠入口。
internal fun MainActivity.threadAdvancedSection() {
    val supported = threadAdvanced
    val f = PolicyForm(this, fixedToolsEditable && supported, "thread-tuning")
    threadTuning(f)
}
