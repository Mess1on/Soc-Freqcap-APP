// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

internal data class LimitScene(val id: String, val title: String, val detail: String)

internal val fixedScenes = listOf(
    LimitScene("VIDEO", "视频", "视频播放与录屏分类应用"),
    LimitScene("SOCIAL", "社交", "社交与即时消息分类应用"),
    LimitScene("READING", "阅读", "阅读类应用"),
    LimitScene("NEWS", "资讯", "资讯浏览分类应用"),
    LimitScene("AUDIO", "音频", "音乐与音频分类应用"),
)
internal val smartScenes = listOf(
    LimitScene("DEEP", "深度轻载", "近期负载很低且持续平稳"),
    LimitScene("LIGHT", "轻载", "低负载前台"),
    LimitScene("MOD", "中度负载", "负载上升或页面切换"),
    LimitScene("HEAVY", "重负载", "持续高负载"),
    LimitScene("SUSTAIN", "持续高负载", "温度接近压频阈值后的持续负载"),
    LimitScene("GAME", "游戏负载", "未列入游戏名单的图形重载"),
)
private val sceneAxes = linkedMapOf(
    "CPU_PCT_BIG" to "BIG", "CPU_PCT_MID2" to "MID2", "CPU_PCT_MID" to "MID",
    "CPU_PCT_LITTLE" to "LITTLE", "GPU_PCT" to "GPU",
)
private val sceneCoreLabels = listOf("跟随当前策略", "超大核保持在线", "超大核离线", "超大核最低频")

internal fun MainActivity.sceneEnabled(scene: LimitScene): Boolean {
    val prefix = "SCENE_${scene.id}_"
    if (sceneAxes.values.any { (conf[prefix + it].orEmpty().toIntOrNull() ?: 0) in 1..100 }) return true
    return (conf[prefix + "CORE"].orEmpty().toIntOrNull() ?: 0) in 1..3
}
internal fun MainActivity.sceneCount(scenes: List<LimitScene>) = scenes.count { sceneEnabled(it) }

/** “场景”不含性能画像，只把当前策略能执行的场景映射到同一组键。 */
internal fun MainActivity.sceneEditor(smart: Boolean) {
    val scenes = if (smart) smartScenes else fixedScenes
    val selected = scenes.firstOrNull { it.id.equals(args, ignoreCase = true) }
    val matching = if (smart) pSmart else pCap
    val supported = !demo && status["r4_scene"] == "1"
    if (selected == null) {
        if (args.isNotEmpty()) { note("未找到该场景"); return }
        if (!matching) note(if (smart) getString(R.string.ia_smart_only) else "切回固定限频后可编辑这些场景。")
        if (!supported) note("当前守护不支持场景独立配置，请更新配套模块后使用。")
        section("场景", if (supported) "按场景调整 CPU、GPU 和超大核" else "仅显示已保存配置")
        card {
            scenes.forEach { scene ->
                val summary = sceneSummary(scene)
                val active = if (smart) status["scene_stage"] == scene.id.lowercase() else status["scene_category"] == scene.id.lowercase()
                row(this, scene.title, if (active) "正在生效 · $summary" else summary,
                    if (active) "当前" else "编辑", link = true) {
                    go(if (smart) "cfg_state" else "cfg_fixed_scene", "场景 · ${scene.title}", scene.id)
                }
            }
        }
        return
    }
    val allowed = supported && matching
    val f = PolicyForm(this, allowed, "scene_${selected.id}")
    if (!matching) note(if (smart) getString(R.string.ia_smart_only) else "切回固定限频后可编辑此场景。")
    if (!supported) note("当前守护未声明场景控制能力，以下配置只读。")
    val domains = frequencyCatalog.get(status).map { it.domain }
    val cpu = domains.filter { it.kind == FrequencyKind.CPU }
    val gpu = domains.singleOrNull { it.kind == FrequencyKind.GPU }
    val prefix = "SCENE_${selected.id}_"
    section(selected.title, selected.detail)
    card { body(this, "所有上限仅进一步下压当前策略目标。0% 表示跟随全局；游戏、满血、相机、熄屏和外部热控仍优先。") }
    if (cpu.isNotEmpty() || gpu != null) {
        section("CPU 与 GPU 上限", "自动识别本机 ${cpu.size} 个 CPU 簇")
        card {
            cpu.forEach { domain ->
                val axis = sceneAxes[domain.configKey] ?: return@forEach
                val key = prefix + axis
                if (key !in conf) return@forEach
                sceneSlider(this, domain, f.n(key).coerceIn(0, 100), f.canEdit && key in conf) {
                    f.stage(key, it, 0)
                }
            }
            if (gpu != null && prefix + "GPU" in conf) {
                val key = prefix + "GPU"
                sceneSlider(this, gpu, f.n(key).coerceIn(0, 100), f.canEdit && key in conf) { f.stage(key, it, 0) }
            }
        }
    } else note("未检测到可调频的 CPU 或 GPU 频域。")
    val big = cpu.any { it.configKey == "CPU_PCT_BIG" }
    if (big && prefix + "CORE" in conf) {
        section("超大核")
        card {
            f.pick(this, prefix + "CORE", "超大核策略", sceneCoreLabels, hint = "最低频需要底层支持超大核降频停放")
            body(this, "离线与最低频只在本场景生效。若全局启用自适配 cpuset，场景切换会先撤回分组管理，避免叠加两套放置策略。")
        }
    }
    f.finish(confirm = "保存后会在对应场景生效；其他场景和全局配置不变。")
}

private fun MainActivity.sceneSummary(scene: LimitScene): String {
    val prefix = "SCENE_${scene.id}_"
    val out = mutableListOf<String>()
    for ((key, axis) in sceneAxes) {
        val v = conf[prefix + axis].orEmpty().toIntOrNull() ?: 0
        if (v in 1..100) {
            val label = when (axis) {
                "BIG" -> "超大核"; "MID2" -> "大核"; "MID" -> "中核"; "LITTLE" -> "小核"; else -> "GPU"
            }
            out += "$label $v%"
        }
    }
    when (conf[prefix + "CORE"].orEmpty().toIntOrNull() ?: 0) {
        1 -> out += "超大核在线"; 2 -> out += "超大核离线"; 3 -> out += "超大核最低频"
    }
    return out.joinToString(" · ").ifEmpty { "跟随全局" }
}
