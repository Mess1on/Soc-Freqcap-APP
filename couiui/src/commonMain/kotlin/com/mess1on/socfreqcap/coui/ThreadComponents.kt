// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap.coui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.theme.COUITheme

// 管理器只接收主应用生成的数据、事件；不创建第二套主题、导航或配置会话。
class ThreadTools(val labels: List<String>, val picked: Int?, val click: (Int) -> Unit) : Element

@Composable
internal fun ThreadToolbar(row: ThreadTools) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        row.labels.forEachIndexed { i, title ->
            if (row.picked != null) Chip(selected = row.picked == i, onClick = { row.click(i) },
                label = title, modifier = Modifier.weight(1f), minWidth = 0.dp,
                insideMargin = PaddingValues(horizontal = 3.dp))
            else TextButton(text = title, onClick = { row.click(i) }, modifier = Modifier.weight(1f),
                minWidth = 0.dp, minHeight = 38.dp, insideMargin = PaddingValues(horizontal = 3.dp),
                colors = ButtonDefaults.textButtonColors(), textStyle = COUITheme.textStyles.bodyS)
        }
    }
}


@Composable
fun ThreadSearch(query: String, hint: String, change: (String) -> Unit) {
    TextField(value = query, onValueChange = { change(it.take(128)) }, label = hint, singleLine = true,
        showClearButton = true, backgroundMode = TextFieldMode.Rectangle,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 10.dp))
}

/** 配置文件原文输入框：只在业务层保存文本，支持把光标与选区定位到搜索命中。 */
class ThreadProfileEditor(
    val text: String, val editable: Boolean, val change: (String) -> Unit,
    val seekStart: Int = -1, val seekLen: Int = 0, val seekKey: String = "",
) : Element

@Composable
internal fun ThreadProfileEditorField(row: ThreadProfileEditor) {
    val state = rememberTextFieldState(row.text)
    val scroll = rememberScrollState()
    // 外部重新读取、恢复备份或换稿时同步原文；用户输入不回写自己造成循环。
    LaunchedEffect(row.text) {
        if (state.text.toString() != row.text) state.setTextAndPlaceCursorAtEnd(row.text)
    }
    val linePx = with(LocalDensity.current) { 23.dp.toPx() }
    // 搜索命中后把光标和选区落到匹配位置，并按行号估算把命中行滚到外层容器中间。
    LaunchedEffect(row.seekKey, row.seekStart, row.seekLen) {
        if (row.seekStart in 0..state.text.length) {
            val start = row.seekStart
            val length = state.text.length
            val end = (start + row.seekLen).coerceAtMost(length)
            state.edit { selection = TextRange(start, end) }
            val line = state.text.take(start).count { it == '\n' }
            val target = ((line - 5).coerceAtLeast(0) * linePx).toInt()
            scroll.animateScrollTo(target)
        }
    }
    val current = state.text.toString()
    LaunchedEffect(current) {
        if (current != row.text && row.editable) row.change(current)
    }
    // 固定高度的外层滚动容器 + 自适应高度的输入框。输入框自身会吃掉竖滑手势，
    // 所以在 Initial 阶段先把竖向拖动转成外层容器的滚动，未移动的点击仍交给输入框。
    val dragScroll = Modifier.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var total = 0f
            var dragging = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                val dy = change.position.y - change.previousPosition.y
                total += dy
                if (!dragging && abs(total) > viewConfiguration.touchSlop) dragging = true
                if (dragging && dy != 0f) {
                    scroll.dispatchRawDelta(-dy)
                    change.consume()
                }
            }
        }
    }
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 10.dp),
        insideMargin = PaddingValues(0.dp)) {
        Box(Modifier.fillMaxWidth().height(360.dp).verticalScroll(scroll).then(dragScroll)) {
            TextField(
                state = state,
                modifier = Modifier.fillMaxWidth(),
                enabled = true,
                readOnly = !row.editable,
                label = "thread_profile.conf",
                lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 1, maxHeightInLines = Int.MAX_VALUE),
                textStyle = COUITheme.textStyles.bodyS.copy(fontFamily = FontFamily.Monospace),
            )
        }
    }
}

/** 配置搜索栏：输入关键词，显示命中数与命中行片段，并支持逐个跳转。 */
class ThreadProfileSearch(
    val query: String, val hint: String, val status: String, val preview: String,
    val prevLabel: String, val nextLabel: String,
    val change: (String) -> Unit, val step: (Int) -> Unit,
) : Element

@Composable
internal fun ThreadProfileSearchBar(row: ThreadProfileSearch) {
    var query by remember { mutableStateOf(row.query) }
    LaunchedEffect(row.query) { if (query != row.query) query = row.query }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
        TextField(
            value = query, onValueChange = { v -> val next = v.take(128); query = next; row.change(next) },
            label = row.hint, singleLine = true, showClearButton = true,
            backgroundMode = TextFieldMode.Rectangle, modifier = Modifier.fillMaxWidth(),
        )
        if (row.query.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(text = row.status, style = COUITheme.textStyles.bodyS,
                    color = COUITheme.colorScheme.labelSecondary, modifier = Modifier.weight(1f))
                TextButton(text = row.prevLabel, onClick = { row.step(-1) }, minWidth = 0.dp,
                    minHeight = 34.dp, insideMargin = PaddingValues(horizontal = 8.dp),
                    colors = ButtonDefaults.textButtonColors(), textStyle = COUITheme.textStyles.bodyS)
                TextButton(text = row.nextLabel, onClick = { row.step(1) }, minWidth = 0.dp,
                    minHeight = 34.dp, insideMargin = PaddingValues(horizontal = 8.dp),
                    colors = ButtonDefaults.textButtonColors(), textStyle = COUITheme.textStyles.bodyS)
            }
            if (row.preview.isNotEmpty()) {
                Text(text = row.preview, style = COUITheme.textStyles.bodyS,
                    fontFamily = FontFamily.Monospace, color = COUITheme.colorScheme.labelPrimary,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
            }
        }
    }
}
