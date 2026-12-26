// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import com.mess1on.socfreqcap.coui.Entry

private fun MainActivity.tr(id: Int) = getString(id)
private fun MainActivity.openRules() {
    val state = policyData
    val grant = status.ruleGrant(conf) ?: return toast(tr(R.string.tr_unavailable))
    fetch(tr(R.string.tr_load), { api("thread_rules_get") }) { raw ->
        val base = parseThreadRules(raw)
        if (base == null || state !== policyData || status.ruleGrant(conf) != grant) {
            toast(tr(R.string.tr_invalid)); render()
        } else {
            state.ruleBook = RuleBook(base, grant)
            if (route == "thread_rules") render(false) else go("thread_rules", tr(R.string.tr_title))
        }
    }
}

internal fun MainActivity.threadRulesEntry() {
    val available = status.ruleGrant(conf) != null
    val book = policyData.ruleBook
    val desc = when {
        !available -> tr(if (status.controlHandoff()) R.string.ctrl_settling else R.string.tr_unavailable)
        else -> tr(R.string.tr_entry) + "\n" + getString(R.string.tr_summary, status["ta_rules_count"] ?: "—", status["ta_custom"] ?: "—")
    }
    card {
        row(this, tr(R.string.tr_title), desc, if (book?.dirty == true) tr(R.string.tr_pending) else "",
            icon = "cpu", enabled = pWritable && available, link = true) {
            if (book?.dirty == true) go("thread_rules", tr(R.string.tr_title)) else openRules()
        }
    }
}

internal fun MainActivity.interceptRuleBack(): Boolean {
    if (busy) return true
    val state = policyData
    val b = state.ruleBook ?: return false
    if (route == "rule_apps") return false
    val edit = route == "rule_edit"
    if (if (edit) b.editing else b.dirty) {
        val page = route
        ask(tr(R.string.tr_discard), tr(R.string.tr_discard_hint), tr(R.string.tr_discard)) {
            if (page == route && state.ruleBook === b) {
                state.ruleBook = if (edit) b.copy(item = ThreadRule(), index = -1) else null
                back()
            }
        }
        return true
    }
    if (!edit) {
        state.ruleBook = null
        state.ruleQuery = ""
    }
    return false
}

internal fun MainActivity.threadRulesPage() {
    val data = policyData
    val book = data.ruleBook
    if (book == null || status.ruleGrant(conf) != book.grant) {
        note(tr(R.string.tr_invalid))
        if (route == "thread_rules") button(tr(R.string.tr_reload), pWritable && status.ruleGrant(conf) != null) {
            if (book?.dirty == true) ask(tr(R.string.tr_discard), tr(R.string.tr_discard_hint), tr(R.string.tr_reload)) { openRules() }
            else openRules()
        }
        return
    }
    if (route == "rule_apps") {
        val apps = installed.filter { (pkg,label) -> pkg.contains(data.ruleQuery,true) || label.contains(data.ruleQuery,true) }
        if (!coui) card {
            row(this,tr(R.string.tr_query), value=data.ruleQuery,icon="search") {
                input(tr(R.string.tr_query),"",data.ruleQuery) { data.ruleQuery=it.trim();data.ruleShown=32;render(false) }
            }
        }
        if (apps.isNotEmpty()) card {
            for ((pkg,label) in if (coui) apps else apps.take(data.ruleShown)) {
                val select = {
                    if (data.ruleBook === book && route == "rule_apps") {
                        data.ruleBook = book.copy(item=book.item.copy(pkg=pkg));back()
                    }
                }
                if (!emitCoui(Entry(label,pkg,pkg=pkg,click=select))) row(this,label,pkg,icon="app",action=select)
            }
        }
        if (!coui && apps.size>data.ruleShown) button(tr(R.string.tr_more)) { data.ruleShown+=32;render() }
        button(tr(R.string.tr_reload),pWritable,true) { loadApps() }
        return
    }
    if (route == "rule_edit") return editRule(book)
    val appFilter = data.ruleQuery.takeIf(::validPackage)
    val matches = resources.getStringArray(R.array.tr_matches)
    val targets = resources.getStringArray(R.array.tr_targets)
    fun edit(i:Int) {
        data.ruleBook=book.copy(index=i,item=book.rows.getOrNull(i) ?: ThreadRule())
        go("rule_edit",tr(R.string.tr_edit))
    }
    section(getString(R.string.tr_count,book.rows.size),if(book.dirty)tr(R.string.tr_pending) else "")
    card {
        row(this,tr(R.string.tr_add), if (appFilter != null) "" else if(book.rows.isEmpty())tr(R.string.tr_empty) else "",icon="add",enabled=book.rows.size<RULE_LIMIT,link=true){
            if (appFilter != null) {
                data.ruleBook = book.copy(index=-1, item=ThreadRule(pkg=appFilter))
                go("rule_edit",tr(R.string.tr_edit))
            } else edit(-1)
        }
        book.rows.forEachIndexed { i,r ->
            if (appFilter != null && r.pkg != appFilter) return@forEachIndexed
            val label = installed.firstOrNull { it.first == r.pkg }?.second ?: r.pkg
            val detail = matches[r.match.ordinal] + if(r.name.isEmpty())"" else " · ${r.name}"
            val value = targets.getOrNull(ruleTargets.indexOf(r.target)) ?: "CPU ${r.target}"
            row(this,label,if(label==r.pkg)detail else "${r.pkg}\n$detail",value,link=true){edit(i)}
        }
    }
    if (book.dirty) {
        button(tr(R.string.tr_save),pWritable) {
            ask(getString(R.string.tr_apply,book.rows.size),tr(R.string.tr_warning)+"\n"+tr(R.string.tr_notice),tr(R.string.tr_save)) {
                if (!started || route!="thread_rules" || !pWritable || data.ruleBook !== book) return@ask
                var verified:RuleSnapshot?=null
                fetch(tr(R.string.tr_save),{
                    verified=book.commit { api(*it.toTypedArray()) };""
                }) {
                    val result=verified
                    if(result==null) toast(tr(R.string.tr_invalid)) else {
                        data.ruleBook=RuleBook(result,book.grant);toast(tr(R.string.tr_saved))
                    }
                    render()
                }
            }
        }
        button(tr(R.string.tr_discard),!busy,true) {data.ruleBook=RuleBook(book.base,book.grant);render()}
    } else button(tr(R.string.tr_reload),pWritable,true){openRules()}
    if (appFilter != null) note(tr(R.string.tr_app_only))
    note(tr(R.string.tr_priority));note(tr(R.string.tr_notice))
}

private fun MainActivity.editRule(book: RuleBook) {
    val data = policyData
    val item = book.item
    val snap = book.base
    fun update(next:ThreadRule) {
        if (data.ruleBook !== book || route!="rule_edit") return
        data.ruleBook=book.copy(item=next);render()
    }
    val matches = resources.getStringArray(R.array.tr_matches).toList()
    val labels = resources.getStringArray(R.array.tr_targets).toList()
    val choices = labels.mapIndexed { i,label ->
        val zone = ruleZones.getOrNull(i)
        if(zone==null) label else "$label · ${snap.zones[zone]?.takeUnless { it=="-" } ?: tr(R.string.tr_none)}"
    }
    val manual = item.target !in ruleTargets
    val cores = ruleCpus(item.target).orEmpty()
    val at = if(manual) labels.lastIndex else ruleTargets.indexOf(item.target)
    section(tr(R.string.tr_app))
    card {
        val label=installed.firstOrNull { it.first==item.pkg }?.second
        row(this,label ?: tr(R.string.tr_choose),item.pkg,icon="app",link=true) {
            data.ruleQuery="";data.ruleShown=32;go("rule_apps",tr(R.string.tr_choose))
            if(installed.isEmpty())loadApps()
        }
        row(this,tr(R.string.tr_pkg),icon="edit") {
            input(tr(R.string.tr_pkg),"com.example.app",item.pkg){ text ->
                if(studioTarget(text.trim()))update(item.copy(pkg=text.trim())) else toast(tr(R.string.tr_bad))
            }
        }
    }
    section(tr(R.string.tr_match))
    card {
        row(this,tr(R.string.tr_preset),tr(R.string.tr_template_hint),icon="layers") {
            choose(tr(R.string.tr_preset),resources.getStringArray(R.array.tr_templates).toList()) { i ->
                val template=threadTemplates.getOrNull(i) ?: return@choose
                update(template.copy(pkg=item.pkg))
            }
        }
        row(this,tr(R.string.tr_match),value=matches[item.match.ordinal]) {
            choose(tr(R.string.tr_match),matches,item.match.ordinal) { i ->
                val mode=RuleMatch.entries[i]
                update(item.copy(match=mode,name=if(mode==RuleMatch.APP)"" else item.name))
            }
        }
        if(item.match!=RuleMatch.APP)row(this,tr(R.string.tr_name),tr(R.string.tr_name_hint),item.name) {
            input(tr(R.string.tr_name),tr(R.string.tr_name_hint),item.name){name ->
                if(validComm(name)) update(item.copy(name=name)) else toast(tr(R.string.tr_name_hint))
            }
        }
    }
    section(tr(R.string.tr_zone),"CPU ${snap.present.cpuText()}")
    card {
        row(this, tr(R.string.tr_zone),choices[at],icon="cpu") {
            choose(tr(R.string.tr_zone),choices,at) { i ->
                val target=ruleTargets.getOrNull(i).orEmpty()
                if(target in ruleZones && snap.zones[target].let { it==null || it=="-" }) toast(tr(R.string.tr_none))
                else update(item.copy(target=target))
            }
        }
        if(manual) {
            row(this,tr(R.string.tr_range),tr(R.string.tr_cpu_hint),cores.cpuText()) {
                input(tr(R.string.tr_range),"0,2-4",cores.cpuText()) { raw ->
                    val ids=ruleCpus(raw.trim())
                    if(ids==null || !snap.present.containsAll(ids)) toast(tr(R.string.tr_bad))
                    else update(item.copy(target=ids.cpuText()))
                }
            }
            for(id in snap.present.sorted()) {
                val tier=ruleZones.filter { it=="low" || it=="middle" || it=="peak" }.firstOrNull { id in ruleCpus(snap.zones[it].orEmpty()).orEmpty() }
                val hint=if(id !in snap.online)tr(R.string.tr_offline) else labels.getOrNull(ruleZones.indexOf(tier)) ?: tr(R.string.tr_online)
                toggle(this,"CPU $id",hint,id in cores,!busy) { on ->
                    update(item.copy(target=(if(on)cores+id else cores-id).cpuText()))
                }
            }
        }
    }
    if(book.duplicate())note(tr(R.string.tr_duplicate))
    button(tr(R.string.tr_stage),!busy && !book.duplicate() && book.editing && item.pkg.isNotEmpty() && item.target.isNotEmpty() && (item.match==RuleMatch.APP || validComm(item.name))) {
        val staged=book.stage() ?: return@button toast(tr(R.string.tr_bad))
        data.ruleBook=staged;back()
    }
    if(book.index>=0)button(tr(R.string.tr_delete),!busy,true) {
        ask(tr(R.string.tr_delete),book.rows[book.index].pkg,tr(R.string.tr_delete)) {
            data.ruleBook=book.stage(true) ?: return@ask;back()
        }
    }
    note(tr(R.string.tr_warning))
}
