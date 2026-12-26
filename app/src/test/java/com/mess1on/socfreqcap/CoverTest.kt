// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import org.junit.Assert.*
import org.junit.Test

class CoverTest {
    @Test fun fiveIndependentPicturesAndWave() {
        val art=Cover.entries.filter{it.image!=0}
        assertEquals(5,art.size)
        assertEquals(5,art.map{it.image}.distinct().size)
        assertEquals(0,Cover.WAVE.image)
        assertEquals(0,Cover.PHOTO.image)
    }
    @Test fun restoreChoiceWithoutDisturbingExistingWallpaper() {
        for(item in Cover.entries)assertEquals(item,Cover.fromKey(item.name))
        assertEquals(Cover.FOLLOW,Cover.fromKey(null))
        assertEquals(Cover.FOLLOW,Cover.fromKey("unknown"))
    }
    @Test fun cardAndAppearanceBothReturnToSource() {
        for(root in listOf("home","about")) {
            val nav=Navigation()
            if(root!="home")nav.open(root)
            nav.open("cover",position=88)
            assertEquals(listOf(root,"cover"),nav.history.map{it.name})
            assertTrue(nav.back());assertEquals(root,nav.route);assertEquals(88,nav.history.first().y)
        }
    }
}
