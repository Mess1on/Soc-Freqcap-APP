// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import android.os.Build
import android.view.View

internal fun MainActivity.tabSection(title:String,top:Int=0,bottom:Int=6){
    val h=label(title,14,readableInk,true).apply{
        if(Build.VERSION.SDK_INT>=28)isAccessibilityHeading=true
        if(pagePaper!=null){background=round(alphaOf(bg,.88f),12);setPadding(dp(10),dp(5),dp(10),dp(5))}
    }
    page.addView(h,lp(-2,-2).apply{marginStart=dp(4);topMargin=dp(top);bottomMargin=dp(bottom)})
}

/** 两种风格共用 COUI 的功能页信息结构：标题、说明、图标和右侧箭头，液态只改变材质。 */
internal fun MainActivity.drawFeatures(){
    card { row(this,"AI 调节","学习参数、智能策略、应用分类和性能配置",icon="spark",link=true){go("ai","AI 调节")} }
    if(!ready) card { row(this,when{demo->"只读预览";connected->"模块已停用";else->"模块未连接"},if(demo)"示例数据，不写入设备" else currentError.take(72),if(connected)"" else "连接",icon="info",action=if(connected)null else ({requestConnection()})) }
    val groups=featureGroups(conf["STRATEGY"],capOnly,restrictedCpu,status.systemCpu(),frequencyTitle,policyData.hint("cfg_freq"))
    for((index,group) in groups.withIndex()){
        if(coui)section(group.name) else tabSection(group.name,if(index==0)4 else 16,8)
        card {
            group.items.forEach { item ->
                val icon=if(coui && item.route=="energy")"energy" else if(coui && item.route=="threads")"threads" else item.icon
                row(this,item.title,item.detail,icon=icon,link=true){go(item.route,item.title)}
            }
        }
    }
}
