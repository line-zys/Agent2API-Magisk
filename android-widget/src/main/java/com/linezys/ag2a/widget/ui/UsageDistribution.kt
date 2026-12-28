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
                    label = prettyModelLabel(row.label),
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

/** 用 Android Canvas 在内存中绘制 iOS 风格环形占比图，再交给 Glance Image 显示。 */
object DonutRenderer {
    private const val BITMAP_PX = 200

    fun render(context: Context, slices: List<UsageSlice>): Bitmap {
        val size = BITMAP_PX
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val stroke = size * 0.14f
        val inset = stroke / 2f + size * 0.035f
        val rect = RectF(inset, inset, size - inset, size - inset)
        val cx = size / 2f
        val cy = size / 2f
        val radius = (size - 2f * inset) / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = stroke
            strokeCap = Paint.Cap.ROUND
        }

        // 底轨
        paint.color = context.getColor(R.color.w_ring_track)
        canvas.drawCircle(cx, cy, radius, paint)

        if (slices.isEmpty()) return bmp

        // 圆头端帽会向外延伸半个线宽，大扇区预留 capDeg 的余量，小扇区回退为平头避免重叠
        val capDeg = Math.toDegrees((stroke / 2f / radius).toDouble()).toFloat()
        var start = -90f
        slices.forEach { slice ->
            val sweep = (slice.fraction.coerceIn(0.0, 1.0) * 360.0).toFloat()
            if (sweep > 0.5f) {
                paint.color = context.getColor(slice.colorRes)
                if (slices.size == 1) {
                    if (sweep >= 359.0f) {
                        paint.strokeCap = Paint.Cap.ROUND
                        canvas.drawArc(rect, -90f, 359.9f, false, paint)
                    } else {
                        val capPad = (capDeg * 0.5f).coerceAtMost(sweep * 0.2f)
                        paint.strokeCap = Paint.Cap.ROUND
                        canvas.drawArc(rect, start + capPad, sweep - 2f * capPad, false, paint)
                    }
                } else if (sweep > capDeg * 2f + 4f) {
                    val gap = 1.6f
                    val pad = capDeg + gap / 2f
                    paint.strokeCap = Paint.Cap.ROUND
                    canvas.drawArc(rect, start + pad, sweep - 2f * pad, false, paint)
                } else {
                    val gap = minOf(1.2f, sweep * 0.25f)
                    paint.strokeCap = Paint.Cap.BUTT
                    canvas.drawArc(rect, start + gap / 2f, (sweep - gap).coerceAtLeast(0.5f), false, paint)
                }
                start += sweep
            }
        }
        return bmp
    }
}

private val MODEL_PREFIXES = listOf(
    "sn-" to "",
    "deepseek-" to "DS ",
    "claude-" to "Claude ",
    "gpt-" to "GPT-",
    "gemini-" to "Gemini ",
    "qwen-" to "Qwen ",
    "glm-" to "GLM-",
    "kimi-" to "Kimi ",
    "llama-" to "Llama ",
    "grok-" to "Grok ",
    "mistral-" to "Mistral ",
)

/**
 * 模型名紧凑化：去掉 provider 路径与 "sn-" 前缀，常见家族用短前缀，
 * 让窄列表仍能看清版本号（如 "DS v4.1-flash"）。
 */
fun prettyModelLabel(raw: String): String {
    var s = raw.trim().substringAfterLast('/').trim()
    if (s.isBlank()) return raw.trim()
    var changed = true
    var guard = 0
    while (changed && guard < 4) {
        changed = false
        guard++
        val lower = s.lowercase()
        for ((prefix, short) in MODEL_PREFIXES) {
            if (lower.startsWith(prefix) && s.length > prefix.length + 2) {
                s = short + s.substring(prefix.length)
                if (short.isNotEmpty()) {
                    changed = false
                } else {
                    changed = true
                }
                break
            }
        }
    }
    return s
}
