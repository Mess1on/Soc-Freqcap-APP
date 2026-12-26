// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import org.junit.Assert.*
import org.junit.Test

class ThreadAllocConfTest {
    private val stamp = "1".repeat(64)
    private val raw = "api=1\nstamp=$stamp\npresent=0-7\nonline=0-7\n" +
        "low=0-5\nnonpeak=0-5\nmiddle=-\nhigh=6-7\npeak=6-7"
    private val cfg = fields("STRATEGY=cap\nTHREAD_ALLOC=0\nTHREAD_ALLOC_GAME=0")
    private val live = fields("pid=101\nalive=1\ndisabled=0\nstrat=0\ncap_only=1\nsf_options=1\ncpu_downonly=1\ncpu_control=downonly\nr4_threads=1\nta_rules_api=1")
    private val grant = live.ruleGrant(cfg)!!

    @Test fun sharedRulesRoundTrip() {
        val snap = parseThreadRules(raw)!!
        assertEquals((0..7).toSet(), snap.present)
        val rules = listOf(ThreadRule("com.a", target="nonpeak"),
            ThreadRule("com.a", RuleMatch.EXACT, "RenderThread", "system"),
            ThreadRule("com.a", RuleMatch.PREFIX, "Job.Worker", "6-7"))
        assertTrue(snap.accepts(rules))
        assertEquals(rules, parseThreadRules(raw + rules.joinToString("") { "\nrule=${it.wire()}" })!!.rules)
        assertNull(parseThreadRules(raw.replace("api=1", "api=2")))
        assertNull(parseThreadRules(raw.replace("peak=6-7", "peak=6-9")))
        assertNull(parseThreadRules(raw.replace("middle=-\n", "")))
        assertNull(parseThreadRules(raw.replace("online=0-7", "online=0-5")))
        assertNull(parseThreadRules("$raw\nrule=com.a|all|nonpeak\nrule=com.a|all|low"))
    }
    @Test fun cpuListsAndNamesAreStrict() {
        assertEquals("0-1,4,6-7", ruleCpus("4,0,1,6-7")!!.cpuText())
        assertEquals(setOf(7), ruleCpus("7"))
        for (s in listOf("-1", "64", "0-1,1", "0,", "3-1", "01", "0..2", "")) assertNull(ruleCpus(s))
        assertTrue(validComm("Job.Worker 2"))
        for (s in listOf("", "   ", "超长的中文线程名称", "bad\nname")) assertFalse(validComm(s))
        val r = ThreadRule("com.a", RuleMatch.EXACT, "测试", "system")
        assertEquals(r, parseThreadRules("$raw\nrule=${r.wire()}")!!.rules.single())
    }
    @Test fun missingZoneDoesNotLoseOrRedirectSavedRules() {
        val snap = parseThreadRules("$raw\nrule=com.a|all|middle")!!
        assertFalse(snap.available("middle"))
        assertTrue(snap.accepts(snap.rules + ThreadRule("com.b", target="high")))
        assertFalse(snap.accepts(snap.rules + ThreadRule("com.b", target="middle")))
        assertTrue(RuleBook(snap, grant, index=0).stage(true)!!.rows.isEmpty())
        val homogeneous = parseThreadRules(raw.replace("0-5", "-").replace("6-7", "-"))!!
        assertFalse(homogeneous.available("high"))
        assertTrue(homogeneous.available("system"))
        assertTrue(homogeneous.available("6"))
        assertFalse(homogeneous.available("8"))
    }
    @Test fun editsAreBoundedAndPreserveOtherRows() {
        val snap = parseThreadRules(raw)!!
        val rows = (0 until 128).map { ThreadRule("com.a", RuleMatch.EXACT, "t$it", "low") }
        assertTrue(snap.accepts(rows))
        assertFalse(snap.accepts(rows + ThreadRule("com.a", target="low")))
        val next = RuleBook(snap, grant, rows, rows[0].copy(target="6"), 0).stage()!!
        assertEquals(rows.drop(1), next.rows.drop(1))
        assertEquals("6", next.rows.first().target)
    }
    @Test fun presetsNeverEnableSwitches() {
        val keys = setOf("THREAD_MAINT", "THREAD_IO", "THREAD_RENDER", "THREAD_WORK", "THREAD_SCAN_SEC", "THREAD_DELAY_SEC")
        assertEquals(1, threadPlans.size)
        for (plan in threadPlans) assertEquals(keys, plan.keys)
    }
    @Test fun pendingAllowsEditingButNeverSubmitting() {
        val gap = live + ("cpu_control" to "pending")
        assertEquals(grant, gap.ruleGrant(cfg, draft=true))
        assertNull(gap.ruleGrant(cfg))
        assertNull((gap - "r4_threads").ruleGrant(cfg, draft=true))
        val snap = parseThreadRules(raw)!!
        val book = RuleBook(snap, grant, item=ThreadRule("com.a",target="7")).stage()!!
        for (st in listOf(gap, live + ("pid" to "104"), live + ("safemode" to "1"))) {
            assertNull(book.commit { args -> when(args.first()) {
                "conf_sync" -> cfg.entries.joinToString("\n") { "${it.key}=${it.value}" }
                "status" -> st.entries.joinToString("\n") { "${it.key}=${it.value}" }
                else -> error("unexpected write or read")
            } })
        }
    }
}
