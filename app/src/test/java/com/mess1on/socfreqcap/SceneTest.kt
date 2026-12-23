// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import org.junit.Assert.*
import org.junit.Test

class SceneTest {
    private val domain = FrequencyDomain(FrequencyKind.CPU, "0", "CPU_PCT_BIG", "小核", 2_000_000, listOf(500_000, 1_000_000, 2_000_000))
    @Test fun estimateFollowsRealPointsAndNeverInventsForEmptyTable() {
        assertEquals(1_000_000L, domain.project(60))
        assertEquals(500_000L, domain.project(1))
        assertNull(domain.project(0))
        assertNull(domain.copy(points = emptyList()).project(60))
    }
    @Test fun sceneKeysAcceptOnlyKnownAxesAndBoundedValues() {
        val valid = listOf("SCENE_VIDEO_BIG" to "0", "SCENE_VIDEO_BIG" to "100", "SCENE_DEEP_GPU" to "50", "SCENE_GAME_CORE" to "3")
        for ((k, v) in valid) {
            assertTrue(k, k.isSceneKey())
            assertTrue(k, v.inRangeForTest(k))
        }
        for ((k, v) in listOf("SCENE_GAME_CORE" to "4", "SCENE_VIDEO_BIG" to "101", "scene_VIDEO_BIG" to "10", "SCENE_nope_CORE" to "1", "R4_OPT_SCENE_GAME_CORE" to "1")) {
            assertFalse(k, if (k.isSceneKey()) v.inRangeForTest(k) else false)
        }
    }
    @Test fun restrictedSaveAllowsOnlyScenesOnSupportingDaemon() {
        val status = fields("strat=1\nr4_scene=1\n") + fields("fas_api=2\n")
        val base = fields("STRATEGY=smart\nSCENE_DEEP_GPU=0\n")
        assertTrue(status.restrictedSaveAllowed(base, mapOf("SCENE_DEEP_GPU" to "60")))
        assertFalse((status - "r4_scene").restrictedSaveAllowed(base, mapOf("SCENE_DEEP_GPU" to "60")))
        assertFalse(status.restrictedSaveAllowed(base, mapOf("SCENE_DEEP_GPU" to "60", "BIG_OFFLINE" to "1")))
    }
    private fun String.inRangeForTest(key: String): Boolean {
        val n = toIntOrNull() ?: return false
        return n.toString() == this && n in (if (key.endsWith("_CORE")) 0..3 else 0..100)
    }
    private operator fun Fields.minus(key: String): Fields = filterKeys { it != key }
}
