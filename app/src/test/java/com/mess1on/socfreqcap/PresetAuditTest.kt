// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PresetAuditTest {
    // SM8750 prime cluster as measured in the energy plan (report §1.3): peak 4320 MHz,
    // real OPPs include 1401.6 / 1689.6 / 1958.4 / 2246.4 / 2438.4. No OPP sits in
    // (1689.6, 1944] or (2246.4, 2419.2], which is why 45% and 56% fall a step low.
    private val sm8750Peak = 4_320_000L
    private val sm8750Prime = listOf(
        768_000L, 1_017_600, 1_132_800, 1_267_200, 1_401_600, 1_689_600, 1_958_400,
        2_246_400, 2_438_400, 2_649_600, 2_841_600, 3_052_800, 3_235_200, 3_398_400,
        3_552_000, 3_763_200, 3_936_000, 4_128_000, 4_320_000
    )

    // Exact tables and peaks used by the R4 daemon's own contract tests (r4/core-crate).
    private val r4Big = listOf(768000L, 883200, 1017600, 1132800, 1382400, 1497600, 1632000,
        1747200, 1862400, 1977600, 2112000, 2227200, 2438400, 2668800, 2880000, 3129600,
        3398400, 3648000, 3763200, 3859200, 3974400, 4070400, 4185600, 4339200, 4396800)
    private val r4Little = listOf(384000L, 537600, 691200, 787200, 883200, 998400, 1113600,
        1228800, 1324800, 1440000, 1555200, 1670400, 1785600, 1900800, 1996800, 2112000,
        2227200, 2361600, 2496000, 2611200, 2745600, 2899200, 3033600, 3187200, 3302400,
        3513600, 3628800)

    private val sm8750Preset = mapOf(
        "soc" to "SM8750", "none" to "0", "title" to "骁龙 8 Elite",
        "sav_big" to "45", "sav_little" to "57", "sav_gpu" to "36",
        "bal_big" to "56", "bal_little" to "68", "bal_gpu" to "45",
    )

    @Test fun sm8750PresetPercentagesLandOneStepLow() {
        val sav = presetLanding(sm8750Peak, sm8750Prime, 45)
        assertEquals(PresetLandingState.LANDED, sav.state)
        assertEquals(1_689_600L, sav.landed)
        assertEquals(1_958_400L, sav.nextUp)
        assertEquals(46, sav.nextUpPercent)          // 46% is the first whole percentage reaching 1958.4
        assertEquals(1_401_600L, sav.nextDown)
        assertEquals(170, sav.downDropPermille)      // -17.0% down to the next real OPP
        assertEquals(159, sav.upGainPermille)        // +15.9% for that single percentage point
        assertEquals("17.0", presetAuditGap(sav.downDropPermille!!))
        assertEquals("15.9", presetAuditGap(sav.upGainPermille!!))

        val sav46 = presetLanding(sm8750Peak, sm8750Prime, 46)
        assertEquals(1_958_400L, sav46.landed)       // 46% is the whole step that reaches the comment's point
        assertEquals(1_689_600L, sav46.nextDown)
        assertEquals(2_246_400L, sav46.nextUp)

        val bal = presetLanding(sm8750Peak, sm8750Prime, 56)
        assertEquals(2_246_400L, bal.landed)         // the comment's 2438.4 needs 57%, not 56%
        assertEquals(57, bal.nextUpPercent)
        assertEquals(2_438_400L, bal.nextUp)
        assertEquals(1_958_400L, bal.nextDown)
        assertEquals(128, bal.downDropPermille)
        assertEquals(85, bal.upGainPermille)
        assertEquals("12.8", presetAuditGap(bal.downDropPermille!!))
        assertEquals(2_438_400L, presetLanding(sm8750Peak, sm8750Prime, 57).landed)
    }

    @Test fun auditMatchesTheDaemonContractVectors() {
        assertEquals(1_900_800L, presetLanding(3_628_800L, r4Little, 55).landed)
        assertEquals(1_996_800L, presetLanding(3_628_800L, r4Little, 56).landed)
        assertEquals(2_112_000L, presetLanding(4_608_000L, r4Big, 46).landed)
        assertEquals(4_396_800L, presetLanding(4_608_000L, r4Big, 100).landed)
    }

    @Test fun everyPercentageStaysMonotonicAndNeverRoundsUp() {
        for ((peak, table) in listOf(sm8750Peak to sm8750Prime, 4_608_000L to r4Big, 3_628_800L to r4Little)) {
            var previous = 0L
            for (pct in 1..100) {
                val landing = presetLanding(peak, table, pct)
                val ceiling = peak * pct / 100
                if (landing.state == PresetLandingState.BELOW_TABLE) {
                    assertEquals(0L, previous)
                    assertNull(landing.landed)
                    continue
                }
                val landed = landing.landed!!
                assertTrue("$pct% must reach a real OPP", landed in table)
                assertTrue("$pct% must not round up", landed <= ceiling)
                assertTrue("$pct% must not go backwards", landed >= previous)
                previous = landed
                val down = landing.nextDown
                val up = landing.nextUp
                assertTrue(down == null || down < landed)
                assertTrue(up == null || up > landed)
                val min = landing.nextUpPercent
                if (min != null) {
                    assertTrue(min in 1..100)
                    assertEquals(up, presetLanding(peak, table, min).landed)
                    if (min > 1) assertFalse(presetLanding(peak, table, min - 1).landed == up)
                }
            }
        }
    }

    @Test fun domainProjectionAndAuditAgreeOnDownOnlyDevices() {
        val domain = FrequencyDomain(
            kind = FrequencyKind.CPU, id = "6", configKey = "CPU_PCT_BIG", title = "超大核",
            maxNative = sm8750Peak, points = sm8750Prime, sharedCores = listOf(6, 7), downOnly = true,
        )
        for (pct in 1..100) {
            val landing = presetLanding(domain, pct)
            if (landing.state == PresetLandingState.BELOW_TABLE) assertNull(domain.project(pct))
            else assertEquals(domain.project(pct), landing.landed)
        }
        val savBig = presetPercent(sm8750Preset, "sav", "CPU_PCT_BIG")!!
        assertEquals(1_689_600L, presetLanding(domain, savBig).landed)
        assertEquals(domain.project(45), presetLanding(domain, 45).landed)
    }

    @Test fun crossSocBoundariesUseOnlyTheirOwnPeakAndTable() {
        // A different SoC with the same shipped percentages: 45% and 46% select the same
        // OPP here, while reaching the next real OPP needs 50%.
        val otherPeak = 3_000_000L
        val other = listOf(500_000L, 1_000_000, 1_500_000, 1_800_000, 2_200_000, 2_600_000, 3_000_000)
        val a = presetLanding(otherPeak, other, 45)
        val b = presetLanding(otherPeak, other, 46)
        assertEquals(1_000_000L, a.landed)
        assertEquals(1_000_000L, b.landed)
        assertEquals(50, a.nextUpPercent)
        assertEquals(1_500_000L, a.nextUp)
        assertEquals(500, a.downDropPermille)         // -50.0% down to 500 MHz
        assertEquals(500, b.downDropPermille)
        assertEquals("50.0", presetAuditGap(a.downDropPermille!!))
        // Same percentages, different SoC: nothing is carried over between chips.
        assertTrue(a.landed != presetLanding(sm8750Peak, sm8750Prime, 45).landed)

        // A boost-only peak above the real OPPs is never an OPP; 100% stops at the top OPP.
        val boostPeak = 4_990_000L
        val top = presetLanding(boostPeak, sm8750Prime, 100)
        assertEquals(4_320_000L, top.landed)
        assertNull(top.nextUp)
        assertNull(top.nextUpPercent)
        assertNull(top.upGainPermille)
        assertEquals(4_320_000L, presetLanding(sm8750Peak, sm8750Prime, 100).landed)

        // A single-OPP table has no neighbours to report and must not invent any.
        val single = presetLanding(1_000_000L, listOf(1_000_000L), 100)
        assertEquals(PresetLandingState.LANDED, single.state)
        assertEquals(1_000_000L, single.landed)
        assertNull(single.nextUp)
        assertNull(single.nextUpPercent)
        assertNull(single.nextDown)
        assertNull(single.upGainPermille)
        assertNull(single.downDropPermille)
    }

    @Test fun gpuAuditIsReadOnlyAndFloorsTheRealTable() {
        val gpuPeak = 1_200_000_000L
        val gpuTable = listOf(1_200_000_000L, 1_100_000_000, 1_050_000_000, 1_000_000_000, 902_000_000,
            826_000_000, 726_000_000, 646_000_000, 578_000_000, 500_000_000, 461_000_000, 422_000_000,
            382_000_000, 342_000_000, 282_000_000, 222_000_000, 191_000_000, 160_000_000)
        val gpu = FrequencyDomain(FrequencyKind.GPU, "gpu", "GPU_PCT", "GPU", gpuPeak, gpuTable, downOnly = true)
        val savGpu = presetPercent(sm8750Preset, "sav", "GPU_PCT")!!
        assertEquals(36, savGpu)
        val sav = presetLanding(gpu, savGpu)
        assertEquals(422_000_000L, sav.landed)        // 36% of 1200 MHz = 432 MHz, floored to a real OPP
        assertEquals(461_000_000L, sav.nextUp)
        assertEquals(39, sav.nextUpPercent)
        assertEquals(382_000_000L, sav.nextDown)
        assertEquals(95, sav.downDropPermille)
        assertEquals("9.5", presetAuditGap(sav.downDropPermille!!))
        // The audit never asks for a GPU write: it only reports what the table does.
        assertEquals(gpu.project(36), sav.landed)
        // Below the lowest real GPU OPP: reported, never rounded up to the minimum point.
        val low = presetLanding(gpu, 1)
        assertEquals(PresetLandingState.BELOW_TABLE, low.state)
        assertNull(low.landed)
        assertNull(low.nextUpPercent)
    }

    @Test fun unknownStaysUnknownAndBelowTableGetsNoFakeResult() {
        val empty = presetLanding(sm8750Peak, emptyList(), 45)
        assertEquals(PresetLandingState.UNKNOWN, empty.state)
        assertNull(empty.landed)
        assertNull(empty.nextUp)
        assertNull(empty.nextUpPercent)
        assertNull(empty.nextDown)
        assertNull(empty.downDropPermille)

        for (bad in listOf(null, 0, 101, -5, 1000))
            assertEquals(PresetLandingState.UNKNOWN, presetLanding(sm8750Peak, sm8750Prime, bad).state)
        for (peak in listOf(0L, -1L))
            assertEquals(PresetLandingState.UNKNOWN, presetLanding(peak, sm8750Prime, 45).state)
        // Only points above the peak: nothing is known about the reachable OPPs.
        assertEquals(PresetLandingState.UNKNOWN, presetLanding(1_000_000L, listOf(5_000_000L, 6_000_000L), 45).state)
        // A request below the lowest real OPP is reported as such, without an invented value.
        val below = presetLanding(3_000_000L, listOf(1_000_000L), 5)
        assertEquals(PresetLandingState.BELOW_TABLE, below.state)
        assertEquals(5, below.percent)
        assertNull(below.landed)
        assertNull(below.nextDown)
        assertNull(below.downDropPermille)
        // Missing or malformed preset text never becomes a percentage.
        assertNull(presetPercent(mapOf("none" to "0"), "sav", "CPU_PCT_BIG"))
    }

    @Test fun nextHigherOppCanBeUnreachableByWholePercentages() {
        // 503000 sits less than one percentage point above 500000 and shares the 1% bucket
        // of 509000, so no whole percentage selects it: reported as unreachable, not guessed.
        val peak = 1_000_000L
        val table = listOf(500_000L, 503_000, 509_000)
        val at50 = presetLanding(peak, table, 50)
        assertEquals(500_000L, at50.landed)
        assertEquals(503_000L, at50.nextUp)
        assertNull(at50.nextUpPercent)
        assertEquals(509_000L, presetLanding(peak, table, 51).landed)
        assertNull(at50.nextDown)                    // 500000 is the lowest real OPP here
        assertNull(at50.downDropPermille)
        for (pct in 1..100) assertFalse(presetLanding(peak, table, pct).landed == 503_000L)
    }

    @Test fun presetPercentMatchesPresetCapsAndRejectsMalformedValues() {
        val keys = setOf("CPU_PCT_BIG", "CPU_PCT_LITTLE", "GPU_PCT")
        for ((index, mode) in listOf("sav", "bal").withIndex()) {
            val draft = presetCaps(sm8750Preset, index, keys)!!
            for (key in keys) assertEquals(draft.getValue(key), presetPercent(sm8750Preset, mode, key).toString())
        }
        assertEquals(45, presetPercent(sm8750Preset, "sav", "CPU_PCT_BIG"))
        assertEquals(56, presetPercent(sm8750Preset, "bal", "CPU_PCT_BIG"))
        assertEquals(45, presetPercent(sm8750Preset, "bal", "GPU_PCT"))
        assertNull(presetPercent(sm8750Preset, "sav", "CPU_PCT_MID"))      // not shipped on this profile
        assertNull(presetPercent(sm8750Preset, "sav", "PERF_STRENGTH"))
        assertNull(presetPercent(sm8750Preset, "other", "CPU_PCT_BIG"))
        for (bad in listOf("0", "101", "046", "+46", "46%", "abc", "")) {
            assertNull(bad, presetPercent(sm8750Preset + ("sav_big" to bad), "sav", "CPU_PCT_BIG"))
        }
        assertNull(presetPercent(sm8750Preset - "sav_gpu", "sav", "GPU_PCT"))
        // Generic installs ship only the saver tier; the balanced tier is not offered.
        val generic = mapOf("none" to "1", "sav_big" to "99", "bal_big" to "99")
        assertEquals(62, presetPercent(generic, "sav", "CPU_PCT_BIG"))
        assertEquals(80, presetPercent(generic, "sav", "CPU_PCT_LITTLE"))
        assertEquals(49, presetPercent(generic, "sav", "GPU_PCT"))
        assertNull(presetPercent(generic, "bal", "CPU_PCT_BIG"))
        assertNotNull(presetPercent(generic, "sav", "CPU_PCT_BIG"))
    }

    @Test fun genericSaverIsAuditedAgainstTheRealChip() {
        val generic = mapOf("none" to "1")
        val pct = presetPercent(generic, "sav", "CPU_PCT_BIG")!!
        val landing = presetLanding(sm8750Peak, sm8750Prime, pct)
        assertEquals(62, pct)
        assertEquals(2_649_600L, landing.landed)      // 62% of 4320 MHz = 2678.4, floored to a real OPP
        assertEquals(2_841_600L, landing.nextUp)
        assertEquals(66, landing.nextUpPercent)
        assertEquals(2_438_400L, landing.nextDown)
    }
}
