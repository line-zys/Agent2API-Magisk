package com.linezys.ag2a.widget.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import com.linezys.ag2a.widget.data.WidgetAppearance
import com.linezys.ag2a.widget.data.WidgetLook
import kotlin.math.min

/**
 * 外观风格卡片里的小组件实时预览：
 * 复用小组件同一套底板渲染与 Canvas 绘制，切换风格 / 拖动透明度时立即重绘。
 * 底板 Bitmap 与 Paint/Typeface 做复用缓存，避免滑杆连续拖动时每帧分配造成掉帧。
 */
class StylePreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private data class BackdropKey(
        val width: Int,
        val height: Int,
        val look: WidgetLook,
        val opacity: Int,
        val night: Boolean,
        val blurred: Boolean,
        val seed: Int?,
    )

    private var look: WidgetLook = WidgetLook.GRAPHITE
    private var opacity: Int = WidgetAppearance.DEFAULT_OPACITY

    /**
     * 预览必须反映**本机实际**能达到的效果：授权成功且能取到壁纸时才是低覆盖 + 壁纸染色，
     * 否则桌面走的是高覆盖中性回退。以前预览恒用默认参数，与桌面实物不一致。
     */
    var blurAvailable: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }
    var glassSeed: Int? = null
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private var cachedBackdrop: Bitmap? = null
    private var cachedKey: BackdropKey? = null

    private val scenePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tokenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val costPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val boldTypeface = Typeface.create("sans-serif", Typeface.BOLD)
    private val sceneClip = Path()
    private val sceneRect = RectF()
    private val ringRect = RectF()
    private val cellRect = RectF()

    fun setAppearance(look: WidgetLook, opacity: Int) {
        // 石墨玻璃不使用透明度参数：滑杆变化时不要重绘石墨预览
        val effectiveOpacity = if (look == WidgetLook.GRAPHITE) {
            WidgetAppearance.DEFAULT_OPACITY
        } else {
            WidgetAppearance.clampOpacity(opacity)
        }
        if (this.look == look && this.opacity == effectiveOpacity) return
        this.look = look
        this.opacity = effectiveOpacity
        invalidate()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        cachedBackdrop?.recycle()
        cachedBackdrop = null
        cachedKey = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val density = resources.displayMetrics.density
        val wDp = w / density
        val hDp = h / density
        val appearance = WidgetAppearance(look, WidgetAppearance.clampOpacity(opacity))
        val palette = WidgetPalettes.of(context, appearance, blurAvailable, glassSeed)
        val radiusDp = (min(wDp, hDp) * 0.18f).coerceIn(8f, 18f)
        val radiusPx = radiusDp * density
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

        // 预览底板：先画一张模拟壁纸（深蓝海面 + 暖光），让清透玻璃的效果在 App 内真实可见
        sceneClip.reset()
        sceneClip.addRoundRect(0f, 0f, w, h, radiusPx, radiusPx, Path.Direction.CW)
        scenePaint.shader = null
        canvas.save()
        canvas.clipPath(sceneClip)
        if (night) {
            scenePaint.shader = LinearGradient(
                0f, 0f, w, h,
                intArrayOf(0xFF16324E.toInt(), 0xFF3E6B86.toInt(), 0xFFD7B48A.toInt()),
                floatArrayOf(0f, 0.56f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, w, h, scenePaint)
            scenePaint.shader = RadialGradient(
                w * 0.78f, h * 0.20f, w * 0.55f,
                0x66FFF2D8, 0x00FFF2D8, Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(w * 0.78f, h * 0.20f, w * 0.55f, scenePaint)
            scenePaint.shader = RadialGradient(
                w * 0.16f, h * 0.86f, w * 0.62f,
                0x55245A7A, 0x00245A7A, Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(w * 0.16f, h * 0.86f, w * 0.62f, scenePaint)
        } else {
            scenePaint.shader = LinearGradient(
                0f, 0f, w, h,
                intArrayOf(0xFFB9D8F0.toInt(), 0xFFEAF4FF.toInt(), 0xFFF6D9B8.toInt()),
                floatArrayOf(0f, 0.56f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, w, h, scenePaint)
            scenePaint.shader = RadialGradient(
                w * 0.78f, h * 0.20f, w * 0.55f,
                0x80FFFFFF.toInt(), 0x00FFFFFF, Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(w * 0.78f, h * 0.20f, w * 0.55f, scenePaint)
            scenePaint.shader = RadialGradient(
                w * 0.16f, h * 0.86f, w * 0.62f,
                0x445B8FBF, 0x005B8FBF, Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(w * 0.16f, h * 0.86f, w * 0.62f, scenePaint)
        }
        canvas.restore()

        val key = BackdropKey(width, height, look, opacity, night, blurAvailable, glassSeed)
        val backdrop = if (cachedKey == key && cachedBackdrop != null) {
            cachedBackdrop!!
        } else {
            cachedBackdrop?.recycle()
            val created = WidgetBackdropRenderer.render(
                context = context,
                wDp = wDp,
                hDp = hDp,
                radiusDp = radiusDp,
                palette = palette,
                maxPixels = 90_000f,
            )
            cachedBackdrop = created
            cachedKey = key
            created
        }
        sceneRect.set(0f, 0f, w, h)
        canvas.drawBitmap(backdrop, null, sceneRect, bitmapPaint)

        val padX = w * 0.085f

        // 品牌点 + 标题条
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = palette.accentArgb
        val dotR = maxOf(1.5f * density, h * 0.032f)
        canvas.drawCircle(padX + dotR, h * 0.15f, dotR, paint)
        paint.color = withAlpha(palette.textSecondaryArgb, 0xAA)
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = maxOf(1.4f * density, h * 0.028f)
        canvas.drawLine(
            padX + dotR * 2f + 4f * density,
            h * 0.15f,
            padX + dotR * 2f + w * 0.20f,
            h * 0.15f,
            paint,
        )

        // 主数字 + 费用
        tokenPaint.color = palette.textArgb
        tokenPaint.textSize = h * 0.27f
        tokenPaint.typeface = boldTypeface
        canvas.drawText("12.4万", padX, h * 0.53f, tokenPaint)
        costPaint.color = palette.accentArgb
        costPaint.textSize = h * 0.13f
        costPaint.typeface = boldTypeface
        canvas.drawText("预估 ¥3.86", padX, h * 0.70f, costPaint)

        // 右侧迷你环：三段占比
        val ringCx = w - padX - h * 0.22f
        val ringCy = h * 0.34f
        val ringR = h * 0.15f
        val ringStroke = h * 0.065f
        ringPaint.shader = null
        ringPaint.style = Paint.Style.STROKE
        ringPaint.strokeWidth = ringStroke
        ringPaint.strokeCap = Paint.Cap.ROUND
        ringPaint.color = withAlpha(palette.textArgb, 0x26)
        canvas.drawCircle(ringCx, ringCy, ringR, ringPaint)
        ringRect.set(ringCx - ringR, ringCy - ringR, ringCx + ringR, ringCy + ringR)
        val arcs = floatArrayOf(46f, 30f, 20f)
        val colors = intArrayOf(palette.heatArgb[5], palette.heatArgb[4], palette.heatArgb[3])
        var start = -90f
        for (i in arcs.indices) {
            ringPaint.color = colors[i]
            val sweep = arcs[i] * 2.3f
            canvas.drawArc(ringRect, start, sweep, false, ringPaint)
            start += sweep + 14f
        }

        // 底部月度热力小方块（7 列 x 2 行示意）
        val cols = 7
        val gap = w * 0.012f
        val cellW = (w - padX * 2f - gap * (cols - 1)) / cols
        val cellH = h * 0.055f
        val top = h * 0.82f
        val levels = intArrayOf(0, 2, 4, 1, 3, 5, 2, 1, 4, 2, 5, 3, 0, 2)
        cellPaint.shader = null
        cellPaint.style = Paint.Style.FILL
        for (i in 0 until cols * 2) {
            val row = i / cols
            val col = i % cols
            cellPaint.color = palette.heatArgb[levels[i]]
            val left = padX + col * (cellW + gap)
            val t = top + row * (cellH + gap * 0.8f)
            cellRect.set(left, t, left + cellW, t + cellH)
            canvas.drawRoundRect(cellRect, cellH * 0.35f, cellH * 0.35f, cellPaint)
        }
    }
}
