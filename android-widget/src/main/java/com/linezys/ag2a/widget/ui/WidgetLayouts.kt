package com.linezys.ag2a.widget.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.CircularProgressIndicator
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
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
import com.linezys.ag2a.widget.R
import com.linezys.ag2a.widget.CycleRangeCallback
import com.linezys.ag2a.widget.RefreshCallback
import com.linezys.ag2a.widget.SetRangeCallback
import com.linezys.ag2a.widget.WidgetStyle
import com.linezys.ag2a.widget.data.MonthDay
import com.linezys.ag2a.widget.data.TrendPoint
import com.linezys.ag2a.widget.data.WidgetAppearance
import com.linezys.ag2a.widget.data.WidgetLook
import com.linezys.ag2a.widget.data.WidgetState
import java.text.SimpleDateFormat
import java.time.YearMonth
import java.util.Date
import java.util.Locale
import kotlin.math.floor
import kotlin.math.min

/**
 * iOS 风格三套小组件（适配 6x6 桌面与任意拉伸比例）：
 * - MINI 2x2：小尺寸里只保留一个主指标（Token）+ 预估费用 + 区间切换；
 * - WIDE 4x2：主指标 + 模型分布；拉高后自动补月度日历热力图与 5 段直达区间控件；
 * - FULL 4x4：主指标 + 分段区间 + 环图/模型分布；更高时追加统计条与月度日历热力图。
 *
 * 设计原则（参考 Apple HIG Widgets 与 iOS Stocks/Health 小组件）：
 * - 统一圆角连续表面：石墨玻璃（默认）/ 液态玻璃两套全局外观，拒绝多层嵌套方块卡片；
 * - 大号主数字、克制使用强调色（费用/交互），分隔用留白和细线；
 * - 所有区域都按 LocalSize 精确计算高度，让实际拉伸比例决定信息密度，不留大片空白。
 */
@Composable
fun WidgetContent(
    state: WidgetState,
    style: WidgetStyle,
    slices: List<UsageSlice>,
    donut: Bitmap?,
    appearance: WidgetAppearance,
) {
    val context = LocalContext.current
    val raw = LocalSize.current
    val (fallbackW, fallbackH) = fallbackSize(style)
    val w = if (raw.width.value >= 40f) raw.width.value else fallbackW
    val h = if (raw.height.value >= 40f) raw.height.value else fallbackH

    // 极端窄/矮时切换到更合适的布局，避免内容被压扁：
    // MINI 被横拉或压得很矮时改用 WIDE 横条；FULL 缩小时改用 WIDE；正常比例保持原样式。
    val layout = when {
        style == WidgetStyle.MINI ->
            if (w > h * 1.35f || h < 118f) WidgetStyle.WIDE else WidgetStyle.MINI
        style == WidgetStyle.FULL && (w < 250f || h < 230f) -> WidgetStyle.WIDE
        else -> style
    }
    val pad = when (layout) {
        WidgetStyle.MINI -> when {
            min(w, h) < 130f -> 10f
            min(w, h) < 150f -> 11f
            else -> 12f
        }
        WidgetStyle.WIDE -> if (h < 160f || w < 260f) 11f else 14f
        WidgetStyle.FULL -> if (w < 300f || h < 280f) 12f else 15f
    }
    val radius = (min(w, h) * 0.18f).coerceIn(20f, 30f)
    val liquid = appearance.look == WidgetLook.LIQUID
    // Glance 1.1 只有 API 31+ 才 setViewClipToOutline；以下版本 cornerRadius 是空操作。
    val outlineClip = android.os.Build.VERSION.SDK_INT >= 31
    // 液态玻璃：先取壁纸做真模糊底图（拿不到就回退到取色 + 高覆盖底色），
    // 再用壁纸主色把玻璃染成壁纸的色调。边缘/高光仍走原生 drawable，保证锐利。
    val wallpaperSeed = if (liquid) WallpaperGlass.seedColor(context) else null
    val blurredBackdrop = if (liquid) WallpaperGlass.render(context, w, h, 24f) else null
    val palette = WidgetPalettes.of(
        context,
        appearance,
        blurred = blurredBackdrop != null,
        seed = wallpaperSeed,
    )
    val backdrop = if (liquid) null else WidgetBackdropRenderer.render(context, w, h, radius, palette)
    val compactPlaceholder = layout == WidgetStyle.MINI || min(w, h) < 150f
    val rootModifier = if (liquid) {
        GlanceModifier
            .fillMaxSize()
            .cornerRadius(24.dp)
    } else {
        GlanceModifier.fillMaxSize()
    }

    CompositionLocalProvider(LocalWidgetPalette provides palette) {
        Box(modifier = rootModifier) {
        if (liquid) {
            // 层序：壁纸模糊底 → 玻璃染色 → 雾面颗粒。
            // 光学边缘（外暗线 / 内亮线 / 镜面带）已整套去掉：在壁纸上它更像一圈贴纸描边，
            // 而不是玻璃本身的厚度，用户明确不要。现在只留透明磨砂本体。
            if (blurredBackdrop != null) {
                Image(
                    provider = ImageProvider(blurredBackdrop),
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = GlanceModifier.fillMaxSize(),
                )
            }
            // ⛔ API 31 以下 Glance 不做 outline 裁切：纯色背景会是直角矩形，
            //    layer-list 里的颗粒 bitmap 也是直角铺满。以前靠光学边缘的圆角描边盖住，
            //    边缘删掉后四角就露了。老设备改用圆角位图染色 + 无颗粒雾面。
            if (outlineClip) {
                Box(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .background(ColorProvider(ComposeColor(palette.glassTint)))
                ) {}
            } else {
                Image(
                    provider = ImageProvider(
                        GlassTintRenderer.render(context, w, h, 24f, palette.glassTint)
                    ),
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = GlanceModifier.fillMaxSize(),
                )
            }
            Box(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .background(
                        ImageProvider(
                            if (outlineClip) R.drawable.liquid_glass_gloss
                            else R.drawable.liquid_glass_frost
                        )
                    )
            ) {}
        } else if (backdrop != null) {
            Image(
                provider = ImageProvider(backdrop),
                contentDescription = null,
                modifier = GlanceModifier.fillMaxSize(),
            )
        }

        when {
            !state.configured -> {
                Box(
                    modifier = GlanceModifier.fillMaxSize().padding(pad.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    SetupPrompt(context, compactPlaceholder)
                }
            }
            state.needLogin -> {
                Box(
                    modifier = GlanceModifier.fillMaxSize().padding(pad.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    NeedLoginContent(context, compactPlaceholder)
                }
            }
            state.loading && state.lastUpdated == 0L && state.error == null -> {
                Box(
                    modifier = GlanceModifier.fillMaxSize().padding(pad.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    LoadingContent(compactPlaceholder)
                }
            }
            else -> {
                val openPanel = actionStartActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(state.baseUrl.trimEnd('/') + "/"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                Box(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .clickable(openPanel)
                        .padding(pad.dp)
                ) {
                    val contentW = (w - 2f * pad).coerceAtLeast(80f)
                    val contentH = (h - 2f * pad).coerceAtLeast(50f)
                    when (layout) {
                        WidgetStyle.MINI ->
                            // 2×2 与 3×2 行高相同，用内容宽度区分：仅 3×2 加高版显示摘要/热力矩阵/区间控件
                            if (contentH >= 148f && contentW >= 126f) MiniTallBody(state, contentW, contentH)
                            else MiniBody(state, contentW, contentH)
                        WidgetStyle.WIDE -> WideBody(state, contentW, contentH, slices)
                        WidgetStyle.FULL -> FullBody(state, contentW, contentH, slices, donut)
                    }
                }
            }
        }
        }
    }
}

private fun fallbackSize(style: WidgetStyle): Pair<Float, Float> = when (style) {
    WidgetStyle.MINI -> 140f to 140f
    WidgetStyle.WIDE -> 300f to 150f
    WidgetStyle.FULL -> 320f to 320f
}

// ---------------------------------------------------------------------------
// 公共小部件
// ---------------------------------------------------------------------------

@Composable
private fun BrandMark(fontSp: Int) {
    val palette = LocalWidgetPalette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = GlanceModifier
                .size(6.dp)
                .background(palette.accent)
                .cornerRadius(3.dp)
        ) {}
        Spacer(GlanceModifier.width(5.dp))
        Text(
            "Agent2API",
            style = TextStyle(
                color = palette.textSecondary,
                fontSize = fontSp.sp,
                fontWeight = FontWeight.Medium,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun RefreshButton(state: WidgetState, sizeDp: Int, fontSp: Int) {
    val palette = LocalWidgetPalette.current
    // 加载时按钮底色切到 accent 柔和底，配合原生 CircularProgressIndicator 转圈
    val background = if (state.loading) palette.primarySoft else palette.glassStrong
    Box(
        modifier = GlanceModifier
            .size(sizeDp.dp)
            .background(background)
            .cornerRadius((sizeDp / 2f).dp)
            .clickable(actionRunCallback<RefreshCallback>()),
        contentAlignment = Alignment.Center,
    ) {
        if (state.loading) {
            CircularProgressIndicator(
                modifier = GlanceModifier.size((sizeDp * 0.52f).dp),
                color = palette.accent,
            )
        } else {
            Text(
                "↻",
                style = TextStyle(
                    color = palette.accent,
                    fontSize = fontSp.sp,
                    fontWeight = FontWeight.Bold,
                ),
                maxLines = 1,
            )
        }
    }
}

/** 顶栏/底栏状态：加载中显示强调色「同步中…」，空闲时显示最近更新时间。 */
@Composable
private fun UpdateStatus(state: WidgetState, fontSp: Int = 10) {
    val palette = LocalWidgetPalette.current
    val loading = state.loading
    Text(
        updateTime(state),
        style = TextStyle(
            color = if (loading) palette.accent else palette.textTertiary,
            fontSize = fontSp.sp,
            fontWeight = if (loading) FontWeight.Medium else FontWeight.Normal,
        ),
        maxLines = 1,
    )
}

/** 小尺寸区间标签：点击在 6 个区间之间循环切换（MINI 与紧凑 WIDE 复用）。 */
@Composable
private fun RangeChip(state: WidgetState) {
    val palette = LocalWidgetPalette.current
    Box(
        modifier = GlanceModifier
            .background(palette.glass)
            .cornerRadius(9.dp)
            .padding(horizontal = 7.dp, vertical = 2.dp)
            .clickable(actionRunCallback<CycleRangeCallback>()),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "${shortRangeLabel(state.rangeKey)} ⇄",
            style = TextStyle(
                color = palette.accent,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
            ),
            maxLines = 1,
        )
    }
}

private val SEGMENTS = listOf(
    "today" to "今天",
    "yesterday" to "昨天",
    "7" to "7天",
    "month" to "本月",
    "all" to "全部",
)

/** iOS 分段控件：5 个统计区间单次点击直达，当前区间高亮为白色胶囊。 */
@Composable
private fun RangeSegments(
    state: WidgetState,
    heightDp: Dp,
    fontSp: Int,
    modifier: GlanceModifier = GlanceModifier.fillMaxWidth(),
) {
    val palette = LocalWidgetPalette.current
    val innerH = (heightDp.value - 4f).coerceAtLeast(16f)
    Box(
        modifier = modifier
            .height(heightDp)
            .background(palette.inset)
            .cornerRadius((heightDp.value / 2f).dp)
            .padding(2.dp)
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth().height(innerH.dp),
        ) {
            SEGMENTS.forEach { (key, label) ->
                val selected = state.rangeKey == key
                var seg = GlanceModifier
                    .defaultWeight()
                    .height(innerH.dp)
                    .cornerRadius((innerH / 2f).dp)
                if (selected) {
                    val activeBg = palette.segmentActiveDrawable
                    seg = if (activeBg != null) {
                        seg.background(ImageProvider(activeBg))
                    } else {
                        seg.background(palette.segmentActive)
                    }
                }
                seg = seg.clickable(
                    onClick = actionRunCallback<SetRangeCallback>(
                        actionParametersOf(SetRangeCallback.KEY_RANGE to key)
                    ),
                    // 不用系统默认整块 ripple：One UI 上快速切换时旧波纹会残留成“双高亮”，
                    // 改为依赖乐观 selected 胶囊高亮即时反馈。
                    rippleOverride = R.drawable.widget_no_ripple,
                )
                Box(modifier = seg, contentAlignment = Alignment.Center) {
                    Text(
                        label,
                        style = TextStyle(
                            color = if (selected) palette.segmentActiveText else palette.textSecondary,
                            fontSize = fontSp.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        ),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun GlassCard(
    modifier: GlanceModifier,
    cornerDp: Int,
    padH: Dp,
    padV: Dp,
    content: @Composable () -> Unit,
) {
    val palette = LocalWidgetPalette.current
    Box(
        modifier = modifier
            .background(palette.glass)
            .cornerRadius(cornerDp.dp)
            .padding(horizontal = padH, vertical = padV)
    ) {
        content()
    }
}

/** 热力图图例：少 ▢▢▢▢▢ 多（5 档顺序色阶）。 */
@Composable
private fun HeatLegend(compact: Boolean, modifier: GlanceModifier = GlanceModifier) {
    val palette = LocalWidgetPalette.current
    val box = if (compact) 5 else 6
    val gap = if (compact) 1.5f else 2.5f
    val fontSp = if (compact) 8 else 9
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            "少",
            style = TextStyle(color = palette.textTertiary, fontSize = fontSp.sp),
            maxLines = 1,
        )
        Spacer(GlanceModifier.width(if (compact) 2.dp else 3.dp))
        for (i in 1..5) {
            Box(
                modifier = GlanceModifier
                    .size(box.dp)
                    .background(ColorProvider(ComposeColor(palette.heatArgb[i])))
                    .cornerRadius((box / 3f).dp)
            ) {}
            if (i < 5) Spacer(GlanceModifier.width(gap.dp))
        }
        Spacer(GlanceModifier.width(if (compact) 2.dp else 3.dp))
        Text(
            "多",
            style = TextStyle(color = palette.textTertiary, fontSize = fontSp.sp),
            maxLines = 1,
        )
    }
}

/** 热力图标题行：「12 月热力」+ 少→多 图例。 */
@Composable
private fun HeatTitleRow(compact: Boolean, modifier: GlanceModifier = GlanceModifier.fillMaxWidth()) {
    val palette = LocalWidgetPalette.current
    val month = CalendarHeatmapRenderer.currentMonth().month
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "$month 月热力",
            style = TextStyle(
                color = palette.textSecondary,
                fontSize = if (compact) 9.sp else 10.sp,
                fontWeight = FontWeight.Medium,
            ),
            maxLines = 1,
            modifier = GlanceModifier.defaultWeight(),
        )
        HeatLegend(compact)
    }
}

/** 月度日历热力图（当前自然月，周一至周日为列、周为行），Bitmap 由 Canvas 绘制。 */
@Composable
private fun MonthHeatmapView(
    monthDays: List<MonthDay>,
    widthDp: Float,
    heightDp: Float,
    showLabels: Boolean,
) {
    val context = LocalContext.current
    val palette = LocalWidgetPalette.current
    val bitmap = CalendarHeatmapRenderer.render(
        context = context,
        monthDays = monthDays,
        wDp = widthDp,
        hDp = heightDp,
        palette = palette,
        showLabels = showLabels,
    )
    Image(
        provider = ImageProvider(bitmap),
        contentDescription = "本月 Token 热力图",
        modifier = GlanceModifier.width(widthDp.dp).height(heightDp.dp),
    )
}

/** 近 14 天 Token 趋势折线（WIDE / FULL 使用），颜色随当前外观调色板。 */
@Composable
private fun SparklineView(points: List<TrendPoint>, widthDp: Float, heightDp: Float) {
    val context = LocalContext.current
    val palette = LocalWidgetPalette.current
    val bitmap = SparklineRenderer.render(context, points, widthDp, heightDp, palette)
    Image(
        provider = ImageProvider(bitmap),
        contentDescription = "Token 趋势",
        modifier = GlanceModifier.width(widthDp.dp).height(heightDp.dp),
    )
}

// ---------------------------------------------------------------------------
// 未配置 / 需登录 / 加载中
// ---------------------------------------------------------------------------

@Composable
private fun SetupPrompt(context: Context, compact: Boolean) {
    val palette = LocalWidgetPalette.current
    val markSize = if (compact) 24 else 34
    val titleSp = if (compact) 13 else 18
    val subSp = if (compact) 10 else 12
    val btnSp = if (compact) 11 else 13
    Column(
        modifier = GlanceModifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = GlanceModifier
                .size(markSize.dp)
                .background(palette.accent)
                .cornerRadius((markSize * 0.3f).dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "A2",
                style = TextStyle(
                    color = palette.onPrimary,
                    fontSize = if (compact) 9.sp else 12.sp,
                    fontWeight = FontWeight.Bold,
                ),
                maxLines = 1,
            )
        }
        Spacer(GlanceModifier.height(if (compact) 5.dp else 8.dp))
        Text(
            "Agent2API",
            style = TextStyle(color = palette.text, fontSize = titleSp.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        Spacer(GlanceModifier.height(2.dp))
        Text(
            if (compact) "连接网关查看用量" else "连接本机网关，查看实时用量",
            style = TextStyle(color = palette.textSecondary, fontSize = subSp.sp),
            maxLines = 1,
        )
        Spacer(GlanceModifier.height(if (compact) 6.dp else 10.dp))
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
    val palette = LocalWidgetPalette.current
    val titleSp = if (compact) 13 else 18
    val subSp = if (compact) 10 else 12
    val btnSp = if (compact) 11 else 13
    Column(
        modifier = GlanceModifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "登录已过期",
            style = TextStyle(color = palette.text, fontSize = titleSp.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        Spacer(GlanceModifier.height(2.dp))
        Text(
            "请重新登录面板",
            style = TextStyle(color = palette.textSecondary, fontSize = subSp.sp),
            maxLines = 1,
        )
        Spacer(GlanceModifier.height(if (compact) 6.dp else 10.dp))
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
    val palette = LocalWidgetPalette.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(
            modifier = GlanceModifier.size(if (compact) 20.dp else 28.dp),
            color = palette.accent,
        )
        Spacer(GlanceModifier.height(if (compact) 4.dp else 6.dp))
        Text(
            "加载中…",
            style = TextStyle(
                color = palette.textSecondary,
                fontSize = if (compact) 10.sp else 12.sp,
            ),
            maxLines = 1,
        )
    }
}

// ---------------------------------------------------------------------------
// MINI 2x2：单一主指标 + 区间/请求
// ---------------------------------------------------------------------------

@Composable
private fun MiniBody(state: WidgetState, contentW: Float, contentH: Float) {
    val palette = LocalWidgetPalette.current
    val tightW = contentW < 120f
    val labelSp = if (tightW) 10 else 11
    val refreshSize = if (tightW) 20 else 22
    val tokenText = CostFormatter.compact(state.tokens)
    val heroBase = when {
        contentW >= 170f -> 40
        contentW >= 140f -> 34
        contentW >= 120f -> 30
        else -> 27
    }
    val heroSp = fitHeroSize(heroBase, tokenText)
    val costSp = when {
        contentW >= 150f -> 16
        contentW >= 120f -> 14
        else -> 13
    }
    // v0.7：2x2 MINI 空间过小，不显示月度热力图，只保留主指标 + 区间胶囊
    Column(modifier = GlanceModifier.fillMaxSize()) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BrandMark(if (tightW) 10 else 11)
            Spacer(GlanceModifier.defaultWeight())
            RefreshButton(state, refreshSize, if (tightW) 12 else 13)
        }
        Spacer(GlanceModifier.height(2.dp))
        Text(
            "Token 用量",
            style = TextStyle(
                color = palette.textSecondary,
                fontSize = labelSp.sp,
                fontWeight = FontWeight.Medium,
            ),
            maxLines = 1,
        )
        Spacer(GlanceModifier.height(1.dp))
        Text(
            tokenText,
            style = TextStyle(color = palette.text, fontSize = heroSp.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        Spacer(GlanceModifier.height(1.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "预估 ",
                style = TextStyle(color = palette.textSecondary, fontSize = labelSp.sp),
                maxLines = 1,
            )
            Text(
                CostFormatter.cost(state.costUsd, state.currency, state.exchangeRate),
                style = TextStyle(color = palette.accent, fontSize = costSp.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
            )
        }
        Spacer(GlanceModifier.defaultWeight())
        if (state.error != null) {
            ErrorLine(state.error, maxChars = maxCharsFor(contentW, 10), fontSp = 10)
        } else {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RangeChip(state)
                Spacer(GlanceModifier.defaultWeight())
                Text(
                    "${CostFormatter.compact(state.requests)} 次",
                    style = TextStyle(color = palette.textTertiary, fontSize = 10.sp),
                    maxLines = 1,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// MINI 3x2 加高版：品牌/刷新 + Token/费用 + 统计摘要 + 热力矩阵 + 5 段区间控件
// ---------------------------------------------------------------------------

@Composable
private fun MiniTallBody(state: WidgetState, contentW: Float, contentH: Float) {
    val palette = LocalWidgetPalette.current
    val tokenText = CostFormatter.compact(state.tokens)
    val labelSp = if (contentW >= 150f) 10 else 9
    val heroSp = fitHeroSize(
        when {
            contentW >= 170f -> 31
            contentW >= 145f -> 28
            else -> 25
        },
        tokenText,
    )
    val costSp = when {
        contentW >= 160f -> 15
        contentW >= 135f -> 14
        else -> 13
    }
    val topH = 22f
    val gap = 2f
    val heroH = 46f
    val statsH = 28f
    val segH = 24f
    val heatLabelH = 11f
    val heatLabelGap = 1.5f
    // 固定区域之外的剩余高度全给紧凑热力矩阵；高度紧时自动压缩，绝不挤掉底部 5 段区间控件。
    val heatAvail = contentH - (topH + gap + heroH + gap + statsH + gap +
        heatLabelH + heatLabelGap + segH)
    // 跨月后旧缓存里还是上月日期：当月没有任何一天数据时先隐藏，等下次刷新再显示
    val currentMonth = YearMonth.now().toString()
    val hasCurrentMonthData = state.monthDays.any { it.date.startsWith(currentMonth) }
    val showHeat = hasCurrentMonthData && heatAvail >= 14f
    val heatH = if (showHeat) heatAvail.coerceAtMost(72f) else 0f

    Column(modifier = GlanceModifier.fillMaxSize()) {
        Row(
            modifier = GlanceModifier.fillMaxWidth().height(topH.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BrandMark(11)
            Spacer(GlanceModifier.defaultWeight())
            RefreshButton(state, 22, 13)
        }
        Spacer(GlanceModifier.height(gap.dp))

        Row(
            modifier = GlanceModifier.fillMaxWidth().height(heroH.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    "Token 用量",
                    style = TextStyle(
                        color = palette.textSecondary,
                        fontSize = labelSp.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 1,
                )
                Spacer(GlanceModifier.height(1.dp))
                Text(
                    tokenText,
                    style = TextStyle(
                        color = palette.text,
                        fontSize = heroSp.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
            }
            Spacer(GlanceModifier.width(6.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    "预估",
                    style = TextStyle(color = palette.textTertiary, fontSize = 9.sp),
                    maxLines = 1,
                )
                Text(
                    CostFormatter.cost(state.costUsd, state.currency, state.exchangeRate),
                    style = TextStyle(
                        color = palette.accent,
                        fontSize = costSp.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
            }
        }
        Spacer(GlanceModifier.height(gap.dp))

        if (state.error != null) {
            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .height(statsH.dp)
                    .background(palette.glass)
                    .cornerRadius(12.dp)
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                ErrorLine(state.error, maxChars = maxCharsFor(contentW - 16f, 9), fontSp = 9)
            }
        } else {
            MiniStatsStrip(state, contentW, statsH)
        }
        Spacer(GlanceModifier.height(gap.dp))

        if (showHeat) {
            HeatTitleRow(
                compact = true,
                modifier = GlanceModifier.fillMaxWidth().height(heatLabelH.dp),
            )
            Spacer(GlanceModifier.height(heatLabelGap.dp))
            MonthHeatmapView(
                monthDays = state.monthDays,
                widthDp = contentW,
                heightDp = heatH,
                showLabels = false,
            )
        }
        Spacer(GlanceModifier.defaultWeight())
        RangeSegments(
            state = state,
            heightDp = segH.dp,
            fontSp = if (contentW >= 150f) 10 else 9,
        )
    }
}

@Composable
private fun MiniStatsStrip(state: WidgetState, widthDp: Float, heightDp: Float) {
    val valueSp = if (widthDp >= 165f) 12 else 11
    val labelSp = if (widthDp >= 165f) 9 else 8
    val active = if (state.activeDays > 0) state.activeDays.toString() else "—"
    val streak = if (state.streak > 0) state.streak.toString() else "—"
    val activeStreak = if (active == "—" && streak == "—") "—" else "$active/$streak"
    GlassCard(
        modifier = GlanceModifier.width(widthDp.dp).height(heightDp.dp),
        cornerDp = 12,
        padH = 4.dp,
        padV = 2.dp,
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth().height((heightDp - 4f).dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MiniStatCell(
                "请求",
                CostFormatter.compact(state.requests),
                valueSp,
                labelSp,
                GlanceModifier.defaultWeight(),
            )
            StatDivider(heightDp - 12f)
            MiniStatCell(
                "成功率",
                CostFormatter.percent(state.successful, state.requests),
                valueSp,
                labelSp,
                GlanceModifier.defaultWeight(),
            )
            StatDivider(heightDp - 12f)
            MiniStatCell(
                "活跃/连续",
                activeStreak,
                valueSp,
                labelSp,
                GlanceModifier.defaultWeight(),
            )
        }
    }
}

@Composable
private fun MiniStatCell(
    label: String,
    value: String,
    valueSp: Int,
    labelSp: Int,
    modifier: GlanceModifier,
) {
    val palette = LocalWidgetPalette.current
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            style = TextStyle(color = palette.text, fontSize = valueSp.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        Text(
            label,
            style = TextStyle(color = palette.textSecondary, fontSize = labelSp.sp),
            maxLines = 1,
        )
    }
}

// ---------------------------------------------------------------------------
// WIDE 4x2（可拉宽/拉高）
// ---------------------------------------------------------------------------

@Composable
private fun WideBody(state: WidgetState, contentW: Float, contentH: Float, slices: List<UsageSlice>) {
    when {
        contentH < 92f -> WideTinyBody(state, contentW)
        contentH < 122f -> WideCompactBody(state, contentW, contentH, slices)
        else -> WideRegularBody(state, contentW, contentH, slices)
    }
}

/** 极矮横条（如被压到 1 行高）：单行大数字 + 预估费用 + 区间/刷新，绝不溢出。 */
@Composable
private fun WideTinyBody(state: WidgetState, contentW: Float) {
    val palette = LocalWidgetPalette.current
    val tokenText = CostFormatter.compact(state.tokens)
    val heroSp = fitHeroSize(if (contentW >= 260f) 28 else 24, tokenText)
    Row(
        modifier = GlanceModifier.fillMaxSize(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(
                "Token 用量",
                style = TextStyle(
                    color = palette.textSecondary,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = 1,
            )
            Text(
                tokenText,
                style = TextStyle(color = palette.text, fontSize = heroSp.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "预估 ",
                    style = TextStyle(color = palette.textTertiary, fontSize = 9.sp),
                    maxLines = 1,
                )
                Text(
                    CostFormatter.cost(state.costUsd, state.currency, state.exchangeRate),
                    style = TextStyle(color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
            }
        }
        Spacer(GlanceModifier.width(6.dp))
        RangeChip(state)
        Spacer(GlanceModifier.width(4.dp))
        RefreshButton(state, 20, 12)
    }
}

/** 真正的 4x2 矮横条：主指标 + 模型分布，右侧/底部不堆无用元素。 */
@Composable
private fun WideCompactBody(
    state: WidgetState,
    contentW: Float,
    contentH: Float,
    slices: List<UsageSlice>,
) {
    val palette = LocalWidgetPalette.current
    val topbarH = 22f
    val showFooter = contentH >= 116f
    val gap = 4f
    val footerBlock = if (showFooter) 3f + 13f else 0f
    val bodyH = (contentH - topbarH - gap - footerBlock).coerceAtLeast(36f)
    val gapX = 9f
    val leftW = ((contentW - gapX) * 0.40f).coerceAtLeast(62f)
    val rightW = (contentW - gapX - leftW).coerceAtLeast(52f)
    val tokenText = CostFormatter.compact(state.tokens)
    val heroBase = when {
        contentW >= 280f -> 27
        contentW >= 240f -> 25
        else -> 23
    }
    val heroSp = fitHeroSize(heroBase, tokenText)
    val costSp = if (contentW >= 280f) 14 else 13

    Column(modifier = GlanceModifier.fillMaxSize()) {
        Row(
            modifier = GlanceModifier.fillMaxWidth().height(topbarH.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BrandMark(11)
            Spacer(GlanceModifier.defaultWeight())
            RangeChip(state)
            Spacer(GlanceModifier.width(4.dp))
            RefreshButton(state, 22, 13)
        }
        Spacer(GlanceModifier.height(gap.dp))
        Row(modifier = GlanceModifier.fillMaxWidth().height(bodyH.dp)) {
            Column(
                modifier = GlanceModifier.width(leftW.dp).height(bodyH.dp)
            ) {
                Text(
                    "Token 用量",
                    style = TextStyle(
                        color = palette.textSecondary,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 1,
                )
                Spacer(GlanceModifier.height(1.dp))
                Text(
                    tokenText,
                    style = TextStyle(color = palette.text, fontSize = heroSp.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
                Spacer(GlanceModifier.height(1.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "预估 ",
                        style = TextStyle(color = palette.textTertiary, fontSize = 9.sp),
                        maxLines = 1,
                    )
                    Text(
                        CostFormatter.cost(state.costUsd, state.currency, state.exchangeRate),
                        style = TextStyle(color = palette.accent, fontSize = costSp.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                    )
                }
            }
            Spacer(GlanceModifier.width(gapX.dp))
            Column(modifier = GlanceModifier.width(rightW.dp).height(bodyH.dp)) {
                if (state.error != null) {
                    ErrorLine(state.error, maxChars = maxCharsFor(rightW, 10), fontSp = 10)
                } else {
                    Text(
                        "模型分布",
                        style = TextStyle(
                            color = palette.textSecondary,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        maxLines = 1,
                    )
                }
                Spacer(GlanceModifier.height(2.dp))
                UsageList(
                    slices = slices,
                    listWidth = rightW,
                    maxRows = if (bodyH >= 64f) 2 else 1,
                    fontSp = 10,
                    trackHeight = 3.dp,
                    rowGap = 3.dp,
                    emptyText = "暂无用量",
                )
            }
        }
        if (showFooter) {
            Spacer(GlanceModifier.height(3.dp))
            Row(
                modifier = GlanceModifier.fillMaxWidth().height(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                UpdateStatus(state, 10)
                Spacer(GlanceModifier.defaultWeight())
                Text(
                    "打开面板 ›",
                    style = TextStyle(
                        color = palette.textSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}

/** 4x3 / 4x4 / 6x3 等较高横向比例：主指标 + 玻璃面板模型分布 + 直达区间分段 + 近 14 天折线趋势。 */
@Composable
private fun WideRegularBody(
    state: WidgetState,
    contentW: Float,
    contentH: Float,
    slices: List<UsageSlice>,
) {
    val palette = LocalWidgetPalette.current
    val tall = contentH >= 200f
    val topbarH = if (tall) 26f else 24f
    val segH = if (tall) 28f else 24f
    val gap = if (tall) 5f else 4f
    val showSpark = state.trend.size > 1 && contentH >= 232f
    val sparkH = when {
        contentH >= 290f -> 44f
        contentH >= 260f -> 38f
        else -> 32f
    }
    val sparkBlockH = if (showSpark) 14f + 2f + sparkH else 0f
    val gapCount = if (showSpark) 3 else 2
    val bodyH = (contentH - topbarH - segH - sparkBlockH - gap * gapCount).coerceAtLeast(44f)

    val gapX = if (contentW >= 300f) 12f else 9f
    val leftW = ((contentW - gapX) * 0.37f).coerceAtLeast(72f)
    val rightW = (contentW - gapX - leftW).coerceAtLeast(70f)
    val tokenText = CostFormatter.compact(state.tokens)
    val heroBase = when {
        contentW >= 310f -> 36
        contentW >= 270f -> 32
        contentW >= 230f -> 29
        else -> 26
    }
    val heroSp = fitHeroSize(heroBase, tokenText)
    val costSp = when {
        contentW >= 310f -> 19
        contentW >= 270f -> 17
        contentW >= 240f -> 15
        else -> 14
    }
    val labelSp = if (bodyH >= 90f) 11 else 10
    val errorAvail = (contentW - 112f).coerceAtLeast(46f)

    Column(modifier = GlanceModifier.fillMaxSize()) {
        Row(
            modifier = GlanceModifier.fillMaxWidth().height(topbarH.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BrandMark(if (tall) 12 else 11)
            Spacer(GlanceModifier.defaultWeight())
            if (state.error != null) {
                ErrorLine(state.error, maxChars = maxCharsFor(errorAvail, 10), fontSp = 10)
            } else {
                UpdateStatus(state, 10)
            }
            Spacer(GlanceModifier.width(6.dp))
            RefreshButton(state, if (tall) 26 else 24, if (tall) 15 else 14)
        }
        Spacer(GlanceModifier.height(gap.dp))

        Row(modifier = GlanceModifier.fillMaxWidth().height(bodyH.dp)) {
            Column(
                modifier = GlanceModifier.width(leftW.dp).height(bodyH.dp)
            ) {
                Text(
                    "Token 用量",
                    style = TextStyle(
                        color = palette.textSecondary,
                        fontSize = labelSp.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 1,
                )
                Spacer(GlanceModifier.height(1.dp))
                Text(
                    tokenText,
                    style = TextStyle(color = palette.text, fontSize = heroSp.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
                Spacer(GlanceModifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "预估 ",
                        style = TextStyle(color = palette.textTertiary, fontSize = 10.sp),
                        maxLines = 1,
                    )
                    Text(
                        CostFormatter.cost(state.costUsd, state.currency, state.exchangeRate),
                        style = TextStyle(color = palette.accent, fontSize = costSp.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                    )
                }
                if (bodyH >= 92f) {
                    Spacer(GlanceModifier.defaultWeight())
                    if (bodyH >= 118f && (state.activeDays > 0 || state.streak > 0)) {
                        Text(
                            "活跃 ${state.activeDays} 天 · 连续 ${state.streak} 天",
                            style = TextStyle(color = palette.textTertiary, fontSize = 10.sp),
                            maxLines = 1,
                        )
                        Spacer(GlanceModifier.height(2.dp))
                    }
                    Text(
                        "${CostFormatter.compact(state.requests)} 次 · ${CostFormatter.percent(state.successful, state.requests)}",
                        style = TextStyle(color = palette.textSecondary, fontSize = 10.sp),
                        maxLines = 1,
                    )
                }
            }
            Spacer(GlanceModifier.width(gapX.dp))
            WideUsagePanel(
                state = state,
                slices = slices,
                widthDp = rightW,
                heightDp = bodyH,
                contentW = contentW,
            )
        }

        if (showSpark) {
            Spacer(GlanceModifier.height(gap.dp))
            Row(
                modifier = GlanceModifier.fillMaxWidth().height(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Token 趋势",
                    style = TextStyle(
                        color = palette.textSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 1,
                )
                Spacer(GlanceModifier.defaultWeight())
                Text(
                    "近 14 天",
                    style = TextStyle(color = palette.textTertiary, fontSize = 10.sp),
                    maxLines = 1,
                )
            }
            Spacer(GlanceModifier.height(2.dp))
            SparklineView(state.trend, contentW, sparkH)
        }
        Spacer(GlanceModifier.height(gap.dp))
        RangeSegments(
            state = state,
            heightDp = segH.dp,
            fontSp = if (contentW >= 300f) 11 else 10,
        )
    }
}

@Composable
private fun WideUsagePanel(
    state: WidgetState,
    slices: List<UsageSlice>,
    widthDp: Float,
    heightDp: Float,
    contentW: Float,
) {
    val palette = LocalWidgetPalette.current
    val padH = if (widthDp >= 130f) 10f else 8f
    val padV = when {
        heightDp >= 120f -> 10f
        heightDp >= 88f -> 8f
        else -> 6f
    }
    val innerW = (widthDp - 2f * padH).coerceAtLeast(40f)
    val innerH = (heightDp - 2f * padV).coerceAtLeast(24f)
    val showTitle = heightDp >= 84f && innerH >= 74f
    val titleH = 13f
    val gapTitle = 3f
    val footerH = 14f
    val gapFooter = 2f
    val rowFont = when {
        contentW >= 310f -> 12
        contentW < 240f -> 10
        else -> 11
    }
    val trackH = if (heightDp >= 110f) 5.dp else 4.dp
    val baseGap = when {
        innerH >= 150f -> 7f
        innerH >= 108f -> 5f
        else -> 4f
    }
    val rowH = rowFont * 1.32f + 2.5f + trackH.value
    val titleCost = if (showTitle) titleH + gapTitle else 0f
    val availNoFooter = (innerH - titleCost).coerceAtLeast(20f)
    val rowsNoFooter = usageRowsFor(availNoFooter, rowH, baseGap)
    val rowsWithFooter = usageRowsFor(
        (availNoFooter - footerH - gapFooter).coerceAtLeast(20f), rowH, baseGap
    )
    // 面板较高时底部加一行「共 N 个模型 · HH:mm 更新」轻摘要；若加摘要会少显示模型行则让位给模型
    val showFooter = heightDp >= 102f && innerH >= 90f &&
        !(rowsWithFooter < rowsNoFooter && slices.size > rowsWithFooter)
    val availH = (
        availNoFooter - (if (showFooter) footerH + gapFooter else 0f)
    ).coerceAtLeast(20f)
    val maxRows = usageRowsFor(availH, rowH, baseGap)
    val modelCount = maxOf(state.modelCount, slices.count { it.label != "其他" })

    GlassCard(
        modifier = GlanceModifier.width(widthDp.dp).height(heightDp.dp),
        cornerDp = if (heightDp >= 100f) 20 else 16,
        padH = padH.dp,
        padV = padV.dp,
    ) {
        Column(modifier = GlanceModifier.fillMaxWidth().height(innerH.dp)) {
            if (showTitle) {
                Row(
                    modifier = GlanceModifier.fillMaxWidth().height(titleH.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "模型分布",
                        style = TextStyle(
                            color = palette.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        maxLines = 1,
                        modifier = GlanceModifier.defaultWeight(),
                    )
                    if (innerW >= 140f && slices.isNotEmpty()) {
                        Text(
                            "Top ${minOf(slices.size, maxRows)}",
                            style = TextStyle(color = palette.textTertiary, fontSize = 10.sp),
                            maxLines = 1,
                        )
                    }
                }
                Spacer(GlanceModifier.height(gapTitle.dp))
            }
            if (slices.isEmpty()) {
                Spacer(GlanceModifier.defaultWeight())
                Text(
                    "暂无用量",
                    style = TextStyle(color = palette.textTertiary, fontSize = rowFont.sp),
                    maxLines = 1,
                )
                if (showFooter) {
                    Spacer(GlanceModifier.defaultWeight())
                    WidePanelFooter(state, modelCount, innerW)
                }
            } else {
                val shown = slices.take(maxRows)
                // 自适应均匀拉开花距：顶部/行间/底部均分剩余高度；触顶后多余空间只加到上下边缘
                val gapBudget = (availH - 1.5f).coerceAtLeast(0f)
                val leftover = (gapBudget - shown.size * rowH).coerceAtLeast(0f)
                val rawGap = leftover / (shown.size + 1)
                val gap = rawGap.coerceAtMost(13f)
                val extra = (leftover - gap * (shown.size + 1)).coerceAtLeast(0f)
                val edgeGap = gap + extra / 2f

                Spacer(GlanceModifier.height(edgeGap.dp))
                shown.forEachIndexed { index, slice ->
                    if (index > 0) Spacer(GlanceModifier.height(gap.dp))
                    UsageRow(slice, innerW, rowFont, trackH)
                }
                Spacer(GlanceModifier.height(edgeGap.dp))
                if (showFooter) {
                    Spacer(GlanceModifier.height(gapFooter.dp))
                    WidePanelFooter(state, modelCount, innerW)
                }
            }
        }
    }
}

private fun usageRowsFor(avail: Float, rowH: Float, baseGap: Float): Int =
    ((avail + baseGap) / (rowH + baseGap)).toInt().coerceIn(1, 5)

@Composable
private fun WidePanelFooter(state: WidgetState, modelCount: Int, innerW: Float) {
    val palette = LocalWidgetPalette.current
    val timeText = when {
        state.loading -> "同步中…"
        state.lastUpdated > 0L -> shortTime(state.lastUpdated) + " 更新"
        else -> "尚未同步"
    }
    val timeColor = if (state.loading) palette.accent else palette.textTertiary
    if (innerW >= 118f && modelCount > 0) {
        Row(
            modifier = GlanceModifier.fillMaxWidth().height(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "共 $modelCount 个模型",
                style = TextStyle(color = palette.textTertiary, fontSize = 10.sp),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight(),
            )
            Spacer(GlanceModifier.width(4.dp))
            Text(
                timeText,
                style = TextStyle(color = timeColor, fontSize = 10.sp),
                maxLines = 1,
            )
        }
    } else {
        val text = if (modelCount > 0) "$modelCount 模型 · $timeText" else timeText
        Text(
            text,
            style = TextStyle(color = timeColor, fontSize = 10.sp),
            maxLines = 1,
        )
    }
}

// ---------------------------------------------------------------------------
// FULL 4x4 / 6x3：主指标 + 分段区间 + 环图分布 + 统计条 + 近 14 天折线趋势
// ---------------------------------------------------------------------------

@Composable
private fun FullBody(
    state: WidgetState,
    contentW: Float,
    contentH: Float,
    slices: List<UsageSlice>,
    donut: Bitmap?,
) {
    val palette = LocalWidgetPalette.current
    val refreshSize = when {
        contentH >= 340f -> 28
        contentH >= 250f -> 26
        else -> 24
    }
    // 顶栏必须比刷新按钮高并留出上下余量：修复 6x3 等矮高度下刷新按钮被裁切的问题。
    val topbarH = refreshSize + 4f
    val gap = when {
        contentH >= 340f -> 6f
        contentH >= 260f -> 5f
        else -> 4f
    }
    val segH = when {
        contentH >= 340f -> 30f
        contentH >= 270f -> 28f
        else -> 25f
    }
    // 10sp 文本实际行高约 14dp，底栏保留 16dp 并参与高度预算，6x3 下也能完整显示更新时间/打开面板。
    val footerH = if (contentH >= 330f) 17f else 16f
    val statsH = if (contentH >= 330f) 46f else 44f
    val heatLabelH = 14f
    val heatLabelGap = 3f
    val minHeatH = 44f

    val tokenText = CostFormatter.compact(state.tokens)
    val heroBase = when {
        contentH >= 340f -> if (contentW >= 310f) 42 else 38
        contentH >= 300f -> if (contentW >= 310f) 38 else 34
        contentH >= 270f -> 34
        contentH >= 230f -> 31
        else -> 28
    }
    val heroSp = fitHeroSize(heroBase, tokenText)
    val heroH = 15f + heroSp * 1.32f + 2f
    val costText = CostFormatter.cost(state.costUsd, state.currency, state.exchangeRate)
    val costBase = when {
        contentH >= 340f -> 24
        contentH >= 280f -> 20
        else -> 17
    }
    val costSp = if (costText.length >= 8) (costBase - 2).coerceAtLeast(14) else costBase

    // 空间预算：统计条 + 分布面板 + 月度热力图。
    // 热力图比折线更密、更实用，而且能把 4x4 拉高后多出来的高度吃掉 ——
    // 模型只有两三个时分布面板本身填不满，以前那多出来的一截就是大片空白。
    // 分布面板保底 76dp（环图 + 两行模型足够）。
    val panelMinH = 76f
    var showStats = contentH >= 268f
    var avail = contentH - (topbarH + heroH + segH + footerH + (if (showStats) statsH else 0f)) -
        gap * (4 + (if (showStats) 1 else 0))
    // ⛔ 预算不够时先砍统计条，而不是把 panelH 抬到保底值：
    //    抬高只会让内部按 76dp 排版、实际却只拿到 70dp，环图和模型行被裁。
    if (showStats && avail < panelMinH) {
        showStats = false
        avail += statsH + gap
    }
    val heatBlockH = heatLabelH + heatLabelGap + minHeatH + gap
    val showHeat = state.monthDays.isNotEmpty() && avail >= panelMinH + heatBlockH
    val heatH = if (showHeat) {
        ((avail - panelMinH - heatBlockH) * 0.6f + minHeatH).coerceIn(minHeatH, 108f)
    } else {
        0f
    }
    // 折线趋势不再与热力图互斥：只要还塞得下就一起显示。
    // 以前 !showHeat 前置条件让「有当月数据」的组件永远看不到趋势。
    val trendH = if (contentH >= 400f) 40f else 32f
    val heatBlock = if (showHeat) heatH + heatLabelH + heatLabelGap + gap else 0f
    val showTrend = state.trend.size > 1 && avail - heatBlock >= panelMinH + trendH + gap
    val trendBlock = if (showTrend) trendH + gap else 0f
    // ⛔ panelH 只用来决定环图大小 / 模型行数，**不再当固定高度用**：
    //    绝对高度预算一旦和宿主实际给的高度对不上，多出来的那截就是底部大片空白，
    //    底栏还会被挤出去。面板改吃 weight，剩余高度全归它，底栏永远在最下面。
    // 只在预算真的低于 48dp（极端矮）时才兜底，正常 FULL 尺寸下 panelH == 真实预算，
    // 内部环图/行数不会高估。
    val panelH = (avail - heatBlock - trendBlock).coerceAtLeast(48f)

    val panelPadH = if (contentW >= 300f) 14f else 10f
    val panelPadV = if (contentH >= 300f) 10f else 8f
    val rowFont = if (contentW >= 310f) 12 else 11

    Column(modifier = GlanceModifier.fillMaxSize()) {
        Row(
            modifier = GlanceModifier.fillMaxWidth().height(topbarH.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BrandMark(if (contentH >= 330f) 13 else 12)
            Spacer(GlanceModifier.defaultWeight())
            RefreshButton(state, refreshSize, if (contentH >= 330f) 16 else 15)
        }
        Spacer(GlanceModifier.height(gap.dp))

        Row(
            modifier = GlanceModifier.fillMaxWidth().height(heroH.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    "Token 用量",
                    style = TextStyle(
                        color = palette.textSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 1,
                )
                Text(
                    tokenText,
                    style = TextStyle(color = palette.text, fontSize = heroSp.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
            }
            Spacer(GlanceModifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "预估 ",
                        style = TextStyle(color = palette.textTertiary, fontSize = 10.sp),
                        maxLines = 1,
                    )
                    Text(
                        costText,
                        style = TextStyle(color = palette.accent, fontSize = costSp.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                    )
                }
                Spacer(GlanceModifier.height(2.dp))
                Text(
                    "成功 ${CostFormatter.percent(state.successful, state.requests)} · ${CostFormatter.compact(state.requests)} 次",
                    style = TextStyle(color = palette.textSecondary, fontSize = 10.sp),
                    maxLines = 1,
                )
            }
        }
        Spacer(GlanceModifier.height(gap.dp))

        RangeSegments(
            state = state,
            heightDp = segH.dp,
            fontSp = if (contentW >= 330f) 11 else 10,
        )
        Spacer(GlanceModifier.height(gap.dp))

        DistributionPanel(
            slices = slices,
            donut = donut,
            widthDp = contentW,
            heightDp = panelH,
            padH = panelPadH,
            padV = panelPadV,
            rowFont = rowFont,
        )

        if (showStats) {
            Spacer(GlanceModifier.height(gap.dp))
            StatsStrip(state, contentW, statsH)
        }
        if (showHeat) {
            Spacer(GlanceModifier.height(gap.dp))
            HeatTitleRow(
                compact = true,
                modifier = GlanceModifier.fillMaxWidth().height(heatLabelH.dp),
            )
            Spacer(GlanceModifier.height(heatLabelGap.dp))
            MonthHeatmapView(
                monthDays = state.monthDays,
                widthDp = contentW,
                heightDp = heatH,
                showLabels = false,
            )
        }
        if (showTrend) {
            Spacer(GlanceModifier.height(gap.dp))
            Row(
                modifier = GlanceModifier.fillMaxWidth().height(trendH.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = GlanceModifier.width(84.dp)) {
                    Text(
                        "Token 趋势",
                        style = TextStyle(
                            color = palette.textSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        maxLines = 1,
                    )
                    Spacer(GlanceModifier.height(1.dp))
                    Text(
                        "近 14 天",
                        style = TextStyle(color = palette.textTertiary, fontSize = 10.sp),
                        maxLines = 1,
                    )
                }
                Spacer(GlanceModifier.width(8.dp))
                SparklineView(
                    points = state.trend,
                    widthDp = (contentW - 92f).coerceAtLeast(60f),
                    heightDp = trendH,
                )
            }
        }

        Spacer(GlanceModifier.height(gap.dp))
        Row(
            modifier = GlanceModifier.fillMaxWidth().height(footerH.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.error != null) {
                ErrorLine(state.error, maxChars = maxCharsFor(contentW - 70f, 10), fontSp = 10)
                Spacer(GlanceModifier.defaultWeight())
                UpdateStatus(state, 10)
            } else {
                UpdateStatus(state, 10)
                Spacer(GlanceModifier.defaultWeight())
                Text(
                    "打开面板 ›",
                    style = TextStyle(
                        color = palette.accent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
// ColumnScope 接收者：defaultWeight() 是 ColumnScope 的成员扩展，
// 不在 Column 的作用域里根本解析不到（普通 @Composable 函数体里用会编译失败）。
private fun ColumnScope.DistributionPanel(
    slices: List<UsageSlice>,
    donut: Bitmap?,
    widthDp: Float,
    heightDp: Float,
    padH: Float,
    padV: Float,
    rowFont: Int,
) {
    val palette = LocalWidgetPalette.current
    val innerW = (widthDp - 2f * padH).coerceAtLeast(80f)
    val innerH = (heightDp - 2f * padV).coerceAtLeast(44f)
    val gap = if (innerW >= 280f) 14f else 10f
    val donutSize = minOf(innerH, innerW * 0.38f, 150f).coerceAtLeast(44f)
    val listW = (innerW - donutSize - gap).coerceAtLeast(56f)
    // 高度紧张时把标题行让给模型列表，4x4 也能看到 Top 3
    val showTitle = innerH >= 90f
    val titleH = 13f
    val gapTitle = 3f
    val trackH = if (rowFont >= 12 && innerH >= 100f) 5.dp else 4.dp
    val rowGap = when {
        innerH >= 150f -> 8.dp
        innerH >= 108f -> 6.dp
        else -> 4.dp
    }
    val rowH = rowFont * 1.32f + 2.5f + trackH.value
    val availH = innerH - (if (showTitle) titleH + gapTitle else 0f)
    val maxRows = ((availH + rowGap.value) / (rowH + rowGap.value)).toInt().coerceIn(1, 5)

    GlassCard(
        // 高度交给 weight，宿主给多少吃多少，绝不把富余高度留在组件底部。
        modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
        cornerDp = if (heightDp >= 110f) 22 else 18,
        padH = padH.dp,
        padV = padV.dp,
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth().fillMaxHeight(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DonutBlock(slices, donut, donutSize)
            Spacer(GlanceModifier.width(gap.dp))
            Column(modifier = GlanceModifier.width(listW.dp)) {
                if (showTitle) {
                    Row(
                        modifier = GlanceModifier.fillMaxWidth().height(titleH.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "模型分布",
                            style = TextStyle(
                                color = palette.textSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            maxLines = 1,
                            modifier = GlanceModifier.defaultWeight(),
                        )
                        if (listW >= 140f && slices.isNotEmpty()) {
                            Text(
                                "Top ${minOf(slices.size, maxRows)}",
                                style = TextStyle(color = palette.textTertiary, fontSize = 10.sp),
                                maxLines = 1,
                            )
                        }
                    }
                    Spacer(GlanceModifier.height(gapTitle.dp))
                }
                UsageList(
                    slices = slices,
                    listWidth = listW,
                    maxRows = maxRows,
                    fontSp = rowFont,
                    trackHeight = trackH,
                    rowGap = rowGap,
                    emptyText = "暂无模型用量",
                )
            }
        }
    }
}

@Composable
private fun DonutBlock(
    slices: List<UsageSlice>,
    donut: Bitmap?,
    sizeDp: Float,
) {
    val palette = LocalWidgetPalette.current
    val hasData = slices.isNotEmpty()
    val centerText = if (hasData) sharePercent(slices.first().fraction) else "—"
    val centerSp = (sizeDp * 0.22f).coerceIn(14f, 24f).toInt()
    Box(
        modifier = GlanceModifier.size(sizeDp.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (donut != null) {
            Image(
                provider = ImageProvider(donut),
                contentDescription = "模型用量分布",
                modifier = GlanceModifier.fillMaxSize(),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                centerText,
                style = TextStyle(color = palette.text, fontSize = centerSp.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
            )
            if (sizeDp >= 68f) {
                Text(
                    if (hasData) "主力占比" else "暂无用量",
                    style = TextStyle(color = palette.textSecondary, fontSize = 10.sp),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun StatsStrip(state: WidgetState, widthDp: Float, heightDp: Float) {
    val innerH = heightDp - 8f
    GlassCard(
        modifier = GlanceModifier.width(widthDp.dp).height(heightDp.dp),
        cornerDp = 18,
        padH = 4.dp,
        padV = 4.dp,
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth().height(innerH.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatCell("请求", CostFormatter.compact(state.requests), GlanceModifier.defaultWeight())
            StatDivider(innerH - 14f)
            StatCell("成功率", CostFormatter.percent(state.successful, state.requests), GlanceModifier.defaultWeight())
            StatDivider(innerH - 14f)
            StatCell("活跃", if (state.activeDays > 0) "${state.activeDays} 天" else "—", GlanceModifier.defaultWeight())
            StatDivider(innerH - 14f)
            StatCell("连续", if (state.streak > 0) "${state.streak} 天" else "—", GlanceModifier.defaultWeight())
        }
    }
}

@Composable
private fun StatCell(label: String, value: String, modifier: GlanceModifier) {
    val palette = LocalWidgetPalette.current
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            style = TextStyle(color = palette.text, fontSize = 16.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        Spacer(GlanceModifier.height(1.dp))
        Text(
            label,
            style = TextStyle(color = palette.textSecondary, fontSize = 10.sp),
            maxLines = 1,
        )
    }
}

@Composable
private fun StatDivider(heightDp: Float) {
    val palette = LocalWidgetPalette.current
    Box(
        modifier = GlanceModifier
            .width(1.dp)
            .height(heightDp.coerceAtLeast(8f).dp)
            .background(palette.divider)
    ) {}
}

// ---------------------------------------------------------------------------
// 模型分布列表
// ---------------------------------------------------------------------------

@Composable
private fun UsageList(
    slices: List<UsageSlice>,
    listWidth: Float,
    maxRows: Int,
    fontSp: Int,
    trackHeight: Dp,
    rowGap: Dp,
    emptyText: String,
) {
    val palette = LocalWidgetPalette.current
    if (slices.isEmpty()) {
        Text(
            emptyText,
            style = TextStyle(color = palette.textTertiary, fontSize = fontSp.sp),
            maxLines = 1,
        )
        return
    }
    val shown = slices.take(maxRows.coerceAtLeast(1))
    shown.forEachIndexed { index, slice ->
        if (index > 0) Spacer(GlanceModifier.height(rowGap))
        UsageRow(slice, listWidth, fontSp, trackHeight)
    }
}

@Composable
private fun UsageRow(slice: UsageSlice, listWidth: Float, fontSp: Int, trackHeight: Dp) {
    val palette = LocalWidgetPalette.current
    val color = ColorProvider(slice.colorRes)
    val trackW = listWidth.coerceAtLeast(24f)
    val fillW = (trackW * slice.fraction.coerceIn(0.0, 1.0)).toFloat().coerceIn(0f, trackW)
    val radius = (trackHeight.value / 2f).dp
    val dotSize = if (fontSp >= 12) 8 else 7
    val labelW = (trackW - dotSize - 8f - fontSp * 2.45f).coerceAtLeast(24f)
    val label = truncateMiddle(slice.label, maxUnitsFor(labelW, fontSp))

    Column(modifier = GlanceModifier.fillMaxWidth()) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = GlanceModifier
                    .size(dotSize.dp)
                    .background(color)
                    .cornerRadius((dotSize / 2f).dp)
            ) {}
            Spacer(GlanceModifier.width(4.dp))
            Text(
                label,
                style = TextStyle(color = palette.textSecondary, fontSize = fontSp.sp),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight(),
            )
            Spacer(GlanceModifier.width(4.dp))
            Text(
                sharePercent(slice.fraction),
                style = TextStyle(color = palette.text, fontSize = fontSp.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
            )
        }
        Spacer(GlanceModifier.height(2.dp))
        Box(
            modifier = GlanceModifier
                .fillMaxWidth()
                .height(trackHeight)
                .background(palette.inset)
                .cornerRadius(radius)
        ) {
            if (fillW > 0f) {
                Box(
                    modifier = GlanceModifier
                        .width(fillW.coerceAtLeast(2f).dp)
                        .height(trackHeight)
                        .background(color)
                        .cornerRadius(radius)
                ) {}
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 通用文本/按钮/计算
// ---------------------------------------------------------------------------

@Composable
private fun ErrorLine(message: String, maxChars: Int, fontSp: Int) {
    val palette = LocalWidgetPalette.current
    Text(
        CostFormatter.truncate(message, maxChars.coerceAtLeast(4)),
        style = TextStyle(color = palette.danger, fontSize = fontSp.sp),
        maxLines = 1,
    )
}

@Composable
private fun PillButton(
    text: String,
    fontSp: Int,
    compact: Boolean,
    onClick: Action,
) {
    val palette = LocalWidgetPalette.current
    Box(
        modifier = GlanceModifier
            .background(palette.accent)
            .cornerRadius(18.dp)
            .padding(
                horizontal = if (compact) 12.dp else 16.dp,
                vertical = if (compact) 4.dp else 7.dp,
            )
            .clickable(onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = TextStyle(color = palette.onPrimary, fontSize = fontSp.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
    }
}

private fun sharePercent(fraction: Double): String {
    val pct = fraction.coerceIn(0.0, 1.0) * 100.0
    return when {
        pct >= 99.95 -> "100%"
        pct >= 10.0 -> String.format(Locale.US, "%.0f%%", pct)
        pct > 0.0 -> String.format(Locale.US, "%.1f%%", pct)
        else -> "0%"
    }
}

private fun shortRangeLabel(key: String): String = when (key) {
    "today" -> "今天"
    "yesterday" -> "昨天"
    "7" -> "7天"
    "month" -> "本月"
    "all" -> "全部"
    else -> key
}

private fun shortTime(timestamp: Long): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestamp))

private fun updateTime(state: WidgetState): String = when {
    state.loading -> "同步中…"
    state.lastUpdated > 0L -> shortTime(state.lastUpdated) + " 更新"
    else -> "尚未同步"
}

/** 长数字自动缩小主字号，避免窄小组件被裁切。 */
private fun fitHeroSize(base: Int, text: String): Int {
    val adjusted = when {
        text.length >= 7 -> base - 8
        text.length >= 6 -> base - 4
        else -> base
    }
    return adjusted.coerceAtLeast(20)
}

private fun maxCharsFor(widthDp: Float, fontSp: Int): Int =
    floor(widthDp / (fontSp * 1.0f)).toInt().coerceAtLeast(4)

private fun maxUnitsFor(widthDp: Float, fontSp: Int): Int =
    floor(widthDp / (fontSp * 0.57f)).toInt().coerceAtLeast(4)

private fun charUnits(c: Char): Int = if (c.code <= 0x7F) 1 else 2

private fun displayUnits(s: String): Int = s.sumOf { charUnits(it) }

/** 按显示宽度从中间截断（保留首尾），让模型名的版本后缀尽量可见。 */
private fun truncateMiddle(text: String, maxUnits: Int): String {
    if (displayUnits(text) <= maxUnits) return text
    if (maxUnits <= 3) return "…"
    val keep = maxUnits - 1
    val tailBudget = (keep / 2).coerceAtLeast(2)
    val headBudget = (keep - tailBudget).coerceAtLeast(1)
    val head = StringBuilder()
    var used = 0
    for (c in text) {
        val u = charUnits(c)
        if (used + u > headBudget) break
        head.append(c)
        used += u
    }
    val tail = StringBuilder()
    var tailUsed = 0
    for (i in text.length - 1 downTo 0) {
        val c = text[i]
        val u = charUnits(c)
        if (tailUsed + u > tailBudget) break
        tail.append(c)
        tailUsed += u
    }
    return head.toString() + "…" + tail.reverse().toString()
}
