// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// A tiny status projection; never persist a full app response, user settings or logs.
internal fun adaptationText(raw:String, snapshot:Map<String,String>, app:String):String {
    val text=raw.trimEnd()
    check(text.length in 64..262144 && text.startsWith("#SOCPKG 2\n") && text.endsWith("\n#END SOCPKG 2") &&
        "\n=== GPU ===\n" in text && "\n=== CPU ===\n" in text && '\u0000' !in text) { "适配信息不完整，请重试" }
    val fields=listOf("gpu_ok","gpu_max","gpu_observed_hz","gpu_limit_hz","gpu_observed_limit_hz","gpu_cur_hz")
    val version=snapshot["ver"]?.takeIf { it.matches(Regex("[a-zA-Z0-9. -]{1,48}")) } ?: "unknown"
    return buildString {
        appendLine("#SOCPKG 2")
        appendLine("app=$app");appendLine("module=$version")
        for(key in fields) snapshot[key]?.takeIf { it.matches(Regex("[0-9]{1,11}")) }?.let { appendLine("last_ui.$key=$it") }
        snapshot["gpu_power_state"]?.takeIf { it=="sample_idle" || it=="sample_inactive" }?.let {
            appendLine("last_ui.gpu_power_state=$it")
        }
        appendLine(text.substringAfter('\n'))
    }
}

// Use a pending MediaStore entry, not a root write to a public directory.
@RequiresApi(29)
private fun MainActivity.saveAdaptation(bytes:ByteArray):String {
    val model=Build.MODEL.replace(Regex("[^A-Za-z0-9._-]"),"_").take(48)
    val stamp=SimpleDateFormat("yyyyMMdd-HHmmss-SSS",Locale.ROOT).format(Date())
    val name="socpkg-$model-$stamp.txt"
    val folder="${Environment.DIRECTORY_DOWNLOADS}/Soc智能限频/"
    val v=ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME,name)
        put(MediaStore.MediaColumns.MIME_TYPE,"text/plain")
        put(MediaStore.MediaColumns.RELATIVE_PATH,folder)
        put(MediaStore.MediaColumns.IS_PENDING,1)
    }
    val cr=contentResolver
    val uri=cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,v) ?: error("无法创建适配包，请检查下载目录")
    try {
        val stream=cr.openOutputStream(uri,"w") ?: error("无法写入适配包")
        stream.use { it.write(bytes) }
        check(cr.openInputStream(uri)?.use { it.readBytes().contentEquals(bytes) }==true){"适配包写入不完整"}
        val actual=cr.query(uri,arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),null,null,null)?.use {
            if(it.moveToFirst()) it.getString(0) else null
        } ?: name
        v.clear();v.put(MediaStore.MediaColumns.IS_PENDING,0)
        check(cr.update(uri,v,null,null)==1){"适配包保存失败"}
        return folder+actual
    } catch(e:Exception){
        runCatching { cr.delete(uri,null,null) }
        throw e
    }
}

internal fun MainActivity.exportAdaptation(){
    if(Build.VERSION.SDK_INT<29){toast("需要 Android 10 或更高版本");return}
    ask("导出适配包？","仅采集机型、系统版本、CPU 和 GPU 的频率表、上限及状态。保存到下载目录，不含应用名单、配置或日志，不会自动上传。","导出"){
        val snapshot=status.toMap()
        fetch("导出适配包",{
            // Bundled script also works with R1.0.1 Next. Do not fall back to
            // legacy `pkg`, which also copied private configuration and logs.
            val script=resources.openRawResource(R.raw.soc_adaptation).bufferedReader().use { it.readText() }
            val r=RootShell.execSync("exec /system/bin/sh -c '"+script.replace("'","'\\''")+"'",15000)
            check(r.ok()){ if(r.timeout) "采集超时，请稍后再试" else "无法读取适配信息，请检查 Root 授权" }
            val text=adaptationText(r.out.orEmpty(),snapshot,BuildConfig.VERSION_NAME)
            saveAdaptation(text.toByteArray(Charsets.UTF_8))
        }){path->showText("适配包已保存","$path\n\n请检查内容后再分享给开发者。")}
    }
}
