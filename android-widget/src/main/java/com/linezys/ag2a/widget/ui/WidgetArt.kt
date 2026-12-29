package com.linezys.ag2a.widget.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.linezys.ag2a.widget.data.MonthDay
import com.linezys.ag2a.widget.data.TrendPoint
import com.linezys.ag2a.widget.data.WidgetLook
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 用 Android Canvas 绘制小组件底板，不依赖 Compose UI / 第三方库。
 * - 石墨玻璃：沿用 v0.6 的深色斜向渐变 + 两团环境光晕 + 顶部细描边；
 * - 液态玻璃（参考 iOS 26 Clear 透明玻璃与 Cyt-56/liquid-glass-webgl）：
 *   小组件本体使用原生圆角半透明底色 + 原生 drawable 锐利描边/高光弧（不经过低分辨率 Bitmap，边缘不糊）；
 *   本渲染器仅用于 App 内的风格预览卡，输出透明玻璃 + 锐利亮边的预览 Bitmap。
 */
object WidgetBackdropRenderer {
    // 底板面积上限：ARGB 70k 像素 ≈ 280KB，避免 RemoteViews 超 Binder 事务上限
    private const val MAX_PIXELS = 70_000f
    private const val WHITE = 0xFFFFFFFF.toInt()

    fun render(
        context: Context,
        wDp: Float,
        hDp: Float,
        radiusDp: Float,
        palette: WidgetPalette,
        maxPixels: Float = MAX_PIXELS,
    ): Bitmap {
        val density = context.resources.displayMetrics.density
        var bw = (wDp.coerceAtLeast(1f) * density).roundToInt().coerceAtLeast(1)
        var bh = (hDp.coerceAtLeast(1f) * density).roundToInt().coerceAtLeast(1)
        val pxArea = bw.toFloat() * bh.toFloat()
        if (pxArea > maxPixels) {
            val k = sqrt(maxPixels / pxArea)
            bw = (bw * k).roundToInt().coerceAtLeast(1)
            bh = (bh * k).roundToInt().coerceAtLeast(1)
        }
        val scale = bw / wDp.coerceAtLeast(1f)
        val radius = (radiusDp * scale).coerceAtLeast(0f)
        val w = bw.toFloat()
        val h = bh.toFloat()
        val liquid = palette.look == WidgetLook.LIQUID
        val o = palette.opacity

        val bitmap = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // 1. 基础斜向渐变
        paint.shader = LinearGradient(
            0f, 0f, w, h,
            palette.bgTop,
            palette.bgBottom,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRoundRect(RectF(0f, 0f, w, h), radius, radius, paint)

        // 2. 圆角内裁切，叠环境光与玻璃质感层
        val clip = Path().apply {
            addRoundRect(RectF(0f, 0f, w, h), radius, radius, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clip)
        val base = max(w, h)

        if (liquid) {
            // 与 liquid_glass_gloss.xml 同口径的极淡雾面：真正的磨砂由壁纸模糊承担，
            // 预览卡这里叠厚白雾会让用户以为桌面上更「奶」，产生预期落差。
            paint.shader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(
                    withAlpha(WHITE, (0.14f * o * 255f).roundToInt()),
                    withAlpha(WHITE, (0.09f * o * 255f).roundToInt()),
                    withAlpha(WHITE, (0.06f * o * 255f).roundToInt()),
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, w, h, paint)
            // 极细颗粒磨砂
            val grain = Paint().apply { strokeWidth = 1f }
            var seed = 0x1F123BB5
            val count = ((w * h) / (170f * scale * scale)).toInt().coerceIn(100, 500)
            for (i in 0 until count) {
                seed = seed * 1664525 + 1013904223
                val rx = ((seed ushr 8) and 0xFFFF) / 65535f
                seed = seed * 1664525 + 1013904223
                val ry = ((seed ushr 8) and 0xFFFF) / 65535f
                grain.color = if ((i and 1) == 0) withAlpha(WHITE, 5) else withAlpha(0xFF000000.toInt(), 4)
                canvas.drawPoint(rx * w, ry * h, grain)
            }
        } else {
            paint.shader = RadialGradient(
                w * 0.88f, h * -0.08f, base * 0.72f,
                palette.glowA, withAlpha(palette.glowA, 0), Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(w * 0.88f, h * -0.08f, base * 0.72f, paint)

            paint.shader = RadialGradient(
                w * 0.05f, h * 1.04f, base * 0.64f,
                palette.glowB, withAlpha(palette.glowB, 0), Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(w * 0.05f, h * 1.04f, base * 0.64f, paint)
        }

        // 3. 底部压暗：保证底栏/区间控件文字在玻璃上清晰
        val scrim = palette.scrim
        if ((scrim ushr 24) != 0) {
            paint.shader = LinearGradient(
                0f, h * 0.58f, 0f, h,
                withAlpha(scrim, 0), scrim, Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, h * 0.58f, w, h, paint)
        }
        canvas.restore()

        // 4. 边缘：与 liquid_glass_edge.xml 同一套光学层，保证预览卡 ≈ 桌面实物
        if (liquid) {
            val black = 0xFF000000.toInt()
            val edgeW = max(1.0f * scale, 0.9f)
            val half = edgeW / 2f
            // 外暗线：把玻璃从背景上抬起来
            val outer = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = edgeW
                color = withAlpha(black, 0x4D)
            }
            canvas.drawRoundRect(
                RectF(half, half, w - half, h - half),
                radius, radius, outer,
            )
            // 内折射亮线：左上受光最强，右下衰减
            val innerInset = edgeW * 1.5f
            val innerR = (radius - innerInset).coerceAtLeast(0f)
            val inner = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = max(1.2f * scale, 1.0f)
                shader = LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(
                        withAlpha(WHITE, 0xB3),
                        withAlpha(WHITE, 0x59),
                        withAlpha(WHITE, 0x1F),
                    ),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRoundRect(
                RectF(innerInset, innerInset, w - innerInset, h - innerInset),
                innerR, innerR, inner,
            )
            // 顶部镜面带 / 左侧掠光 / 底部厚度：都要裁进圆角内
            canvas.save()
            canvas.clipPath(clip)
            val bandH = 16f * scale
            val bandInset = 16f * scale
            paint.shader = LinearGradient(
                0f, 2f * scale, 0f, 2f * scale + bandH,
                withAlpha(WHITE, 0x59), withAlpha(WHITE, 0),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(bandInset, 2f * scale, w - bandInset, 2f * scale + bandH, paint)
            val sheenW = 12f * scale
            paint.shader = LinearGradient(
                0f, 0f, sheenW, 0f,
                withAlpha(WHITE, 0x2E), withAlpha(WHITE, 0),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 22f * scale, sheenW, h - 22f * scale, paint)
            val thickH = 18f * scale
            paint.shader = LinearGradient(
                0f, h, 0f, h - thickH,
                withAlpha(black, 0x3D), withAlpha(black, 0),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, h - thickH, w, h, paint)
            canvas.restore()
        } else {
            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = max(1.2f, scale * 0.9f)
                color = palette.edge
            }
            val inset = stroke.strokeWidth / 2f
            canvas.drawRoundRect(
                RectF(inset, inset, w - inset, h - inset),
                (radius - inset).coerceAtLeast(0f),
                (radius - inset).coerceAtLeast(0f),
                stroke,
            )
        }
        return bitmap
    }
}

/**
 * Token 趋势折线（近 14 天）：平滑 Catmull-Rom 曲线 + 渐变面积 + 柔光描边 + 末点圆点。
 * 颜色取自当前外观调色板（石墨 = 系统蓝，液态 = 冰蓝/亮蓝），与玻璃底板协调。
 */
object SparklineRenderer {
    // 面积上限：ARGB 20k 像素 ≈ 80KB
    private const val MAX_PIXELS = 20_000f

    fun render(
        context: Context,
        points: List<TrendPoint>,
        wDp: Float,
        hDp: Float,
        palette: WidgetPalette,
    ): Bitmap {
        val density = context.resources.displayMetrics.density
        var bw = (wDp.coerceAtLeast(8f) * density).roundToInt().coerceAtLeast(8)
        var bh = (hDp.coerceAtLeast(8f) * density).roundToInt().coerceAtLeast(8)
        val pxArea = bw.toFloat() * bh.toFloat()
        if (pxArea > MAX_PIXELS) {
            val k = sqrt(MAX_PIXELS / pxArea)
            bw = (bw * k).roundToInt().coerceAtLeast(8)
            bh = (bh * k).roundToInt().coerceAtLeast(8)
        }
        val scale = bw / wDp.coerceAtLeast(1f)
        val w = bw.toFloat()
        val h = bh.toFloat()
        val accent = palette.accentArgb

        val bitmap = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val pad = 3.2f * scale
        val padV = pad + 2.4f * scale
        val baseY = h - padV
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // 淡基准线 + 中线
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max(1f, 0.9f * scale)
        paint.color = withAlpha(accent, 0x38)
        paint.pathEffect = DashPathEffect(floatArrayOf(3f * scale, 4f * scale), 0f)
        canvas.drawLine(pad, baseY, w - pad, baseY, paint)
        paint.color = withAlpha(accent, 0x16)
        paint.pathEffect = null
        canvas.drawLine(pad, (baseY + padV) / 2f, w - pad, (baseY + padV) / 2f, paint)

        if (points.size < 2) {
            paint.color = withAlpha(accent, 0x66)
            paint.strokeWidth = max(1.4f, 1.6f * scale)
            canvas.drawLine(pad, baseY, w - pad, baseY, paint)
            return bitmap
        }
        val maxV = points.maxOfOrNull { it.tokens } ?: 0L
        if (maxV <= 0L) {
            paint.color = withAlpha(accent, 0x80)
            paint.strokeWidth = max(1.4f, 1.8f * scale)
            canvas.drawLine(pad, baseY, w - pad, baseY, paint)
            return bitmap
        }

        val n = points.size
        val xs = FloatArray(n) { i -> pad + (w - 2f * pad) * i / (n - 1).toFloat() }
        val topY = padV
        val usable = (baseY - topY).coerceAtLeast(1f)
        val ys = FloatArray(n) { i ->
            val v = (points[i].tokens.coerceAtLeast(0L).toDouble() / maxV.toDouble()).toFloat()
            baseY - usable * v
        }

        // Catmull-Rom → 三次贝塞尔，得到苹果股票式的平滑曲线
        val line = Path().apply {
            moveTo(xs[0], ys[0])
            for (i in 0 until n - 1) {
                val p0x = if (i == 0) xs[0] else xs[i - 1]
                val p0y = if (i == 0) ys[0] else ys[i - 1]
                val p1x = xs[i]
                val p1y = ys[i]
                val p2x = xs[i + 1]
                val p2y = ys[i + 1]
                val p3x = if (i + 2 > n - 1) xs[n - 1] else xs[i + 2]
                val p3y = if (i + 2 > n - 1) ys[n - 1] else ys[i + 2]
                val c1x = p1x + (p2x - p0x) / 6f
                var c1y = p1y + (p2y - p0y) / 6f
                val c2x = p2x - (p3x - p1x) / 6f
                var c2y = p2y - (p3y - p1y) / 6f
                c1y = c1y.coerceIn(topY - 2f * scale, baseY + 2f * scale)
                c2y = c2y.coerceIn(topY - 2f * scale, baseY + 2f * scale)
                cubicTo(c1x, c1y, c2x, c2y, p2x, p2y)
            }
        }

        val area = Path(line).apply {
            lineTo(xs[n - 1], h)
            lineTo(xs[0], h)
            close()
        }
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(withAlpha(accent, 0x5E), withAlpha(accent, 0x1A), withAlpha(accent, 0x00)),
            floatArrayOf(0f, 0.62f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawPath(area, paint)

        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        // 柔和外发光
        paint.strokeWidth = 5.2f * scale
        paint.color = withAlpha(accent, 0x1F)
        canvas.drawPath(line, paint)
        // 主线
        paint.strokeWidth = 2.15f * scale
        paint.color = accent
        canvas.drawPath(line, paint)

        // 末点：外光晕 + 实心圆点
        val lx = xs[n - 1]
        val ly = ys[n - 1]
        paint.style = Paint.Style.FILL
        paint.color = withAlpha(accent, 0x38)
        canvas.drawCircle(lx, ly, 5.4f * scale, paint)
        paint.color = accent
        canvas.drawCircle(lx, ly, 2.6f * scale, paint)
        return bitmap
    }
}

/** 当前自然月的日历排版信息（周一为一周第一天）。 */
data class MonthMeta(
    val year: Int,
    val month: Int,
    val leading: Int,
    val days: Int,
    val rows: Int,
)

/**
 * 月度日历热力图（v0.7 MINI 3×2 紧凑矩阵使用）：列 = 周一至周日，行 = 周（4–6 行）。
 * - 固定显示当前自然月 1 号到月底，独立于小组件当前统计区间；
 * - 按日 Token 用量分 5 档单色顺序色阶（0 = 无用量）；
 * - 未来日期以极淡占位，月外空白不绘制。
 */
object CalendarHeatmapRenderer {
    // ARGB 48k 像素 ≈ 190KB，控制 RemoteViews 负载
    private const val MAX_PIXELS = 48_000f

    fun currentMonth(today: LocalDate = LocalDate.now()): MonthMeta {
        val ym = YearMonth.from(today)
        val first = ym.atDay(1)
        val leading = first.dayOfWeek.value - 1 // Monday = 0
        val days = ym.lengthOfMonth()
        val rows = ceil((leading + days) / 7.0).toInt().coerceIn(4, 6)
        return MonthMeta(ym.year, ym.monthValue, leading, days, rows)
    }

    fun render(
        context: Context,
        monthDays: List<MonthDay>,
        wDp: Float,
        hDp: Float,
        palette: WidgetPalette,
        showLabels: Boolean,
        today: LocalDate = LocalDate.now(),
    ): Bitmap {
        val meta = currentMonth(today)
        val density = context.resources.displayMetrics.density
        var bw = (wDp.coerceAtLeast(24f) * density).roundToInt().coerceAtLeast(24)
        var bh = (hDp.coerceAtLeast(12f) * density).roundToInt().coerceAtLeast(12)
        val pxArea = bw.toFloat() * bh.toFloat()
        if (pxArea > MAX_PIXELS) {
            val k = sqrt(MAX_PIXELS / pxArea)
            bw = (bw * k).roundToInt().coerceAtLeast(24)
            bh = (bh * k).roundToInt().coerceAtLeast(12)
        }
        val scale = bw / wDp.coerceAtLeast(1f)
        val w = bw.toFloat()
        val h = bh.toFloat()

        val bitmap = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        val monthPrefix = String.format(Locale.US, "%04d-%02d", meta.year, meta.month)
        val tokensByDate = HashMap<String, Long>()
        monthDays.forEach { d ->
            if (d.date.startsWith(monthPrefix)) tokensByDate[d.date] = d.tokens
        }
        val maxTokens = tokensByDate.values.maxOrNull() ?: 0L

        val labelH = if (showLabels) (h * 0.26f).coerceIn(9f * scale, 13f * scale) else 0f
        val gridH = (h - labelH).coerceAtLeast(4f)
        val rows = meta.rows

        val gap = (min(w / 7f, gridH / rows) * 0.16f)
            .coerceIn(1f * scale, 3f * scale)
        val maxCellW = (w - gap * 6f) / 7f
        val maxCellH = (gridH - gap * (rows - 1)) / rows
        var cellH = maxCellH
        var cellW = min(maxCellW, cellH * 2.6f)
        if (cellW / cellH < 0.85f) {
            cellH = (cellW / 0.85f).coerceAtMost(maxCellH)
        }
        val cell = min(cellW, cellH)
        val gridW = cellW * 7f + gap * 6f
        val gridHActual = cellH * rows + gap * (rows - 1)
        val originX = (w - gridW) / 2f
        val originY = labelH + (gridH - gridHActual) / 2f
        val radius = (cell * 0.30f).coerceAtLeast(1f * scale)

        if (showLabels) {
            val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(palette.textSecondaryArgb, 0xCC)
                textSize = (labelH * 0.78f).coerceAtLeast(7f * scale)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                textAlign = Paint.Align.CENTER
            }
            val labels = charArrayOf('一', '二', '三', '四', '五', '六', '日')
            val baseline = (labelH - labelPaint.fontMetrics.descent) * 0.55f + labelH * 0.32f
            for (col in 0..6) {
                val cx = originX + col * (cellW + gap) + cellW / 2f
                canvas.drawText(labels[col].toString(), cx, baseline, labelPaint)
            }
        }

        val heat = palette.heatArgb
        for (day in 1..meta.days) {
            val index = meta.leading + (day - 1)
            val row = index / 7
            val col = index % 7
            val date = LocalDate.of(meta.year, meta.month, day)
            val future = date.isAfter(today)
            val dateKey = String.format(Locale.US, "%04d-%02d-%02d", meta.year, meta.month, day)
            val tokens = tokensByDate[dateKey] ?: 0L
            val level = if (maxTokens <= 0L || tokens <= 0L) {
                0
            } else {
                val ratio = tokens.toDouble() / maxTokens.toDouble()
                ceil(ratio * 5.0).toInt().coerceIn(1, 5)
            }
            val color = if (future) {
                withAlpha(heat[0], (255 * 0.32f).roundToInt())
            } else {
                heat[level]
            }
            paint.color = color
            val left = originX + col * (cellW + gap)
            val top = originY + row * (cellH + gap)
            canvas.drawRoundRect(
                RectF(left, top, left + cellW, top + cellH),
                radius,
                radius,
                paint,
            )
        }
        return bitmap
    }
}

internal fun withAlpha(color: Int, alpha: Int): Int =
    (color and 0x00FFFFFF) or ((alpha.coerceIn(0, 255)) shl 24)
