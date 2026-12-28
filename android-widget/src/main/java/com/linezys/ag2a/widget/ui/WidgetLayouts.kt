package com.linezys.ag2a.widget.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.CircularProgressIndicator
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.linezys.ag2a.widget.ConfigActivity
import com.linezys.ag2a.widget.CycleRangeCallback
import com.linezys.ag2a.widget.RefreshCallback
import com.linezys.ag2a.widget.WidgetStyle
import com.linezys.ag2a.widget.data.TrendPoint
import com.linezys.ag2a.widget.data.WidgetState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 面向 6x6 桌面的三套小组件：
 * - MINI 2x2：大字号 Token + 预估费用；
 * - WIDE 4x2：KPI + 模型用量分布条；
 * - FULL 4x4/6x4：KPI 卡片 + 环形用量分布 + 模型列表 + Token 趋势。
 * 全部按 LocalSize 自适应字号与区块显隐，拒绝 9sp 小字和底部大面积留白。
 */
@Composable
fun WidgetContent(
    state: WidgetState,
    style: WidgetStyle,
    slices: List<UsageSlice>,
    donut: Bitmap?,
) {
    val context = LocalContext.current
    val size = LocalSize.current
    val w = size.width.value
    val h = size.height.value
    val layout = chooseLayout(style, w, h)
    val pad = when (layout) {
        WidgetStyle.MINI -> if (w < 135f) 10f else 11f
        WidgetStyle.WIDE -> if (h < 122f) 10f else 12f
        WidgetStyle.FULL -> if (w < 270f) 11f else 14f
    }
    val radius = if (layout == WidgetStyle.MINI) 22.dp else 26.dp
    val base = GlanceModifier
        .fillMaxSize()
        .background(Theme.page)
        .cornerRadius(radius)
        .padding(pad.dp)

    when {
        !state.configured -> {
            Box(modifier = base, contentAlignment = Alignment.Center) {
                SetupPrompt(context, layout == WidgetStyle.MINI)
            }
        }
        state.needLogin -> {
            Box(modifier = base, contentAlignment = Alignment.Center) {
                NeedLoginContent(context, layout == WidgetStyle.MINI)
            }
        }
        state.loading && state.lastUpdated == 0L && state.error == null -> {
            Box(modifier = base, contentAlignment = Alignment.Center) {
                LoadingContent(layout == WidgetStyle.MINI)
            }
        }
        else -> {
            val openPanel = actionStartActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(state.baseUrl.trimEnd('/') + "/"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            Box(modifier = base.clickable(openPanel)) {
                when (layout) {
                    WidgetStyle.MINI -> MiniBody(state, w, h)
                    WidgetStyle.WIDE -> WideBody(state, w, h, slices, pad)
                    WidgetStyle.FULL -> FullBody(state, w, h, slices, donut, pad)
                }
            }
        }
    }
}

private fun chooseLayout(style: WidgetStyle, w: Float, h: Float): WidgetStyle = when {
    style == WidgetStyle.MINI -> WidgetStyle.MINI
    h < 185f -> WidgetStyle.WIDE
    w < 185f -> WidgetStyle.MINI
    else -> WidgetStyle.FULL
}

// ---------------------------------------------------------------------------
// 未配置 / 需登录 / 加载中
// ---------------------------------------------------------------------------

@Composable
private fun SetupPrompt(context: Context, compact: Boolean) {
    val titleSp = if (compact) 11 else 15
    val subSp = if (compact) 9 else 11
    val btnSp = if (compact) 10 else 12
    Column(
        modifier = GlanceModifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "Agent2API",
            style = TextStyle(color = Theme.text, fontSize = titleSp.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        Spacer(GlanceModifier.height(if (compact) 2.dp else 4.dp))
        Text(
            if (compact) "尚未配置" else "尚未连接本机网关",
            style = TextStyle(color = Theme.textSecondary, fontSize = subSp.sp),
            maxLines = 1,
        )
        Spacer(GlanceModifier.height(if (compact) 5.dp else 9.dp))
        PillButton(
            text = "去配置",
            fontSp = btnSp,
            compact = compact,
            onClick = actionStartActivity(
                Intent(context, ConfigActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ),
        )
    }
}

@Composable
private fun NeedLoginContent(context: Context, compact: Boolean) {
    val titleSp = if (compact) 11 else 15
    val subSp = if (compact) 9 else 11
    val btnSp = if (compact) 10 else 12
    Column(
        modifier = GlanceModifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "登录已过期",
            style = TextStyle(color = Theme.text, fontSize = titleSp.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        Spacer(GlanceModifier.height(if (compact) 2.dp else 4.dp))
        Text(
            "请重新登录面板",
            style = TextStyle(color = Theme.textSecondary, fontSize = subSp.sp),
            maxLines = 1,
        )
        Spacer(GlanceModifier.height(if (compact) 5.dp else 9.dp))
        PillButton(
            text = if (compact) "重新登录" else "重新登录面板",
            fontSp = btnSp,
            compact = compact,
            onClick = actionStartActivity(
                Intent(context, ConfigActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ),
        )
    }
}

@Composable
private fun LoadingContent(compact: Boolean) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(
            modifier = GlanceModifier.size(if (compact) 18.dp else 24.dp),
            color = Theme.primary,
        )
        Spacer(GlanceModifier.height(if (compact) 4.dp else 6.dp))
        Text(
            "加载中…",
            style = TextStyle(color = Theme.textSecondary, fontSize = if (compact) 9.sp else 11.sp),
            maxLines = 1,
        )
    }
}

// ---------------------------------------------------------------------------
// 公共头部
// ---------------------------------------------------------------------------

@Composable
private fun Header(
    state: WidgetState,
    titleSp: Int,
    chipSp: Int,
    refreshSize: Dp,
    refreshFontSp: Int,
    showChip: Boolean,
) {
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Agent2API",
            style = TextStyle(color = Theme.text, fontSize = titleSp.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        if (showChip) {
            Spacer(GlanceModifier.width(5.dp))
            Box(
                modifier = GlanceModifier
                    .background(Theme.primarySoft)
                    .cornerRadius(9.dp)
                    .padding(horizontal = 7.dp, vertical = 2.dp)
                    .clickable(actionRunCallback<CycleRangeCallback>()),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    state.rangeLabel,
                    style = TextStyle(color = Theme.primary, fontSize = chipSp.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
            }
        }
        Spacer(GlanceModifier.defaultWeight())
        Box(
            modifier = GlanceModifier
                .size(refreshSize)
                .background(Theme.primarySoft)
                .cornerRadius((refreshSize.value / 2f).dp)
                .clickable(actionRunCallback<RefreshCallback>()),
            contentAlignment = Alignment.Center,
        ) {
            if (state.loading) {
                CircularProgressIndicator(
                    modifier = GlanceModifier.size((refreshSize.value * 0.55f).dp),
                    color = Theme.primary,
                )
            } else {
                Text(
                    "↻",
                    style = TextStyle(
                        color = Theme.primary,
                        fontSize = refreshFontSp.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// MINI 2x2
// ---------------------------------------------------------------------------

@Composable
private fun MiniBody(state: WidgetState, w: Float, h: Float) {
    val tight = w < 130f || h < 125f
    val heroSp = when {
        tight -> 25
        w >= 165f -> 34
        w >= 140f -> 30
        else -> 26
    }
    val costSp = if (tight) 14 else if (w >= 150f) 18 else 16
    val labelSp = if (tight) 9 else if (w >= 140f) 10 else 9
    val footerSp = if (tight) 9 else if (w >= 140f) 10 else 9

    Column(modifier = GlanceModifier.fillMaxSize()) {
        Header(
            state = state,
            titleSp = if (tight) 10 else if (w >= 140f) 12 else 11,
            chipSp = 9,
            refreshSize = if (tight) 20.dp else if (w >= 140f) 24.dp else 22.dp,
            refreshFontSp = if (tight) 13 else 14,
            showChip = false,
        )
        Spacer(GlanceModifier.height(if (tight) 1.dp else 2.dp))
        Text(
            "Token 用量",
            style = TextStyle(color = Theme.textSecondary, fontSize = labelSp.sp),
            maxLines = 1,
        )
        Text(
            CostFormatter.compact(state.tokens),
            style = TextStyle(color = Theme.text, fontSize = heroSp.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "预估 ",
                style = TextStyle(color = Theme.textSecondary, fontSize = labelSp.sp),
                maxLines = 1,
            )
            Text(
                CostFormatter.cost(state.costUsd, state.currency, state.exchangeRate),
                style = TextStyle(color = Theme.primary, fontSize = costSp.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
            )
        }
        Spacer(GlanceModifier.defaultWeight())
        if (state.error != null) {
            ErrorLine(state.error, maxChars = if (w < 140f) 15 else 20, fontSp = if (h >= 140f) 10 else 9)
        } else {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    state.rangeLabel,
                    style = TextStyle(color = Theme.textTertiary, fontSize = footerSp.sp),
                    maxLines = 1,
                )
                Spacer(GlanceModifier.defaultWeight())
                Text(
                    "${state.requests} 次",
                    style = TextStyle(color = Theme.textTertiary, fontSize = footerSp.sp),
                    maxLines = 1,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// WIDE 4x2 / 6x2
// ---------------------------------------------------------------------------

@Composable
private fun WideBody(
    state: WidgetState,
    w: Float,
    h: Float,
    slices: List<UsageSlice>,
    pad: Float,
) {
    val compact = h < 120f || w < 230f
    val titleSp = if (compact) 13 else 14
    val chipSp = if (compact) 9 else 10
    val refreshSize = if (compact) 24.dp else 28.dp
    val refreshFont = if (compact) 14 else 16
    val labelSp = if (compact) 9 else 10
    val heroSp = when {
        w >= 300f -> 30
        compact -> 24
        else -> 27
    }
    val costSp = if (compact) 15 else 17
    val rowFont = if (compact) 10 else 11
    val listTitleSp = if (compact) 9 else 10
    val trackH = if (compact) 4.dp else 5.dp
    val maxRows = if (h >= 142f) 3 else 2
    val contentW = (w - 2f * pad).coerceAtLeast(100f)
    val gap = 10f
    val rightW = ((contentW - gap) / 2f).coerceAtLeast(70f)

    Column(modifier = GlanceModifier.fillMaxSize()) {
        Header(
            state = state,
            titleSp = titleSp,
            chipSp = chipSp,
            refreshSize = refreshSize,
            refreshFontSp = refreshFont,
            showChip = true,
        )
        Spacer(GlanceModifier.height(if (compact) 3.dp else 5.dp))
        Row(
            modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    "Token 用量",
                    style = TextStyle(color = Theme.textSecondary, fontSize = labelSp.sp),
                    maxLines = 1,
                )
                Text(
                    CostFormatter.compact(state.tokens),
                    style = TextStyle(color = Theme.text, fontSize = heroSp.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        CostFormatter.cost(state.costUsd, state.currency, state.exchangeRate),
                        style = TextStyle(color = Theme.primary, fontSize = costSp.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                    )
                    Spacer(GlanceModifier.width(4.dp))
                    Text(
                        "${state.requests} 次",
                        style = TextStyle(color = Theme.textTertiary, fontSize = labelSp.sp),
                        maxLines = 1,
                    )
                }
            }
            Spacer(GlanceModifier.width(gap.dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                if (state.error != null) {
                    ErrorLine(state.error, maxChars = if (w >= 300f) 28 else 18, fontSp = listTitleSp + 1)
                } else {
                    Text(
                        "用量分布",
                        style = TextStyle(
                            color = Theme.textSecondary,
                            fontSize = listTitleSp.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        maxLines = 1,
                    )
                    Spacer(GlanceModifier.height(3.dp))
                    UsageList(
                        slices = slices,
                        trackWidth = rightW.dp,
                        maxRows = maxRows,
                        fontSp = rowFont,
                        trackHeight = trackH,
                        emptyText = "暂无用量",
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// FULL 4x4 / 6x4
// ---------------------------------------------------------------------------

@Composable
private fun FullBody(
    state: WidgetState,
    w: Float,
    h: Float,
    slices: List<UsageSlice>,
    donut: Bitmap?,
    pad: Float,
) {
    val contentW = (w - 2f * pad).coerceAtLeast(120f)
    val contentH = (h - 2f * pad).coerceAtLeast(120f)
    val wide = contentW >= 280f
    val rich = contentH >= 262f
    if (!rich) {
        CompactFullBody(state, contentW, contentH, slices, donut, wide)
    } else {
        RichFullBody(state, contentW, contentH, slices, donut, wide)
    }
}

/** 较矮的 4x4：两张大 KPI + 环形分布 + 1~2 行模型 + 页脚。 */
@Composable
private fun CompactFullBody(
    state: WidgetState,
    contentW: Float,
    contentH: Float,
    slices: List<UsageSlice>,
    donut: Bitmap?,
    wide: Boolean,
) {
    val kpiValueSp = if (wide) 23 else 19
    val kpiLabelSp = if (wide) 11 else 10
    val kpiPadV = if (wide) 5 else 4
    val kpiCardH = kpiLabelSp * 1.25f + 2f + kpiValueSp * 1.25f + kpiPadV * 2f
    val headerH = 26f
    val footerH = 14f
    val middleH = (contentH - headerH - kpiCardH - footerH - 18f - 4f).coerceAtLeast(48f)
    val donutDp = minOf(middleH - 2f, contentW * if (wide) 0.32f else 0.38f)
        .coerceIn(54f, 140f)
    val listWidth = (contentW - donutDp - 10f).coerceAtLeast(70f)
    val rowFont = if (wide) 12 else 11
    val listTitleSp = if (wide) 11 else 10
    val rowBlock = rowFont * 1.25f + 12f
    val maxRows = ((middleH - (listTitleSp * 1.25f + 4f)) / rowBlock)
        .toInt()
        .coerceIn(1, 4)
    val centerSp = (donutDp * 0.21f).coerceIn(12f, 20f).toInt()

    Column(modifier = GlanceModifier.fillMaxSize()) {
        Header(
            state = state,
            titleSp = if (wide) 15 else 14,
            chipSp = 10,
            refreshSize = 26.dp,
            refreshFontSp = 15,
            showChip = true,
        )
        Spacer(GlanceModifier.height(6.dp))
        Row(modifier = GlanceModifier.fillMaxWidth()) {
            KpiCard(
                label = "Token",
                value = CostFormatter.compact(state.tokens),
                modifier = GlanceModifier.defaultWeight(),
                labelSp = kpiLabelSp,
                valueSp = kpiValueSp,
                padV = kpiPadV.dp,
                padH = 8.dp,
            )
            Spacer(GlanceModifier.width(6.dp))
            KpiCard(
                label = "预估费用",
                value = CostFormatter.cost(state.costUsd, state.currency, state.exchangeRate),
                modifier = GlanceModifier.defaultWeight(),
                labelSp = kpiLabelSp,
                valueSp = (kpiValueSp - 2).coerceAtLeast(15),
                padV = kpiPadV.dp,
                padH = 8.dp,
            )
        }
        Spacer(GlanceModifier.height(6.dp))
        Row(
            modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DonutBlock(
                state = state,
                donut = donut,
                size = donutDp.dp,
                centerSp = centerSp,
                subSp = if (donutDp >= 80f) 9 else 8,
            )
            Spacer(GlanceModifier.width(10.dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    "用量分布",
                    style = TextStyle(
                        color = Theme.textSecondary,
                        fontSize = listTitleSp.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
                Spacer(GlanceModifier.height(3.dp))
                UsageList(
                    slices = slices,
                    trackWidth = listWidth.dp,
                    maxRows = maxRows,
                    fontSp = rowFont,
                    trackHeight = 4.dp,
                    emptyText = "暂无用量数据",
                )
            }
        }
        Spacer(GlanceModifier.height(6.dp))
        if (state.error != null) {
            ErrorLine(state.error, maxChars = if (wide) 38 else 24, fontSp = 10)
        } else {
            FooterLine(state, fontSp = 10, maxChars = if (wide) 46 else 28)
        }
    }
}

/** 标准/大尺寸看板：四 KPI + 环形分布 + 模型列表 + 趋势 + 页脚。 */
@Composable
private fun RichFullBody(
    state: WidgetState,
    contentW: Float,
    contentH: Float,
    slices: List<UsageSlice>,
    donut: Bitmap?,
    wide: Boolean,
) {
    val big = contentH >= 300f
    val kpiSingle = wide && contentH < 300f
    val headerH = if (big) 30f else 26f
    val kpiLabelSp = if (big) 11 else 10
    val kpiValueSp = when {
        big && wide -> 26
        big -> 23
        wide -> 22
        else -> 19
    }
    val kpiPadV = if (big) 7 else 5
    val kpiCardH = kpiLabelSp * 1.25f + 2f + kpiValueSp * 1.25f + kpiPadV * 2f
    val kpiTotalH = if (kpiSingle) kpiCardH else kpiCardH * 2f + 5f
    val footerH = 14f
    val showTrend = contentH >= 330f
    val trendH = if (showTrend) (contentH * 0.12f).coerceIn(34f, 54f) else 0f
    val trendBlockH = if (showTrend) 14f + 2f + trendH + 5f else 0f
    val middleH = (contentH - headerH - kpiTotalH - footerH - trendBlockH - 21f - 8f)
        .coerceAtLeast(52f)
    val donutDp = minOf(middleH - 2f, contentW * if (wide) 0.35f else 0.40f)
        .coerceIn(60f, 170f)
    val listWidth = (contentW - donutDp - 12f).coerceAtLeast(76f)
    val rowFont = if (big && wide) 12 else 11
    val listTitleSp = if (big) 12 else 11
    val rowBlock = rowFont * 1.25f + 14f
    val maxRows = ((middleH - (listTitleSp * 1.25f + 4f)) / rowBlock)
        .toInt()
        .coerceIn(1, 5)
    val centerSp = (donutDp * 0.21f).coerceIn(13f, 24f).toInt()
    val refreshDp = if (big) 30.dp else 26.dp

    Column(modifier = GlanceModifier.fillMaxSize()) {
        Header(
            state = state,
            titleSp = if (big) 17 else 15,
            chipSp = if (big) 11 else 10,
            refreshSize = refreshDp,
            refreshFontSp = if (big) 17 else 15,
            showChip = true,
        )
        Spacer(GlanceModifier.height(7.dp))

        if (kpiSingle) {
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                KpiCard(
                    label = "请求",
                    value = CostFormatter.compact(state.requests),
                    modifier = GlanceModifier.defaultWeight(),
                    labelSp = kpiLabelSp,
                    valueSp = kpiValueSp,
                    padV = kpiPadV.dp,
                    padH = 6.dp,
                )
                Spacer(GlanceModifier.width(5.dp))
                KpiCard(
                    label = "Token",
                    value = CostFormatter.compact(state.tokens),
                    modifier = GlanceModifier.defaultWeight(),
                    labelSp = kpiLabelSp,
                    valueSp = kpiValueSp,
                    padV = kpiPadV.dp,
                    padH = 6.dp,
                )
                Spacer(GlanceModifier.width(5.dp))
                KpiCard(
                    label = "预估费用",
                    value = CostFormatter.cost(state.costUsd, state.currency, state.exchangeRate),
                    modifier = GlanceModifier.defaultWeight(),
                    labelSp = kpiLabelSp,
                    valueSp = kpiValueSp,
                    padV = kpiPadV.dp,
                    padH = 6.dp,
                )
                Spacer(GlanceModifier.width(5.dp))
                KpiCard(
                    label = "成功率",
                    value = CostFormatter.percent(state.successful, state.requests),
                    modifier = GlanceModifier.defaultWeight(),
                    labelSp = kpiLabelSp,
                    valueSp = kpiValueSp,
                    padV = kpiPadV.dp,
                    padH = 6.dp,
                )
            }
        } else {
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                KpiCard(
                    label = "请求",
                    value = CostFormatter.compact(state.requests),
                    modifier = GlanceModifier.defaultWeight(),
                    labelSp = kpiLabelSp,
                    valueSp = kpiValueSp,
                    padV = kpiPadV.dp,
                    padH = 8.dp,
                )
                Spacer(GlanceModifier.width(5.dp))
                KpiCard(
                    label = "Token",
                    value = CostFormatter.compact(state.tokens),
                    modifier = GlanceModifier.defaultWeight(),
                    labelSp = kpiLabelSp,
                    valueSp = kpiValueSp,
                    padV = kpiPadV.dp,
                    padH = 8.dp,
                )
            }
            Spacer(GlanceModifier.height(5.dp))
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                KpiCard(
                    label = "预估费用",
                    value = CostFormatter.cost(state.costUsd, state.currency, state.exchangeRate),
                    modifier = GlanceModifier.defaultWeight(),
                    labelSp = kpiLabelSp,
                    valueSp = kpiValueSp,
                    padV = kpiPadV.dp,
                    padH = 8.dp,
                )
                Spacer(GlanceModifier.width(5.dp))
                KpiCard(
                    label = "成功率",
                    value = CostFormatter.percent(state.successful, state.requests),
                    modifier = GlanceModifier.defaultWeight(),
                    labelSp = kpiLabelSp,
                    valueSp = kpiValueSp,
                    padV = kpiPadV.dp,
                    padH = 8.dp,
                )
            }
        }
        Spacer(GlanceModifier.height(8.dp))

        Row(
            modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DonutBlock(
                state = state,
                donut = donut,
                size = donutDp.dp,
                centerSp = centerSp,
                subSp = if (donutDp >= 95f) 10 else 8,
            )
            Spacer(GlanceModifier.width(12.dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    "用量分布",
                    style = TextStyle(
                        color = Theme.textSecondary,
                        fontSize = listTitleSp.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
                Spacer(GlanceModifier.height(4.dp))
                UsageList(
                    slices = slices,
                    trackWidth = listWidth.dp,
                    maxRows = maxRows,
                    fontSp = rowFont,
                    trackHeight = 5.dp,
                    emptyText = "暂无用量数据",
                )
            }
        }

        if (showTrend) {
            Spacer(GlanceModifier.height(5.dp))
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Token 趋势",
                    style = TextStyle(color = Theme.textSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
                Spacer(GlanceModifier.defaultWeight())
                Text(
                    updateTime(state),
                    style = TextStyle(color = Theme.textTertiary, fontSize = 10.sp),
                    maxLines = 1,
                )
            }
            Spacer(GlanceModifier.height(2.dp))
            TrendBars(
                points = state.trend,
                modifier = GlanceModifier.fillMaxWidth(),
                barHeight = trendH.dp,
                emptyFontSp = 10,
            )
        }
        Spacer(GlanceModifier.height(6.dp))
        if (state.error != null) {
            ErrorLine(state.error, maxChars = if (wide) 42 else 24, fontSp = 10)
        } else {
            FooterLine(state, fontSp = 10, maxChars = if (wide) 48 else 26)
        }
    }
}

@Composable
private fun KpiCard(
    label: String,
    value: String,
    modifier: GlanceModifier,
    labelSp: Int,
    valueSp: Int,
    padV: Dp,
    padH: Dp,
) {
    Column(
        modifier = modifier
            .background(Theme.card)
            .cornerRadius(14.dp)
            .padding(horizontal = padH, vertical = padV)
    ) {
        Text(
            label,
            style = TextStyle(color = Theme.textSecondary, fontSize = labelSp.sp),
            maxLines = 1,
        )
        Spacer(GlanceModifier.height(1.dp))
        Text(
            value,
            style = TextStyle(color = Theme.text, fontSize = valueSp.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
    }
}

@Composable
private fun DonutBlock(
    state: WidgetState,
    donut: Bitmap?,
    size: Dp,
    centerSp: Int,
    subSp: Int,
) {
    val totalText = CostFormatter.compact(state.tokens)
    val adjustedCenter = if (totalText.length > 6) (centerSp - 3).coerceAtLeast(10) else centerSp
    Box(
        modifier = GlanceModifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        if (donut != null) {
            Image(
                provider = ImageProvider(donut),
                contentDescription = "Token 用量分布",
                modifier = GlanceModifier.fillMaxSize(),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                totalText,
                style = TextStyle(color = Theme.text, fontSize = adjustedCenter.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
            )
            Spacer(GlanceModifier.height(1.dp))
            Text(
                "Token",
                style = TextStyle(color = Theme.textSecondary, fontSize = subSp.sp),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun UsageList(
    slices: List<UsageSlice>,
    trackWidth: Dp,
    maxRows: Int,
    fontSp: Int,
    trackHeight: Dp,
    emptyText: String,
) {
    if (slices.isEmpty()) {
        Text(
            emptyText,
            style = TextStyle(color = Theme.textTertiary, fontSize = fontSp.sp),
            maxLines = 1,
        )
        return
    }
    val shown = slices.take(maxRows.coerceAtLeast(1))
    shown.forEachIndexed { index, slice ->
        if (index > 0) Spacer(GlanceModifier.height(4.dp))
        UsageRow(slice, trackWidth, fontSp, trackHeight)
    }
}

@Composable
private fun UsageRow(
    slice: UsageSlice,
    trackWidth: Dp,
    fontSp: Int,
    trackHeight: Dp,
) {
    val color = ColorProvider(slice.colorRes)
    val track = trackWidth.value.coerceAtLeast(20f)
    val fill = (track * slice.fraction.coerceIn(0.0, 1.0)).toFloat().coerceIn(0f, track)
    val radius = (trackHeight.value / 2f).dp

    Column(modifier = GlanceModifier.fillMaxWidth()) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = GlanceModifier
                    .size(if (fontSp >= 12) 9.dp else 8.dp)
                    .background(color)
                    .cornerRadius(4.dp)
            ) {}
            Spacer(GlanceModifier.width(5.dp))
            Text(
                CostFormatter.truncate(slice.label, 18),
                style = TextStyle(color = Theme.textSecondary, fontSize = fontSp.sp),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight(),
            )
            Spacer(GlanceModifier.width(4.dp))
            Text(
                sharePercent(slice.fraction),
                style = TextStyle(color = Theme.text, fontSize = fontSp.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
            )
        }
        Spacer(GlanceModifier.height(3.dp))
        Box(
            modifier = GlanceModifier
                .fillMaxWidth()
                .height(trackHeight)
                .background(Theme.inset)
                .cornerRadius(radius)
        ) {
            if (fill > 0f) {
                Box(
                    modifier = GlanceModifier
                        .width(fill.coerceAtLeast(2f).dp)
                        .height(trackHeight)
                        .background(color)
                        .cornerRadius(radius)
                ) {}
            }
        }
    }
}

@Composable
private fun ErrorLine(message: String, maxChars: Int, fontSp: Int) {
    Text(
        CostFormatter.truncate(message, maxChars),
        style = TextStyle(color = Theme.danger, fontSize = fontSp.sp),
        maxLines = 1,
    )
}

@Composable
private fun FooterLine(state: WidgetState, fontSp: Int, maxChars: Int) {
    val text = buildString {
        append("请求 ")
        append(CostFormatter.compact(state.requests))
        append(" · 成功率 ")
        append(CostFormatter.percent(state.successful, state.requests))
        append(" · ")
        append(updateTime(state))
    }
    Text(
        CostFormatter.truncate(text, maxChars),
        style = TextStyle(color = Theme.textTertiary, fontSize = fontSp.sp),
        maxLines = 1,
    )
}

@Composable
private fun PillButton(
    text: String,
    fontSp: Int,
    compact: Boolean,
    onClick: androidx.glance.action.Action,
) {
    Box(
        modifier = GlanceModifier
            .background(Theme.primary)
            .cornerRadius(16.dp)
            .padding(
                horizontal = if (compact) 11.dp else 16.dp,
                vertical = if (compact) 4.dp else 7.dp,
            )
            .clickable(onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = TextStyle(color = Theme.onPrimary, fontSize = fontSp.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
    }
}

private fun sharePercent(fraction: Double): String {
    val pct = fraction.coerceIn(0.0, 1.0) * 100.0
    return when {
        pct >= 99.5 -> "100%"
        pct >= 10.0 -> String.format(Locale.US, "%.0f%%", pct)
        pct > 0.0 -> String.format(Locale.US, "%.1f%%", pct)
        else -> "0%"
    }
}

private fun updateTime(state: WidgetState): String =
    if (state.lastUpdated > 0L) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(state.lastUpdated)) + " 更新"
    } else if (state.loading) {
        "刷新中…"
    } else {
        "尚未同步"
    }
