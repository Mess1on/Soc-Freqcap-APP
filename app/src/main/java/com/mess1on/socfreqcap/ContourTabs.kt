// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import java.util.WeakHashMap

// A new page view is built on each refresh. Retain only the last committed index,
// never a View or a callback. A cancelled mode confirmation must not move the thumb.
internal class ContourSelection {
    private val indices = mutableMapOf<Pair<String,List<String>>, Int>()
    fun update(owner:String, labels:List<String>, index:Int, animate:Boolean):Int {
        if(index !in labels.indices) return index
        val key = owner to labels.map { it.removeSuffix(" *") }
        val previous = indices.put(key,index)
        return if(animate && previous!=null && previous in labels.indices) previous else index
    }
}
private val contours = WeakHashMap<MainActivity,ContourSelection>()

internal fun MainActivity.contourTabs(labels:List<String>,at:Int,enabled:Boolean,select:(Int)->Unit):View {
    val inset=dp(3.5f)
    val radius=dp(12).toFloat()
    val edge=dp(.5f).coerceAtLeast(1)
    val from=contours.getOrPut(this){ContourSelection()}.update(history.last().name,labels,at,motion)
    val face=if(dark) mix(surface,ink,.16f) else Color.WHITE
    val track=if(pagePaper!=null) alphaOf(mix(bg,ink,.085f),.89f) else alphaOf(ink,if(dark).12f else .075f)
    val shine=alphaOf(Color.WHITE,if(dark).13f else .52f)
    val rail=object: FrameLayout(this) {
        private var first=true
        override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {
            super.onLayout(changed,l,t,r,b)
            val thumb=getChildAt(0)
            val cells=getChildAt(1) as LinearLayout
            val target=cells.getChildAt(at) ?: return
            // Resolve real cell bounds, including RTL, odd pixels and taller labels.
            thumb.layout(0,inset,target.width,height-inset)
            thumb.visibility=View.VISIBLE
            if(first || changed){
                thumb.animate().cancel()
                thumb.translationX=target.left.toFloat()
                if(first && from!=at && motion){
                    thumb.translationX=cells.getChildAt(from).left.toFloat()
                    thumb.animate().translationX(target.left.toFloat()).setDuration(level.bodyMs)
                        .setInterpolator(PathInterpolator(.22f,.08f,.19f,1f)).start()
                }
                first=false
            }
        }
    }.apply {
        minimumHeight=dp(48)
        background=GradientDrawable().apply {
            setColor(track);cornerRadius=radius+inset
            setStroke(edge,if(dark) shine else alphaOf(ink,.07f))
        }
        alpha=if(enabled)1f else .53f
        clipChildren=false
    }
    val thumb=View(this).apply {
        importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        background=GradientDrawable().apply { setColor(face);cornerRadius=radius;setStroke(edge,shine) }
        elevation=dp(2).toFloat()
        if(Build.VERSION.SDK_INT>=28){outlineAmbientShadowColor=style.shadowTint;outlineSpotShadowColor=style.shadowTint}
        visibility=View.INVISIBLE
    }
    rail.addView(thumb,FrameLayout.LayoutParams(1,1))
    val row=horizontal().apply {
        elevation=dp(3).toFloat()
        setPadding(inset,0,inset,0)
        isBaselineAligned=false
    }
    labels.forEachIndexed { i,text ->
        val chosen=i==at
        val item=label(text,14,if(chosen)style.tint else if(dark)muted else mix(ink,muted,.93f),chosen).apply {
            minimumHeight=dp(48)
            gravity=Gravity.CENTER
            setPadding(dp(4),dp(7),dp(4),dp(7))
            background=pressed(Color.TRANSPARENT,12)
            isFocusable=enabled
            isSelected=chosen
            isEnabled=enabled
            setOnClickListener { if(isEnabled && !chosen && !busy)select(i) }
        }
        row.addView(item,lp(0,-2,1f))
    }
    rail.addView(row,FrameLayout.LayoutParams(-1,-2))
    return rail
}
