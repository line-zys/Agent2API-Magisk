package com.linezys.ag2a.widget.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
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
import com.linezys.ag2a.widget.ConfigActivity
import com.linezys.ag2a.widget.CycleRangeCallback
import com.linezys.ag2a.widget.R
import com.linezys.ag2a.widget.RefreshCallback
import com.linezys.ag2a.widget.data.WidgetState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Widget 内容（2x2 / 4x2 / 4x4 响应式）：
 * - 未配置：引导去配置
 * - 需登录/登录过期：显示重新登录按钮
 * - 正常：KPI + 趋势柱状条（大尺寸加模型排行/成功率）
 * - 主体点击打开面板；刷新按钮即时刷新；区间标签点击切换区间。
 */
@Composable
fun WidgetContent(state: WidgetState) {
    val context = LocalContext.current
    val size = LocalSize.current
    val compact = size.width < 200.dp
    val tall = !compact && size.height >= 180.dp

    val base = GlanceModifier
        .fillMaxSize()
        .background(Theme.page)
        .cornerRadius(26.dp)
        .padding(if (compact) 10.dp else 12.dp)

    when {
        !state.configured -> {
            Box(modifier = base, contentAlignment = Alignment.Center) {
                SetupPrompt(context, compact)
            }
        }
        state.needLogin -> {
            Box(modifier = base, contentAlignment = Alignment.Center) {
                NeedLoginContent(context, compact)
            }
        }
        state.loading && state.lastUpdated == 0L && state.error == null -> {
            Box(modifier = base, contentAlignment = Alignment.Center) {
                LoadingContent(compact)
            }
        }
        else -> {
            val openPanel = actionStartActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(state.baseUrl.trimEnd('/') + "/"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            Box(modifier = base.clickable(openPanel)) {
                Column(modifier = GlanceModifier.fillMaxSize()) {
                    Header(state, compact)
                    Spacer(GlanceModifier.height(if (compact) 6.dp else 8.dp))
                    when {
                        compact -> CompactBody(state)
                        tall -> TallBody(state, context)
                        else -> WideBody(state, context)
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupPrompt(context: Context, compact: Boolean) {
    Column(
        modifier = GlanceModifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "Agent2API",
            style = TextStyle(color = Theme.text, fontSize = if (compact) 13.sp else 16.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        Spacer(GlanceModifier.height(4.dp))
        Text(
            if (compact) "尚未配置" else "尚未连接本机网关",
            style = TextStyle(color = Theme.textSecondary, fontSize = 11.sp),
            maxLines = 1,
        )
        Spacer(GlanceModifier.height(if (compact) 6.dp else 10.dp))
        PillButton(
            text = "去配置",
            compact = compact,
            onClick = actionStartActivity(
                Intent(context, ConfigActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ),
        )
    }
}

@Composable
private fun NeedLoginContent(context: Context, compact: Boolean) {
    Column(
        modifier = GlanceModifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "登录已过期",
            style = TextStyle(color = Theme.text, fontSize = if (compact) 12.sp else 14.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        Spacer(GlanceModifier.height(3.dp))
        Text(
            "请重新登录面板",
            style = TextStyle(color = Theme.textSecondary, fontSize = 10.sp),
            maxLines = 1,
        )
        Spacer(GlanceModifier.height(if (compact) 6.dp else 10.dp))
        PillButton(
            text = "重新登录",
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
        CircularProgressIndicator(modifier = GlanceModifier.size(if (compact) 16.dp else 20.dp), color = Theme.primary)
        Spacer(GlanceModifier.height(6.dp))
        Text("加载中…", style = TextStyle(color = Theme.textSecondary, fontSize = 10.sp), maxLines = 1)
    }
}

@Composable
private fun Header(state: WidgetState, compact: Boolean) {
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Agent2API",
            style = TextStyle(
                color = Theme.text,
                fontSize = if (compact) 11.sp else 13.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
        if (!compact) {
            Spacer(GlanceModifier.width(6.dp))
            Box(
                modifier = GlanceModifier
                    .background(Theme.primarySoft)
                    .cornerRadius(8.dp)
                    .padding(horizontal = 6.dp, vertical = 3.dp)
                    .clickable(actionRunCallback<CycleRangeCallback>()),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    state.rangeLabel,
                    style = TextStyle(color = Theme.primary, fontSize = 10.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
            }
        }
        Spacer(GlanceModifier.defaultWeight())
        Box(
            modifier = GlanceModifier
                .size(if (compact) 24.dp else 28.dp)
                .background(Theme.primarySoft)
                .cornerRadius(14.dp)
                .clickable(actionRunCallback<RefreshCallback>()),
            contentAlignment = Alignment.Center,
        ) {
            if (state.loading) {
                CircularProgressIndicator(modifier = GlanceModifier.size(14.dp), color = Theme.primary)
            } else {
                Text(
                    "↻",
                    style = TextStyle(color = Theme.primary, fontSize = if (compact) 15.sp else 17.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun CompactBody(state: WidgetState) {
    val cost = CostFormatter.cost(state.costUsd, state.currency, state.exchangeRate)
    CompactMetric(label = "Token", value = CostFormatter.compact(state.tokens))
    Spacer(GlanceModifier.height(4.dp))
    CompactMetric(label = "预估", value = cost)
    state.error?.let {
        Spacer(GlanceModifier.height(2.dp))
        ErrorLine(it, maxChars = 18)
    }
}

@Composable
private fun CompactMetric(label: String, value: String) {
    Row(
        modifier = GlanceModifier
            .fillMaxWidth()
            .background(Theme.card)
            .cornerRadius(12.dp)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = TextStyle(color = Theme.textSecondary, fontSize = 9.sp), maxLines = 1)
        Spacer(GlanceModifier.defaultWeight())
        Text(
            value,
            style = TextStyle(color = Theme.text, fontSize = 14.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
    }
}

@Composable
private fun WideBody(state: WidgetState, context: Context) {
    val cost = CostFormatter.cost(state.costUsd, state.currency, state.exchangeRate)
    Row(GlanceModifier.fillMaxWidth()) {
        Kpi("请求", CostFormatter.compact(state.requests), GlanceModifier.defaultWeight(), compact = true)
        Spacer(GlanceModifier.width(6.dp))
        Kpi("Token", CostFormatter.compact(state.tokens), GlanceModifier.defaultWeight(), compact = true)
        Spacer(GlanceModifier.width(6.dp))
        Kpi("预估费用", cost, GlanceModifier.defaultWeight(), compact = true)
    }
    Spacer(GlanceModifier.height(6.dp))
    if (state.error != null) {
        ErrorLine(state.error, maxChars = 42)
    } else {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TrendBars(
                points = state.trend,
                modifier = GlanceModifier.defaultWeight(),
                barHeight = 16.dp,
            )
            Spacer(GlanceModifier.width(8.dp))
            Text(
                footerShort(state),
                style = TextStyle(color = Theme.textTertiary, fontSize = 9.sp),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun TallBody(state: WidgetState, context: Context) {
    val cost = CostFormatter.cost(state.costUsd, state.currency, state.exchangeRate)
    Row(GlanceModifier.fillMaxWidth()) {
        Kpi("请求", CostFormatter.compact(state.requests), GlanceModifier.defaultWeight())
        Spacer(GlanceModifier.width(6.dp))
        Kpi("Token", CostFormatter.compact(state.tokens), GlanceModifier.defaultWeight())
    }
    Spacer(GlanceModifier.height(5.dp))
    Row(GlanceModifier.fillMaxWidth()) {
        Kpi("预估费用", cost, GlanceModifier.defaultWeight())
        Spacer(GlanceModifier.width(6.dp))
        Kpi("成功率", CostFormatter.percent(state.successful, state.requests), GlanceModifier.defaultWeight())
    }
    Spacer(GlanceModifier.height(6.dp))
    TrendBars(
        points = state.trend,
        modifier = GlanceModifier.fillMaxWidth(),
        barHeight = 28.dp,
    )
    Spacer(GlanceModifier.height(5.dp))
    if (state.error != null) {
        ErrorLine(state.error, maxChars = 44)
    } else if (state.topModels.isNotEmpty()) {
        state.topModels.take(2).forEachIndexed { index, row ->
            if (index > 0) Spacer(GlanceModifier.height(2.dp))
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${index + 1}. ${CostFormatter.truncate(row.label, 20)}",
                    style = TextStyle(color = Theme.textSecondary, fontSize = 10.sp),
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight(),
                )
                Text(
                    CostFormatter.compact(row.tokens) + " tok",
                    style = TextStyle(color = Theme.textTertiary, fontSize = 9.sp),
                    maxLines = 1,
                )
            }
        }
    }
    Spacer(GlanceModifier.height(4.dp))
    Text(
        footerFull(state, context),
        style = TextStyle(color = Theme.textTertiary, fontSize = 9.sp),
        maxLines = 1,
    )
}

@Composable
private fun Kpi(label: String, value: String, modifier: GlanceModifier, compact: Boolean = false) {
    Column(
        modifier = modifier
            .background(Theme.card)
            .cornerRadius(if (compact) 12.dp else 14.dp)
            .padding(horizontal = 8.dp, vertical = if (compact) 5.dp else 6.dp)
    ) {
        Text(label, style = TextStyle(color = Theme.textSecondary, fontSize = 9.sp), maxLines = 1)
        Spacer(GlanceModifier.height(1.dp))
        Text(
            value,
            style = TextStyle(color = Theme.text, fontSize = if (compact) 14.sp else 15.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
    }
}

@Composable
private fun ErrorLine(message: String, maxChars: Int) {
    Text(
        CostFormatter.truncate(message, maxChars),
        style = TextStyle(color = Theme.danger, fontSize = 9.sp),
        maxLines = 1,
    )
}

@Composable
private fun PillButton(text: String, compact: Boolean, onClick: androidx.glance.action.Action) {
    Box(
        modifier = GlanceModifier
            .background(Theme.primary)
            .cornerRadius(16.dp)
            .padding(horizontal = if (compact) 12.dp else 16.dp, vertical = if (compact) 5.dp else 7.dp)
            .clickable(onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = TextStyle(color = Theme.onPrimary, fontSize = if (compact) 11.sp else 12.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
    }
}

private fun footerShort(state: WidgetState): String {
    val time = if (state.lastUpdated > 0) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(state.lastUpdated))
    } else "—"
    return if (state.loading) "刷新中…" else "$time 更新"
}

private fun footerFull(state: WidgetState, context: Context): String {
    val parts = mutableListOf<String>()
    state.topModel?.let { parts.add(context.getString(R.string.w_top_model, CostFormatter.truncate(it, 18))) }
    if (state.unpricedRequests > 0) {
        parts.add(context.getString(R.string.w_unpriced, state.unpricedRequests))
    }
    if (state.lastUpdated > 0) {
        val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(state.lastUpdated))
        parts.add(context.getString(R.string.w_updated, time))
    }
    if (state.loading) parts.add("刷新中…")
    return CostFormatter.truncate(parts.joinToString(" · "), 48)
}
