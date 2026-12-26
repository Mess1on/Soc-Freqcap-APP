// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import android.content.Context
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import kotlin.io.encoding.Base64
import com.mess1on.socfreqcap.coui.Document
import com.mess1on.socfreqcap.coui.ThreadProfileEditor
import com.mess1on.socfreqcap.coui.ThreadProfileSearch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val PROFILE_FILE = "thread_profile.conf"
private const val PROFILE_BACKUP_KEY = "profile_backups"
private val profileRoles = listOf("maint", "io", "render", "work")
private val profileZones = setOf("low", "nonpeak", "middle", "high", "peak", "system")

internal data class ThreadProfileCheck(val values: Map<String, String>?, val badLine: Int = 0)

private fun normalizeProfilePattern(raw: String): String? {
    val pattern = raw.trim()
    if (pattern.isEmpty() || pattern.toByteArray(Charsets.UTF_8).size > 30 || pattern.any { it.isISOControl() }) return null
    val leading = pattern.startsWith("*")
    val trailing = pattern.endsWith("*")
    val body = pattern.trim('*')
    if (body.isEmpty() || '*' in body) return null
    return when {
        leading && trailing -> "*$body*"
        trailing -> "$body*"
        leading -> "*$body"
        else -> body
    }
}

private fun normalizeProfileTarget(raw: String, allowCpus: Boolean): String? {
    val parts = raw.split(',').map { it.trim() }
    if (parts.isEmpty() || parts.size > 6) return null
    val out = parts.map { p ->
        if (p in profileZones) p else {
            if (!allowCpus || p.isEmpty() || p.length > 384) return null
            val ids = hashSetOf<Int>()
            for (token in p.split(',')) {
                val range = token.split('-')
                if (range.size !in 1..2) return null
                fun number(s: String): Int? = if (s.isEmpty() || s.length > 2 || (s.length > 1 && s.startsWith("0")) ||
                    s.any { !it.isDigit() }) null else s.toIntOrNull()?.takeIf { it in 0..63 }
                val first = number(range[0]) ?: return null
                val last = if (range.size == 2) number(range[1]) ?: return null else first
                if (first > last) return null
                for (id in first..last) if (!ids.add(id)) return null
            }
            if (ids.isEmpty()) return null
            p
        }
    }
    if ("system" in out && out.size > 1) return null
    return out.joinToString(",")
}

private fun validProfilePackage(raw: String): Boolean {
    if (raw.length > 160 || !studioTarget(raw.substringBefore(':'))) return false
    if (':' !in raw) return true
    val suffix = raw.substringAfter(':')
    return suffix.isNotEmpty() && suffix.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' || it == '.' }
}

private fun parseThreadAppLine(line: String): Triple<String, String?, String>? {
    if ('{' in line) {
        val open = line.indexOf('{')
        val close = line.indexOf('}', open + 1)
        if (close <= open) return null
        val pkg = line.substring(0, open).trim()
        val pattern = line.substring(open + 1, close).trim()
        val rest = line.substring(close + 1)
        if (!rest.startsWith('=') || pattern.isEmpty() || !validProfilePackage(pkg)) return null
        val value = rest.substring(1).trim()
        if (value.isEmpty()) return null
        return Triple(pkg, pattern, value)
    }
    val at = line.indexOf('=')
    if (at <= 0) return null
    val key = line.substring(0, at).trim()
    val value = line.substring(at + 1).trim()
    if (value.isEmpty() || key in profileRoles || key.startsWith("daily.") || key.startsWith("game.")) return null
    return if (validProfilePackage(key)) Triple(key, null, value) else null
}

private fun profileLayoutName(line: String): String? {
    if (!line.startsWith("[") || !line.endsWith("]")) return null
    val inner = line.substring(1, line.length - 1).trim()
    if (inner.isEmpty() || inner.length > 32) return null
    val counts = inner.split('+')
    if (counts.size !in 2..8) return null
    var total = 0
    val normalized = counts.map { part ->
        if (part.isEmpty() || part.length > 2 || part.any { !it.isDigit() }) return null
        val n = part.toIntOrNull()?.takeIf { it in 1..63 } ?: return null
        total += n
        n.toString()
    }
    return if (total <= 64) normalized.joinToString("+") else null
}

/** 与守护的 thread-profile-check 保持同一套文法；按 daily/game 两套详细规则校验，支持按核心簇布局分段。 */
internal fun parseThreadProfileText(text: String): ThreadProfileCheck {
    if (text.encodeToByteArray().size > PROFILE_BYTES) return ThreadProfileCheck(null, 0)
    val values = linkedMapOf<String, String>()
    val scopes = hashMapOf<String, MutableSet<String>>()
    val appCounts = mutableMapOf<String, Int>()
    val sections = hashSetOf<String>()
    var section: String? = null
    for ((i, raw) in text.removeSuffix("\n").splitToSequence('\n').withIndex()) {
        if (i >= 2048) return ThreadProfileCheck(null, i + 1)
        val line = raw.trim()
        if (line.isEmpty() || line.startsWith('#')) continue
        if (line.startsWith('[')) {
            val name = profileLayoutName(line) ?: return ThreadProfileCheck(null, i + 1)
            if (!sections.add(name) || sections.size > 24) return ThreadProfileCheck(null, i + 1)
            appCounts.clear()
            section = name
            continue
        }
        val scope = section ?: ""
        val seen = scopes.getOrPut(scope) { hashSetOf() }
        val prefix = if (section == null) "" else "[$section] "
        val appLine = parseThreadAppLine(line)
        if (appLine != null) {
            val (pkg, pattern, rawTarget) = appLine
            val count = appCounts.getOrPut(pkg) { 0 } + if (pattern == null) 0 else 1
            if (appCounts.size > 256 || count > 64) return ThreadProfileCheck(null, i + 1)
            appCounts[pkg] = count
            val normalized = normalizeProfileTarget(rawTarget, section != null) ?: return ThreadProfileCheck(null, i + 1)
            if (',' in normalized) return ThreadProfileCheck(null, i + 1)
            if (pattern == null) {
                if (!seen.add("app.$pkg.default")) return ThreadProfileCheck(null, i + 1)
                values["${prefix}$pkg"] = normalized
            } else {
                val pat = normalizeProfilePattern(pattern) ?: return ThreadProfileCheck(null, i + 1)
                if (!seen.add("app.$pkg.thread.$pat")) return ThreadProfileCheck(null, i + 1)
                values["${prefix}$pkg{$pat}"] = normalized
            }
            continue
        }
        val at = line.indexOf('=')
        if (at <= 0) return ThreadProfileCheck(null, i + 1)
        val key = line.substring(0, at).trim()
        val normalized = normalizeProfileTarget(line.substring(at + 1).trim(), section != null) ?: return ThreadProfileCheck(null, i + 1)
        if (key in profileRoles) {
            if (!seen.add("daily.$key") || !seen.add("game.$key")) return ThreadProfileCheck(null, i + 1)
            values["${prefix}daily.$key"] = normalized
            values["${prefix}game.$key"] = normalized
            continue
        }
        val dot = key.indexOf('.')
        if (dot <= 0) return ThreadProfileCheck(null, i + 1)
        val mode = key.substring(0, dot)
        if (mode != "daily" && mode != "game") return ThreadProfileCheck(null, i + 1)
        val rest = key.substring(dot + 1)
        if (rest.startsWith("thread.")) {
            val pattern = normalizeProfilePattern(rest.removePrefix("thread.")) ?: return ThreadProfileCheck(null, i + 1)
            if (',' in normalized || !seen.add("$mode.thread.$pattern")) return ThreadProfileCheck(null, i + 1)
            values["${prefix}$mode.thread.$pattern"] = normalized
        } else {
            if (rest !in profileRoles || !seen.add("$mode.$rest")) return ThreadProfileCheck(null, i + 1)
            values["${prefix}$mode.$rest"] = normalized
        }
    }
    return ThreadProfileCheck(values)
}

internal data class ThreadProfileWire(val stamp: String, val builtin: Boolean, val text: String)

internal fun parseThreadProfileWire(raw: String): ThreadProfileWire? {
    val f = fields(raw)
    val stamp = f["stamp"]?.takeIf { it.matches(Regex("[a-f0-9]{64}")) } ?: return null
    val encoded = f["text64"] ?: return null
    if (encoded.length > 43692 || f["builtin"] !in setOf("0", "1")) return null
    val bytes = runCatching { Base64.decode(encoded) }.getOrNull() ?: return null
    if (bytes.size > PROFILE_BYTES || profileStamp(bytes) != stamp) return null
    val text = runCatching { bytes.decodeToString(throwOnInvalidSequence = true) }.getOrNull() ?: return null
    return ThreadProfileWire(stamp, f["builtin"] == "1", text)
}

private const val PROFILE_BYTES = 32768
internal fun profileStamp(bytes: ByteArray): String =
    java.security.MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()

// 每个参数小于 callApi 的 4096 字符限制；守护拼接后一次解码。
internal fun profileSetArgs(stamp: String, text: String): List<String> {
    val bytes = text.encodeToByteArray(throwOnInvalidSequence = true)
    require(bytes.size in 1..PROFILE_BYTES)
    return listOf("thread_profile_set", stamp) + Base64.encode(bytes).chunked(3000)
}

internal class ThreadProfileState {
    private var source = ""
    var stamp = ""
        private set
    var builtin = true
        private set
    var text = ""
        private set
    var query = ""
        private set
    private var hits = emptyList<Int>()
    var index = -1
        private set
    val count get() = hits.size
    val offset get() = hits.getOrNull(index)
    val dirty get() = stamp.isNotEmpty() && text != source
    /** 当前已保存到模块的原文，用于应用页展示实际生效的规则。 */
    val appliedText get() = source
    private var indexedSource = ""
    private var indexedPackages = emptySet<String>()
    val packages: Set<String> get() {
        if (indexedSource != source) {
            indexedSource = source
            indexedPackages = source.lineSequence().mapNotNull { parseThreadAppLine(it.trim())?.first }.toSet()
        }
        return indexedPackages
    }

    fun load(next: ThreadProfileWire) {
        stamp = next.stamp; builtin = next.builtin; source = next.text; text = next.text
        query = ""; hits = emptyList(); index = -1
    }

    fun clear() {
        stamp = ""; builtin = true; source = ""; text = ""
        query = ""; hits = emptyList(); index = -1
    }

    fun discard() {
        text = source
        query = ""; hits = emptyList(); index = -1
    }

    fun replace(raw: String) {
        text = raw
        search(query)
    }

    fun search(needle: String) {
        query = needle
        hits = if (needle.isEmpty()) emptyList() else buildList {
            var at = text.indexOf(needle, ignoreCase = true)
            while (at >= 0) {
                add(at)
                at = text.indexOf(needle, at + needle.length, ignoreCase = true)
            }
        }
        index = if (hits.isEmpty()) -1 else 0
    }

    fun move(step: Int) {
        if (hits.isNotEmpty()) index = (index + step).mod(hits.size)
    }

    /** 当前命中所在行号（从 1 开始），无命中返回 0。 */
    fun matchLine(): Int {
        val at = offset ?: return 0
        return 1 + text.substring(0, at).count { it == '\n' }
    }

    /** 当前命中行片段，命中关键词用【】括起，便于在长配置里定位。 */
    fun matchExcerpt(): String {
        val at = offset ?: return ""
        if (query.isEmpty()) return ""
        val start = text.lastIndexOf('\n', at - 1) + 1
        val stop = text.indexOf('\n', at).let { if (it < 0) text.length else it }
        val line = text.substring(start, stop)
        val rel = (at - start).coerceIn(0, line.length)
        val end = (rel + query.length).coerceAtMost(line.length)
        val left = line.substring(0, rel); val hit = line.substring(rel, end)
        val right = line.substring(end)
        val l = if (left.length > 72) "…" + left.takeLast(72) else left
        val r = if (right.length > 72) right.take(72) + "…" else right
        return l + "【" + hit + "】" + r
    }
}


@Suppress("DEPRECATION")
private fun MainActivity.profileTxt(zh: String, en: String) =
    if (resources.configuration.locale.language == "zh") zh else en

private fun MainActivity.profileBackupKey() = PROFILE_BACKUP_KEY

private fun MainActivity.backupThreadProfile(text: String, title: String) {
    val failed = profileTxt("无法备份，请检查文本、旧备份或存储空间。", "Backup failed. Check text, previous backups and storage.")
    val saved = profileTxt("已备份到本机，保留最近 5 份。", "Backed up locally. The latest five copies are kept.")
    fetch(title, {
        val prefs = getSharedPreferences("thread_alloc", Context.MODE_PRIVATE)
        val name = SimpleDateFormat("yyyy年MM月dd日_HH时mm分ss秒", Locale.ROOT).format(Date())
        val raw = prefs.getString(profileBackupKey(), "").orEmpty()
        val next = ThreadTextBackup(name, text).prependTo(raw)
        if (next != null && prefs.edit().putString(profileBackupKey(), next).commit()) saved else failed
    }) { toast(it) }
}

private fun MainActivity.restoreThreadProfile(title: String, replace: (String) -> Unit) {
    fetch(title, { getSharedPreferences("thread_alloc", Context.MODE_PRIVATE).getString(profileBackupKey(), "").orEmpty() }) { raw ->
        val items = threadBackups(raw) ?: return@fetch toast(profileTxt("备份格式损坏，未更改原文。", "Invalid backup archive. Text unchanged."))
        if (items.isEmpty()) return@fetch toast(profileTxt("暂无本地备份", "No local backups"))
        choose(title, items.map { it.name }) { index ->
            val item = items.getOrNull(index) ?: return@choose
            val check = parseThreadProfileText(item.text)
            val summary = if (check.values == null) {
                profileTxt("备份含无效配置，需修正后才能保存。", "Contains invalid settings. Fix them before saving.")
            } else {
                profileTxt("配置有效", "Valid configuration")
            }
            ask(title, "${item.name}\n$summary\n" +
                profileTxt("只替换编辑器中的原文，不写入模块。当前原文将被覆盖。",
                    "Replace the current editor text only? No module changes."), title) { replace(item.text) }
        }
    }
}

internal fun MainActivity.threadProfileEditable() =
    pWritable && fixedToolsEditable && threadSupported && status["ta_profile_api"] == "1" && !status.controlHandoff()

private fun MainActivity.reloadThreadProfile(state: ThreadProfileState) {
    val from = epoch
    fetch(getString(R.string.tr_load), { api("thread_profile_get") }) { raw ->
        val next = parseThreadProfileWire(raw) ?: error(getString(R.string.tp_invalid, 0))
        if (from == epoch) {
            state.load(next)
            toast(getString(R.string.tr_saved))
            render(false)
        }
    }
}

private fun MainActivity.saveThreadProfile(state: ThreadProfileState) {
    val check = parseThreadProfileText(state.text)
    if (check.values == null) return toast(getString(R.string.tp_invalid, check.badLine))
    if (!threadProfileEditable() || state.stamp.isEmpty()) return toast(getString(R.string.tp_unavailable))
    val data = policyData
    val from = epoch
    val raw = state.text
    val stamp = state.stamp
    if (raw.isEmpty()) return toast(getString(R.string.tp_size))
    val summary = getString(R.string.tp_overview, check.values.size, raw.encodeToByteArray().size)
    ask(getString(R.string.tp_confirm), "$summary\n\n" + getString(R.string.tp_notice), getString(R.string.tp_save)) {
        if (!started || from != epoch || !pWritable || data !== policyData || state.stamp != stamp ||
            state.text != raw || !threadProfileEditable()) return@ask
        var result: ThreadProfileWire? = null
        fetch(getString(R.string.tp_save), {
            val reply = api(*profileSetArgs(stamp, raw).toTypedArray())
            check(reply.trim() == "OK") { getString(R.string.tp_read_error) }
            result = parseThreadProfileWire(api("thread_profile_get"))?.takeIf { !it.builtin && it.text == raw }
                ?: error(getString(R.string.tp_read_error))
            ""
        }) {
            val saved = result
            if (saved == null) toast(getString(R.string.tp_unavailable)) else {
                state.load(saved)
                toast(getString(R.string.tp_saved))
            }
            render(false)
        }
    }
}

private fun MainActivity.resetThreadProfile(state: ThreadProfileState) {
    if (!threadProfileEditable() || state.stamp.isEmpty()) return toast(getString(R.string.tp_unavailable))
    val from = epoch
    val stamp = state.stamp
    ask(getString(R.string.tp_reset), getString(if (status.threadBinding) R.string.bind_reset else R.string.tp_reset_confirm), getString(R.string.tp_reset)) {
        if (from != epoch || state.stamp != stamp || !threadProfileEditable()) return@ask
        var next: ThreadProfileWire? = null
        fetch(getString(R.string.tp_reset), {
            val reply = api("thread_profile_reset", stamp)
            check(reply.trim() == "OK") { getString(R.string.tp_unavailable) }
            next = parseThreadProfileWire(api("thread_profile_get")) ?: error(getString(R.string.tp_invalid, 0))
            ""
        }) {
            val saved = next
            if (saved == null) toast(getString(R.string.tp_unavailable)) else {
                state.load(saved)
                toast(getString(R.string.tp_reset_done))
            }
            render(false)
        }
    }
}

/** 在配置原文里搜索关键词，逐个定位并显示命中行；双风格共用搜索状态。 */
private fun MainActivity.profileSearch(state: ThreadProfileState) {
    val from = epoch
    val hint = getString(R.string.tp_search_hint)
    val query = state.query
    val count = state.count
    val status = when {
        query.isEmpty() -> ""
        count == 0 -> getString(R.string.tp_search_none)
        else -> getString(R.string.tp_search_pos, state.index + 1, count, state.matchLine())
    }
    val preview = if (count > 0) state.matchExcerpt() else ""
    fun change(v: String) {
        if (from != epoch) return
        state.search(v.take(128))
        render(false)
    }
    fun step(d: Int) {
        if (from != epoch || count == 0) return
        state.move(d)
        render(false)
    }
    if (emitCoui(ThreadProfileSearch(query, hint, status, preview,
            getString(R.string.tp_search_prev), getString(R.string.tp_search_next), ::change, ::step))) return
    card {
        row(this, query.ifBlank { hint }, value = if (query.isEmpty()) "" else "$count",
            icon = "search", tint = if (query.isEmpty()) muted else ink) {
            input(getString(R.string.tp_search_hint), hint, query) { change(it) }
        }
    }
    if (query.isNotEmpty()) {
        if (count == 0) note(getString(R.string.tp_search_none))
        else {
            threadTools(listOf(getString(R.string.tp_search_prev), getString(R.string.tp_search_next))) { i ->
                step(if (i == 0) -1 else 1)
            }
            card { bodyText(this, status, 13, accent); bodyText(this, preview, 13, ink) }
        }
    }
}

internal fun MainActivity.threadProfilePage(state: ThreadProfileState, editable: Boolean) {
    val from = epoch
    val text = state.text
    val check = parseThreadProfileText(text)
    val dirty = state.dirty
    val backup = profileTxt("备份", "Back up")
    val restore = profileTxt("恢复备份", "Restore")
    if (state.stamp.isEmpty()) {
        note(getString(if (status["ta_profile_api"] == "1") R.string.tp_read_error else R.string.tp_unavailable))
        if (editable) button(getString(R.string.tr_reload)) { reloadThreadProfile(state) }
        return
    }
    if (!editable) note(getString(R.string.ia_read_only))
    fun current() = from == epoch && !busy
    fun replace(next: String) {
        if (current() && editable) state.replace(next)
    }
    fun replaced(next: String) {
        if (current() && editable) { state.replace(next); render(false) }
    }
    section(PROFILE_FILE, when {
        dirty -> getString(R.string.tr_pending)
        state.builtin -> getString(R.string.tp_builtin)
        else -> getString(R.string.tp_custom)
    })
    note(getString(if (state.builtin) R.string.tp_path_builtin else R.string.tp_path_custom))
    if (editable) {
        // 保存只保留下方的大按钮，顶部工具栏不再放重复的「保存规则」。
        threadTools(listOf(getString(R.string.tr_reload), backup, restore)) { i ->
            if (!current()) return@threadTools
            when (i) {
                0 -> if (!state.dirty) reloadThreadProfile(state) else ask(
                    getString(R.string.tr_discard), getString(R.string.tr_discard_hint), getString(R.string.tr_reload)
                ) { if (current()) reloadThreadProfile(state) }
                1 -> backupThreadProfile(state.text, backup)
                2 -> restoreThreadProfile(restore, ::replaced)
            }
        }
    }
    profileSearch(state)
    note(getString(R.string.tp_direct_hint))
    val seek = state.offset
    val seekLen = if (seek == null) 0 else state.query.length
    if (!emitCoui(ThreadProfileEditor(text, editable, ::replace, seek ?: -1, seekLen, "${state.index}:${state.query}"))) {
        card { liquidProfileEditor(this, text, editable, ::replace, seek ?: -1, seekLen) }
    }
    if (check.values == null) {
        card { bodyText(this, getString(R.string.tp_invalid, check.badLine), 15, danger) }
    } else if (dirty) {
        note(getString(R.string.tr_pending))
    }
    if (editable) {
        button(getString(R.string.tr_save), !busy && text.isNotEmpty()) { saveThreadProfile(state) }
        if (!state.builtin) button(getString(R.string.tp_reset), true, true) { resetThreadProfile(state) }
        if (!threadProfileEditable()) note(getString(R.string.tp_unavailable))
    }
}

/** 液态玻璃下的页内原文输入框；输入只更新共享草稿，不整页重建。 */
@Suppress("DEPRECATION")
private fun MainActivity.liquidProfileEditor(
    box: LinearLayout, text: String, editable: Boolean, change: (String) -> Unit,
    seekStart: Int = -1, seekLen: Int = 0,
) {
    // 外层是固定高度的滚动容器，里面是展开全部行高的输入框。
    // 这样滑动由容器处理，不依赖 EditText 内部滚动，只读时也能滑。
    lateinit var scroll: android.widget.ScrollView
    lateinit var editor: EditText
    fun showLine(line: Int) {
        val l = editor.layout ?: return
        if (line !in 0 until l.lineCount) return
        val top = l.getLineTop(line); val bottom = l.getLineBottom(line)
        val target = when {
            top < scroll.scrollY -> top
            bottom > scroll.scrollY + scroll.height -> bottom - scroll.height
            else -> return
        }
        scroll.scrollTo(0, target.coerceAtLeast(0))
    }
    fun lineAt(pos: Int): Int {
        val l = editor.layout ?: return 0
        return if (pos in 0..editor.length()) l.getLineForOffset(pos) else 0
    }
    fun initialLine(): Int = if (seekStart in 0..text.length) lineAt(seekStart)
        else text.take(editor.selectionStart.coerceIn(0, text.length)).count { it == '\n' }
    editor = EditText(this).apply {
        setTextColor(ink); setHintTextColor(muted); textSize = 13f
        typeface = android.graphics.Typeface.MONOSPACE
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        isSingleLine = false
        gravity = Gravity.START or Gravity.TOP
        minLines = 1; maxLines = Int.MAX_VALUE
        includeFontPadding = false; setLineSpacing(dp(3).toFloat(), 1f)
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        setPadding(0, 0, 0, 0)
        setText(text)
        isEnabled = editable
        isFocusable = editable
        if (seekStart in 0..text.length) {
            val end = (seekStart + seekLen).coerceAtMost(text.length)
            setSelection(seekStart, end)
        } else setSelection(0)
        if (editable) addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                change(s?.toString().orEmpty())
                post { showLine(lineAt(selectionStart)) }
            }
        })
    }
    scroll = object : android.widget.ScrollView(this) {
        override fun onInterceptTouchEvent(ev: android.view.MotionEvent): Boolean {
            // 外层页面是 ScrollView；内层拖动时阻止外层抢占，手势结束后再放行。
            parent?.requestDisallowInterceptTouchEvent(true)
            return super.onInterceptTouchEvent(ev)
        }
        override fun onTouchEvent(ev: android.view.MotionEvent): Boolean {
            if (ev.actionMasked == android.view.MotionEvent.ACTION_UP || ev.actionMasked == android.view.MotionEvent.ACTION_CANCEL)
                parent?.requestDisallowInterceptTouchEvent(false)
            return super.onTouchEvent(ev)
        }
    }.apply {
        isVerticalScrollBarEnabled = true
        overScrollMode = View.OVER_SCROLL_NEVER
        isFillViewport = true
        setBackground(round(alphaOf(ink, if (dark) .08f else .045f), 16))
        setPadding(dp(14), dp(12), dp(14), dp(12))
        clipToPadding = false
        addView(editor, android.widget.FrameLayout.LayoutParams(-1, -2))
        var pending = true
        addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (!pending) return@addOnLayoutChangeListener
            pending = false
            post { showLine(initialLine()) }
        }
    }
    box.addView(scroll, lp(-1, dp(340)))
}
