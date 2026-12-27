// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import android.graphics.*
import android.graphics.drawable.Drawable
import android.view.View

/** 0 = 黑，255 = 白。由卡片字色决定衬底是压暗还是提亮。 */
internal fun colorLuminance(color:Int):Int {
    val r=(color shr 16) and 0xFF;val g=(color shr 8) and 0xFF;val b=color and 0xFF
    return (r*299+g*587+b*114)/1000
}

/** A single fixed background behind the ScrollView. Drawn into the dock's own buffer as well. */
internal class PaperSurface(private val paper:Paper,private val base:Int,private val hero:Boolean=false,
                            private val ink:Int=Color.WHITE,private val transparent:Boolean=false) : Drawable() {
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
        if(hero){
            // 浅色字用深色衬底，深色字用浅色衬底，避免亮图吞掉白字或暗图吞掉黑字。
            val colors=if(colorLuminance(ink)>=158)
                intArrayOf(0xc0061328.toInt(),0x9c061328.toInt(),0x36061328,0x24061328)
            else
                intArrayOf(0xd9ffffff.toInt(),0xa6ffffff.toInt(),0x4dffffff,0x24ffffff)
            overlay=LinearGradient(bounds.left.toFloat(),0f,bounds.right.toFloat(),0f,
                colors,floatArrayOf(0f,.40f,.72f,1f),Shader.TileMode.CLAMP)
        }
    }
    override fun draw(canvas:Canvas){
        if(bounds.isEmpty)return
        val count=canvas.save();canvas.clipRect(bounds)
        if(!transparent)canvas.drawColor(base)
        p.shader=null;p.alpha=(paper.style.visible*255+50)/100
        if(p.alpha>0)canvas.drawBitmap(paper.display,null,target,p)
        if(hero && paper.style.visible>0){p.alpha=255;p.shader=overlay;canvas.drawRect(bounds,p)}
        p.shader=null
        canvas.restoreToCount(count)
    }
    override fun setAlpha(alpha:Int) = Unit
    override fun setColorFilter(filter:ColorFilter?) = Unit
    @Suppress("DEPRECATION") override fun getOpacity()=PixelFormat.TRANSLUCENT
}

/** Same renderer in the preview, header and main activity. No bitmaps are allocated on scroll. */
internal class PaperView(ui:MainActivity,private val hero:Boolean,private val ink:Int=Color.WHITE,
                         private val transparent:Boolean=false):View(ui){
    private val base=if(hero)0xff133465.toInt() else ui.bg
    fun show(paper:Paper){background=PaperSurface(paper,base,hero,ink,transparent)}
    init{importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO}
}

internal val MainActivity.activePaper get()=paper.state
internal val MainActivity.pagePaper get()=activePaper?.takeIf{it.style.target!=PaperTarget.HERO}
internal val MainActivity.legacyHero get()=activePaper?.takeIf{it.style.target!=PaperTarget.PAGES}
internal val MainActivity.heroPaper get()=cover.styled(if(cover.followsWallpaper) legacyHero else cover.saved)
internal val MainActivity.cardTint get()=pagePaper?.let{alphaOf(surface,it.style.cards/100f)}?:surface
internal val MainActivity.readableInk get()=if(pagePaper!=null)ink else muted
