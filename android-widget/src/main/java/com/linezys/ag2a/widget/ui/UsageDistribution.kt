package com.linezys.ag2a.widget.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.linezys.ag2a.widget.R
import com.linezys.ag2a.widget.data.WidgetState

/** 一个用量分布扇区/列表项。fraction ∈ [0,1]。 */
data class UsageSlice(
    val label: String,
    val tokens: Long,
    val fraction: Double,
    val colorRes: Int,
)

object UsageSlices {
    private val palette = intArrayOf(
        R.color.w_chart_1,
        R.color.w_chart_2,
        R.color.w_chart_3,
        R.color.w_chart_4,
        R.color.w_chart_5,
    )

    /**
     * 从 summary.models（已按 tokens 降序）生成用量分布：
     * 取头部模型，若与总 Token 有 >=1% 的差额则补“其他”，最多 maxSlices 项。
     */
    fun build(state: WidgetState, maxSlices: Int = 5): List<UsageSlice> {
        val limit = maxSlices.coerceAtLeast(1)
        val models = state.topModels.filter { it.tokens > 0 }
        if (models.isEmpty()) return emptyList()
        val total = maxOf(state.tokens, models.sumOf { it.tokens })
        if (total <= 0L) return emptyList()

        var direct = models.take(limit)
        var rest = (total - direct.sumOf { it.tokens }).coerceAtLeast(0L)
        if (rest.toDouble() / total >= 0.01 && direct.size >= limit && limit > 1) {
            direct = models.take(limit - 1)
            rest = (total - direct.sumOf { it.tokens }).coerceAtLeast(0L)
        }

        val slices = mutableListOf<UsageSlice>()
        direct.forEachIndexed { index, row ->
            slices.add(
                UsageSlice(
                    label = row.label,
                    tokens = row.tokens,
                    fraction = row.tokens.toDouble() / total,
                    colorRes = palette[index % palette.size],
                )
            )
        }
        if (rest > 0L && rest.toDouble() / total >= 0.01 && slices.size < limit) {
            slices.add(
                UsageSlice(
                    label = "其他",
                    tokens = rest,
                    fraction = rest.toDouble() / total,
                    colorRes = R.color.w_chart_other,
                )
            )
        }
        return slices
    }
}

/** 用 Android Canvas 在内存中绘制环形占比图，再交给 Glance Image 显示。 */
object DonutRenderer {
    private const val BITMAP_PX = 256

    fun render(context: Context, slices: List<UsageSlice>): Bitmap {
        val size = BITMAP_PX
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val stroke = size * 0.17f
        val inset = stroke / 2f + size * 0.025f
        val rect = RectF(inset, inset, size - inset, size - inset)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = stroke
            strokeCap = Paint.Cap.BUTT
        }

        if (slices.isEmpty()) {
            paint.color = context.getColor(R.color.w_inset)
            canvas.drawArc(rect, -90f, 360f, false, paint)
            return bmp
        }

        var start = -90f
        slices.forEach { slice ->
            val sweep = (slice.fraction.coerceIn(0.0, 1.0) * 360.0).toFloat()
            if (sweep > 0.6f) {
                val gap = if (slices.size > 1 && sweep > 10f) 2.2f else 0f
                paint.color = context.getColor(slice.colorRes)
                canvas.drawArc(rect, start + gap / 2f, sweep - gap, false, paint)
                start += sweep
            }
        }
        return bmp
    }
}
