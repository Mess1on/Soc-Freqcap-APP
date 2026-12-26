// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import android.graphics.*
import android.graphics.drawable.Drawable
import android.view.View

/** A single fixed background behind the ScrollView. Drawn into the dock's own buffer as well. */
internal class PaperSurface(private val paper:Paper,private val base:Int,private val hero:Boolean=false) : Drawable() {
    private val p=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val target=RectF()
    private var overlay:Shader?=null
    private var frame=if(hero)paper.frame else null
    fun reframe(next:CoverFrame){
        if(!hero || next==frame)return
        frame=next
        place(bounds)
        invalidateSelf()
    }
    private fun place(bounds:Rect){
        if(bounds.isEmpty)return
        val b=paper.display
        val r=frame?.rect(b.width,b.height,bounds.width(),bounds.height())
            ?: paperRect(b.width,b.height,bounds.width(),bounds.height(),paper.style)
        val left=bounds.left+r.x;val top=bounds.top+r.y
        target.set(left,top,left+r.w,top+r.h)
    }
    override fun onBoundsChange(bounds:Rect){
        super.onBoundsChange(bounds)
        if(bounds.isEmpty)return
        place(bounds)
        if(hero)overlay=LinearGradient(bounds.left.toFloat(),0f,bounds.right.toFloat(),0f,
            intArrayOf(0xc0061328.toInt(),0x9c061328.toInt(),0x36061328,0x24061328),floatArrayOf(0f,.40f,.72f,1f),Shader.TileMode.CLAMP)
    }
    override fun draw(canvas:Canvas){
        if(bounds.isEmpty)return
        val count=canvas.save();canvas.clipRect(bounds)
        canvas.drawColor(base)
        p.shader=null;p.alpha=(paper.style.visible*255+50)/100
        canvas.drawBitmap(paper.display,null,target,p)
        if(hero){p.alpha=255;p.shader=overlay;canvas.drawRect(bounds,p)}
        canvas.restoreToCount(count)
    }
    override fun setAlpha(alpha:Int) = Unit
    override fun setColorFilter(filter:ColorFilter?) = Unit
    @Suppress("DEPRECATION") override fun getOpacity()=PixelFormat.OPAQUE
}

/** Same renderer in the preview, header and main activity. No bitmaps are allocated on scroll. */
internal class PaperView(ui:MainActivity,private val hero:Boolean):View(ui){
    private val base=if(hero)0xff133465.toInt() else ui.bg
    fun show(paper:Paper){background=PaperSurface(paper,base,hero)}
    init{importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO}
}

internal val MainActivity.activePaper get()=paper.state
internal val MainActivity.pagePaper get()=activePaper?.takeIf{it.style.target!=PaperTarget.HERO}
internal val MainActivity.legacyHero get()=activePaper?.takeIf{it.style.target!=PaperTarget.PAGES}
internal val MainActivity.heroPaper get()=if(cover.followsWallpaper) legacyHero else cover.saved
internal val MainActivity.cardTint get()=pagePaper?.let{alphaOf(surface,it.style.cards/100f)}?:surface
internal val MainActivity.readableInk get()=if(pagePaper!=null)ink else muted
