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
import com.linezys.ag2a.widget.RefreshCallback
import com.linezys.ag2a.widget.data.WidgetState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Widget 内容。SizeMode.Responsive 提供 2x2 / 4x2 两套布局：
 * 小尺寸（2x2）隐藏趋势、排行、副标等次要文案，仅保留 Token 与预估费用。
 * 主体点击 → 打开面板；右上角刷新按钮 → ActionCallback 即时刷新。
 */
@Composable
fun WidgetContent(state: WidgetState) {
    val context = LocalContext.current
    val large = LocalSize.current.width >= 200.dp
    val openPanel = actionStartActivity(
        Intent(Intent.ACTION_VIEW, Uri.parse(state.baseUrl + "/"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(Theme.page)
            .cornerRadius(26.dp)
            .padding(14.dp)
            .clickable(openPanel)
    ) {
        Column(modifier = GlanceModifier.fillMaxSize()) {
            Header(state)
            Spacer(GlanceModifier.height(10.dp))
            if (state.needLogin) {
                NeedLogin(context)
            } else {
                Body(state, large)
            }
        }
    }
}

@Composable
private fun Header(state: WidgetState) {
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Agent2API", style = TextStyle(color = Theme.text, fontSize = 13.sp, fontWeight = FontWeight.Bold))
        Text(" · ${state.rangeLabel}", style = TextStyle(color = Theme.textTertiary, fontSize = 11.sp))
        Spacer(GlanceModifier.defaultWeight())
        Box(
            modifier = GlanceModifier
                .size(28.dp)
                .background(Theme.primarySoft)
                .cornerRadius(14.dp)
                .clickable(actionRunCallback<RefreshCallback>()),
            contentAlignment = Alignment.Center,
        ) {
            Text("⟳", style = TextStyle(color = Theme.primary, fontSize = 16.sp, fontWeight = FontWeight.Bold))
        }
    }
}

@Composable
private fun NeedLogin(context: Context) {
    Column(
        modifier = GlanceModifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("未登录 · 点击配置", style = TextStyle(color = Theme.textSecondary, fontSize = 12.sp))
        Spacer(GlanceModifier.height(8.dp))
        Box(
            modifier = GlanceModifier
                .background(Theme.primary)
                .cornerRadius(16.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .clickable(
                    actionStartActivity(
                        Intent(context, ConfigActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text("配置", style = TextStyle(color = Theme.onPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold))
        }
    }
}

@Composable
private fun Body(state: WidgetState, large: Boolean) {
    val costStr = CostFormatter.cost(state.costUsd, state.currency, state.exchangeRate)
    if (large) {
        Row(GlanceModifier.fillMaxWidth()) {
            Kpi("请求", CostFormatter.compact(state.requests), GlanceModifier.defaultWeight())
            Spacer(GlanceModifier.width(8.dp))
            Kpi("Token", CostFormatter.compact(state.tokens), GlanceModifier.defaultWeight())
        }
        Spacer(GlanceModifier.height(8.dp))
        Row(GlanceModifier.fillMaxWidth()) {
            Kpi("预估费用", costStr, GlanceModifier.defaultWeight())
            Spacer(GlanceModifier.width(8.dp))
            Kpi("成功率", CostFormatter.percent(state.successful, state.requests), GlanceModifier.defaultWeight())
        }
        Spacer(GlanceModifier.height(10.dp))
        TrendBars(state.trend, GlanceModifier.fillMaxWidth(), 34.dp, Theme.primary)
        Spacer(GlanceModifier.height(8.dp))
        Footer(state)
    } else {
        Kpi("Token", CostFormatter.compact(state.tokens), GlanceModifier.fillMaxWidth())
        Spacer(GlanceModifier.height(8.dp))
        Kpi("预估费用", costStr, GlanceModifier.fillMaxWidth())
        Spacer(GlanceModifier.height(6.dp))
        if (state.unpricedRequests > 0) {
            Text(
                "另有 ${state.unpricedRequests} 次未匹配定价",
                style = TextStyle(color = Theme.warning, fontSize = 10.sp),
                maxLines = 1,
            )
        }
        if (state.error != null) {
            Text(state.error, style = TextStyle(color = Theme.danger, fontSize = 10.sp), maxLines = 1)
        }
    }
    if (state.loading) {
        Spacer(GlanceModifier.height(6.dp))
        CircularProgressIndicator(modifier = GlanceModifier.size(16.dp), color = Theme.primary)
    }
}

@Composable
private fun Footer(state: WidgetState) {
    val parts = mutableListOf<String>()
    state.topModel?.let { parts.add("主力 $it") }
    if (state.unpricedRequests > 0) parts.add("另有 ${state.unpricedRequests} 次未匹配定价")
    if (state.lastUpdated > 0) {
        parts.add(SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(state.lastUpdated)) + " 更新")
    }
    val line = parts.joinToString(" · ")
    if (line.isNotBlank()) {
        Text(line, style = TextStyle(color = Theme.textTertiary, fontSize = 10.sp), maxLines = 1)
    }
    if (state.error != null) {
        Text(state.error, style = TextStyle(color = Theme.danger, fontSize = 10.sp), maxLines = 1)
    }
}

@Composable
private fun Kpi(label: String, value: String, modifier: GlanceModifier) {
    Column(
        modifier = modifier
            .background(Theme.card)
            .cornerRadius(16.dp)
            .padding(10.dp)
    ) {
        Text(label, style = TextStyle(color = Theme.textSecondary, fontSize = 11.sp))
        Spacer(GlanceModifier.height(2.dp))
        Text(value, style = TextStyle(color = Theme.text, fontSize = 18.sp, fontWeight = FontWeight.Bold), maxLines = 1)
    }
}