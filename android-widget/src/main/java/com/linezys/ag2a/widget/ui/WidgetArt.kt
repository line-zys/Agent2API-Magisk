package com.linezys.ag2a.widget.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.DashPathEffect
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.linezys.ag2a.widget.R
import com.linezys.ag2a.widget.data.TrendPoint
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 用 Android Canvas 绘制 iOS 风格小组件底板：圆角裁切、双色渐变、两团环境光晕、顶部高光描边。
 * 不依赖 Compose UI / 第三方库；Bitmap 与 LocalSize 等比例，由 Glance ImageProvider 显示。
 */
object WidgetBackdropRenderer {
    // 渐变底板面积上限：ARGB 70k 像素 ≈ 280KB，避免 RemoteViews 超 Binder 事务上限
    private const val MAX_PIXELS = 70_000f

    fun render(context: Context, wDp: Float, hDp: Float, radiusDp: Float): Bitmap {
        val density = context.resources.displayMetrics.density
        var bw = (wDp.coerceAtLeast(1f) * density).roundToInt().coerceAtLeast(1)
        var bh = (hDp.coerceAtLeast(1f) * density).roundToInt().coerceAtLeast(1)
        val pxArea = bw.toFloat() * bh.toFloat()
        if (pxArea > MAX_PIXELS) {
            val k = sqrt(MAX_PIXELS / pxArea)
            bw = (bw * k).roundToInt().coerceAtLeast(1)
            bh = (bh * k).roundToInt().coerceAtLeast(1)
        }
        val scale = bw / wDp.coerceAtLeast(1f)
        val radius = (radiusDp * scale).coerceAtLeast(0f)
        val w = bw.toFloat()
        val h = bh.toFloat()

        val bitmap = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // 1. 基础斜向渐变
        paint.shader = LinearGradient(
            0f, 0f, w, h,
            context.getColor(R.color.w_bg_top),
            context.getColor(R.color.w_bg_bottom),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRoundRect(RectF(0f, 0f, w, h), radius, radius, paint)

        // 2. 圆角内裁切，叠两团柔和光晕
        val clip = Path().apply {
            addRoundRect(RectF(0f, 0f, w, h), radius, radius, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clip)

        val glowA = context.getColor(R.color.w_bg_glow_a)
        val glowB = context.getColor(R.color.w_bg_glow_b)
        val base = max(w, h)

        paint.shader = RadialGradient(
            w * 0.88f, h * -0.08f, base * 0.72f,
            glowA, withAlpha(glowA, 0), Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(w * 0.88f, h * -0.08f, base * 0.72f, paint)

        paint.shader = RadialGradient(
            w * 0.05f, h * 1.04f, base * 0.64f,
            glowB, withAlpha(glowB, 0), Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(w * 0.05f, h * 1.04f, base * 0.64f, paint)

        // 3. 底部极轻的压暗（仅深色主题生效），保证文字始终清晰
        val scrim = context.getColor(R.color.w_bg_scrim)
        if ((scrim ushr 24) != 0) {
            paint.shader = LinearGradient(
                0f, h * 0.55f, 0f, h,
                withAlpha(scrim, 0), scrim, Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, h * 0.55f, w, h, paint)
        }
        canvas.restore()

        // 4. 顶部玻璃描边
        val edge = context.getColor(R.color.w_bg_edge)
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1.2f, scale * 0.9f)
            color = edge
        }
        val inset = stroke.strokeWidth / 2f
        canvas.drawRoundRect(
            RectF(inset, inset, w - inset, h - inset),
            (radius - inset).coerceAtLeast(0f),
            (radius - inset).coerceAtLeast(0f),
            stroke,
        )
        return bitmap
    }
}

/**
 * iOS Stocks 风格 Sparkline：平滑曲线 + 底部渐隐面积 + 末点光晕 + 淡虚线基准。
 * 生成的 Bitmap 与目标容器宽高同比例，Glance Image FIT 后无缝贴合。
 */
object SparklineRenderer {
    // 面积上限：ARGB 20k 像素 ≈ 80KB
    private const val MAX_PIXELS = 20_000f

    fun render(context: Context, points: List<TrendPoint>, wDp: Float, hDp: Float): Bitmap {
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
        val accent = context.getColor(R.color.w_chart_1)

        val bitmap = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val pad = 3.2f * scale
        val padV = pad + 2.4f * scale
        val baseY = h - padV
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // 淡基准线
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max(1f, 0.9f * scale)
        paint.color = withAlpha(accent, 0x38)
        paint.pathEffect = DashPathEffect(floatArrayOf(3f * scale, 4f * scale), 0f)
        canvas.drawLine(pad, baseY, w - pad, baseY, paint)
        paint.pathEffect = null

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
            intArrayOf(withAlpha(accent, 0x66), withAlpha(accent, 0x18), withAlpha(accent, 0x00)),
            floatArrayOf(0f, 0.62f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawPath(area, paint)

        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.1f * scale
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.color = accent
        canvas.drawPath(line, paint)

        // 末点：外光晕 + 实心圆点
        val lx = xs[n - 1]
        val ly = ys[n - 1]
        paint.style = Paint.Style.FILL
        paint.color = withAlpha(accent, 0x3D)
        canvas.drawCircle(lx, ly, 5.2f * scale, paint)
        paint.color = accent
        canvas.drawCircle(lx, ly, 2.6f * scale, paint)
        return bitmap
    }
}

private fun withAlpha(color: Int, alpha: Int): Int =
    (color and 0x00FFFFFF) or ((alpha.coerceIn(0, 255)) shl 24)
