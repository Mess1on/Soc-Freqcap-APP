// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import org.junit.Assert.assertEquals
import org.junit.Test

class ContourSelectionTest {
    private val tabs=listOf("应用","休眠")

    @Test fun indicatorFollowsOnlyConfirmedChanges() {
        val s=ContourSelection()
        assertEquals(0,s.update("apps",tabs,0,true))
        assertEquals(0,s.update("apps",tabs,1,true))
        assertEquals(1,s.update("apps",tabs,1,true))
        assertEquals(1,s.update("apps",tabs,0,true))
    }
    @Test fun ownerAndLabelsAreIndependent() {
        val s=ContourSelection()
        s.update("apps",tabs,0,true)
        assertEquals(1,s.update("features",tabs,1,true))
        assertEquals(2,s.update("apps",listOf("A","B","C"),2,true))
        assertEquals(0,s.update("apps",tabs,1,true))
    }
    @Test fun reducedMotionSnapsWithoutStaleAnimation() {
        val s=ContourSelection()
        s.update("apps",tabs,0,true)
        assertEquals(1,s.update("apps",tabs,1,false))
        assertEquals(1,s.update("apps",tabs,0,true))
    }
    @Test fun dirtyMarkerDoesNotChangeThreadStripIdentity() {
        val s=ContourSelection()
        s.update("threads",listOf("调节","应用","文本"),2,true)
        assertEquals(2,s.update("threads",listOf("调节 *","应用","文本"),1,true))
    }
}
