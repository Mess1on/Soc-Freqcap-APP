// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.*
import android.os.Build
import android.text.TextUtils
import android.view.*
import android.widget.*
import kotlin.math.roundToInt
import com.mess1on.socfreqcap.coui.Action
import com.mess1on.socfreqcap.coui.Caption
import com.mess1on.socfreqcap.coui.Entry
import com.mess1on.socfreqcap.coui.RangeRow
import com.mess1on.socfreqcap.coui.Section
import com.mess1on.socfreqcap.coui.Segments

internal fun MainActivity.dp(v:Float)=(v*resources.displayMetrics.density).roundToInt()
internal fun MainActivity.dp(v:Int)=dp(v.toFloat())
internal fun MainActivity.column()=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
internal fun MainActivity.horizontal()=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
internal fun MainActivity.lp(w:Int=-1,h:Int=-2,weight:Float=0f)=LinearLayout.LayoutParams(w,h,weight)
internal fun MainActivity.label(text:String,size:Number=15,color:Int=ink,bold:Boolean=false)=TextView(this).apply {
    this.text=text;setTextColor(color);textSize=size.toFloat();includeFontPadding=false
    typeface=if(bold)Typeface.create("sans-serif-medium",Typeface.NORMAL) else Typeface.DEFAULT
    setLineSpacing(0f,1.08f);fontFeatureSettings="tnum"
}
internal fun MainActivity.round(fill:Int,radius:Int=20)=GradientDrawable().apply{setColor(fill);cornerRadius=dp(radius).toFloat()}
internal fun MainActivity.pressed(base:Int=Color.TRANSPARENT,radius:Int=16)=RippleDrawable(
    ColorStateList.valueOf(alphaOf(accent,.16f)),round(base,radius),round(Color.WHITE,radius))
internal fun MainActivity.iconButton(name:String,description:String,action:()->Unit)=FrameLayout(this).apply {
    isFocusable=true;contentDescription=description
    val ic=SymbolView(this@iconButton,name,if(name=="spark")accent else ink,if(name=="refresh")23 else 21)
    ic.background=round(if(name=="close")bg else surface,22)
    addView(ic,FrameLayout.LayoutParams(dp(40),dp(40),Gravity.CENTER))
    setOnClickListener {
        if(name=="refresh" && motion && !busy){
            ic.animate().cancel()
            ic.rotation=when(level){
                MotionLevel.SOFT -> -45f
                MotionLevel.BALANCED -> -90f
                MotionLevel.LIVELY -> -135f
            }
            ic.alpha=.72f
            ic.animate().rotation(0f).alpha(1f).setDuration(level.bodyMs)
                .setInterpolator(android.view.animation.PathInterpolator(.22f,.06f,.2f,1f)).start()
        }
        action()
    }
    foreground=pressed(radius=24)
}
/** A selection keeps the owner page and the editor data; it never pushes a submenu. */
internal fun MainActivity.segments(vararg choices: Pair<String, Int>, selected: String = route) {
    val labels = choices.map { getString(it.second) }
    val at = choices.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    val from = epoch
    segmentControl(labels, at, true) { i ->
        if (from == epoch && !busy && i in choices.indices && i != at) go(choices[i].first, labels[i])
    }
}

internal fun MainActivity.segmentControl(labels: List<String>, at: Int, enabled: Boolean, box: LinearLayout? = null, select: (Int) -> Unit) {
    if (emitCoui(Segments(labels, at, enabled, select))) return
    val inset = dp(4)
    val rail = horizontal().apply {
        background = round(if (pagePaper == null) mix(bg, ink, .06f) else surface, 28)
        setPadding(inset, inset, inset, inset)
        clipToPadding = false
    }
    labels.forEachIndexed { i, text ->
        val current = i == at
        val item = label(text, 15, if (current) style.activeText else ink, current).apply {
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = pressed(if (current) surface else Color.TRANSPARENT, 24)
            if (current) elevation = dp(2).toFloat()
            isSelected = current
            isEnabled = enabled
            if (!enabled) alpha = .55f
            isFocusable = true
            setOnClickListener { if (isEnabled && !current) select(i) }
        }
        rail.addView(item, lp(0, -2, 1f))
    }
    (box ?: page).addView(rail, lp().apply {
        if (box != null) { marginStart = dp(16); marginEnd = dp(16) }
        bottomMargin = dp(12)
    })
}

internal fun MainActivity.section(title:String,note:String=""){
    if(emitCoui(Section(title,note)))return
    val r=horizontal().apply{setPadding(dp(5),dp(14),dp(5),dp(8))}
    if(pagePaper!=null){
        r.background=round(alphaOf(bg,.87f),14)
        r.setPadding(dp(12),dp(8),dp(12),dp(8))
    }
    page.addView(r,lp().apply{if(pagePaper!=null)bottomMargin=dp(8)})
    r.addView(label(title,15,if(coui)readableInk else accent,true).apply{if(Build.VERSION.SDK_INT>=28)isAccessibilityHeading=true},lp(0,-2,1f))
    if(note.isNotEmpty())r.addView(label(note,12,readableInk).apply{maxWidth=resources.displayMetrics.widthPixels*2/5;gravity=Gravity.END})
}
/** 只用于液态分组。描边在内容和按压反馈之后绘制，不占用 foreground 或触摸区域。 */
internal class LiquidGroup(ui: MainActivity) : LinearLayout(ui) {
    private val spec = ui.style
    private val density = resources.displayMetrics.density
    private val radius = 20f * density
    private val stroke = (.5f * density).coerceAtLeast(1f)
    private val bounds = RectF()
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = stroke
    }
    private val light = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density*.5f
    }
    init {
        orientation = VERTICAL
        val surface = ui.cardTint
        background = ui.round(surface, 20)
        clipToOutline = true
        setPadding(0, ui.dp(3), 0, ui.dp(3))
        elevation = if (spec.dark) 3f * density else 2f * density
        if (Build.VERSION.SDK_INT >= 28) {
            outlineAmbientShadowColor = spec.shadowTint
            outlineSpotShadowColor = spec.shadowTint
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        // 色带只随尺寸重建，长列表滚动和底栏采样不分配新位图。
        edge.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), spec.edgeLight, spec.edgeShade, Shader.TileMode.CLAMP)
        light.shader = LinearGradient(0f, 0f, 0f, 18f * density,
            spec.innerGlow, alphaOf(spec.innerGlow, 0f), Shader.TileMode.CLAMP)
    }

    override fun onDrawForeground(canvas: Canvas) {
        super.onDrawForeground(canvas)
        if (width <= 0 || height <= 0) return
        val inset = stroke / 2f
        val r = minOf(radius, minOf(width, height) * .5f)
        bounds.set(inset, inset, width - inset, height - inset)
        canvas.drawRoundRect(bounds, r - inset, r - inset, edge)
        val rim = stroke + density / 2f
        bounds.set(rim, rim, width - rim, height - rim)
        if (r > rim) canvas.drawRoundRect(bounds, r - rim, r - rim, light)
    }
}

internal fun MainActivity.glassCardsEnabled() = glass && style.refraction &&
    prefs.getBoolean("fullGlassCards", false) && Build.VERSION.SDK_INT >= 33 && !isLowRam()

internal fun MainActivity.card(block:LinearLayout.()->Unit){
    if(couiHost?.group(block)==true)return
    // 允许系统阴影延伸到页面留白；分组自身仍按圆角裁切子内容。
    page.clipChildren=false
    if (glassCardsEnabled()) {
        val inner=column().apply(block)
        inner.setPadding(0,dp(5),0,dp(5))
        page.addView(glassCardHost(inner),lp().apply{bottomMargin=dp(10)})
        return
    }
    val box=LiquidGroup(this).apply(block)
    page.addView(box,lp().apply{bottomMargin=dp(10)})
}
internal fun MainActivity.note(text:String){
    if(emitCoui(Caption(text)))return
    val covered=pagePaper!=null
    page.addView(label(text,13,readableInk).apply{
        if(covered){background=round(alphaOf(bg,.88f),16);setPadding(dp(12),dp(9),dp(12),dp(9))}
        else setPadding(dp(7),0,dp(7),dp(13))
        setLineSpacing(dp(3).toFloat(),1f)
    },lp().apply{if(covered)bottomMargin=dp(12)})
}
internal fun MainActivity.bodyText(box:LinearLayout,text:String,size:Int=15,color:Int=muted){
    if(emitCoui(Entry(title=text,danger=color==danger)))return
    box.addView(label(text,size,color).apply{setLineSpacing(dp(3).toFloat(),1f);setPadding(dp(18),dp(12),dp(18),dp(12))},lp())
}
private fun MainActivity.tileColor(icon:String):Int = when(icon){
    "moon","layers","spark","star"->if(dark)0xffb8a7ff.toInt() else 0xff6447cd.toInt()
    "shield","leaf","battery","pulse"->if(dark)0xff64ddc2.toInt() else 0xff008168.toInt()
    "bolt","temp","sun"->if(dark)0xffffbd7c.toInt() else 0xffb65902.toInt()
    else->accent
}
internal fun MainActivity.line(box:LinearLayout,inset:Int=19){
    if(coui)return
    if(box.childCount>0)box.addView(View(this).apply {setBackgroundColor(alphaOf(ink,if(dark).1f else .074f))},lp(-1,dp(.5f).coerceAtLeast(1)).apply{marginStart=dp(inset);marginEnd=dp(18)})
}
private fun MainActivity.captions(t:String,s:String,fg:Int)=column().apply{
    addView(label(t,16,fg,true),lp())
    if(s.isNotEmpty())addView(label(s,13,muted).apply{setLineSpacing(dp(2).toFloat(),1f)},lp().apply{topMargin=dp(4)})
}
internal fun MainActivity.row(box:LinearLayout,title:String,sub:String="",value:String="",icon:String="",enabled:Boolean=true,tint:Int=ink,link:Boolean=false,marked:Boolean?=null,action:(()->Unit)?=null){
    if(emitCoui(Entry(title,sub,value,icon,enabled,tint==danger,link,click=action,mark=marked!=null,checked=marked==true)))return
    line(box,if(icon.isEmpty())19 else 64)
    val r=horizontal().apply {
        minimumHeight=dp(if(sub.isEmpty())56 else 70);isEnabled=enabled;alpha=if(enabled)1f else .57f
        if(action!=null){background=pressed();isFocusable=true;setOnClickListener{if(isEnabled)action()}}
        setPadding(dp(18),dp(11),dp(if(action==null)18 else 13),dp(11))
    }
    if(icon.isNotEmpty()){
        val c=if(tint==danger)danger else tileColor(icon)
        val size = dp(34)
        r.addView(SymbolView(this,icon,c,20).apply {
            background=round(alphaOf(c,if(dark).17f else .09f),12)
        },lp(size,size).apply{marginEnd=dp(12)})
    }
    r.addView(captions(title,sub,tint),lp(0,-2,1f))
    if(value.isNotEmpty())r.addView(label(value,14,if(tint==ink)muted else tint,true).apply {
        maxWidth=(resources.displayMetrics.widthPixels*.36f).toInt();gravity=Gravity.END;maxLines=3;ellipsize=TextUtils.TruncateAt.END
    },lp(-2,-2).apply{marginStart=dp(6)})
    if(action!=null)r.addView(SymbolView(this,"right",alphaOf(muted,.76f),16),lp(dp(20),dp(22)))
    box.addView(r,lp())
}
internal fun MainActivity.policyReading(box: LinearLayout, title: String, value: String, sub: String = "", icon: String = "") {
    if (emitCoui(Entry(title, sub, value, icon))) return
    line(box)
    val r = horizontal().apply { minimumHeight = dp(58); setPadding(dp(16), dp(11), dp(16), dp(11)) }
    if (icon.isNotEmpty()) r.addView(SymbolView(this, icon, accent, 20).apply {
        background = round(alphaOf(accent, .11f), 10)
    }, lp(dp(32), dp(32)).apply { marginEnd = dp(10) })
    r.addView(captions(title, sub, ink), lp(0, -2, 1f))
    r.addView(label(value, 13, style.activeText, true).apply {
        background = round(alphaOf(accent, .11f), 16)
        setPadding(dp(11), dp(5), dp(11), dp(5))
        maxWidth = resources.displayMetrics.widthPixels * 2 / 5
    }, lp(-2, -2).apply { marginStart = dp(8) })
    box.addView(r, lp())
}
internal fun MainActivity.toggle(box:LinearLayout,title:String,sub:String,checked:Boolean,enabled:Boolean=true,icon:String="",pkg:String?=null,change:(Boolean)->Unit){
    if(emitCoui(Entry(title,sub,icon=icon,pkg=pkg,enabled=enabled,toggle={ if(enabled && !busy)change(it) },checked=checked)))return
    line(box)
    val r=horizontal().apply {minimumHeight=dp(58);alpha=if(enabled)1f else .56f;setPadding(dp(18),dp(9),dp(17),dp(9))}
    if (pkg != null || icon.isNotEmpty()) {
        val image = if (pkg != null) bookIcon(pkg, title, false) else SymbolView(this, icon, accent, 21).apply {
            background = round(alphaOf(accent, .11f), 12)
        }
        r.addView(image, lp(dp(38), dp(38)).apply { marginEnd = dp(10) })
    }
    r.addView(captions(title,sub,ink),lp(0,-2,1f).apply{marginEnd=dp(12)})
    val sw=styleSwitch().apply{
        isChecked=checked;isEnabled=enabled;contentDescription=title;showText=false
        if(!glass){
            switchMinWidth=dp(49);thumbDrawable=round(Color.WHITE,14).apply{setSize(dp(25),dp(25))}
            trackDrawable=StateListDrawable().apply{
                fun track(color:Int)=round(color,16).apply{setSize(dp(50),dp(29))}
                addState(intArrayOf(android.R.attr.state_checked),track(accent));addState(intArrayOf(),track(mix(surface,ink,.23f)))
            }
        }
        setOnCheckedChangeListener { button,newValue ->
            if(isEnabled && !busy)change(newValue)
            else if(button.isChecked!=checked)button.isChecked=checked
        }
    }
    r.addView(sw,lp(-2,dp(48)))
    if(enabled){r.background=pressed();r.setOnClickListener{sw.performClick()}}
    box.addView(r,lp())
}
internal fun MainActivity.slider(box:LinearLayout,title:String,sub:String,value:Int,range:IntRange,step:Int=1,unit:String="",enabled:Boolean=true,change:(Int)->Unit){
    if(emitCoui(RangeRow(title,sub,value,range,step,unit,enabled){ if(enabled && !busy)change(it) }))return
    line(box)
    val r=column().apply{setPadding(dp(18),dp(14),dp(18),dp(3));alpha=if(enabled)1f else .58f}
    val h=horizontal();h.addView(label(title,15,ink,true),lp(0,-2,1f))
    val valText=label("$value$unit",15,accent,true);h.addView(valText,lp(-2,-2));r.addView(h,lp())
    if(sub.isNotEmpty())r.addView(label(sub,13,muted),lp().apply{topMargin=dp(5)})
    val seek=styleSeek().apply {
        max=((range.last-range.first)/step).coerceAtLeast(1);progress=((value-range.first)/step).coerceIn(0,max)
        isEnabled=enabled;contentDescription=title
        if(!glass){progressTintList=ColorStateList.valueOf(accent);thumbTintList=ColorStateList.valueOf(accent)}
        setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
            var held=false
            override fun onProgressChanged(s:SeekBar,p:Int,fromUser:Boolean){
                val n=range.first+p*step;valText.text="$n$unit"
                if(Build.VERSION.SDK_INT>=30)s.stateDescription=valText.text
                if(fromUser && !held && enabled)commitLater { change(n) }
            }
            override fun onStartTrackingTouch(s:SeekBar){held=true}
            override fun onStopTrackingTouch(s:SeekBar){
                held=false
                val n=range.first+s.progress*step
                if(enabled)commitLater { change(n) }
            }
        })
    }
    r.addView(seek,lp(-1,dp(48)));box.addView(r,lp())
}
internal fun MainActivity.actionLabel(title:String,secondary:Boolean=false,enabled:Boolean=true,action:()->Unit)=
    label(title,16,if(secondary)accent else if(dark)bg else Color.WHITE,true).apply{
        gravity=Gravity.CENTER;minimumHeight=dp(52);isEnabled=enabled;alpha=if(enabled)1f else .48f
        background=pressed(if(secondary)mix(surface,accent,.09f) else accent,26);isFocusable=true
        setOnClickListener{if(isEnabled)action()};setPadding(dp(12),dp(9),dp(12),dp(9))
    }
internal fun MainActivity.button(title:String,enabled:Boolean=true,secondary:Boolean=false,action:()->Unit){
    if(emitCoui(Action(title,enabled,secondary,action)))return
    page.addView(actionLabel(title,secondary,enabled,action),lp().apply{topMargin=dp(4);bottomMargin=dp(7)})
}

internal fun MainActivity.body(box:LinearLayout,text:String,size:Float=14f,color:Int=muted)=bodyText(box,text,size.roundToInt(),color)
