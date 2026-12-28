package com.linezys.ag2a.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

enum class WidgetStyle { MINI, WIDE, FULL }

/**
 * 三个独立桌面小组件共用同一份缓存与刷新：
 * - MINI 2x2：iOS 小组件式大字号 Token / 费用速览
 * - WIDE 4x2：主指标 + 模型分布；拉高/拉宽后自动补趋势、分段区间控件
 * - FULL 4x4：完整看板，含环图分布、统计条、趋势（可拉高到 6x4）
 *
 * 统一使用 SizeMode.Exact：直接拿到桌面真实尺寸，避免 Responsive 预设尺寸被拉伸后底部留白。
 */
abstract class BaseStatsWidget(
    private val style: WidgetStyle,
) : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val state = WidgetStateStore.readState(context)
        val slices: List<UsageSlice> = UsageSlices.build(state, 5)
        val donut: Bitmap? = if (
            style == WidgetStyle.FULL &&
            state.configured &&
            !state.needLogin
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

/** 看板 4x4（可拉到 6x4 / 加高）。 */
class StatsWidget : BaseStatsWidget(WidgetStyle.FULL)

/** 迷你 2x2：大字 Token + 预估费用。 */
class MiniStatsWidget : BaseStatsWidget(WidgetStyle.MINI)

/** 横向 4x2（可拉到 6x2 / 加高）：主指标 + 模型分布。 */
class WideStatsWidget : BaseStatsWidget(WidgetStyle.WIDE)

/**
 * 刷新所有类型的桌面小组件。
 * 三类并行入队，尽量缩短多个组件先后刷新造成的高亮/数据短暂不一致窗口。
 */
suspend fun updateAllWidgets(context: Context) {
    coroutineScope {
        launch { MiniStatsWidget().updateAll(context) }
        launch { WideStatsWidget().updateAll(context) }
        launch { StatsWidget().updateAll(context) }
    }
}
