// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import android.os.Build

internal fun MainActivity.tabSection(title:String,top:Int=0,bottom:Int=6){
    val h=label(title,14,readableInk,true).apply{
        if(Build.VERSION.SDK_INT>=28)isAccessibilityHeading=true
        if(pagePaper!=null){background=round(alphaOf(bg,.88f),12);setPadding(dp(10),dp(5),dp(10),dp(5))}
    }
    page.addView(h,lp(-2,-2).apply{marginStart=dp(4);topMargin=dp(top);bottomMargin=dp(bottom)})
}

private fun MainActivity.groups() = featureGroups(
    conf["STRATEGY"], capOnly, restrictedCpu, status.systemCpu(), policyData.hint("cfg_freq").isNotEmpty(),
    status, conf,
)

private fun MainActivity.openFeature(item: Feature) = go(item.route, getString(item.title))

/** Keep the primary action above the connection notice even in read-only preview. */
internal fun MainActivity.drawFeatures() {
    val groups = groups()
    val ai = groups.first().items.first()
    card {
        row(this, getString(ai.title), icon = ai.icon, link = true) { openFeature(ai) }
    }
    if (!ready) card {
        row(this, when { demo -> "只读预览"; connected -> "模块已停用"; else -> "模块未连接" },
            if (demo) "示例数据，不写入设备" else currentError.take(72), if (connected) "" else "连接",
            icon = "info", action = if (connected) null else ({ requestConnection() }))
    }
    for ((index, group) in groups.withIndex()) {
        val title = getString(group.name)
        if (index == 0) {
            policyModeSwitch()
        } else if (coui) section(title) else tabSection(title, 16, 8)
        card {
            group.items.forEach { item ->
                if (item === ai || item.route == "policy") return@forEach
                val icon = when {
                    coui && item.route == "energy" -> "energy"
                    coui && item.route == "threads" -> "threads"
                    else -> item.icon
                }
                row(this, getString(item.title), getString(item.detail), icon = icon, link = true) { openFeature(item) }
            }
        }
    }
}

internal fun MainActivity.searchFeatures() {
    val from = epoch
    val title = getString(R.string.ia_search)
    input(title, getString(R.string.ia_search_hint)) { text ->
        if (epoch != from) return@input
        val query = text.trim()
        val result = groups().flatMap { it.items }.filter {
            getString(it.title).contains(query, true) || getString(it.detail).contains(query, true)
        }
        if (result.isEmpty()) toast(getString(R.string.ia_empty))
        else choose(title, result.map { getString(it.title) }) { i ->
            if (from == epoch) {
                if (result[i].route == "policy" && route == "features") tab(index) else openFeature(result[i])
            }
        }
    }
}
