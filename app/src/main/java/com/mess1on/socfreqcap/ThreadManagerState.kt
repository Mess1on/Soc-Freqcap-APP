// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

internal data class ThreadPackage(val pkg: String, val label: String, val system: Boolean, val game: Boolean, val installed: Boolean = true)
// 开关只写当前一项；不把高级调节、规则或另一个开关的草稿一起提交。
internal fun Fields.threadSwitchChange(config: Fields, key: String, on: Boolean): Fields? {
    if (key != "THREAD_ALLOC" && key != "THREAD_ALLOC_GAME") return null
    if (config["STRATEGY"] != "cap" || this["strat"] == "1" || !running() || controlHandoff()) return null
    if (config[key] != if (on) "0" else "1") return null
    val patch = mapOf(key to if (on) "1" else "0")
    if ((restrictedCpu() || this["cap_only"] == "1") && !restrictedSaveAllowed(config, patch)) return null
    return patch
}

internal class ThreadFilter {
    var query = ""
    var type = 0
    var configured = 0
    var shown = 24
    val selected = linkedSetOf<String>()
    var selecting = false
        private set
    fun selection(active: Boolean) {
        selecting = active
        selected.clear()
    }
    fun limitSelection(items: List<ThreadPackage>) {
        if (selected.isNotEmpty()) selected.retainAll(items.mapTo(hashSetOf()) { it.pkg })
    }
    fun filterBy(index: Int) {
        type = if (index in 1..4) index else 0
        configured = if (index in 5..6) index - 4 else 0
        shown = 24
        selected.clear()
    }
    val filterIndex get() = if (configured == 0) type else configured + 4
    fun choices(onlyRules: Boolean, gamesKnown: Boolean) = buildList {
        add(0)
        if (!onlyRules) { add(5); add(6) }
        if (gamesKnown) add(3)
        add(1); add(2)
        if (onlyRules) add(4)
    }
    fun match(app: ThreadPackage, rules: List<ThreadRule>, onlyRules: Boolean, bound: Boolean = false): Boolean {
        if (onlyRules && rules.isEmpty()) return false
        if (!onlyRules && (configured == 1 && !bound || configured == 2 && bound)) return false
        if (!when (type) {
            1 -> app.installed && !app.system
            2 -> app.installed && app.system
            3 -> app.game
            4 -> !app.installed
            else -> true
        }) return false
        return app.label.contains(query, true) || app.pkg.contains(query, true) ||
            (onlyRules && rules.any { it.name.contains(query, true) || it.target.contains(query, true) })
    }
}
internal val threadTabs = listOf("threads", "thread_apps", "thread_text")
internal class ThreadManagerState {
    var tab = "threads"
    var packages = emptyMap<String, ThreadPackage>()
    var games = emptySet<String>()
    var gamesKnown = false
    var loaded = false
    var catalogCount = 0
    var details = false
    var showConfig = false
    var showAdvanced = true
    var expandedPackage: String? = null
    var topology: RuleSnapshot? = null
    val apps = ThreadFilter()
    val rules = ThreadFilter()
    val text = ThreadTextState()
    val profile = ThreadProfileState()
    fun leaveSelection() {
        apps.selection(false)
        rules.selection(false)
        expandedPackage = null
    }
    fun discardBlocks() {
        leaveSelection()
        details = false
    }
    fun resetView() {
        leaveSelection()
        showConfig = false; showAdvanced = true; details = false; topology = null
    }
    fun app(pkg: String) = packages[pkg] ?: ThreadPackage(pkg, pkg, false, pkg in games, false)
    fun filtered(rows: List<ThreadRule>, onlyRules: Boolean): List<ThreadPackage> {
        val groups = rows.groupBy { it.pkg }
        val filter = if (onlyRules) rules else apps
        val bound = profile.packages
        val items = if (onlyRules) groups.keys.map(::app) else packages.values
        return items.filter { filter.match(it, groups[it.pkg].orEmpty(), onlyRules, it.pkg in bound || it.pkg in groups) }
            .sortedWith(compareBy<ThreadPackage>({ it.pkg !in bound && it.pkg !in groups }, { !it.game }, { it.system }, { it.label.lowercase() }, { it.pkg }))
    }
}
// 这些是用户主动套用的自定义规则草稿，不替代守护内置的按簇自动分配。
internal fun RuleSnapshot.threadTemplate(index: Int, pkg: String): List<ThreadRule>? {
    fun target(vararg zones: String) = zones.firstOrNull { available(it) } ?: ""
    val low = target("low", "nonpeak")
    val jobs = target("middle", "nonpeak")
    val high = target("high", "peak")
    val ui = ThreadRule(pkg, RuleMatch.EXACT, "RenderThread", "system")
    val disk = ThreadRule(pkg, RuleMatch.PREFIX, "arch_disk_io_", low)
    val entries = when (index) {
        0 -> listOf(ThreadRule(pkg, target="nonpeak"), ui, disk)
        1 -> listOf(ThreadRule(pkg, target=low), ui)
        2, 3 -> {
            val graphics = if (index == 3) target("peak", "high") else high
            listOf(ThreadRule(pkg, RuleMatch.EXACT, "RHIThread", graphics),
                ThreadRule(pkg, RuleMatch.PREFIX, "UnityGfx", graphics),
                ThreadRule(pkg, RuleMatch.PREFIX, "Job.Worker", jobs),
                ThreadRule(pkg, RuleMatch.PREFIX, "Job.worker", jobs))
        }
        else -> return null
    }
    return entries.takeIf { accepts(it) }
}

// 默认合并同一匹配项，不覆盖用户对其他线程的调整；明确选择删除才移除整包。
internal fun RuleBook.batch(packages: Set<String>, template: Int?, replace: Boolean = false): List<ThreadRule>? {
    if (packages.isEmpty()) return null
    if (template == null) return rows.filterNot { it.pkg in packages }
    if (packages.size > RULE_LIMIT) return null
    val added = packages.sorted().flatMap { base.threadTemplate(template, it) ?: return null }
    val keys = added.mapTo(hashSetOf()) { it.key }
    val result = rows.filterNot { if (replace) it.pkg in packages else it.key in keys } + added
    if (result.size == rows.size && result.toSet() == rows.toSet()) return rows
    return result.takeIf { base.accepts(it) }
}
