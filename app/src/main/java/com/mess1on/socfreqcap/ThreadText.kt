// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import android.content.Context
import com.mess1on.socfreqcap.coui.Document
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun List<ThreadRule>.wireText() = joinToString("\n") { it.wire() }

internal class ThreadTextState {
    private var source: List<ThreadRule>? = null
    var text = ""
        private set
    var query = ""
        private set
    private var hits = emptyList<Int>()
    var index = -1
        private set
    val count get() = hits.size
    val offset get() = hits.getOrNull(index)

    fun reset() {
        source = null
        search("")
        text = ""
    }

    fun bind(book: RuleBook) {
        if (source == book.rows) return
        reset()
        source = book.rows.toList()
        text = book.rows.wireText()
    }

    fun dirty(book: RuleBook) = source == book.rows && text != book.rows.wireText()

    fun replace(raw: String) {
        text = raw
        search(query)
    }

    fun search(needle: String) {
        query = needle
        hits = if (needle.isEmpty()) emptyList() else buildList {
            var at = text.indexOf(needle, ignoreCase = true)
            while (at >= 0) {
                add(at)
                at = text.indexOf(needle, at + needle.length, ignoreCase = true)
            }
        }
        index = if (hits.isEmpty()) -1 else 0
    }

    fun move(step: Int) {
        if (hits.isNotEmpty()) index = (index + step).mod(hits.size)
    }
}

// Never treat a failed parse as an empty list. Feed only rule= values to the existing
// decoder; the device topology and stamp always come from the original snapshot.
internal data class ThreadTextCheck(val rows: List<ThreadRule>?, val badLine: Int = 0)

internal fun RuleSnapshot.checkThreadText(text: String): ThreadTextCheck {
    val header = buildString {
        append("api=1\nstamp=$stamp\npresent=${present.cpuText()}\nonline=${online.cpuText()}")
        for (zone in ruleZones) append("\n$zone=${zones[zone]}")
    }
    val result = mutableListOf<ThreadRule>()
    val seen = hashSetOf<Triple<String, RuleMatch, String>>()
    for ((i, raw) in text.lineSequence().withIndex()) {
        val line = raw.trim(' ', '\t')
        if (line.isEmpty()) continue
        // Package (160), two separators, match (32) and CPU mask (256).
        if (result.size == RULE_LIMIT || line.length > 450) return ThreadTextCheck(null, i + 1)
        val rule = parseThreadRules("$header\nrule=$line")?.rules?.singleOrNull()
        if (rule == null || !seen.add(rule.key) || (!available(rule.target) && rule !in rules)) {
            return ThreadTextCheck(null, i + 1)
        }
        result += rule
    }
    return ThreadTextCheck(result.takeIf { accepts(it) })
}

// thread_alloc/backups: keep the previous app's timestamps, exact draft and newest-first order.
private const val SEP = "\n\u0001SF-BACKUP\u0001\n"
internal data class ThreadTextBackup(val name: String, val text: String)

internal fun threadBackups(raw: String): List<ThreadTextBackup>? {
    if (raw.isEmpty()) return emptyList()
    return raw.split(SEP).map { entry ->
        val at = entry.indexOf('\n')
        if (at <= 0) return null
        ThreadTextBackup(entry.substring(0, at), entry.substring(at + 1))
    }
}

internal fun ThreadTextBackup.prependTo(raw: String): String? {
    if (name.isBlank() || name.any { it.isISOControl() } || text.any { it.isISOControl() && it !in "\n\r\t" }) return null
    val old = threadBackups(raw) ?: return null
    return (listOf(this) + old.take(4)).joinToString(SEP) { it.name + "\n" + it.text }
}

private const val FILE_NAME = "thread_rules.conf"

@Suppress("DEPRECATION")
private fun MainActivity.txt(zh: String, en: String) = if (resources.configuration.locale.language == "zh") zh else en

internal fun MainActivity.threadTextPage(
    book: RuleBook, state: ThreadTextState, editable: Boolean, stage: (List<ThreadRule>) -> Unit,
    reload: () -> Unit, save: (List<ThreadRule>) -> Unit,
) {
    state.bind(book)
    val from = epoch
    val text = state.text
    val check = book.base.checkThreadText(text)
    val rows = check.rows
    val dirty = state.dirty(book)
    val find = txt("搜索原文", "Find in text")
    val format = txt("整理", "Format")
    val backup = txt("备份", "Back up")
    val restore = txt("恢复", "Restore")
    val hint = txt("包名|匹配|目标", "package|match|target")
    val issue = txt("第 ${check.badLine} 行无效，请检查格式、重复匹配、分区和 128 条上限。",
        "Invalid line ${check.badLine}. Check syntax, duplicate matches, CPU groups and the 128-rule limit.")
    fun current() = from == epoch && !busy && policyData.ruleBook === book && state.text == text
    fun canEdit() = current() && editable && pWritable && book.grant != null && status.ruleGrant(conf, draft = true) == book.grant
    fun replace(next: String) {
        if (canEdit()) { state.replace(next); render() }
    }

    section(FILE_NAME, when {
        dirty -> txt("未暂存", "Unstaged")
        book.dirty -> getString(R.string.tr_pending)
        else -> getString(R.string.tr_count, book.rows.size)
    })
    if (editable) threadTools(listOf(format, getString(R.string.tr_reload), backup, restore)) { i ->
        if (current()) when (i) {
            0 -> if (rows == null) toast(issue) else replace(rows.wireText())
            1 -> reload()
            2 -> backupThreadText(text, backup)
            3 -> restoreThreadText(book.base, restore, ::replace)
        }
    }
    card {
        row(this, find, if (state.query.isEmpty()) "" else "⌕ ${state.query}",
            if (state.query.isEmpty()) "" else "${state.index + 1}/${state.count}", icon = "search") {
            input(find, "", state.query) { if (current()) { state.search(it); render() } }
        }
    }
    val at = state.offset
    if (state.query.isNotEmpty()) {
        if (at == null) note(txt("未找到匹配项", "No matches"))
        else threadTools(listOf(txt("上一条", "Previous"), txt("下一条", "Next"), txt("清除搜索", "Clear"))) { i ->
            if (i == 2) state.search("") else state.move(if (i == 0) -1 else 1)
            render()
        }
    }
    val preview = when {
        text.isEmpty() -> txt("暂无自定义规则", "No custom rules")
        at != null -> {
            val start = text.lastIndexOfAny(charArrayOf('\r', '\n'), at - 1) + 1
            val end = at + state.query.length
            val stop = text.indexOfAny(charArrayOf('\r', '\n'), end).let { if (it == -1) text.length else it }
            val line = text.substring(0, start).lineSequence().count()
            "L$line · ${at - start + 1}\n" + text.substring(start, at) + "【" + text.substring(at, end) + "】" + text.substring(end, stop)
        }
        else -> text.lineSequence().take(5).joinToString("\n").let { first ->
            if (first.length < text.length) "$first\n…" else first
        }
    }
    card {
        // Only the labelled preview is shortened. The multiline sheet always receives the full string.
        val excerpt = if (preview.length > 1200) preview.take(1200) + "…" else preview
        if (!emitCoui(Document(excerpt))) bodyText(this, excerpt, 14, ink)
        if (editable) row(this, txt("编辑原文", "Edit full text"), value = "${text.length}", icon = "edit") {
            input(FILE_NAME, hint, text, done = ::replace)
        }
        row(this, txt("查看完整原文", "View full text"), icon = "file", enabled = text.isNotEmpty()) {
            showText(FILE_NAME, text)
        }
    }
    if (rows == null) card { bodyText(this, issue, color = danger) }
    else if (rows.isEmpty() && (book.rows.isNotEmpty() || book.base.rules.isNotEmpty())) {
        card { bodyText(this, txt("保存空文本将移除所有自定义规则。", "Saving empty text removes all custom rules."), color = danger) }
    }
    if (editable) {
        val label = txt("暂存到规则列表", "Stage in rules list")
        button(label, dirty && rows != null, secondary = true) {
            if (rows != null && canEdit()) {
                if (rows.isEmpty() && book.rows.isNotEmpty()) {
                    ask(label, txt("清空待保存的规则列表？", "Clear the staged list?"), label) { if (canEdit()) stage(rows) }
                } else stage(rows)
            }
        }
        if (status.controlHandoff()) note(getString(R.string.ctrl_retry))
        val count = rows?.let { " · ${it.size}" }.orEmpty()
        button(getString(R.string.tr_save) + count, rows != null && rows != book.base.rules && status.ruleGrant(conf) == book.grant) {
            if (rows != null && canEdit()) save(rows)
        }
    }
    note(txt("每行一条：$hint。all 匹配应用；e: 精确匹配，p: 匹配前缀，冒号后填线程名的 UTF-8 小写十六进制。目标为 low、nonpeak、middle、high、peak、system 或 CPU 列表（如 0,2-4）。",
        "One $hint per line. Use all for an app, e: for exact or p: for prefix, followed by lowercase UTF-8 hex. Targets: low, nonpeak, middle, high, peak, system or CPU IDs (e.g. 0,2-4)."))
}

private fun MainActivity.backupThreadText(text: String, title: String) {
    val failed = txt("无法备份，请检查文本、旧备份或存储空间。", "Backup failed. Check text, previous backups and storage.")
    val saved = txt("已备份到本机，保留最近 5 份。", "Backed up locally. The latest five copies are kept.")
    fetch(title, {
        val prefs = getSharedPreferences("thread_alloc", Context.MODE_PRIVATE)
        val name = SimpleDateFormat("yyyy年MM月dd日_HH时mm分ss秒", Locale.ROOT).format(Date())
        val raw = prefs.getString("backups", "").orEmpty()
        val next = ThreadTextBackup(name, text).prependTo(raw)
        if (next != null && prefs.edit().putString("backups", next).commit()) saved else failed
    }) { toast(it) }
}

private fun MainActivity.restoreThreadText(base: RuleSnapshot, title: String, replace: (String) -> Unit) {
    fetch(title, { getSharedPreferences("thread_alloc", Context.MODE_PRIVATE).getString("backups", "").orEmpty() }) { raw ->
        val items = threadBackups(raw) ?: return@fetch toast(txt("备份格式损坏，未更改原文。", "Invalid backup archive. Text unchanged."))
        if (items.isEmpty()) return@fetch toast(txt("暂无本地备份", "No local backups"))
        choose(title, items.map { it.name }) { index ->
            val item = items.getOrNull(index) ?: return@choose
            val rows = base.checkThreadText(item.text).rows
            val summary = if (rows == null) txt("备份含无效规则，需修正后才能保存。", "Contains invalid rules. Fix them before saving.")
                else getString(R.string.tr_count, rows.size)
            val detail = txt("只替换编辑器中的原文，不写入模块。当前原文将被覆盖。", "Replace the current editor text only? No module changes.")
            ask(title, "${item.name}\n$summary\n$detail", title) { replace(item.text) }
        }
    }
}
