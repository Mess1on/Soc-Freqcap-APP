// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val recordId=Regex("[a-f0-9]{32}")
internal fun recordStamp(id:String):String {
    if(!recordId.matches(id))return "—"
    val t=id.take(16).toLongOrNull(16)?:return "—"
    return SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.getDefault()).format(Date(t))
}
internal fun historyEntries(raw:String):List<Pair<String,Long>> {
    require(raw.length<2048)
    val rows=raw.lineSequence().filter {it.isNotBlank()}.map {
        val id=it.substringBefore(',');require(recordId.matches(id))
        val ms=it.substringAfter(',').toLong();require(ms in 0L..100_000_000_000L)
        id to ms
    }.toList()
    require(rows.size<=20 && rows.distinctBy{it.first}.size==rows.size)
    return rows
}
internal fun parseArchive(id:String,raw:String):PowerSession? {
    if(!recordId.matches(id))return null
    val f=fields(raw);if(f["usage_id"]!=id)return null
    val pid=f["usage_token"]?.substringBefore(',')?.toLongOrNull()?:return null
    return parseUsage(raw,pid,f.number("usage_time"))
}
internal fun MainActivity.showPowerHistory(){
    if(!ready||busy)return
    val title=getString(R.string.ph_title)
    fetch(title,{api("usage_history","list","-")}){text->
        val items=historyEntries(text)
        sheet(title){box,dialog->
            if(route=="energy_record")row(box,getString(R.string.ph_live),icon="clock"){dialog.dismiss();back()}
            if(items.isEmpty())row(box,getString(R.string.ph_empty),getString(R.string.ph_help))
            for((id,ms) in items)row(box,recordStamp(id),getString(R.string.ph_span,durationText(ms)),icon="clock"){
                dialog.dismiss()
                var selected:PowerSession?=null;var names=emptyMap<String,String>()
                fetch(title,{
                    val v=parseArchive(id,api("usage_history","get",id))?:error(getString(R.string.ph_missing))
                    names=powerNames(v);selected=v;""
                }){
                    historicFrame=selected;historicNames=names
                    if(route=="energy_record"){render(false)}else go("energy_record",title)
                }
            }
            if(items.isNotEmpty())row(box,getString(R.string.ph_help))
        }
    }
}
internal fun MainActivity.removePowerRecord(){
    if(!ready||busy)return
    val archive=route=="energy_record"
    val id=(if(archive)historicFrame else usageFrame)?.id
    if(id==null || !recordId.matches(id)){toast(getString(R.string.ph_missing));return}
    val title=getString(if(archive)R.string.ph_delete else R.string.ph_reset)
    val details=if(archive)getString(R.string.ph_delete_detail,recordStamp(id)) else getString(R.string.ph_reset_detail)
    ask(title,details,getString(R.string.ph_remove)){
        if(busy||!ready)return@ask
        fetch(title,{api("usage_history",if(archive)"delete" else "reset",id)}){reply->
            if(reply.trim()!="ok")error(getString(R.string.ph_missing))
            if(archive){historicFrame=null;historicNames=emptyMap();back()}
            else {usageFrame=null;usageNames=emptyMap();nextUsage=0;render();poll()}
            toast(getString(R.string.ph_done))
        }
    }
}
