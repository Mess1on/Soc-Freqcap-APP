// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap.coui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.TabRowDefaults
import io.github.suqi8.coui.kmp.basic.TabRowWithContour
import io.github.suqi8.coui.kmp.theme.COUITheme

internal val LocalTabMotion = staticCompositionLocalOf { true }

@Composable
internal fun ContourStrip(row: Segments, modifier: Modifier = Modifier, available: Boolean = true) {
    val labels = row.labels
    val current = row.selected
    if (current !in labels.indices) return
    val colors = COUITheme.colorScheme
    val enabled = row.enabled && available
    val height = maxOf(48f, 24f * LocalDensity.current.fontScale + 16f).dp
    val edge = Brush.linearGradient(listOf(colors.onPrimary.copy(alpha = .45f), colors.divider))
    // TabRowWithContour has no enabled argument. Suppress gestures, semantics and
    // callbacks together so a locked policy cannot appear to have changed.
    val locked = if (enabled) Modifier else Modifier.alpha(.53f)
        .clearAndSetSemantics { contentDescription = labels[current]; disabled() }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        }
    Box(modifier.then(locked)) {
        key(if (LocalTabMotion.current) -1 else current) {
            TabRowWithContour(
                tabs = labels,
                selectedTabIndex = current,
                onTabSelected = { next ->
                    if (enabled && next in labels.indices && next != current) row.select(next)
                },
                modifier = Modifier.fillMaxWidth().border(.5.dp, edge, RoundedCornerShape(15.5.dp)),
                height = height,
                cornerRadius = 12.dp,
                contourPadding = 3.5.dp,
                minWidth = 56.dp,
                maxWidth = Dp.Infinity,
                colors = TabRowDefaults.tabRowColors(
                    backgroundColor = colors.labelPrimary.copy(alpha = if (colors.isDark) .12f else .075f),
                    contentColor = colors.labelSecondary,
                    selectedBackgroundColor = if (colors.isDark) colors.labelPrimary.copy(alpha = .18f) else colors.backgroundElevated,
                    selectedContentColor = colors.primaryText,
                ),
            )
        }
    }
}
