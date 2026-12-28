// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppCapTest {
    @Test fun emptyModeIsDisabledAndZeroIsTheDefault() {
        val draft = AppCapDraft.parse(null)
        assertFalse(draft.enabled)
        assertEquals(0, draft.big)
        assertEquals(0, draft.other)
        assertEquals(0, draft.gpu)
        assertEquals("", draft.encode())
    }

    @Test fun splitModeRoundTripsIndependentCpuAndGpuValues() {
        val draft = AppCapDraft.parse("70/55:40")
        assertTrue(draft.enabled)
        assertEquals(70, draft.big)
        assertEquals(55, draft.other)
        assertEquals(40, draft.gpu)
        assertEquals("70/55:40", draft.encode())
    }

    @Test fun zeroDomainFollowsGlobalAndDoesNotEnableByItself() {
        assertEquals(AppCapDraft(false, 0, 0, 0), AppCapDraft.parse("0/0:"))
        assertEquals(AppCapDraft(true, 70, 0, 0), AppCapDraft.parse("70/0"))
        assertEquals("70/0", AppCapDraft(true, 70, 0, 0).encode())
        assertEquals("0/55:40", AppCapDraft(true, 0, 55, 40).encode())
    }

    @Test fun malformedModesAreRejectedStrictly() {
        for (raw in listOf("foo:40", "full:40", "70/50/60", "0/0", "0/0:0", ":40", "70//50")) {
            assertEquals(null, AppCapDraft.parseStrict(raw))
        }
        assertEquals(AppCapDraft(true, 70, 0, 40), AppCapDraft.parseStrict("70/0:40"))
        assertEquals(AppCapDraft(true, 70, 70, 0), AppCapDraft.parseStrict("70:"))
    }

    @Test fun legacyUniformModeIsShownOnBothCpuSliders() {
        val draft = AppCapDraft.parse("65:35")
        assertEquals(65, draft.big)
        assertEquals(65, draft.other)
        assertEquals(35, draft.gpu)
        assertEquals("65/65:35", draft.encode())
    }

    @Test fun strictParserRejectsMalformedOrOutOfRangeValues() {
        assertEquals(null, AppCapDraft.parseStrict("70/x:40"))
        assertEquals(null, AppCapDraft.parseStrict("101/60:40"))
        assertEquals(null, AppCapDraft.parseStrict("70/60:40:20"))
        assertEquals(null, AppCapDraft.parseStrict("70 / 60:40"))
        assertEquals(null, AppCapDraft.parseStrict(":40"))
    }

    @Test fun strictParserAcceptsExplicitFollowGlobalAndLegacyFull() {
        assertEquals(null, AppCapDraft.parseStrict("0/0:"))
        assertEquals(AppCapDraft(true, 70, 60, 0), AppCapDraft.parseStrict("70/60:"))
        assertEquals(AppCapDraft(true, 100, 100, 100), AppCapDraft.parseStrict("full"))
    }
}
