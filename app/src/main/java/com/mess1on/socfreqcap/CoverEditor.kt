// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
@file:Suppress("DEPRECATION")
package com.mess1on.socfreqcap

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle

internal enum class Cover(val title:Int, val image:Int=0) {
    RAIN(R.string.cover_rain,R.drawable.cover_rain),
    SAKURA(R.string.cover_sakura,R.drawable.cover_sakura),
    BLOOM(R.string.cover_bloom,R.drawable.cover_bloom), LATTE(R.string.cover_latte,R.drawable.cover_latte),
    FROST(R.string.cover_frost,R.drawable.cover_frost), AZURE(R.string.cover_azure,R.drawable.cover_azure),
    PHOTO(R.string.cover_photo), FOLLOW(R.string.cover_follow);
    companion object {
        fun fromKey(key:String?)=when(key) {
            null, "WAVE" -> AZURE
            else -> entries.firstOrNull{it.name==key} ?: AZURE
        }
    }
}

/** 选图仅更新预览。主卡照片与整页壁纸分开保存，内置图片只记名称。 */
internal class CoverEditor(private val ui: MainActivity) {
    private val context=ui.applicationContext
    private val lowRam=ui.isLowRam()
    private val prefs get()=ui.prefs
    private val current get()=Cover.fromKey(prefs.getString(KEY,null))
    private var picking=false
    private var generation=0
    var busy=false; private set
    var saved:Paper?=null; private set
    var draft:Paper?=null; private set
    var selected=current; private set
    var thumbs=emptyMap<Cover,Bitmap>(); private set
    private var savedOpacity=prefs.getInt(KEY_ALPHA,100).coerceIn(0,100)
    private var savedTextColor=prefs.getInt(KEY_INK,Color.WHITE) or 0xff000000.toInt()
    var opacity=savedOpacity; private set
    var textColor=savedTextColor; private set
    val followsWallpaper get()=current==Cover.FOLLOW
    private fun frameKey(item:Cover) = "$KEY.frame.${item.name}"
    private fun restored(item:Cover,p:Paper) = p.copy(frame=CoverFrame.decode(prefs.getString(frameKey(item),null)) ?: CoverFrame.original(p.style))
    /** 透明度保存在独立偏好里，不重写照片或整页壁纸。 */
    fun styled(p:Paper?):Paper? = p?.let { if (it.style.visible == opacity) it else it.copy(style = it.style.copy(visible = opacity)) }
    val changed get()=selected!=current || draft!=saved || opacity!=savedOpacity || textColor!=savedTextColor
    val preview get()=styled(if(selected==Cover.FOLLOW)ui.legacyHero else draft)
    private val editing get()=ui.route=="cover"
    fun label()=ui.getString(current.title)
    fun saveInstance(out:Bundle){out.putBoolean("cover.pick",picking)}
    fun open(){ui.go("cover",ui.getString(R.string.cover_title))}
    fun followWallpaper(){
        generation++; busy=false
        prefs.edit().remove(KEY).apply()
        saved=null; draft=null; selected=Cover.FOLLOW
    }
    private fun decode(item:Cover,sample:Int):Bitmap = checkNotNull(BitmapFactory.decodeResource(
        context.resources,item.image,BitmapFactory.Options().apply {inScaled=false;inSampleSize=sample}))
    private fun picture(bitmap:Bitmap)=Paper(bitmap,bitmap,PaperStyle(PaperTarget.HERO,visible=100))
    private fun load(item:Cover):Paper? = when(item){
        Cover.FOLLOW -> null
        Cover.PHOTO -> restored(item,checkNotNull(PaperStore.load(context,lowRam,cover=true)))
        else -> restored(item,picture(decode(item,if(lowRam)2 else 1)))
    }
    private fun work(block:()->Paper?,done:(Paper?)->Unit){
        val token=++generation
        busy=true
        if(editing)ui.render()
        PaperStore.worker.execute {
            val result=try{Result.success(block())}catch(e:Exception){Result.failure(e)}catch(e:OutOfMemoryError){Result.failure(e)}
            ui.main.post {
                if(ui.isFinishing || ui.isDestroyed || token!=generation)return@post
                busy=false
                result.fold(done,{
                    ui.toast(ui.getString(R.string.cover_error))
                    if(editing)ui.render()
                })
            }
        }
    }
    fun restore(wasPicking:Boolean){
        picking=wasPicking
        val item=current
        if(item==Cover.FOLLOW)return
        work({load(item)}){ saved=it;draft=it;ui.render() }
    }
    fun enter(){
        selected=current;draft=saved;opacity=savedOpacity;textColor=savedTextColor
        if(thumbs.isNotEmpty())return
        PaperStore.worker.execute {
            val images=Cover.entries.filter{it.image!=0}.mapNotNull { item->
                runCatching{item to decode(item,4)}.getOrNull()
            }.toMap()
            ui.main.post {
                if(ui.isDestroyed || ui.isFinishing)return@post
                thumbs=images
                if(editing)ui.render()
            }
        }
    }
    fun select(item:Cover){
        if(!editing || busy || item==Cover.PHOTO)return
        if(item==current || item.image==0){
            selected=item;draft=if(item==current)saved else null;ui.render();return
        }
        work({load(item)}){selected=item;draft=it;ui.render()}
    }
    fun pick(){
        if(busy || picking || !editing)return
        val intent=Intent(Intent.ACTION_OPEN_DOCUMENT).apply{
            type="image/*";addCategory(Intent.CATEGORY_OPENABLE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);putExtra(Intent.EXTRA_LOCAL_ONLY,true)
        }
        try {picking=true;ui.startActivityForResult(intent,PICK)}
        catch(_:Exception){picking=false;ui.toast(ui.getString(R.string.cover_error))}
    }
    fun receive(code:Int,data:Intent?){
        if(!picking)return
        picking=false
        if(code!=Activity.RESULT_OK || !editing)return
        val uri=data?.data ?: return ui.toast(ui.getString(R.string.cover_error))
        work({picture(PaperStore.importPhoto(context,uri,lowRam))}){
            selected=Cover.PHOTO;draft=it;ui.render(false)
        }
    }
    fun crop(source:Paper, frame:CoverFrame){
        if(!editing || busy || draft !== source || selected==Cover.FOLLOW)return
        if(frame==(source.frame ?: CoverFrame.original(source.style)))return
        draft=source.copy(frame=frame)
        ui.render()
    }
    fun setOpacity(value:Int){
        if(!editing || busy)return
        val next=value.coerceIn(0,100)
        if(next==opacity)return
        opacity=next;ui.render()
    }
    fun setTextColor(color:Int){
        if(!editing || busy)return
        val next=color or 0xff000000.toInt()
        if(next==textColor)return
        textColor=next;ui.render()
    }
    fun resetFrame(){ draft?.let { crop(it,CoverFrame()) } }
    fun apply(){
        if(!editing || busy || !changed)return
        val item=selected
        val next=draft
        fun finish(){
            prefs.edit().putString(KEY,item.name).also { edit ->
                if(next!=null)edit.putString(frameKey(item),(next.frame ?: CoverFrame.original(next.style)).encode())
                edit.putInt(KEY_ALPHA,opacity);edit.putInt(KEY_INK,textColor)
            }.apply()
            saved=next;savedOpacity=opacity;savedTextColor=textColor
            if(item!=Cover.PHOTO) PaperStore.worker.execute {runCatching{PaperStore.save(context,null,cover=true)}}
            ui.back();ui.toast(ui.getString(R.string.cover_applied))
        }
        if(item==Cover.PHOTO && next!=null && next.picture !== saved?.picture)
            work({PaperStore.save(context,next,cover=true);next}){finish()}
        else finish()
    }
    fun interceptBack():Boolean {
        if(!editing)return false
        if(busy)return true
        if(!changed)return false
        ui.ask(ui.getString(R.string.cover_discard),ui.getString(R.string.cover_keep),ui.getString(R.string.cover_drop)){
            selected=current;draft=saved;opacity=savedOpacity;textColor=savedTextColor;ui.back()
        }
        return true
    }
    companion object {const val PICK=4812;private const val KEY="overview.cover.v1";private const val KEY_ALPHA="overview.cover.alpha";private const val KEY_INK="overview.cover.ink"}
}
