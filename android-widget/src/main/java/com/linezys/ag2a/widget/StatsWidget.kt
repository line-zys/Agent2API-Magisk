package com.linezys.ag2a.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import com.linezys.ag2a.widget.data.WidgetStateStore
import com.linezys.ag2a.widget.ui.DonutRenderer
import com.linezys.ag2a.widget.ui.UsageSlice
import com.linezys.ag2a.widget.ui.UsageSlices
import com.linezys.ag2a.widget.ui.WidgetContent
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

enum class WidgetStyle { MINI, WIDE, FULL }

/**
 * 三个独立桌面小组件共用同一套按区间缓存的存储，但每个桌面组件拥有自己的统计区间：
 * - MINI 2x2 / 3x2：iOS 小组件式大字号 Token / 费用速览；3x2 加高版显示统计摘要、3×2 紧凑热力矩阵与 5 段区间控件
 * - WIDE 4x2：主指标 + 模型分布；拉高/拉宽后自动补近 14 天折线趋势、分段区间控件
 * - FULL 4x4：完整看板，含环图分布、统计条、近 14 天折线趋势（6x3 下刷新按钮与底栏完整可见）
 * - v0.7 起支持全局两套外观：石墨玻璃（默认）/ 液态玻璃（不透明度可调），由 appearance Flow 即时驱动重组
 *
 * 统一使用 SizeMode.Exact：直接拿到桌面真实尺寸，避免 Responsive 预设尺寸被拉伸后底部留白。
 * 数据在 Glance composition 中通过 DataStore Flow collectAsState 观察：
 * 写入缓存后活跃 session 会立即重组，而不是等 ~45 秒 session 超时。
 */
abstract class BaseStatsWidget(
    private val style: WidgetStyle,
) : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = runCatching {
            GlanceAppWidgetManager(context).getAppWidgetId(id)
        }.getOrDefault(AppWidgetManager.INVALID_APPWIDGET_ID)

        runCatching { WidgetStateStore.migrateLegacyIfNeeded(context) }
        if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            // 首次添加/升级后先把该组件固定到自己的区间，之后改“新组件默认区间”不影响它。
            runCatching { WidgetStateStore.ensureWidgetRange(context, appWidgetId) }
        }
        val initialState = WidgetStateStore.readWidgetState(context, appWidgetId)
        val stateFlow = WidgetStateStore.observeWidgetState(context, appWidgetId)
        val initialAppearance = WidgetStateStore.readAppearance(context)
        val appearanceFlow = WidgetStateStore.observeAppearance(context)
        val initialMonthDays = WidgetStateStore.readMonthDays(context)
        val monthDaysFlow = WidgetStateStore.observeMonthDays(context)

        provideContent {
            val state by stateFlow.collectAsState(initial = initialState)
            val appearance by appearanceFlow.collectAsState(initial = initialAppearance)
            val monthDays by monthDaysFlow.collectAsState(initial = initialMonthDays)
            // 热力图优先用全局当前月数据；旧版本还没有全局键时回退到 state 缓存
            val effectiveState = if (monthDays.isNotEmpty()) {
                state.copy(monthDays = monthDays)
            } else {
                state
            }
            val slices: List<UsageSlice> = UsageSlices.build(effectiveState, 5)
            val donut: Bitmap? = if (
                style == WidgetStyle.FULL &&
                effectiveState.configured &&
                !effectiveState.needLogin
            ) {
                DonutRenderer.render(context, slices)
            } else {
                null
            }
            WidgetContent(
                state = effectiveState,
                style = style,
                slices = slices,
                donut = donut,
                appearance = appearance,
            )
        }
    }

    override suspend fun onDelete(context: Context, glanceId: GlanceId) {
        val id = runCatching {
            GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        }.getOrNull() ?: return
        if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
            WidgetStateStore.removeWidgetRanges(context, listOf(id))
        }
    }
}

/** 看板 4x4（可拉到 6x3 / 加高）。 */
class StatsWidget : BaseStatsWidget(WidgetStyle.FULL)

/** 迷你 2x2（320dp 内可拉到 3x2 加高版）：大字 Token + 预估费用。 */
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
