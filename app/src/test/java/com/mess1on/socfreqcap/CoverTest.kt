// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import org.junit.Assert.*
import org.junit.Test

class CoverTest {
    @Test fun sixIndependentPicturesAndNoWaveOption() {
        val art=Cover.entries.filter{it.image!=0}
        assertEquals(6,art.size)
        assertEquals(6,art.map{it.image}.distinct().size)
        assertFalse(Cover.entries.any { it.name == "WAVE" })
        assertEquals(0,Cover.PHOTO.image)
    }
    @Test fun restoreChoiceWithoutDisturbingExistingWallpaper() {
        for(item in Cover.entries)assertEquals(item,Cover.fromKey(item.name))
        assertEquals(Cover.AZURE,Cover.fromKey(null))
        assertEquals(Cover.AZURE,Cover.fromKey("unknown"))
    }
    @Test fun cardTextColourAcceptsPresetsAndHex() {
        assertEquals(0xFFFFFFFF.toInt(),parseCoverColor("#FFFFFF"))
        assertEquals(0xFF0B2545.toInt(),parseCoverColor(" 0b2545 "))
        assertEquals(0xFF112233.toInt(),parseCoverColor("80112233"))
        assertNull(parseCoverColor("xyz"));assertNull(parseCoverColor("#FFF"));assertNull(parseCoverColor(""))
        assertEquals("#0B2545",coverColorHex(0xFF0B2545.toInt()))
        assertTrue(colorLuminance(0xFFFFFFFF.toInt())>=158)
        assertTrue(colorLuminance(0xFF000000.toInt())<158)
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
