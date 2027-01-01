// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import android.graphics.*
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.text.TextUtils
import androidx.compose.runtime.key
import androidx.compose.ui.viewinterop.AndroidView
import com.mess1on.socfreqcap.coui.InlineContent
import com.mess1on.socfreqcap.coui.Entry
import java.util.Locale

internal val MainActivity.packMode get()=if(prefs.getBoolean("power_dual",false))Pack.DUAL else Pack.SINGLE
private fun fmt(pattern:String,vararg v:Any)=String.format(Locale.ROOT,pattern,*v)
private fun Double?.powerLabel()=this?.let{fmt("%.2f W",it)}?:"—"
private fun Drain.amount(pack:Pack)=watts(pack).powerLabel()
private fun Double?.degrees()=this?.let{fmt("%.1f°C",it)}?:"—"
private class BatteryPlot(private val a:MainActivity,private val info:PowerSession):View(a){
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private val trace=Path()
    private val rect=RectF()
    private val steps=info.curve
    private val side=a.dp(15)
    private val names=steps.mapNotNull{it.pkg}.distinct().take(32)
    private val icons=mutableMapOf<String,Bitmap>()
    private val pending=mutableSetOf<String>()
    init {contentDescription=a.getString(R.string.ps_chart)+" · "+durationText(info.span)}
    override fun onAttachedToWindow(){
        super.onAttachedToWindow()
        for(pkg in names)if(pending.add(pkg))a.appIcons.request(IconKey(pkg,a.dp(32).coerceIn(36,160))){icon->
            if(icon!=null){icons[pkg]=icon;invalidate()}
        }
    }
    override fun onDraw(c:Canvas){
        super.onDraw(c)
        val left=a.dp(37).toFloat();val right=width-a.dp(6).toFloat();val top=a.dp(11).toFloat();val bottom=height-a.dp(25).toFloat()
        if(right<=left||bottom<=top)return
        val w=right-left; val h=bottom-top
        p.textSize=a.dp(10).toFloat();p.strokeWidth=a.dp(.6f).coerceAtLeast(1).toFloat();p.style=Paint.Style.FILL
        for(i in 0..5){val y=top+h*i/5f;p.color=alphaOf(a.muted,.19f);c.drawLine(left,y,right,y,p);p.color=a.muted;p.textAlign=Paint.Align.RIGHT;c.drawText("${100-i*20}%",left-a.dp(5),y+p.textSize*.32f,p)}
        val span=info.span.coerceAtLeast(1)
        val div=if(w>a.dp(260))4 else 3
        for(i in 0..div){val x=left+w*i/div;p.color=alphaOf(a.muted,.12f);c.drawLine(x,top,x,bottom,p);p.textAlign=when(i){0->Paint.Align.LEFT;div->Paint.Align.RIGHT;else->Paint.Align.CENTER};p.color=a.muted;c.drawText(if(i==0)"0" else durationText(span*i/div),x,bottom+a.dp(16),p)}
        if(steps.isEmpty())return
        fun x(m:Long)=left+w*(m.toDouble()/span).toFloat()
        fun y(v:Int)=bottom-h*v/100f
        trace.reset();var last=steps.first();trace.moveTo(x(last.ms),y(last.pct))
        for(pt in steps){trace.lineTo(x(pt.ms),y(last.pct));trace.lineTo(x(pt.ms),y(pt.pct));last=pt}
        p.style=Paint.Style.STROKE;p.strokeWidth=a.dp(1.9f).toFloat();p.strokeJoin=Paint.Join.ROUND;p.color=a.accent;c.drawPath(trace,p)
        p.style=Paint.Style.FILL;c.drawCircle(x(last.ms),y(last.pct),a.dp(3).toFloat(),p)
        val lastX=FloatArray(3){-100f};var prev:String?=null
        for(pt in steps){
            if(prev==pt.pkg)continue
            prev=pt.pkg;val icon=icons[pt.pkg]?:continue
            val l=(x(pt.ms)-side/2f).coerceIn(left,(right-side).coerceAtLeast(left));val row=lastX.indexOfFirst{l-it>=side+a.dp(1)};if(row<0)continue
            val b=bottom-row*(side+a.dp(1))-a.dp(2);if(y(pt.pct)>b-side-a.dp(5))continue
            lastX[row]=l;rect.set(l,b-side,l+side,b);p.isFilterBitmap=true;c.drawBitmap(icon,null,rect,p)
        }
    }
}
private fun MainActivity.dashboardView(create:()->View){
    if(!emitCoui(InlineContent { key(status["tick"],packMode,dark,accent,usageFrame?.at,historicFrame?.id) { AndroidView(factory={create()}) } }))page.addView(create(),lp().apply{bottomMargin=dp(9)})
}

internal fun MainActivity.powerDashboard(){
    val archived=route=="energy_record"
    val st=if(archived)emptyMap<String,String>() else status
    val d=st.dailyPower();val pack=packMode
    val f=if(archived)historicFrame else usageFrame?.takeIf{ready && st.freshStats() && st.number("pid")==it.pid && android.os.SystemClock.elapsedRealtime()-it.at in 0..45000}
    val level=st.number("batt").takeIf{it in 0..100}?.toInt()?:f?.pct
    if(archived)section(getString(R.string.ph_title),recordStamp(f?.id.orEmpty()))
    section(getString(R.string.ps_chart),level?.let{"$it%"}?:"—")
    if(f!=null) {
        dashboardView {
            column().also{box->
                box.background=round(surface,20);box.setPadding(dp(11),dp(10),dp(11),dp(12))
                box.addView(BatteryPlot(this,f),lp(-1,dp(208)))
                val sensors=horizontal();box.addView(sensors,lp().apply{topMargin=dp(8)})
                val meta=listOf(fmt("%.2f Wh",f.all.mj*pack.factor/3600000.0).takeIf{f.all.ms>0}?:"—",f.temperature.degrees(),f.volts?.let{fmt("%.3f V",it)}?:"—",if(archived)getString(R.string.ph_saved) else when(st["stat_power"]){"plugged"->getString(R.string.ps_plug);"on","off","sensor","handback"->getString(R.string.ps_unplug);else->"—"})
                for(t in meta)sensors.addView(label(t,12,muted).apply{gravity=Gravity.CENTER},lp(0,-2,1f))
            }
        }
        val usageFull=f.fullUah
        val estimate=f.estimatedMs(usageFull,pack)
        val standby=if(f.id==null)st.standby("off") else if(f.idleMs>=600000 && f.idleUah>0)f.idleUah*3600.0/f.idleMs else null
        val idle=standby?.let{v->if(usageFull>0)fmt("%.1f%%/h",v*100000/usageFull)else fmt("%.0f mA",v)}?:"—"
        dashboardView {
            horizontal().also{box->box.background=round(surface,20);box.setPadding(dp(3),dp(14),dp(3),dp(14))
                val values=listOf(f.all.watts(pack).powerLabel(),durationText(f.all.ms),estimate?.let{(if(f.all.ms<600000)"≈" else "")+durationText(it)}?:getString(if(f.all.ms<1000)R.string.dp_short else R.string.ph_no_est),idle)
                val labels=listOf(R.string.ps_mean,R.string.ps_used,R.string.ps_estimate,R.string.ps_idle)
                values.forEachIndexed{i,v->val col=column();box.addView(col,lp(0,-2,1f));col.addView(label(v,15,if(i==3)muted else accent,true).apply{gravity=Gravity.CENTER;maxLines=1;if(android.os.Build.VERSION.SDK_INT>=26)setAutoSizeTextTypeUniformWithConfiguration(10,16,1,android.util.TypedValue.COMPLEX_UNIT_SP)},lp(-1,dp(25)));col.addView(label(getString(labels[i]),12,muted).apply{gravity=Gravity.CENTER},lp().apply{topMargin=dp(4)})}
            }
        }
    }else note(getString(R.string.ps_wait))
    if(!archived){
    section(getString(R.string.ps_mode),if(pack==Pack.DUAL)"×2" else "×1")
    segmentControl(listOf(getString(R.string.ps_single),getString(R.string.ps_dual)),pack.ordinal,true){i->
        prefs.edit().putBoolean("power_dual",i==1).apply();render()
    }
    note(getString(R.string.ps_calibration))
    if(ready && "BATT_CURRENT_UNIT" in conf){
        val options=listOf("auto","ua","ma")
        val names=listOf(getString(R.string.ps_auto),"µA","mA")
        val selected=options.indexOf(conf["BATT_CURRENT_UNIT"]?.lowercase()).coerceAtLeast(0)
        card {row(this,getString(R.string.ps_unit),getString(if(selected==0)R.string.ps_unit_missing else R.string.ps_unit_note),names[selected],enabled=!busy){
            choose(getString(R.string.ps_unit),names,selected){i->
                if(i in options.indices && i!=selected)ask(getString(R.string.ps_unit),getString(R.string.ps_unit_confirm,names[i]),getString(R.string.ps_save)){
                    save(mapOf("BATT_CURRENT_UNIT" to options[i]))
                }
            }
        }}
    }
    }
    if(f!=null){
        section(getString(R.string.ps_scenes),getString(if(archived)R.string.ph_title else R.string.ps_session))
        for(game in listOf(true,false)){
            val group=if(game)f.game else f.daily;val opened=if(game)usageGame else usageApps
            val rows=f.rows.filter{it.game==game}.sortedByDescending{it.stats.ms}
            card {
                val title=getString(if(game)R.string.ps_games else R.string.ps_apps)
                row(this,(if(opened)"▾  " else "▸  ")+title+"    "+group.amount(pack),value=durationText(group.ms),enabled=rows.isNotEmpty()){
                    if(game)usageGame=!opened else usageApps=!opened;render()
                }
                if(opened) for(r in rows){
                    val name=(if(archived)historicNames else usageNames)[r.pkg]?:r.pkg;val s=r.stats
                    val sub=buildString{append(s.amount(pack));if(s.tempMs>0){append("   ·   ");append(s.temp.degrees());append(" / ");append((s.peak/10.0).degrees())}}
                    if(emitCoui(Entry(name,sub,durationText(s.ms),pkg=r.pkg)))continue
                    line(this,66);val item=horizontal();item.setPadding(dp(15),dp(10),dp(15),dp(10))
                    item.addView(bookIcon(r.pkg,name,false),lp(dp(36),dp(36)))
                    val cap=column();cap.addView(label(name,15,ink,true).apply{maxLines=1;ellipsize=TextUtils.TruncateAt.END},lp());cap.addView(label(sub,12,muted),lp().apply{topMargin=dp(4)})
                    item.addView(cap,lp(0,-2,1f).apply{marginStart=dp(10);marginEnd=dp(5)})
                    item.addView(label(durationText(s.ms),13,muted),lp(-2,-2));addView(item,lp())
                }
            }
        }
        note(getString(R.string.ps_explain))
    }
    d?.let{dailyCard(it)}
}
