package com.mess1on.socfreqcap

internal fun MainActivity.drawAppCapPage(pkg:String) {
    val name = pkg
    val current = AppCapDraft()
    section("独立限频", "仅对该应用生效")
    card { row(this, "应用", value = name, icon = "app") }
    val f = PolicyForm(this, true, "app-cap:$pkg", mapOf("cpu_other" to current.other.toString(), "cpu_big" to current.big.toString(), "gpu" to current.gpu.toString()))
    section("CPU 簇上限", "百分比越低，限制越强")
    card {
        f.bar(this, "cpu_other", "大核 / 中核 / 小核", 1..100, current.other, "%")
        f.bar(this, "cpu_big", "超大核", 1..100, current.big, "%")
        f.bar(this, "gpu", "GPU", 0..100, current.gpu, "%")
    }
    note("应用独立限频优先于游戏放权；充电自动放开时仍由充电场景统一交还限频。")
    f.finish(custom = {
        val other = f.value("cpu_other").toIntOrNull()?.coerceIn(1,100) ?: return@finish
        val gpu = f.value("gpu").toIntOrNull()?.coerceIn(0,100) ?: return@finish
        mutate("保存应用独立限频", "modes_set", pkg, "$other:${if(gpu==0) "" else gpu}")
    })
    card { row(this, "关闭应用独立限频", value="恢复游戏/分类策略", icon="close", enabled=f.canEdit) { mutate("关闭应用独立限频", "modes_del", pkg) } }
}
