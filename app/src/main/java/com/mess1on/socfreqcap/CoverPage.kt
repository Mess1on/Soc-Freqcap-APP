// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.compose.runtime.key
import androidx.compose.ui.viewinterop.AndroidView
import com.mess1on.socfreqcap.coui.InlineContent

/** 预览使用概览原卡；只有静态图片区域共用 Android View，设置项由各自主题渲染。 */
internal fun MainActivity.drawCover() {
    val editor=cover
    val selected=editor.selected
    val preview=editor.preview
    val available=!editor.busy
    val thumbs=editor.thumbs
    section(getString(R.string.cover_preview),getString(if(available) selected.title else R.string.cover_loading))
    fun sample(): View {
        val hero=overviewHero(preview,preview=true)
        val linked=connected || demo
        hero.peak.text=if(restrictedCpu)status.peak() else if(linked && status.running())corePeak else "—"
        hero.detail.text=if(linked) "SoC  ${status.unitValue("temp","°C")}    ·    ${getString(R.string.cover_battery)}  ${status.unitValue("batt","%")}" else ""
        if(preview!=null && selected!=Cover.FOLLOW && available)bindCover(hero.frame, preview)
        return hero.frame
    }
    if(!emitCoui(InlineContent {
        key(preview,available,dark,accent) { AndroidView(factory={sample().insetCover()}) }
    })) page.addView(sample(),lp().apply{bottomMargin=dp(8)})
    if(preview!=null && selected!=Cover.FOLLOW){
        val frame=preview.frame ?: CoverFrame.original(preview.style)
        card {
            row(this,getString(R.string.cover_reset),getString(R.string.cover_move),
                value="${(frame.zoom*100+0.5f).toInt()}%",icon="refresh",enabled=available){editor.resetFrame()}
        }
    }
    section(getString(R.string.cover_choices))
    if(!emitCoui(InlineContent {
        key(selected,thumbs,available,accent,dark) { AndroidView(factory={coverGrid().insetCover()}) }
    })) page.addView(coverGrid(),lp().apply{bottomMargin=dp(8)})
    card {
        row(this,getString(R.string.cover_pick),getString(R.string.cover_private),
            icon="photo",enabled=available,link=true){editor.pick()}
        if(legacyHero!=null)row(this,getString(R.string.cover_follow),icon="layers",enabled=available,
            marked=selected==Cover.FOLLOW){editor.select(Cover.FOLLOW)}
    }
    button(getString(R.string.cover_apply),available && editor.changed){editor.apply()}
}

private fun View.insetCover()=FrameLayout(context).also { parent ->
    val pad=(16*resources.displayMetrics.density).toInt()
    parent.layoutParams=android.view.ViewGroup.LayoutParams(-1,-2)
    parent.setPadding(pad,0,pad,pad/2)
    parent.addView(this,FrameLayout.LayoutParams(-1,-2))
}

private fun MainActivity.coverGrid():LinearLayout {
    val grid=column()
    val choices=Cover.entries.filter{it.image!=0 || it==Cover.WAVE}
    val chosen=if(cover.selected==Cover.FOLLOW && legacyHero==null) Cover.WAVE else cover.selected
    for(group in choices.chunked(3)){
        val strip=horizontal()
        grid.addView(strip,lp().apply{bottomMargin=dp(8)})
        group.forEachIndexed { i,item ->
            val active=item==chosen
            val tile=FrameLayout(this).apply {
                background=round(surface,15);clipToOutline=true
                contentDescription=getString(item.title);isSelected=active;isFocusable=true
                setOnClickListener {cover.select(item)}
                isEnabled=!cover.busy
            }
            val image=if(item==Cover.WAVE)Tide(this) else ImageView(this).apply {
                scaleType=ImageView.ScaleType.CENTER_CROP
                setImageBitmap(cover.thumbs[item])
            }
            tile.addView(image,FrameLayout.LayoutParams(-1,-1))
            val caption=label(getString(item.title),12,Color.WHITE,true).apply {
                setPadding(dp(8),dp(12),dp(5),dp(6));maxLines=1
                background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(0,0xb0061328.toInt()))
                importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            tile.addView(caption,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))
            if(active){
                tile.foreground=round(Color.TRANSPARENT,15).apply{setStroke(dp(2),accent)}
                val tick=label("✓",13,Color.WHITE,true).apply {
                    background=round(0xe00b60bf.toInt(),12);gravity=Gravity.CENTER
                    importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                tile.addView(tick,FrameLayout.LayoutParams(dp(21),dp(21),Gravity.TOP or Gravity.END).apply{topMargin=dp(6);marginEnd=dp(6)})
            }
            strip.addView(tile,lp(0,dp(72),1f).apply{if(i>0)marginStart=dp(8)})
        }
    }
    return grid
}
