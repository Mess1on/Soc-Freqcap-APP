// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import org.junit.Assert.*
import org.junit.Test

class ThreadManagerTest {
    private val snap = RuleSnapshot("a".repeat(64),(0..7).toSet(),(0..7).toSet(),
        mapOf("low" to "0-5", "nonpeak" to "0-5", "middle" to "-", "high" to "6-7", "peak" to "6-7"),emptyList())
    private val existing = listOf(ThreadRule("app.one",RuleMatch.EXACT,"Main","system"),
        ThreadRule("app.two", target="6"), ThreadRule("app.one", target="7"))
    private val book = RuleBook(snap.copy(rules=existing),null)
    @Test fun threadAllocationIsOnePageAndOldRoutesCollapseToIt() {
        assertEquals("thread_apps", restoredRoute("thread_status"))
        assertEquals("thread_apps", restoredRoute("cfg_threads"))
        for (old in listOf("thread_manage", "thread_rules", "rule_edit", "rule_apps"))
            assertEquals("thread_apps", restoredRoute(old))
        assertEquals("thread_text", restoredRoute("thread_text"))
        assertEquals("thread_apps", restoredRoute("thread_apps"))
        val n = Navigation(); n.open("features"); n.open("threads")
        assertEquals("threads", n.route); assertEquals(2, n.history.size)
        assertTrue("threads".isControlPage())
    }
    @Test fun firstPageTogglesOneSwitchWithoutRulesOrAdvancedApi() {
        val live=fields("alive=1\npid=16073\nstrat=0\ncap_only=1\ncpu_downonly=1\ncpu_control=downonly\nr4_threads=1\ndisabled=0")
        val cfg=fields("STRATEGY=cap\nTHREAD_ALLOC=1\nTHREAD_ALLOC_GAME=0\nTHREAD_SCAN_SEC=8")
        assertEquals(mapOf("THREAD_ALLOC" to "0"),live.threadSwitchChange(cfg,"THREAD_ALLOC",false))
        assertEquals(mapOf("THREAD_ALLOC_GAME" to "1"),live.threadSwitchChange(cfg,"THREAD_ALLOC_GAME",true))
        assertNull(live.threadSwitchChange(cfg,"THREAD_ALLOC",true))
        assertNull(live.threadSwitchChange(cfg,"THREAD_SCAN_SEC",true))
        assertNull(live.threadSwitchChange(cfg - "THREAD_ALLOC_GAME","THREAD_ALLOC_GAME",true))
        for (st in listOf(live - "r4_threads", live + ("strat" to "1"), live + ("cpu_control" to "pending"),
            live + ("paused" to "1"),live + ("handoff_pending" to "1"),live + ("disabled" to "1"))) {
            assertNull(st.threadSwitchChange(cfg,"THREAD_ALLOC_GAME",true))
        }
    }
    @Test fun singleFilterAndScopedMultiSelection() {
        val f=ThreadFilter()
        assertFalse(f.selecting)
        assertEquals(listOf(0,5,6,3,1,2),f.choices(false,true))
        assertEquals(listOf(0,1,2,4),f.choices(true,false))
        f.filterBy(5);assertEquals(1,f.configured)
        f.filterBy(3);assertEquals(0,f.configured);assertEquals(3,f.filterIndex)
        f.selection(true);f.selected.addAll(listOf("app.a","app.b"))
        f.limitSelection(listOf(ThreadPackage("app.b","B",false,false)))
        assertEquals(setOf("app.b"),f.selected)
        f.selection(false);assertTrue(f.selected.isEmpty());assertFalse(f.selecting)
    }
    @Test fun boundThreadsUseCurrentLayoutAndCpuRanges() {
        val text = "app.one=nonpeak\napp.one{UnityMain}=peak\napp.one{Job.*}=low\napp.one{Old}=middle\n[6+2]\napp.one{Job.*}=3-5\napp.one{UnityMain}=6-7\n[4+4]\napp.one{Job.*}=0-3\n"
        val six = profileEffective(text, "6+2", "app.one")
        assertEquals(mapOf("" to "nonpeak", "UnityMain" to "6-7", "Job.*" to "3-5", "Old" to "middle"), six)
        assertEquals("0-3", profileEffective(text, "4+4", "app.one")["Job.*"])
        assertEquals("peak", profileEffective(text, "4+4", "app.one")["UnityMain"])
        assertEquals("nonpeak", profileEffective(text, "", "app.one")[""])
        assertTrue(profileEffective(text, "6+2", "app.two").isEmpty())
        val st = mapOf("coretier_CPU_PCT_BIG" to "6,7", "coretier_CPU_PCT_MID2" to "", "coretier_CPU_PCT_MID" to "", "coretier_CPU_PCT_LITTLE" to "0,1,2,3,4,5")
        assertEquals("6+2", st.threadLayoutKey())
        assertEquals("4+3+1", mapOf("coretier_CPU_PCT_BIG" to "7", "coretier_CPU_PCT_MID2" to "", "coretier_CPU_PCT_MID" to "4,5,6", "coretier_CPU_PCT_LITTLE" to "0,1,2,3").threadLayoutKey())
        assertEquals("", mapOf("coretier_CPU_PCT_BIG" to "0-7").threadLayoutKey())
    }
    @Test fun packageSearchAndRuleFilterAreIndependent() {
        val ui=ThreadManagerState()
        ui.packages=listOf(ThreadPackage("app.one","游戏演示",false,true),ThreadPackage("app.sys","相册",true,false)).associateBy { it.pkg }
        ui.apps.configured=2
        assertEquals(listOf("app.sys"),ui.filtered(existing,false).map { it.pkg })
        ui.apps.type=3;assertTrue(ui.filtered(existing,false).isEmpty())
        ui.apps.configured=0;assertEquals("app.one",ui.filtered(existing,false).single().pkg)
        ui.rules.type=4;assertEquals("app.two",ui.filtered(existing,true).single().pkg)
        ui.rules.type=0;ui.rules.query="main";assertEquals("app.one",ui.filtered(existing,true).single().pkg)
        assertTrue(ui.apps.query.isEmpty())
    }
    @Test fun mergingPreservesUnrelatedManualOverridesAndRemovalIsScoped() {
        val pkgs=setOf("app.one")
        val merged=book.batch(pkgs,0)!!
        assertTrue(existing[0] in merged); assertTrue(existing[1] in merged); assertFalse(existing[2] in merged)
        assertEquals(merged,book.copy(rows=merged).batch(pkgs,0))
        val replaced=book.batch(pkgs,0,true)!!
        assertFalse(existing[0] in replaced);assertTrue(existing[1] in replaced)
        assertEquals(listOf(existing[1]),book.batch(pkgs,null))
        assertEquals(existing,book.rows)
    }
    @Test fun noPartialBatchAtLimitAndNoUnverifiedWrites() {
        assertNull(book.batch((0..50).map { "app.p$it" }.toSet(),2))
        assertNull(book.batch(setOf("app.one"),9))
        assertNull(book.copy(rows=emptyList()).commit { error("read-only draft wrote a rule") })
    }
    @Test fun placementsUseDeviceZonesAndNeverWriteUnknownCpuLists() {
        for(i in 0..3) assertTrue(snap.accepts(snap.threadTemplate(i,"app.one")!!))
        assertEquals("nonpeak",snap.threadTemplate(2,"app.one")!!.last().target)
        val tri=snap.copy(zones=snap.zones + ("middle" to "4-6") + ("peak" to "7"))
        assertEquals("middle",tri.threadTemplate(2,"app.one")!!.last().target)
        assertEquals("peak",tri.threadTemplate(3,"app.one")!!.first().target)
        val one=snap.copy(zones=snap.zones.mapValues { "-" })
        for (i in 0..3) assertNull(one.threadTemplate(i,"app.one"))
    }
}
