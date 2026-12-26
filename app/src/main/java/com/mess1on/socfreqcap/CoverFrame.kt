// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import kotlin.math.max

/** Zoom is relative to center-crop. x/y are fractions of the available travel, not screen pixels. */
internal data class CoverFrame(val zoom:Float=1f, val x:Float=.5f, val y:Float=.5f) {
    init { require(zoom in 1f..MAX_ZOOM && x in 0f..1f && y in 0f..1f) }

    fun rect(sw:Int,sh:Int,w:Int,h:Int):PaperRect {
        require(minOf(sw,sh,w,h)>0)
        val scale=max(w.toDouble()/sw,h.toDouble()/sh)*zoom
        val width=max(w.toFloat(),(sw*scale).toFloat())
        val height=max(h.toFloat(),(sh*scale).toFloat())
        return PaperRect((w-width)*x,(h-height)*y,width,height)
    }

    /** Map the source point under the old centroid to the new one, even at a zoom limit. */
    fun move(sw:Int,sh:Int,w:Int,h:Int,fromX:Float,fromY:Float,toX:Float,toY:Float,factor:Float):CoverFrame {
        if(minOf(sw,sh,w,h)<=0 || !factor.isFinite() || factor<=0f || !fromX.isFinite() ||
            !fromY.isFinite() || !toX.isFinite() || !toY.isFinite())return this
        val z=(zoom*factor).coerceIn(1f,MAX_ZOOM)
        val old=rect(sw,sh,w,h)
        val next=if(z==zoom)old else copy(zoom=z).rect(sw,sh,w,h)
        fun focus(v:Float,from:Float,to:Float,size:Int,before:Float,after:Float):Float {
            if(before==after && from==to)return v
            if(after<=size)return .5f
            val point=(from.toDouble()+(before-size)*v.toDouble())/before
            return ((point*after-to)/(after-size)).coerceIn(0.0,1.0).toFloat()
        }
        return CoverFrame(z,focus(x,fromX,toX,w,old.w,next.w),focus(y,fromY,toY,h,old.h,next.h))
    }

    // A single preference per source, alongside the existing choice key. Do not rewrite the JPEG.
    fun encode()="$zoom,$x,$y"
    companion object {
        const val MAX_ZOOM=4f
        fun decode(value:String?):CoverFrame? {
            val parts=value?.takeIf{it.length<=64}?.split(',') ?: return null
            if(parts.size!=3)return null
            val z=parts[0].toFloatOrNull() ?: return null
            val x=parts[1].toFloatOrNull() ?: return null
            val y=parts[2].toFloatOrNull() ?: return null
            if(z !in 1f..MAX_ZOOM || x !in 0f..1f || y !in 0f..1f)return null
            return CoverFrame(z,x,y)
        }
        fun original(style:PaperStyle?)=if(style==null) CoverFrame() else
            CoverFrame(x=style.focusX/100f,y=style.focusY/100f)
    }
}
