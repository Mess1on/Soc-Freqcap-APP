// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot

private fun surfaceIn(view:View):PaperSurface? {
    (view.background as? PaperSurface)?.let{return it}
    if(view is android.view.ViewGroup) for(i in 0 until view.childCount) surfaceIn(view.getChildAt(i))?.let{return it}
    return null
}

internal fun MainActivity.bindCover(view:View,paper:Paper) {
    val surface=surfaceIn(view) ?: return
    var frame=paper.frame ?: CoverFrame.original(paper.style)
    var x=0f;var y=0f;var span=0f
    var token:Any?=null
    fun end(){
        val held=token ?: return
        token=null
        view.parent?.requestDisallowInterceptTouchEvent(false)
        endSlider(held)
    }
    view.addOnAttachStateChangeListener(object:View.OnAttachStateChangeListener{
        override fun onViewAttachedToWindow(v:View) = Unit
        override fun onViewDetachedFromWindow(v:View)=end()
    })
    view.setOnTouchListener { v,e ->
        val action=e.actionMasked
        if(action==MotionEvent.ACTION_DOWN){
            if(cover.busy || route!="cover")return@setOnTouchListener false
            token=sliderGate.begin();v.parent?.requestDisallowInterceptTouchEvent(true)
        }
        if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL){
            end()
            if(action==MotionEvent.ACTION_UP){
                val finalFrame=frame
                main.post { cover.crop(paper,finalFrame) }
            }
            else {frame=paper.frame ?: CoverFrame.original(paper.style);surface.reframe(frame)}
            return@setOnTouchListener true
        }
        val skip=if(action==MotionEvent.ACTION_POINTER_UP)e.actionIndex else -1
        val a=if(skip==0)1 else 0
        val b=if(skip==0 || skip==1)2 else 1
        val two=b<e.pointerCount
        val nx=if(two)(e.getX(a)+e.getX(b))/2 else e.getX(a)
        val ny=if(two)(e.getY(a)+e.getY(b))/2 else e.getY(a)
        val distance=if(two)hypot(e.getX(a)-e.getX(b),e.getY(a)-e.getY(b)) else 0f
        if(action==MotionEvent.ACTION_MOVE){
            val scale=if(span>1f && distance>1f)distance/span else 1f
            frame=frame.move(paper.display.width,paper.display.height,v.width,v.height,x,y,nx,ny,scale)
            surface.reframe(frame)
        }
        x=nx;y=ny;span=distance
        true
    }
}
