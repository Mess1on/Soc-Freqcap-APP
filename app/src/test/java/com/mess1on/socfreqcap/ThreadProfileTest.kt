// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import org.junit.Assert.*
import org.junit.Test

class ThreadProfileTest {
    private val sample = "# comment\ndaily.maint=low,nonpeak\ndaily.thread.Thread-*=nonpeak\ngame.render=high,peak\ngame.thread.UnityMain=peak\ngame.thread.*GameThread=high\n"

    @Test fun detailedDailyAndGameRulesValidateIndependently() {
        val check = parseThreadProfileText(sample)
        assertEquals("low,nonpeak", check.values!!["daily.maint"])
        assertEquals("nonpeak", check.values["daily.thread.Thread-*"])
        assertEquals("high,peak", check.values["game.render"])
        assertEquals("peak", check.values["game.thread.UnityMain"])
        assertEquals("high", check.values["game.thread.*GameThread"])
        val multi = parseThreadProfileText("[6+2]\ndaily.thread.Thread*=3-5\ngame.thread.Job.Worker*=3-5\n[4+4]\ngame.thread.UnityMain=4-7\n")
        assertEquals("3-5", multi.values!!["[6+2] daily.thread.Thread*"])
        assertEquals("3-5", multi.values["[6+2] game.thread.Job.Worker*"])
        assertEquals("4-7", multi.values["[4+4] game.thread.UnityMain"])
        assertNull(parseThreadProfileText("[6+2]\ndaily.maint=low\n[6+2]\ndaily.io=low\n").values)
        assertNull(parseThreadProfileText("[6+2]\ndaily.thread.Thread*=64\n").values)
        assertNull(parseThreadProfileText("[6+2]\ndaily.thread.Thread*=0-7\ndaily.thread.Thread*=1-6\n").values)
        val app = parseThreadProfileText("com.ss.android.ugc.aweme{*Thread}=low\ncom.ss.android.ugc.aweme=nonpeak\n[6+2]\ncom.ss.android.ugc.aweme{#pty-wqp-*}=3-5\ncom.ss.android.ugc.aweme{*Thread}=0-2\n")
        assertEquals("low", app.values!!["com.ss.android.ugc.aweme{*Thread}"])
        assertEquals("nonpeak", app.values["com.ss.android.ugc.aweme"])
        assertEquals("3-5", app.values["[6+2] com.ss.android.ugc.aweme{#pty-wqp-*}"])
        assertNull(parseThreadProfileText("com.ss.android.ugc.aweme{*Thread}=middle,nonpeak\n").values)
        assertNotNull(parseThreadProfileText("daily.maint=low\n").values)
        for (bad in listOf("daily.maint=0-3\n", "daily.maint=peak\ndaily.maint=low\n", "unknown=low\n",
            "daily.maint=system,low\n", "daily.maint=\n", "broken\n", "daily.thread.*=low\n",
            "daily.thread.Thread*=peak\ndaily.thread.Thread*=low\n")) {
            assertNull(bad, parseThreadProfileText(bad).values)
        }
        assertNotNull(parseThreadProfileText("daily.thread.UnityMain=peak\ngame.thread.UnityMain=low\n").values)
    }

    @Test fun bindingKeepsOnlyTimingAndDetectsApiAndSceneChanges() {
        val legacy = mapOf("ta_tune_api" to "1")
        val binding = legacy + ("ta_bind_api" to "1")
        assertFalse(legacy.threadBinding)
        assertEquals(6, legacy.threadDefaults.size)
        assertTrue(binding.threadBinding)
        assertEquals(mapOf("THREAD_SCAN_SEC" to 8, "THREAD_DELAY_SEC" to 0), binding.threadDefaults)
        assertTrue(legacy.controlsChanged(binding, "threads"))
        for (key in listOf("ta_scene", "ta_custom", "ta_active", "ta_candidates", "ta_pending", "ta_rules_count"))
            assertTrue(binding.controlsChanged(binding + (key to if (key == "ta_scene") "both" else "2"), "threads"))
    }

    @Test fun fullSizeProfileRoundTripsWithoutTruncation() {
        val header = "com.demo{Worker}=peak\ncom.demo{Job*}=low\ncom.demo{*Job}=high\ncom.demo{*Render*}=middle\n[6+2]\ncom.demo=7\ncom.demo{Main}=0-5\n#中文"
        val text = header + "x".repeat(32768 - header.encodeToByteArray().size)
        assertEquals(6, parseThreadProfileText(text).values!!.size)
        assertNull(parseThreadProfileText(text + "x").values)
        val stamp = profileStamp(text.encodeToByteArray())
        val args = profileSetArgs(stamp, text)
        assertEquals(listOf("thread_profile_set", stamp), args.take(2))
        assertTrue(args.size <= 350 && args.all { it.length in 1..4096 })
        val reply = "stamp=$stamp\nbuiltin=0\ntext64=" + args.drop(2).joinToString("")
        assertEquals(text, parseThreadProfileWire(reply)!!.text)
        assertNull(parseThreadProfileWire(reply.dropLast(4)))
        assertTrue(runCatching { profileSetArgs(stamp, text + "x") }.isFailure)
        val backup = ThreadTextBackup("copy", text).prependTo("")!!
        assertEquals(text, threadBackups(backup)!!.single().text)
    }

    @Test fun rejectInvalidPackagePatternsAndScopeLimits() {
        for (bad in listOf("com.测试=peak", "com.demo{a*b}=low", "com.demo=7", "com.demo{*}=peak", "com.demo{a} =low",
            "maint=low\ngame.maint=high", "daily.thread.Main=low,peak", "[6+2]\ncom.demo=64",
            (1..257).joinToString("\n") { "com.a$it=peak" }, (1..65).joinToString("\n") { "com.a{T$it}=high" }))
            assertNull(bad, parseThreadProfileText(bad).values)
        assertNotNull(parseThreadProfileText("#\n".repeat(2048)).values)
    }

    @Test fun subprocessNamesAndRuleFile() {
        assertNotNull(parseThreadProfileText("com.example.app:push{Unity[!M]*}=high").values)
        for (s in listOf("com.example:","com.example:*","com.example:p:q"))
            assertNull(parseThreadProfileText("$s=peak").values)
        val profile=java.io.File("../../Soc-Freqcap-Native/scripts/thread_profile.conf")
        if (profile.isFile) {
            val result=parseThreadProfileText(profile.readText())
            assertNotNull("Invalid line ${result.badLine}",result.values)
            assertEquals("0-2",result.values!!["[6+2] com.ss.android.ugc.aweme"])
            assertEquals("3-5",result.values["[6+2] com.ss.android.ugc.aweme{*Thread}"])
            assertEquals("3-5",result.values["[6+2] com.tencent.tmgp.sgame{NativeThread}"])
            assertEquals("peak",result.values!!["com.tencent.tmgp.sgame{UnityMain}"])
            assertEquals("high",result.values["com.tencent.tmgp.sgame{RenderThread*}"])
        }
    }

    @Test fun profileSearchReportsLineExcerptAndWraps() {
        val state = ThreadProfileState()
        val raw = "a.app{Main}=peak\nb.app{Main}=low\nc.app{Main}=peak\n"
        state.load(ThreadProfileWire("b".repeat(64), false, raw))
        state.search("main")
        assertEquals(3, state.count)
        assertEquals(0, state.index)
        assertEquals(1, state.matchLine())
        assertEquals("a.app{【Main】}=peak", state.matchExcerpt())
        state.move(1)
        assertEquals(2, state.matchLine())
        assertEquals("b.app{【Main】}=low", state.matchExcerpt())
        state.move(10)
        assertEquals(2, state.index)
        assertEquals(3, state.matchLine())
        state.search("does-not-exist")
        assertEquals(0, state.count)
        assertEquals(0, state.matchLine())
        assertEquals("", state.matchExcerpt())
        state.search("")
        assertEquals(0, state.count)
        state.move(1)
    }

    @Test fun profileStatePreservesDraftAndSearch() {
        val state = ThreadProfileState()
        state.load(ThreadProfileWire("a".repeat(64), true, sample))
        assertTrue(state.builtin)
        assertFalse(state.dirty)
        state.replace("maint=peak\n")
        assertTrue(state.dirty)
        state.search("peak")
        assertEquals(1, state.count)
        assertEquals(6, state.offset)
        state.discard()
        assertEquals(sample, state.text)
        assertFalse(state.dirty)
        state.clear()
        assertFalse(state.dirty)
    }
}
