package com.linezys.ag2a.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import com.linezys.ag2a.widget.data.WidgetState
import com.linezys.ag2a.widget.data.WidgetStateStore
import com.linezys.ag2a.widget.ui.DonutRenderer
import com.linezys.ag2a.widget.ui.UsageSlice
import com.linezys.ag2a.widget.ui.UsageSlices
import com.linezys.ag2a.widget.ui.WidgetContent

enum class WidgetStyle { MINI, WIDE, FULL }

/**
 * 三个独立桌面小组件共用同一份缓存与刷新：
 * - MINI 2x2：超大字号 Token / 费用
 * - WIDE 4x2：KPI + 模型用量分布
 * - FULL 4x4：完整看板，含环形用量分布、模型列表、趋势（可拉宽到 6 列）
 */
abstract class BaseStatsWidget(
    private val style: WidgetStyle,
) : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val state = WidgetStateStore.readState(context)
        val slices: List<UsageSlice> = UsageSlices.build(state, 5)
        val donut: Bitmap? = if (
            style != WidgetStyle.MINI &&
            state.configured &&
            !state.needLogin &&
            slices.isNotEmpty()
        ) {
            DonutRenderer.render(context, slices)
        } else {
            null
        }
        provideContent {
            WidgetContent(state = state, style = style, slices = slices, donut = donut)
        }
    }
}

/** 看板 4x4（可拉宽到 6x4）。 */
class StatsWidget : BaseStatsWidget(WidgetStyle.FULL) {
    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(
            DpSize(220.dp, 220.dp), // 4x4
            DpSize(280.dp, 280.dp), // 4x4 大屏
            DpSize(330.dp, 240.dp), // 6x3
            DpSize(350.dp, 340.dp), // 6x4
            DpSize(350.dp, 410.dp), // 6x4 高屏
        )
    )
}

/** 迷你 2x2：大字 Token + 预估费用。 */
class MiniStatsWidget : BaseStatsWidget(WidgetStyle.MINI) {
    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(
            DpSize(110.dp, 110.dp),
            DpSize(140.dp, 140.dp),
            DpSize(170.dp, 170.dp),
        )
    )
}

/** 横向 4x2（可拉宽到 6x2）：KPI + 用量分布条。 */
class WideStatsWidget : BaseStatsWidget(WidgetStyle.WIDE) {
    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(
            DpSize(220.dp, 110.dp),
            DpSize(280.dp, 120.dp),
            DpSize(340.dp, 130.dp),
            DpSize(340.dp, 160.dp),
        )
    )
}

/** 刷新所有类型的桌面小组件。 */
suspend fun updateAllWidgets(context: Context) {
    MiniStatsWidget().updateAll(context)
    WideStatsWidget().updateAll(context)
    StatsWidget().updateAll(context)
}
