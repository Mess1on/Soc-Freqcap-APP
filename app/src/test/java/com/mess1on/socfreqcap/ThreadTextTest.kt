// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import org.junit.Assert.*
import org.junit.Test

class ThreadTextTest {
    private val header = "api=1\nstamp=${"1".repeat(64)}\npresent=0-7\nonline=0-7\n" +
        "low=0-5\nnonpeak=0-5\nmiddle=-\nhigh=6-7\npeak=6-7"
    private val first = "com.a|all|low"
    private val base = parseThreadRules("$header\nrule=$first")!!
    private val book = RuleBook(base, RuleGrant("123", CpuMode.LEGACY, "1", "0"))

    @Test fun parsesAllRowsOrNone() {
        val exact = ThreadRule("com.a", RuleMatch.EXACT, "渲染", "system")
        val prefix = ThreadRule("com.b", RuleMatch.PREFIX, "Job.", "0-1,6")
        val valid = "  $first\r\n\r\n${exact.wire()}\ncom.b|p:4a6f622e|6,0,1\t"
        assertEquals(base.rules + exact + prefix, base.checkThreadText(valid).rows)
        for (bad in listOf("# comment", "api=1", "rule=$first", "plain", "com.a|all|high", "com.b|all|middle",
            "com.b|p:ff|low", "com.b|e:1|low", "com.b|all|1,1", "com.b|all|8", "com.b|all|low|extra")) {
            val result = base.checkThreadText("$first\n\n$bad\r${exact.wire()}")
            assertNull(bad, result.rows)
            assertEquals(3, result.badLine)
        }
        val unavailable = "com.b|all|middle"
        val saved = parseThreadRules("$header\nrule=$unavailable")!!
        assertEquals(saved.rules + base.rules, saved.checkThreadText("$unavailable\n$first").rows)
    }

    @Test fun emptyIsNotAnErrorAndErrorsNeverBecomeEmpty() {
        for (raw in listOf("", " \t\r\n\r  ")) assertEquals(emptyList<ThreadRule>(), base.checkThreadText(raw).rows)
        assertNull(base.checkThreadText("\n?\n").rows)
        val state = ThreadTextState()
        state.bind(book)
        state.replace("")
        state.bind(book.copy())
        assertTrue(state.dirty(book))
        assertEquals("", state.text)
    }

    @Test fun fullDraftSurvivesRedrawButFollowsNewRows() {
        val rows = List(RULE_LIMIT) { ThreadRule("com.${"x".repeat(150)}$it", RuleMatch.EXACT, "RenderThread", "low") }
        val raw = rows.joinToString("\n") { it.wire() }
        val state = ThreadTextState()
        state.bind(book)
        assertEquals(first, state.text)
        state.replace(raw)
        state.bind(book.copy(index = 0))
        assertTrue(state.dirty(book))
        assertEquals(raw, state.text)
        assertEquals(rows, base.checkThreadText(state.text).rows)
        assertNull(base.checkThreadText("$raw\n$first").rows)
        val staged = book.copy(rows = rows)
        state.bind(staged)
        assertFalse(state.dirty(staged))
        state.replace("not a rule")
        state.bind(book)
        assertEquals(first, state.text)
        state.replace("?")
        state.reset()
        assertFalse(state.dirty(book))
        state.bind(book)
        assertEquals(first, state.text)
    }

    @Test fun searchIsCaseInsensitiveAndWrapsBothWays() {
        val s = ThreadTextState()
        s.replace("xxXXx\nXx")
        s.search("xx")
        assertEquals(3, s.count)
        assertEquals(0, s.offset)
        s.move(-1); assertEquals(6, s.offset)
        s.move(1); assertEquals(0, s.offset)
        s.move(1); assertEquals(2, s.offset)
        s.replace("no hits")
        s.move(1); assertNull(s.offset)
        s.search(""); assertEquals(0, s.count)
        s.reset(); assertEquals("", s.query)
    }

    @Test fun legacyBackupIsLosslessAndCappedAtFive() {
        val sep = "\n\u0001SF-BACKUP\u0001\n"
        val name = "2026年01月01日_13时04分05秒"
        var raw = "$name\n$first${sep}old\n"
        assertEquals(listOf(ThreadTextBackup(name, first), ThreadTextBackup("old", "")), threadBackups(raw))
        val draft = " $first\ninvalid\n\n"
        for (i in 1..6) raw = ThreadTextBackup("$i", draft).prependTo(raw)!!
        assertEquals((6 downTo 2).map { ThreadTextBackup("$it", draft) }, threadBackups(raw))
        assertEquals(emptyList<ThreadTextBackup>(), threadBackups(""))
        assertNull(ThreadTextBackup("tag", "one${sep}two").prependTo(raw))
        assertNull(ThreadTextBackup("tag", first).prependTo("broken"))
        assertNull(threadBackups("ok\n$first${sep}broken"))
    }
}
