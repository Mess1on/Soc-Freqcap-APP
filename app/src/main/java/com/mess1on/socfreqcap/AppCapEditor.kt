// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

data class AppCapDraft(val enabled:Boolean=false,val big:Int=0,val other:Int=0,val gpu:Int=0) {
    /**
     * The daemon uses 0 inside the split form as “this tier follows global”.
     * An all-zero draft is not written: it removes the app entry completely.
     */
    fun encode():String {
        if (!enabled || (big == 0 && other == 0 && gpu == 0)) return ""
        // Native app modes use big/little. The first value is the explicit
        // prime-cluster override; the second is the shared other-cluster value.
        val cpu = when {
            big > 0 && other > 0 -> "$big/$other"
            big > 0 -> "$big/0"
            other > 0 -> "0/$other"
            else -> ""
        }
        return if (gpu > 0) "$cpu:$gpu" else cpu
    }

    companion object {
        /** Parse only the syntax this page writes; malformed values are not clamped. */
        fun parseStrict(raw:String?):AppCapDraft? {
            val s = raw?.trim().orEmpty()
            if (s.isEmpty()) return null
            if (s.equals("full", true)) return AppCapDraft(true, 100, 100, 100)
            if (!Regex("(?:\\d{1,3}(?:/\\d{1,3})?|\\d{1,3})(?::(?:\\d{1,3})?)?").matches(s)) return null
            val cpu = s.substringBefore(':')
            val gpuText = s.substringAfter(':', "")
            val gpu = if (s.contains(':') && gpuText.isNotEmpty()) gpuText.toInt() else 0
            val parts = cpu.split('/')
            val (big, other) = when (parts.size) {
                1 -> parts[0].toInt() to parts[0].toInt()
                2 -> parts[0].toInt() to parts[1].toInt()
                else -> return null
            }
            if (big !in 0..100 || other !in 0..100 || gpu !in 0..100) return null
            if (big == 0 && other == 0 && gpu == 0) return null
            return AppCapDraft(big > 0 || other > 0 || gpu > 0, big, other, gpu)
        }

        fun parse(raw:String?):AppCapDraft = parseStrict(raw) ?: AppCapDraft()
    }
}

internal fun appCapLabel(d:AppCapDraft):String = if(!d.enabled) "未启用独立限频" else
    "独立限频：超大核 ${if(d.big>0) "${d.big}%" else "跟随全局"} · 其余核心 ${if(d.other>0) "${d.other}%" else "跟随全局"} · GPU ${if(d.gpu>0) "${d.gpu}%" else "跟随全局"}"
