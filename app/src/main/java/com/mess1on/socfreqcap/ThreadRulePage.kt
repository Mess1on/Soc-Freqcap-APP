// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

private fun MainActivity.tr(id: Int) = getString(id)

// 不进入第二个页面：编辑中的规则是线程分配页上方的一张卡片。
internal fun MainActivity.threadRuleEditor(book: RuleBook, editable: Boolean) {
    if (!book.editing) return
    val data = policyData
    val item = book.item
    val snap = book.base
    val ui = data.manager
    fun update(next: ThreadRule) {
        if (data.ruleBook !== book) return
        data.ruleBook = book.copy(item = next)
        render()
    }
    val matches = resources.getStringArray(R.array.tr_matches).toList()
    val labels = resources.getStringArray(R.array.tr_targets).toList()
    val choices = labels.mapIndexed { i, label ->
        val zone = ruleZones.getOrNull(i)
        if (zone == null) label else "$label · ${snap.zones[zone]?.takeUnless { it == "-" } ?: tr(R.string.tr_none)}"
    }
    val manual = item.target !in ruleTargets
    val cores = ruleCpus(item.target).orEmpty()
    val at = if (manual) labels.lastIndex else ruleTargets.indexOf(item.target)
    section(tr(R.string.tr_edit))
    card {
        val label = installed.firstOrNull { it.first == item.pkg }?.second
        row(this, label ?: tr(R.string.tr_choose), item.pkg, icon = "app", enabled = editable, link = editable) {
            input(tr(R.string.tm_app_search), "应用名称或包名") { query ->
                val result = installed.filter { (pkg, name) ->
                    pkg.contains(query.trim(), true) || name.contains(query.trim(), true)
                }.take(30)
                if (result.isEmpty()) toast(tr(R.string.ia_empty))
                else choose(tr(R.string.tr_choose), result.map { "${it.second} · ${it.first}" }) { i ->
                    result.getOrNull(i)?.let { update(item.copy(pkg = it.first)) }
                }
            }
        }
        row(this, tr(R.string.tr_pkg), icon = "edit", enabled = editable, link = editable) {
            input(tr(R.string.tr_pkg), "com.example.app", item.pkg) { text ->
                if (studioTarget(text.trim())) update(item.copy(pkg = text.trim())) else toast(tr(R.string.tr_bad))
            }
        }
    }
    section(tr(R.string.tr_match))
    card {
        row(this, tr(R.string.tr_match), matches[item.match.ordinal], enabled = editable, link = editable) {
            choose(tr(R.string.tr_match), matches, item.match.ordinal) { i ->
                val mode = RuleMatch.entries[i]
                update(item.copy(match = mode, name = if (mode == RuleMatch.APP) "" else item.name))
            }
        }
        if (item.match != RuleMatch.APP) row(this, tr(R.string.tr_name), tr(R.string.tr_name_hint), item.name, enabled = editable, link = editable) {
            input(tr(R.string.tr_name), tr(R.string.tr_name_hint), item.name) { name ->
                if (validComm(name)) update(item.copy(name = name)) else toast(tr(R.string.tr_name_hint))
            }
        }
    }
    section(tr(R.string.tr_zone), "CPU ${snap.present.cpuText()}")
    card {
        row(this, tr(R.string.tr_zone), choices[at], icon = "cpu", enabled = editable, link = editable) {
            val usable = choices.indices.filter { i -> i == labels.lastIndex || snap.available(ruleTargets[i]) }
            choose(tr(R.string.tr_zone), usable.map { choices[it] }, usable.indexOf(at)) { i ->
                val original = usable.getOrNull(i) ?: return@choose
                val target = ruleTargets.getOrNull(original) ?: if (manual) item.target else ""
                update(item.copy(target = target))
            }
        }
        if (manual) row(this, tr(R.string.tr_range), tr(R.string.tr_cpu_hint), cores.cpuText(), enabled = editable, link = editable) {
            input(tr(R.string.tr_range), "0,2-4", cores.cpuText()) { raw ->
                val ids = ruleCpus(raw.trim())
                if (ids == null || !snap.present.containsAll(ids)) toast(tr(R.string.tr_bad))
                else update(item.copy(target = ids.cpuText()))
            }
        }
        if (manual) for (id in snap.present.sorted()) {
            val tier = ruleZones.filter { it == "low" || it == "middle" || it == "peak" }
                .firstOrNull { id in ruleCpus(snap.zones[it].orEmpty()).orEmpty() }
            val hint = if (id !in snap.online) tr(R.string.tr_offline) else labels.getOrNull(ruleZones.indexOf(tier)) ?: tr(R.string.tr_online)
            toggle(this, "CPU $id", hint, id in cores, editable && !busy) { on ->
                update(item.copy(target = (if (on) cores + id else cores - id).cpuText()))
            }
        }
    }
    if (book.duplicate()) note(tr(R.string.tr_duplicate))
    val valid = !busy && !book.duplicate() && item.pkg.isNotEmpty() && item.target.isNotEmpty() &&
        (item.match == RuleMatch.APP || validComm(item.name))
    button(tr(R.string.tr_stage), editable && valid) {
        val staged = book.stage() ?: return@button toast(tr(R.string.tr_bad))
        data.ruleBook = staged
        ui.expandedPackage = staged.rows.lastOrNull { it.pkg == item.pkg }?.pkg ?: ui.expandedPackage
        render(false)
        toast(tr(R.string.tr_pending))
    }
    if (book.index >= 0) button(tr(R.string.tr_delete), editable && !busy, true) {
        ask(tr(R.string.tr_delete), book.rows.getOrNull(book.index)?.pkg.orEmpty(), tr(R.string.tr_delete)) {
            val staged = book.stage(true) ?: return@ask
            data.ruleBook = staged
            render(false)
            toast(tr(R.string.tr_pending))
        }
    }
    button(tr(R.string.tr_cancel), !busy, true) {
        data.ruleBook = book.copy(index = -1, item = ThreadRule())
        render(false)
    }
    note(tr(if (status.threadBinding) R.string.bind_warning else R.string.tr_warning))
}
