// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import android.app.Dialog
import android.app.AlertDialog
import android.graphics.drawable.ColorDrawable
import android.graphics.Color
import android.os.Build
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.ScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ArrayAdapter
import android.widget.ListView
import android.text.TextWatcher
import android.text.Editable

internal fun MainActivity.canAdvise(retry:Boolean) = CustomAi.saved(this)!=null || guestUsage.canSend(retry)
internal fun MainActivity.aiPrivacy(builtin:String) = if (CustomAi.saved(this)==null) builtin else getString(R.string.ai_custom_notice)

internal fun MainActivity.aiServiceCard() {
    val cfg=CustomAi.saved(this)
    val s=studio
    val editable=!busy && !s.hasRequest && s.domainRequest==null && !s.domainPending
    card {
        row(this, getString(R.string.ai_backend), cfg?.let { getString(R.string.ai_selected_model,it.second) } ?: getString(R.string.ai_default),
            getString(if(cfg==null) R.string.ai_setup else R.string.ai_edit), "spark", enabled=editable) { configureAi() }
        if(cfg==null) row(this,"今日额度","北京时间 00:00 重置",guestUsage.text(),"chart",enabled=!busy,link=true){go("quota","AI 调节额度")}
        row(this,getString(R.string.ai_test),if(cfg==null)getString(R.string.ai_quota_check) else getString(R.string.ai_test_cost),icon="refresh", enabled=editable && !guestUsage.loading){
            if(cfg==null) queryGuestQuota() else ask(getString(R.string.ai_test),getString(R.string.ai_test_cost),getString(R.string.ai_test)){
                if(!busy && started && cfg==CustomAi.saved(this@aiServiceCard)) fetch(getString(R.string.ai_test),{
                    if(runCatching{CustomAi.test(this@aiServiceCard,cfg.first,cfg.second,"")}.getOrDefault(false))getString(R.string.ai_success) else getString(R.string.ai_failed)
                }){toast(it)}
            }
        }
    }
    if(cfg==null && guestUsage.message.isNotBlank())note(guestUsage.message)
    else if(cfg==null && guestUsage.current()!=null)note(getString(R.string.ai_builtin_ok))
}

private fun MainActivity.configureAi(){
    if(busy || isFinishing || isDestroyed)return
    val cfg=CustomAi.saved(this)
    val dlg=Dialog(this,if(dark) android.R.style.Theme_Material_Dialog_NoActionBar else android.R.style.Theme_Material_Light_Dialog_NoActionBar)
    val box=column().apply{background=round(surface,24);setPadding(dp(20),dp(18),dp(20),dp(18))}
    fun text(id:Int,large:Boolean=false)=label(getString(id),if(large)20 else 14,if(large)ink else muted,large).also{box.addView(it,lp().apply{bottomMargin=dp(8)})}
    fun entry(id:Int,value:String="",secret:Boolean=false)=EditText(this).apply {
        setSingleLine();isSaveEnabled=false;setTextColor(ink);setHintTextColor(muted);textSize=15f;hint=getString(id)
        inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or (if(secret)InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_TEXT_VARIATION_URI)
        if(Build.VERSION.SDK_INT>=26){ importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS; imeOptions=imeOptions or android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING }
        setText(value);setPadding(dp(12),dp(10),dp(12),dp(10));background=round(bg,14);minimumHeight=dp(48)
        box.addView(this,lp().apply{bottomMargin=dp(12)})
    }
    text(R.string.ai_setup,true);text(R.string.ai_openai)
    text(R.string.ai_url);val base=entry(R.string.ai_url_hint,cfg?.first.orEmpty())
    text(R.string.ai_key);val key=entry(if(cfg==null)R.string.ai_key else R.string.ai_keep_key,secret=true)
    text(R.string.ai_key_note);text(R.string.ai_model);val model=entry(R.string.ai_model_hint,cfg?.second.orEmpty())
    val info=text(R.string.ai_test_cost)
    var working=false
    val controls=mutableListOf<View>(base,key,model)
    fun setWorking(v:Boolean){working=v;controls.forEach{it.isEnabled=!v}}
    fun <T> request(fn:(String,String,String)->T,ok:(T)->Unit){
        if(working || !dlg.isShowing || !started)return
        val url=base.text.toString().trim();val id=model.text.toString().trim();val secret=key.text.toString().trim()
        info.setText(R.string.ai_working);setWorking(true)
        io.execute{
            val result=runCatching{fn(url,id,secret)}
            main.post{
                if(!dlg.isShowing || isDestroyed || isFinishing)return@post
                setWorking(false);info.setText(R.string.ai_failed)
                result.onSuccess{ok(it)}
            }
        }
    }
    fun action(id:Int,primary:Boolean=false,click:()->Unit){val v=actionLabel(getString(id),!primary,true,click);controls.add(v);box.addView(v,lp().apply{bottomMargin=dp(6)})}
    action(R.string.ai_models){request({u,_,k->CustomAi.models(this,u,k)}){items->
        if(items.isEmpty())info.setText(R.string.ai_empty) else {
            info.setText(R.string.ai_model_hint)
            val search=EditText(this).apply{hint=getString(R.string.ai_search);isSaveEnabled=false;setSingleLine()}
            val adapter=ArrayAdapter<String>(this,android.R.layout.simple_list_item_1,items)
            val list=ListView(this).apply{this.adapter=adapter}
            val layout=column().apply{addView(search);addView(list,lp(-1,dp(320)))}
            val picker=AlertDialog.Builder(this).setTitle(R.string.ai_model).setView(layout).setNegativeButton(android.R.string.cancel,null).create()
            list.setOnItemClickListener{_,_,pos,_->model.setText(adapter.getItem(pos));picker.dismiss()}
            search.addTextChangedListener(object:TextWatcher{
                override fun afterTextChanged(s:Editable?){adapter.filter.filter(s.toString())}
                override fun beforeTextChanged(s:CharSequence?,a:Int,b:Int,c:Int){}
                override fun onTextChanged(s:CharSequence?,a:Int,b:Int,c:Int){}
            });picker.show();dlg.setOnCancelListener{picker.dismiss()}
        }
    }}
    action(R.string.ai_test){request({u,id,k->CustomAi.test(this,u,id,k)}){info.setText(if(it) R.string.ai_test_only else R.string.ai_failed)}}
    fun saved(){
        dlg.dismiss();studio.discard();studio.kin.clear();studio.domainAdvice=null;studio.domainMessage="";guestUsage.consume();render()
        val selected=CustomAi.saved(this)
        if(selected==null)queryGuestQuota() else toast(getString(R.string.ai_selected_model,selected.second))
    }
    action(R.string.ai_save,true){request({u,id,k->
        CustomAi.save(this,u,id,k)
        check(CustomAi.saved(this)==(canonicalBase(u) to id))
    }){saved()}}
    if(cfg!=null)action(R.string.ai_clear){
        AlertDialog.Builder(this).setTitle(R.string.ai_clear).setMessage(R.string.ai_clear_notice)
            .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok){_,_->request({_,_,_->CustomAi.clear(this)}){saved()}}.show()
    }
    action(android.R.string.cancel){dlg.dismiss()}
    dlg.setContentView(ScrollView(this).apply{addView(box);overScrollMode=View.OVER_SCROLL_NEVER})
    dlg.window?.apply{setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT));addFlags(WindowManager.LayoutParams.FLAG_SECURE);setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);setGravity(Gravity.CENTER)}
    dlg.setOnDismissListener{key.text.clear();if(modal===dlg)modal=null}
    modal?.dismiss();modal=dlg;dlg.show();dlg.window?.setLayout(minOf(resources.displayMetrics.widthPixels-dp(28),dp(540)),(resources.displayMetrics.heightPixels*.85f).toInt())
}
