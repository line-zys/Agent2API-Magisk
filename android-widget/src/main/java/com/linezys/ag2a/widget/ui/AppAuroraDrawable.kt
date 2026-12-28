package com.linezys.ag2a.widget.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.Drawable
import com.linezys.ag2a.widget.R
import kotlin.math.max

/**
 * App 页面背景：柔和极光渐变 + 三团低饱和环境光。
 * 页面内容用玻璃卡片叠在上面；浅色 / 深色 token 由 values / values-night 解析。
 */
class AppAuroraDrawable(context: Context) : Drawable() {
    private val appContext = context.applicationContext
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        if (w <= 0f || h <= 0f) return
        val top = appContext.getColor(R.color.app_aurora_top)
        val bottom = appContext.getColor(R.color.app_aurora_bottom)
        paint.shader = LinearGradient(
            0f, 0f, w * 0.35f, h,
            top, bottom, Shader.TileMode.CLAMP,
        )
        canvas.drawRect(b, paint)

        val base = max(w, h)
        drawGlow(canvas, w * 0.10f, h * 0.06f, base * 0.62f, appContext.getColor(R.color.app_glow_1))
        drawGlow(canvas, w * 0.96f, h * 0.28f, base * 0.56f, appContext.getColor(R.color.app_glow_2))
        drawGlow(canvas, w * 0.22f, h * 0.90f, base * 0.60f, appContext.getColor(R.color.app_glow_3))
    }

    private fun drawGlow(canvas: Canvas, cx: Float, cy: Float, radius: Float, color: Int) {
        paint.shader = RadialGradient(
            cx, cy, radius.coerceAtLeast(1f),
            color, withAlpha(color, 0), Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, radius.coerceAtLeast(1f), paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
