// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap
import org.junit.Assert.*
import org.junit.Test

class ThreadRulesTest {
    private val stamp="1".repeat(64)
    private val raw="api=1\nstamp=$stamp\npresent=0-7\nonline=0-7\nlow=0-5\nnonpeak=0-5\nmiddle=-\nhigh=6-7\npeak=6-7"
    private val snap=parseThreadRules(raw)!!
    private val cfg="STRATEGY=cap\nTHREAD_ALLOC=0\nTHREAD_ALLOC_GAME=0"
    private val status="pid=100\nalive=1\ndisabled=0\nstrat=0\ncap_only=1\ncpu_downonly=1\ncpu_control=downonly\nr4_threads=1\nta_rules_api=1"
    private val grant=fields(status).ruleGrant(fields(cfg))!!
    @Test fun cpuLists() {
        assertEquals("0-1,4,6-7",ruleCpus("4,0,1,6-7")!!.cpuText())
        assertEquals(setOf(63),ruleCpus("63"))
        for (s in listOf("-1","64","0-1,1","0,","3-1","01","0..2",""))assertNull(ruleCpus(s))
    }
    @Test fun rulesRoundTripAndDuplicates() {
        val row=ThreadRule("dev.test",RuleMatch.EXACT,"IO 测试","6")
        val book=RuleBook(snap,grant,item=row).stage()!!
        assertEquals(row,parseThreadRules(raw+"\nrule="+row.wire())!!.rules.single())
        assertNull(book.copy(item=row.copy(target="7")).stage())
        assertTrue(book.copy(index=0,item=row).stage(true)!!.rows.isEmpty())
        assertFalse(validComm("你好世界多字"));assertFalse(validComm("\n"))
        assertTrue(snap.accepts(threadTemplates.map { it.copy(pkg="dev.test") }))
        assertEquals(1,threadPlans.size)
        assertFalse(snap.accepts(listOf(row.copy(target="12"))))
    }
    @Test fun manualSaveOnlyWhenGrantedAndFresh() {
        val b=RuleBook(snap,grant,item=ThreadRule(pkg="dev.test",target="peak")).stage()!!
        var writes=0;var data=raw
        fun api(a:List<String>)=when(a.first()){
            "conf_sync"->cfg
            "status"->status
            "thread_rules_get"->data
            "thread_rules_set"->{assertEquals(listOf("thread_rules_set",stamp,"dev.test|all|peak"),a);writes++;data=raw.replace(stamp,"2".repeat(64))+"\nrule=dev.test|all|peak";"OK 1"}
            else -> error("unexpected")
        }
        assertNotNull(b.commit(::api));assertNull(b.commit(::api));assertEquals(1,writes)
        assertNull((fields(status)-"ta_rules_api").ruleGrant(fields(cfg)))
    }
    @Test fun oldRuleRoutesCollapseToSingleThreadPage(){
        val nav=Navigation();nav.open("features");nav.open("threads")
        assertEquals("threads",nav.route)
        for (old in listOf("thread_rules","rule_edit","rule_apps")) {
            assertEquals("thread_apps",restoredRoute(old))
            nav.open(old);assertEquals("thread_apps",nav.route)
        }
    }
}
