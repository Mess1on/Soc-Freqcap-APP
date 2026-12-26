// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

internal const val RULE_LIMIT = 128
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
    fun accepts(next: List<ThreadRule>): Boolean = next.size <= RULE_LIMIT &&
        next.distinctBy { it.key }.size == next.size && next.all { decodeRule(it.wire(), present) == it }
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
    val zones = meta.filterKeys { it in ruleZones }.mapValues { (_, text) ->
        if (text == "-") text else {
            val ids = ruleCpus(text) ?: return null
            if (!present.containsAll(ids)) return null
            ids.cpuText()
        }
    }
    val rules = rows.map { decodeRule(it, present) ?: return null }
    if (rules.distinctBy { it.key }.size != rules.size) return null
    return RuleSnapshot(stamp, present, online, zones, rules)
}

// Bind a draft to the daemon and the saved switches, not to a transient foreground scene.
internal data class RuleGrant(val pid: String, val mode: CpuMode, val daily: String, val game: String)

internal fun Fields.ruleGrant(config: Fields): RuleGrant? {
    if (get("ta_rules_api") != "1" || !running() || get("disabled") != "0" || controlHandoff() ||
        number("pid") <= 1 || get("strat") != "0" || config["STRATEGY"] != "cap") return null
    if ((restrictedCpu() || get("cap_only") == "1") && !r4("r4_threads")) return null
    val daily = config["THREAD_ALLOC"] ?: return null
    // Thread rules are application-scoped. THREAD_ALLOC_GAME is retained in
    // the daemon config for backward compatibility but is not an app grant.
    if (daily !in listOf("0", "1")) return null
    return RuleGrant(getValue("pid"), cpuMode(), daily, "0")
}

internal data class RuleBook(
    val base: RuleSnapshot, val grant: RuleGrant, val rows: List<ThreadRule> = base.rules,
    val item: ThreadRule = ThreadRule(), val index: Int = -1,
) {
    val dirty get() = rows != base.rules
    val editing get() = item != (rows.getOrNull(index) ?: ThreadRule())
    fun duplicate() = rows.indices.any { it != index && rows[it].key == item.key }
    fun stage(remove: Boolean = false): RuleBook? {
        val next = rows.toMutableList()
        when {
            index == -1 && !remove -> next.add(item)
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
    if (!dirty || !base.accepts(rows)) return null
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

internal val threadPlans = listOf(
    threadPlan(0, 0, 0, 0, 8, 0),
    threadPlan(1, 1, 0, 0, 12, 2),
    threadPlan(2, 2, 1, 1, 4, 1),
    threadPlan(2, 2, 2, 2, 20, 0),
)
