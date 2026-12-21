// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap.coui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.GridView
import io.github.suqi8.coui.kmp.icon.extended.GridViewFill
import io.github.suqi8.coui.kmp.icon.extended.Info

/** 图形只提供蒙版，实际颜色由 FloatingNavigationBarItem 按主题和手势状态决定。 */
object NavGlyphs {
    data class Pairing(val outline: ImageVector, val filled: ImageVector)

    private val mask = SolidColor(Color.Black)
    private fun pair(name: String, vararg paths: String): Pairing {
        val nodes = paths.map { addPathNodes(it) }
        fun icon(selected: Boolean) = ImageVector.Builder(
            name = if (selected) name + "Selected" else name + "Outline",
            defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f,
        ).apply {
            nodes.forEach { path ->
                addPath(
                    pathData = path, fill = if (selected) mask else null,
                    stroke = mask, strokeLineWidth = 1.4f, strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()
        return Pairing(icon(false), icon(true))
    }

    // 库里的 Home 已是实心。两态共用圆角屋顶、墙壁和门洞，不再切换房型。
    private val home = pair("Home",
        "M2.8 10.7L10.6 3.9Q12 2.7 13.4 3.9L21.2 10.7Q21.9 11.4 21 11.4H19.8" +
            "V18.5Q19.8 21 17.3 21H14.2V15.8Q14.2 15 13.4 15H10.6Q9.8 15 9.8 15.8V21" +
            "H6.7Q4.2 21 4.2 18.5V11.4H3Q2.1 11.4 2.8 10.7Z")

    // 对齐 COUI Tune 的两条轨道：圆心 (15,7) 与 (9,17)，只填充两个旋钮。
    private val tune = pair("Tune",
        "M2 7H12M18 7H22M2 17H6M12 17H22",
        "M12 7A3 3 0 1 0 18 7A3 3 0 1 0 12 7Z",
        "M6 17A3 3 0 1 0 12 17A3 3 0 1 0 6 17Z")

    private val info = ImageVector.Builder(
        name = "InfoSelected", defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = 24f, viewportHeight = 24f,
    ).apply {
        addPath(
            pathData = addPathNodes("M12 2a10 10 0 1 0 0 20a10 10 0 1 0 0-20Z" +
                "M10.95 10.9Q10.95 10.1 12 10.1Q13.05 10.1 13.05 10.9V16.8Q13.05 17.65 12 17.65Q10.95 17.65 10.95 16.8Z" +
                "M10.75 7.35a1.25 1.25 0 1 0 2.5 0a1.25 1.25 0 1 0-2.5 0Z"),
            pathFillType = androidx.compose.ui.graphics.PathFillType.EvenOdd, fill = mask,
        )
    }.build()

    val items = listOf(home, tune, Pairing(COUIIcons.GridView, COUIIcons.GridViewFill), Pairing(COUIIcons.Info, info))
}
