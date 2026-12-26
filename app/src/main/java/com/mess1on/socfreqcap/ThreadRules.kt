// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

internal const val RULE_LIMIT = 128
internal const val NEW_THREAD_RULE = -2 // -1 表示未打开编辑器
internal val ruleZones = listOf("low", "nonpeak", "middle", "high", "peak")
internal val ruleTargets = ruleZones + "system"
private const val HEX = "0123456789abcdef"
private val cpuNumber = Regex("0|[1-9][0-9]?")
private val ruleStamp = Regex("[0-9a-f]{64}")

internal fun ruleCpus(text: String): Set<Int>? {
    if (text.length !in 1..256) return null
    val ids = sortedSetOf<Int>()
    for (part in text.split(',')) {
        val left = part.substringBefore('-')
        val right = part.substringAfter('-')
        if (!cpuNumber.matches(left) || !cpuNumber.matches(right)) return null
        val start = left.toInt()
        val end = right.toInt()
        if (end !in start..63) return null
        for (id in start..end) if (!ids.add(id)) return null
    }
    return ids
}

internal fun Set<Int>.cpuText(): String = buildString {
    val ids = this@cpuText.sorted()
    var i = 0
    while (i < ids.size) {
        val start = ids[i++]
        if (isNotEmpty()) append(',')
        append(start)
        while (i < ids.size && ids[i] == ids[i - 1] + 1) i++
        if (ids[i - 1] > start) append('-').append(ids[i - 1])
    }
}

internal enum class RuleMatch(val code: String) { APP("all"), EXACT("e:"), PREFIX("p:") }

internal fun validComm(name: String): Boolean = name.isNotBlank() && name.length in 1..15 && name.none { it.isISOControl() } &&
    name.encodeToByteArray().let { it.size <= 15 && it.decodeToString() == name }

internal data class ThreadRule(
    val pkg: String = "", val match: RuleMatch = RuleMatch.APP, val name: String = "", val target: String = "",
) {
    val key get() = Triple(pkg, match, name)
    fun wire(): String {
        val hex = buildString {
            for (byte in name.encodeToByteArray()) {
                append(HEX[(byte.toInt() and 255) ushr 4]); append(HEX[byte.toInt() and 15])
            }
        }
        return "$pkg|${match.code}$hex|$target"
    }
}

private fun decodeRule(line: String, present: Set<Int>): ThreadRule? {
    val parts = line.split('|')
    if (parts.size != 3 || !studioTarget(parts[0])) return null
    val (pkg, token, target) = parts
    val match = RuleMatch.entries.firstOrNull { token.startsWith(it.code) } ?: return null
    val hex = token.removePrefix(match.code)
    val name = if (match == RuleMatch.APP) {
        if (hex.isNotEmpty()) return null
        ""
    } else {
        if (hex.length !in 2..30 || hex.length % 2 != 0 || hex.any { it !in HEX }) return null
        val bytes = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val text = bytes.decodeToString()
        if (!validComm(text) || !bytes.contentEquals(text.encodeToByteArray())) return null
        text
    }
    val canonical = if (target in ruleTargets) target else {
        val cores = ruleCpus(target) ?: return null
        if (!present.containsAll(cores)) return null
        cores.cpuText()
    }
    return ThreadRule(pkg, match, name, canonical)
}

internal data class RuleSnapshot(
    val stamp: String, val present: Set<Int>, val online: Set<Int>, val zones: Fields, val rules: List<ThreadRule>,
) {
    fun available(target: String) = when (target) {
        "system" -> true
        in ruleZones -> zones[target]?.let { it != "-" } == true
        else -> ruleCpus(target)?.let { present.containsAll(it) } == true
    }
    fun accepts(next: List<ThreadRule>): Boolean = next.size <= RULE_LIMIT &&
        next.distinctBy { it.key }.size == next.size && next.all {
            decodeRule(it.wire(), present) == it && (available(it.target) || it in rules)
        }
}

// A malformed row invalidates the whole snapshot: a partial list must never replace the file.
internal fun parseThreadRules(raw: String): RuleSnapshot? {
    val meta = mutableMapOf<String, String>()
    val rows = mutableListOf<String>()
    for (line in raw.trimEnd('\n', '\r').lineSequence()) {
        if ('=' !in line) return null
        val key = line.substringBefore('=')
        val value = line.substringAfter('=')
        if (key == "rule") {
            if (rows.size >= RULE_LIMIT) return null
            rows += value
        } else {
            if (key !in ruleZones && key !in listOf("api", "stamp", "present", "online")) return null
            if (meta.put(key, value) != null) return null
        }
    }
    if (meta["api"] != "1") return null
    val stamp = meta["stamp"]?.takeIf(ruleStamp::matches) ?: return null
    val present = ruleCpus(meta["present"].orEmpty()) ?: return null
    val online = ruleCpus(meta["online"].orEmpty()) ?: return null
    if (!present.containsAll(online)) return null
    if (!meta.keys.containsAll(ruleZones)) return null
    val zones = meta.filterKeys { it in ruleZones }.mapValues { (_, text) ->
        if (text == "-") text else {
            val ids = ruleCpus(text) ?: return null
            if (!online.containsAll(ids)) return null
            ids.cpuText()
        }
    }
    val rules = rows.map { decodeRule(it, present) ?: return null }
    if (rules.distinctBy { it.key }.size != rules.size) return null
    return RuleSnapshot(stamp, present, online, zones, rules)
}

// Bind a draft to the daemon and the saved switches, not to a transient foreground scene.
internal data class RuleGrant(val pid: String, val mode: CpuMode, val daily: String, val game: String)

internal fun Fields.ruleGrant(config: Fields, draft: Boolean = false): RuleGrant? {
    if (get("ta_rules_api") != "1" || !running() || get("disabled") != "0" || (!draft && controlHandoff()) ||
        number("pid") <= 1 || get("strat") != "0" || config["STRATEGY"] != "cap") return null
    val supported = if (draft) offersControl("r4_threads") else r4("r4_threads")
    if ((restrictedCpu() || get("cap_only") == "1") && !supported) return null
    val daily = config["THREAD_ALLOC"] ?: return null
    val game = config["THREAD_ALLOC_GAME"] ?: return null
    if (daily !in listOf("0", "1") || game !in listOf("0", "1")) return null
    return RuleGrant(getValue("pid"), cpuMode(), daily, game)
}

internal data class RuleBook(
    val base: RuleSnapshot, val grant: RuleGrant?, val rows: List<ThreadRule> = base.rules,
    val item: ThreadRule = ThreadRule(), val index: Int = -1,
) {
    val dirty get() = rows != base.rules
    val editing get() = index != -1 || item != ThreadRule()
    fun duplicate() = rows.indices.any { it != index && rows[it].key == item.key }
    fun stage(remove: Boolean = false): RuleBook? {
        val next = rows.toMutableList()
        when {
            (index == -1 || index == NEW_THREAD_RULE) && !remove -> next.add(item)
            index !in rows.indices -> return null
            remove -> next.removeAt(index)
            else -> next[index] = item
        }
        if (!base.accepts(next)) return null
        return copy(rows = next, item = ThreadRule(), index = -1)
    }
}

// Never retry a write. A concurrent edit between this check and set is covered by the original stamp.
internal fun RuleBook.commit(api: (List<String>) -> String): RuleSnapshot? {
    if (grant == null || !dirty || !base.accepts(rows)) return null
    val config = fields(api(listOf("conf_sync")))
    if (fields(api(listOf("status"))).ruleGrant(config) != grant) return null
    if (parseThreadRules(api(listOf("thread_rules_get"))) != base) return null
    val reply = api(listOf("thread_rules_set", base.stamp) + rows.map { it.wire() })
    val after = parseThreadRules(api(listOf("thread_rules_get"))) ?: return null
    if (reply != "OK ${rows.size}" || after.stamp == base.stamp || after.present != base.present || after.rules != rows) return null
    return after
}

internal fun threadPlan(maint: Int, io: Int, render: Int, work: Int, scan: Int, delay: Int) = mapOf(
    "THREAD_MAINT" to maint, "THREAD_IO" to io, "THREAD_RENDER" to render, "THREAD_WORK" to work,
    "THREAD_SCAN_SEC" to scan, "THREAD_DELAY_SEC" to delay,
)

internal val threadTemplates = listOf(
    ThreadRule(target = "nonpeak"),
    ThreadRule(match = RuleMatch.PREFIX, name = "arch_disk_io_", target = "low"),
    ThreadRule(match = RuleMatch.EXACT, name = "RHIThread", target = "high"),
    ThreadRule(match = RuleMatch.PREFIX, name = "Job.Worker", target = "nonpeak"),
    ThreadRule(match = RuleMatch.EXACT, name = "RenderThread", target = "system"),
)

// 唯一内置方案：按实际核心簇和负载选核，用户只在需要时覆盖下方参数。
internal val threadPlans = listOf(threadPlan(0, 0, 0, 0, 8, 0))
