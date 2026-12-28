package com.linezys.ag2a.widget.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.linezys.ag2a.widget.data.TrendPoint

/**
 * 趋势图：纯 Glance Row/Box 柱状条（无 Bitmap/Canvas/ImageProvider，无图表库）。
 * 每根柱高度按 tokens 归一化，底部对齐；最后（最近）一根用主色高亮。
 */
@Composable
fun TrendBars(
    points: List<TrendPoint>,
    modifier: GlanceModifier,
    barHeight: Dp,
    emptyFontSp: Int = 9,
) {
    if (points.isEmpty()) {
        Box(modifier = modifier.height(barHeight), contentAlignment = Alignment.Center) {
            Text("暂无趋势数据", style = TextStyle(color = Theme.textTertiary, fontSize = emptyFontSp.sp), maxLines = 1)
        }
        return
    }
    val max = points.maxOf { it.tokens }.coerceAtLeast(1L)
    Row(
        modifier = modifier.height(barHeight),
        verticalAlignment = Alignment.Bottom,
    ) {
        points.forEachIndexed { index, p ->
            val ratio = (p.tokens.toDouble() / max).coerceIn(0.0, 1.0)
            val h = (barHeight.value * (0.12 + ratio * 0.88)).coerceAtLeast(2.0).dp
            val isLast = index == points.lastIndex
            Box(
                modifier = GlanceModifier.defaultWeight().padding(horizontal = 1.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Box(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .height(h)
                        .background(if (isLast) Theme.primary else Theme.primarySoft)
                        .cornerRadius(2.dp)
                ) {}
            }
        }
    }
}
