// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

internal fun MainActivity.chooseThreadBatch(book: RuleBook, packages: Set<String>) {
    val labels = resources.getStringArray(R.array.tm_templates)
    val available = labels.indices.filter { book.base.threadTemplate(it, packages.first()) != null }
    if (available.isEmpty()) return toast(getString(R.string.tr_none))
    choose(getString(R.string.tm_apply), available.map { labels[it] }) { i ->
        val index = available.getOrNull(i) ?: return@choose
        if (book.rows.any { it.pkg in packages }) {
            choose(getString(R.string.tm_when_exists),resources.getStringArray(R.array.tm_modes).toList(),0) { mode ->
                previewThreadBatch(book,packages,index,replace = mode == 1)
            }
        } else previewThreadBatch(book,packages,index)
    }
}

internal fun MainActivity.previewThreadBatch(book: RuleBook, packages: Set<String>, template: Int?, replace: Boolean = false) {
    val data = policyData
    if (book.grant == null || !pWritable || data.ruleBook !== book || status.ruleGrant(conf,true) != book.grant) return
    if (packages.isEmpty()) return toast(getString(R.string.tm_same))
    val next = book.batch(packages,template,replace) ?: return toast(getString(R.string.tm_limit))
    if (next == book.rows) return toast(getString(R.string.tm_same))
    val added = next - book.rows.toSet()
    val removed = book.rows - next.toSet()
    val names = resources.getStringArray(R.array.tr_targets)
    val matches = resources.getStringArray(R.array.tr_matches)
    val summary = buildString {
        appendLine(getString(R.string.tm_change,packages.size,added.size,removed.size))
        appendLine(packages.take(3).joinToString("、") { data.manager.app(it).label } + if(packages.size>3) "…" else "")
        if (template != null) {
            appendLine()
            for (row in book.base.threadTemplate(template,packages.first()).orEmpty()) {
                val index = ruleTargets.indexOf(row.target)
                val cpus = book.base.zones[row.target]?.let { " · CPU $it" }.orEmpty()
                appendLine("${row.name.ifBlank { matches[0] }}${if(row.match==RuleMatch.PREFIX) "*" else ""} → ${names.getOrNull(index) ?: row.target}$cpus")
            }
            if (replace) appendLine(getString(R.string.tm_replace_warning))
        }
        append("\n" + getString(R.string.tm_preview_hint))
    }
    val from = epoch
    ask(if (template == null) getString(R.string.tm_remove) else resources.getStringArray(R.array.tm_templates)[template],
        summary,getString(R.string.tr_stage)) {
        if (data === policyData && from == epoch && data.ruleBook === book && pWritable && status.ruleGrant(conf,true)==book.grant) {
            data.ruleBook = book.copy(rows=next)
            data.manager.leaveSelection()
            render(false);toast(getString(R.string.tr_pending))
        }
    }
}
