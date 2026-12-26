// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import org.junit.Assert.*
import org.junit.Test

class CoverFrameTest {
    @Test fun pinchKeepsTheSamePixelUnderMovingFingers() {
        val initial=CoverFrame()
        val old=initial.rect(1920,1200,320,200)
        val moved=initial.move(1920,1200,320,200,85f,120f,92f,118f,2.2f)
        val rect=moved.rect(1920,1200,320,200)
        assertEquals((85f-old.x)/old.w,(92f-rect.x)/rect.w,.00001f)
        assertEquals((120f-old.y)/old.h,(118f-rect.y)/rect.h,.00001f)
        assertEquals(moved,CoverFrame.decode(moved.encode()))
    }
    @Test fun edgeDragAndZoomNeverExposeBlankPixels() {
        for((w,h) in listOf(300 to 1400,1400 to 300,320 to 200)) {
            var frame=CoverFrame()
            for(factor in listOf(10f,1f,.4f,.05f)) {
                frame=frame.move(w,h,320,200,10f,18f,-100000f,100000f,factor)
                val r=frame.rect(w,h,320,200)
                assertTrue(r.x<=0f && r.y<=0f && r.x+r.w>=319.99f && r.y+r.h>=199.99f)
                if(factor==10f)assertEquals(4f,frame.zoom,0f)
            }
            assertEquals(1f,frame.zoom,0f)
        }
    }
    @Test fun panAndInvalidPreferences() {
        val start=CoverFrame(2f)
        val pan=start.move(320,200,320,200,100f,100f,120f,135f,1f).rect(320,200,320,200)
        assertEquals(-140f,pan.x,.0001f);assertEquals(-65f,pan.y,.0001f)
        for(v in listOf(null,"-1,0,0","1,NaN,0","2,0.1,1.1","1.0,0")) assertNull(CoverFrame.decode(v))
    }
}
