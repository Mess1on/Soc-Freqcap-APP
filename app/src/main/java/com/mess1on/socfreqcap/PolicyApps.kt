// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

private val gamePackage = Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+")
internal fun MainActivity.scanGames(expected: Pair<String, String>? = null) {
    if (!pWritable || !fasSupported || route != "fas") return
    val data = policyData
    var labels: Fields = emptyMap()
    fetch("读取参与游戏", {
        val raw = api("fas_games")
        val entries = fields(raw)
        check(entries.size <= 512 && entries.size == raw.lineSequence().count { it.isNotBlank() } &&
            entries.all { (pkg, on) -> pkg.length <= 160 && gamePackage.matches(pkg) && on in listOf("0", "1") }) {
            "游戏名单不完整，请重新扫描"
        }
        val pm = packageManager
        labels = entries.keys.associateWith { pkg ->
            runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
        }
        raw
    }) { raw ->
        val entries = fields(raw)
        data.games = entries
        data.gameLabels = labels
        if (expected != null && entries[expected.first] != expected.second) toast("参与状态已变化，请核对回读")
        render()
    }
}

internal fun MainActivity.searchGames() {
    val data = policyData
    input("搜索游戏", "应用名或包名，留空清除", data.gameQuery) {
        data.gameQuery = it.trim().take(128); data.count = 32; render(false)
    }
}

internal fun MainActivity.fasGames() {
    val data = policyData
    val games = data.games
    val query = if (coui) "" else data.gameQuery
    val matches = games.orEmpty().filterKeys { pkg ->
        query.isEmpty() || pkg.contains(query, true) || data.gameLabels[pkg].orEmpty().contains(query, true)
    }
    val title = if (games == null) getString(R.string.ia_game_list) else
        getString(R.string.ia_game_count, games.size, games.values.count { it == "1" })
    card {
        row(this, title, value = getString(R.string.ia_game_scan), enabled = fasSupported && pWritable) {
            data.count = 32; data.gameQuery = ""; scanGames()
        }
        if (games != null && games.isEmpty()) body(this, getString(R.string.ia_no_games))
        if (query.isNotEmpty()) row(this, "搜索：$query", value = "清除") { data.gameQuery = ""; render() }
        if (query.isNotEmpty() && matches.isEmpty()) body(this, getString(R.string.ia_empty))
        for ((pkg, value) in if (coui) matches.entries else matches.entries.take(data.count)) {
            val name = data.gameLabels[pkg].orEmpty().ifBlank { pkg }
            toggle(this, name, "", value == "1", pWritable && fasModeEditable && fasSupported, pkg = pkg) { checked ->
                if (pWritable && fasModeEditable && fasSupported && data.games === games && route == "fas") {
                    val target = if (checked) "1" else "0"
                    data.games = null
                    mutate("更新参与状态", "fas_game", pkg, target) { scanGames(pkg to target) }
                } else render()
            }
        }
    }
    if (!coui && data.count < matches.size) button("显示更多", !busy, true) { data.count += 32; render() }
    note(getString(R.string.ia_game_note))
}

private val legacyCategories = linkedMapOf("video" to "视频", "social" to "社交", "reading" to "阅读")
private val extendedCategories = linkedMapOf("news" to "新闻", "audio" to "音频")
private val categories get() = legacyCategories + extendedCategories
private val categoryKeys = listOf("cpu_little", "cpu_big", "gpu")
private val MainActivity.categoryBasis get() = "${conf["STRATEGY"]}:${conf["PERF_STRENGTH"]}"
private fun MainActivity.supportedCategories(): Map<String, String> =
    if (status["kin_protocol"] == "3") legacyCategories + extendedCategories else legacyCategories
private fun Fields.categoryValues(id: String, gpuOnly: Boolean): Fields? {
    val values = (if (gpuOnly) listOf("gpu") else categoryKeys).associateWith { key ->
        val v = get("${id}_$key") ?: if (key != "gpu") get("${id}_cpu") else null
        v?.takeIf { it.matches(Regex("[0-9]{1,3}")) }?.toIntOrNull()?.takeIf { it in 0..100 }?.toString() ?: return null
    }
    return values
}

private fun MainActivity.readCategories(id: String = "", expected: Fields = emptyMap()) {
    if (!pWritable) return
    val data = policyData
    data.category = null
    val basis = categoryBasis
    fetch("读取分类上限", { api("cat_get") }) { raw ->
        val allowed = supportedCategories()
        val caps = fields(raw).filterKeys { it.substringBefore('_') in allowed && '_' in it }
        data.category = caps
        data.categoryBasis = basis
        if (expected.isNotEmpty()) {
            if (expected.all { (k, v) -> caps["${id}_$k"] == v }) data.drafts.remove("cat:$id")
            else toast("分类读回不一致，已保留草稿")
        }
        render()
    }
}

internal fun MainActivity.categoryPage() {
    val data = policyData
    if (data.categoryBasis != categoryBasis) { data.clearCategories(); data.categoryBasis = categoryBasis }
    val caps = data.category
    val edit = route == "cfg_category"
    val id = args
    val allowed = supportedCategories()
    if (edit && id !in allowed) return note("未知分类")
    if (caps == null || !edit) {
        card {
            row(this, if (caps == null) "读取分类上限" else "刷新分类上限", "使用当前策略对应的分类基线", icon = "refresh", enabled = pWritable) { readCategories() }
        }
    }
    if (caps == null) return
    if (!edit) {
        section("应用分类", if (restrictedCpu) "GPU 上限" else "小核 / 超大核 / GPU")
        card {
            allowed.forEach { (cat, name) ->
                val values = caps.categoryValues(cat, restrictedCpu)
                val line = values?.values?.joinToString(" / ") { if (it == "0") "不限" else "$it%" }
                row(this, name, line ?: "未读到完整上限，请刷新", data.hint("cat:$cat"), "app", enabled = values != null) {
                    go("cfg_category", "${name}分类", cat)
                }
            }
        }
        return
    }
    card {
        row(this, getString(R.string.ia_category), value = allowed.getValue(id), icon = "app") {
            choose(getString(R.string.ia_category), allowed.values.toList(), allowed.keys.indexOf(id)) { i ->
                go("cfg_category", "分类上限", allowed.keys.elementAt(i))
            }
        }
    }
    val source = caps.categoryValues(id, restrictedCpu) ?: return note("上限缺失，返回并刷新分类。")
    val f = PolicyForm(this, true, "cat:$id", source)
    section("分类上限", "0 表示不限")
    card {
        if (!restrictedCpu) {
            f.bar(this, "cpu_little", "小核", 0..100, 0, "%")
            f.bar(this, "cpu_big", "超大核", 0..100, 0, "%")
        }
        f.bar(this, "gpu", "GPU", 0..100, 0, "%")
    }
    if (downOnlyCpu && pSmart) card { row(this,"调节此分类","按已核实的 CPU / GPU 频域预览",icon="spark",enabled=!busy && !f.pending,link=true){go("ai_kin","应用分类","category:$id")} }
    note(if(restrictedCpu) "本页只保存此分类的 GPU 上限，不修改 CPU 配置。" else "分类向下选档。保存会一并设置这三个上限，不改中间簇和应用名单。")
    val target = source.keys.associateWith { f.value(it) }
    f.finish(custom = {
        if (data.category === caps && data.categoryBasis == categoryBasis && f.canEdit) {
            data.category = null
            if(restrictedCpu) mutate("保存分类", "cat_set", id, "gpu", target.getValue("gpu")) { readCategories(id, target) }
            else mutate("保存分类", "cat_set_many", id, *target.values.toTypedArray()) { readCategories(id, target) }
        }
    })
}
