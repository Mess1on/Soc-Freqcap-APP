// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import org.json.JSONObject

internal fun canRetryGuest(code:String) = code in setOf(
    "NETWORK_ERROR", "SERVICE_UNAVAILABLE", "CLIENT_BUSY", "SERVER_BUSY", "STORAGE_UNAVAILABLE",
    "AI_BUSY", "AI_PENDING", "AI_UPSTREAM_FAILED", "AI_RATE_LIMITED", "REQUEST_IN_PROGRESS",
    "RESERVATION_EXPIRED", "QUOTA_RESERVED"
)
internal fun guestError(code:String) = when(code){
    "TLS_ERROR" -> "HTTPS 证书校验失败，请检查服务证书和设备时间。"
    "CUSTOM_ERROR" -> "自定义服务未返回有效建议，请测试连接并核对模型。"
    "AI_PROVIDER_BILLING" -> "模型订阅未确认，未生成建议。"
    "AI_UNAVAILABLE" -> "内置服务尚未配置模型。"
    "AI_UPSTREAM_FAILED" -> "模型服务暂时不可用，请稍后重试。"
    "NETWORK_ERROR" -> "网络不可用，请稍后再试。"
    "GUEST_UNAVAILABLE", "UNAUTHORIZED" -> "免登录接口暂不可用，仍可使用本机问答。"
    "AI_DAILY_BUDGET" -> "今日服务总额度已用完，北京时间零点重置。"
    "QUOTA_EXHAUSTED" -> "今日 3 次额度已用完，北京时间零点重置。"
    "STRATEGY_UNAVAILABLE" -> "服务未接受 v3 策略，请核对服务版本和调节目标。仍可本机调节。"
    "INVALID_TUNE_REQUEST", "APP_SAMPLE_REQUIRED" -> "样本不完整，请重新采样。"
    "AI_INVALID_RESPONSE", "BAD_RESPONSE" -> "建议未通过校验，没有写入设备。"
    "CONTEXT_TOO_LARGE", "INVALID_TUNING_GOAL" -> "请缩短调节目标并重新采样。"
    "APP_TUNING_PROTECTED" -> "目标有独立豁免策略，不能覆盖。"
    "REQUEST_IN_PROGRESS", "AI_PENDING", "QUOTA_RESERVED" -> "上一次请求仍在处理。"
    "RATE_LIMITED", "AI_RATE_LIMITED" -> "请求频率过高，请稍后重试。"
    else -> "服务暂时无法完成请求。"
}
internal fun MainActivity.updateUsage(result:JSONObject,stamp:Long?,meter:GuestUsage=guestUsage){
    val q=result.optJSONObject("quota")
    meter.update(stamp,q?.optString("day"),q?.optInt("remaining",-1)?:-1,q?.optInt("limit",-1)?:-1,
        if(result.optBoolean("ok"))"" else guestError(result.optString("error")))
}

/** A background quota query never blocks the editor or submits a tuning request. */
internal fun MainActivity.queryGuestQuota(){
    if(CustomAi.saved(this)!=null && route!="quota")return
    if(guestUsage.loading || busy || isFinishing || isDestroyed || !started)return
    val stamp=guestUsage.start()
    if(route in listOf("quota","ai","ai_kin"))render()
    SocCloud.submit(this,GuestOp.QUOTA,"{}"){response->
        main.post {
            if(isFinishing || isDestroyed)return@post
            updateUsage(response,stamp)
            if(started && !busy && modal==null && route in listOf("quota","ai","ai_kin"))render()
        }
    }
}
internal fun MainActivity.drawGuestQuota(){
    section("本机用量","免登录")
    card {
        row(this,"今日额度","北京时间 00:00 重置",guestUsage.text(),"spark")
        row(this,"刷新额度","只查询剩余次数，不请求模型",icon="refresh",enabled=!busy && !guestUsage.loading){queryGuestQuota()}
    }
    if(guestUsage.message.isNotEmpty())note(guestUsage.message)
    note("限频策略、智能策略、应用策略（应用分类）、画像和单应用共用免登录额度。按本机安装时生成的随机标识计次，不需要账号，也不读取硬件序列号。")
    note("本机问答不占次数。连接模块后才能读取真实配置并调节。")
    button("进入 AI 调节",!busy){
        if(history.last().name in listOf("ai","ai_kin"))back() else go("ai","AI 调节")
    }
}
