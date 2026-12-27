// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import android.graphics.Canvas
import android.view.View
import android.widget.LinearLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.shapes.RoundedRectangle

/**
 * 全液态玻璃卡片。玻璃表面、折射、模糊、增艳、高光和阴影全部由官方
 * io.github.kyant0:backdrop 完成；本文件只把页面真实背景（与页面背景同一个
 * PaperSurface Drawable）画到官方 CanvasBackdrop 上。
 *
 * 坐标：CanvasBackdrop 的绘制原点在卡片层左上角，而背景 Drawable 使用容器
 * 坐标。因此用“容器窗口位置 - 卡片宿主窗口位置”做平移，而不是假设容器一定
 * 位于窗口 (0,0)，这样状态栏内边距、滚动和悬浮栏都不会导致背景错位。
 */
private fun DrawScope.drawPageBackground(ui: MainActivity, host: View, surface: PaperSurface?) {
    // 在绘制阶段订阅滚动状态：列表滚动只重绘玻璃层，不触发整个卡片重组。
    ui.glassScroll.value
    val w = ui.container.width
    val h = ui.container.height
    if (w <= 0 || h <= 0) return
    val base = IntArray(2)
    val hostAt = IntArray(2)
    ui.container.getLocationInWindow(base)
    host.getLocationInWindow(hostAt)
    val dx = (base[0] - hostAt[0]).toFloat()
    val dy = (base[1] - hostAt[1]).toFloat()
    translate(dx, dy) {
        if (surface != null) {
            drawIntoCanvas { canvas ->
                val native: Canvas = canvas.nativeCanvas
                val save = native.save()
                surface.setBounds(0, 0, w, h)
                surface.draw(native)
                native.restoreToCount(save)
            }
        } else {
            drawRect(Color(ui.bg), size = size.copy(width = w.toFloat(), height = h.toFloat()))
        }
    }
}

@Composable
private fun GlassCardFrame(ui: MainActivity, host: View, surface: PaperSurface?, content: @Composable () -> Unit) {
    val onDraw: DrawScope.() -> Unit = remember(ui, host, surface) {
        { drawPageBackground(ui, host, surface) }
    }
    val backdrop = rememberCanvasBackdrop(onDraw)
    Box(
        Modifier
            .fillMaxWidth()
            .drawBackdrop(
                backdrop = backdrop,
                shape = { RoundedRectangle(20.dp) },
                effects = {
                    vibrancy()
                    blur(4.dp.toPx())
                    lens(16.dp.toPx(), 32.dp.toPx())
                },
                onDrawSurface = { drawRect(Color(0xFFFAFAFA).copy(alpha = 0.08f)) }
            )
    ) { content() }
}

internal fun MainActivity.glassCardHost(content: LinearLayout): View {
    val host = ComposeView(this)
    host.setBackgroundColor(android.graphics.Color.TRANSPARENT)
    val paper = pagePaper
    val surface = paper?.let { PaperSurface(it, bg) }
    host.setContent {
        GlassCardFrame(this@glassCardHost, host, surface) {
            AndroidView(factory = { content }, modifier = Modifier.fillMaxWidth())
        }
    }
    return host
}
