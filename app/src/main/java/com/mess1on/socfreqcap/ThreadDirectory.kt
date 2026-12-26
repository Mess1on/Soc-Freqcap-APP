// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import android.view.Gravity
import android.widget.LinearLayout
import com.mess1on.socfreqcap.coui.InlineContent
import com.mess1on.socfreqcap.coui.ThreadSearch
import com.mess1on.socfreqcap.coui.ThreadTools

internal fun MainActivity.threadTools(labels: List<String>, picked: Int? = null, click: (Int) -> Unit) {
    val from = epoch
    val run: (Int) -> Unit = { i -> if (i in labels.indices && !busy && epoch == from) click(i) }
    if (emitCoui(ThreadTools(labels, picked, run))) return
    val bar = horizontal()
    labels.forEachIndexed { i, text ->
        val active = picked == i
        val fill = if (active) accent else cardTint
        val textColor = if (!active) ink else if (dark) bg else android.graphics.Color.WHITE
        val tab = label(text, if (labels.size > 3) 13 else 14, textColor, active).apply {
            minimumHeight = dp(42); gravity = Gravity.CENTER; isFocusable = true; isSelected = active
            setPadding(dp(2), dp(5), dp(2), dp(5)); background = pressed(fill, 22)
            setOnClickListener { run(i) }
        }
        bar.addView(tab, lp(0,-2,1f).apply { if (i != 0) marginStart = dp(6) })
    }
    page.addView(bar, lp().apply { bottomMargin = dp(8) })
}

private fun MainActivity.directorySearch(filter: ThreadFilter, rules: Boolean) {
    val hint = getString(if (rules) R.string.tm_rule_search else R.string.tr_query)
    val from = epoch
    fun change(v: String) {
        if (from != epoch || busy || filter.query == v) return
        filter.query = v.take(128); filter.shown = 24
        policyData.manager.expandedPackage = null
        render(false)
    }
    if (emitCoui(InlineContent { ThreadSearch(filter.query, hint, ::change) })) return
    card {
        row(this,filter.query.ifBlank { hint },icon="search",tint=if(filter.query.isEmpty()) muted else ink) {
            input(hint, hint, filter.query) { change(it.trim()) }
        }
    }
}

internal fun MainActivity.threadDirectory(book: RuleBook, onlyRules: Boolean, editable: Boolean) {
    val data = policyData
    val ui = data.manager
    val filter = if (onlyRules) ui.rules else ui.apps
    val grouped = book.rows.groupBy { it.pkg }
    val items = ui.filtered(book.rows, onlyRules)
    val selected = filter.selected
    val labels = resources.getStringArray(R.array.tm_types)
    val multi = editable && filter.selecting
    val from = epoch
    fun current() = !busy && from == epoch && policyData === data && data.ruleBook === book
    fun startSelection(on: Boolean) {
        filter.selection(on)
        ui.expandedPackage = null
        render(false)
    }
    val binding = status.threadBinding
    val boundSet = ui.profile.packages
    if (!ui.gamesKnown) note(getString(R.string.tm_games_unknown))
    if (onlyRules && grouped.isEmpty()) {
        section(getString(R.string.tr_title))
        card {
            row(this, getString(if (binding) R.string.bind_empty else R.string.tr_empty), getString(R.string.tr_notice), icon = "layers")
        }
        if (editable) button(getString(R.string.tr_add)) { editThreadItem(book, "", -1) }
        return
    }
    directorySearch(filter, onlyRules)
    if (!ui.gamesKnown && !onlyRules) note(getString(R.string.tm_games_unknown))
    if (multi) {
        filter.limitSelection(items)
        val all = items.isNotEmpty() && selected.size == items.size
        threadTools(listOf(getString(if (all) R.string.tm_unselect else R.string.tm_select_all), getString(R.string.tm_done))) { i ->
            if (i == 1) startSelection(false) else {
                if (all) selected.clear() else selected.addAll(items.map { it.pkg })
                render()
            }
        }
        if (selected.isNotEmpty()) {
            val packages = selected.toSet()
            section(getString(R.string.tm_selected, packages.size))
            val removable = packages.any { it in grouped }
            threadTools(resources.getStringArray(R.array.tm_batch).take(if (removable) 2 else 1)) { i ->
                if (!current() || packages != selected) return@threadTools
                if (i == 0) chooseThreadBatch(book, packages) else previewThreadBatch(book, packages, null)
            }
        }
    } else {
        val filterLabel = if (filter.filterIndex == 0) getString(R.string.tm_filter) else labels[filter.filterIndex]
        val commands = buildList {
            add("$filterLabel ▾")
            if (editable) {
                add(getString(R.string.tm_multi))
                if (onlyRules) add(getString(R.string.tr_add))
            }
        }
        threadTools(commands, if (filter.filterIndex == 0) null else 0) { i ->
            when (i) {
                0 -> {
                    val ids = filter.choices(onlyRules, ui.gamesKnown)
                    choose(getString(R.string.tm_filter), ids.map { labels[it] }, ids.indexOf(filter.filterIndex)) { j ->
                        if (current() && j in ids.indices) {
                            filter.filterBy(ids[j]); ui.expandedPackage = null; render(false)
                        }
                    }
                }
                1 -> startSelection(true)
                2 -> editThreadItem(book, "", -1)
            }
        }
    }
    val configured = items.count { it.pkg in boundSet || it.pkg in grouped }
    section(getString(if (onlyRules) R.string.tm_rules else R.string.tm_apps, items.size),
        if (onlyRules) getString(R.string.tr_count, book.rows.size)
        else getString(R.string.tm_configured, configured, items.size - configured))
    if (items.isEmpty()) {
        card { body(this, getString(R.string.ia_empty)) }
        if (editable && !onlyRules && studioTarget(filter.query.trim())) {
            button(getString(R.string.tr_add), secondary=true) { editThreadItem(book, filter.query.trim(), -1) }
        }
        return
    }
    val visible = if (coui) items else items.take(filter.shown)
    card {
        for (app in visible) {
            val pkg = app.pkg
            val count = grouped[pkg]?.size ?: 0
            val bound = if (binding) pkg in boundSet else count > 0
            val effective = if (binding) profileEffective(ui.profile.appliedText, status.threadLayoutKey(), pkg).size else count
            val opened = !multi && ui.expandedPackage == pkg
            val detail = when {
                multi -> if (pkg in selected) "✓" else ""
                opened -> getString(R.string.tm_fold)
                bound -> getString(R.string.tm_nrules, effective)
                app.game -> labels[3]
                app.system -> labels[2]
                else -> ""
            }
            val item = BookItem(pkg, app.label, detail, selected = multi && pkg in selected,
                status = getString(if (bound) R.string.tm_bound else R.string.tm_unbound), onClick = {
                if (current()) {
                    if (multi) {
                        if (!selected.add(pkg)) selected.remove(pkg)
                    } else ui.expandedPackage = if (opened) null else pkg
                    render()
                }
            })
            if (multi && coui) emitCoui(com.mess1on.socfreqcap.coui.Entry(app.label, pkg, pkg=pkg,
                mark=true, checked=pkg in selected, click=item.onClick))
            else bookAppRow(this, item)
            if (opened) {
                if (binding && pkg in boundSet) {
                    body(this, getString(R.string.bind_profile))
                    profileThreadLines(this, ui.profile.appliedText, pkg, ui.topology)
                } else if (count == 0) body(this, getString(if (binding) R.string.bind_none else R.string.tm_builtin_only))
                if (binding && ui.gamesKnown) body(this, getString(if (app.game) R.string.bind_game else R.string.bind_daily))
                if (count > 0) threadLines(this, book, pkg, editable)
                if (editable) {
                    row(this, getString(R.string.tr_add), icon="add") { editThreadItem(book, pkg, -1) }
                    row(this, getString(R.string.tm_apply), icon="layers") { chooseThreadBatch(book, setOf(pkg)) }
                    if (count > 0) row(this, getString(R.string.tm_remove), icon="delete", tint=danger) {
                        previewThreadBatch(book, setOf(pkg), null)
                    }
                }
            }
        }
    }
    if (items.size > visible.size) button(getString(R.string.tr_more), secondary=true) { filter.shown+=24;render() }
}

internal fun MainActivity.editThreadItem(book: RuleBook, pkg: String, index: Int) {
    if (!pWritable || book.grant == null || status.ruleGrant(conf,true) != book.grant || policyData.ruleBook !== book) return
    if (index < 0 && book.rows.size >= RULE_LIMIT) return toast(getString(R.string.tm_limit))
    policyData.ruleBook = book.copy(index=if (index < 0) NEW_THREAD_RULE else index,item=book.rows.getOrNull(index) ?: ThreadRule(pkg=pkg))
    policyData.manager.expandedPackage = pkg.takeIf { it.isNotEmpty() }
    render(false)
}

private fun MainActivity.threadLines(box: LinearLayout, book: RuleBook, pkg: String, editable: Boolean) {
    val match = resources.getStringArray(R.array.tr_matches)
    val targets = resources.getStringArray(R.array.tr_targets)
    book.rows.forEachIndexed { i, rule ->
        if (rule.pkg != pkg) return@forEachIndexed
        val zone = targets.getOrNull(ruleTargets.indexOf(rule.target)) ?: "CPU ${rule.target}"
        val detail = match[rule.match.ordinal] + if (book.base.available(rule.target)) "" else " · ${getString(R.string.tr_none)}"
        row(box,rule.name.ifEmpty { match.first() },if (rule.name.isEmpty() && book.base.available(rule.target)) "" else detail,
            zone,enabled=editable,link=editable) { editThreadItem(book,pkg,i) }
    }
}

internal fun Fields.threadLayoutKey(): String {
    val tiers = listOf("CPU_PCT_LITTLE", "CPU_PCT_MID", "CPU_PCT_MID2", "CPU_PCT_BIG")
    val counts = tiers.mapNotNull { t -> this["coretier_$t"]?.split(',')?.count { it.isNotBlank() }?.takeIf { it > 0 } }
    return if (counts.size >= 2) counts.joinToString("+") else ""
}

/** 当前布局下该应用的有效规则：通用段加上匹配的布局段覆盖，同名模式以后者为准。 */
internal fun profileEffective(text: String, layout: String, pkg: String): LinkedHashMap<String, String> {
    val out = linkedMapOf<String, String>()
    var section: String? = null
    for (raw in text.lineSequence()) {
        val line = raw.trim()
        if (line.isEmpty() || line.startsWith('#')) continue
        if (line.startsWith('[') && line.endsWith(']')) {
            section = line.substring(1, line.length - 1).trim()
            continue
        }
        if (section != null && section != layout) continue
        val eq = line.indexOf('=')
        if (eq <= 0) continue
        val open = line.indexOf('{')
        if (open > 0 && open < eq) {
            val close = line.indexOf('}', open + 1)
            if (close < 0 || close > eq) continue
            if (line.substring(0, open).trim() != pkg) continue
            val pattern = line.substring(open + 1, close).trim()
            if (pattern.isEmpty()) continue
            out[pattern] = line.substring(close + 1).removePrefix("=").trim()
        } else {
            if (line.substring(0, eq).trim() != pkg) continue
            out[""] = line.substring(eq + 1).trim()
        }
    }
    return out
}

private fun MainActivity.threadCpuText(target: String, snap: RuleSnapshot?): String = when (target) {
    "system" -> getString(R.string.bind_system)
    "low", "nonpeak", "middle", "high", "peak" ->
        snap?.zones?.get(target)?.takeIf { it.isNotEmpty() && it != "-" }?.let { "CPU $it" }
            ?: getString(R.string.bind_no_cores)
    else -> "CPU $target"
}

private fun MainActivity.profileThreadLines(box: LinearLayout, text: String, pkg: String, snap: RuleSnapshot?) {
    val rules = profileEffective(text, status.threadLayoutKey(), pkg)
    val default = rules[""]
    val threads = rules.filterKeys { it.isNotEmpty() }
    if (default == null && threads.isEmpty()) {
        body(box, getString(R.string.bind_profile_default))
        return
    }
    if (default != null) row(box, getString(R.string.bind_default_threads), value = threadCpuText(default, snap), icon = "threads", enabled = false)
    body(box, getString(R.string.bind_profile_threads, threads.size))
    threads.forEach { (pattern, target) ->
        row(box, pattern, value = threadCpuText(target, snap), icon = "threads", enabled = false)
    }
}
