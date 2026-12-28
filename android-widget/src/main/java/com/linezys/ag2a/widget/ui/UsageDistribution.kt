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

    /** 小于该占比的模型合并进「其他」，保证圆环每个胶囊分段都有足够弧长。 */
    private const val MIN_SLICE_FRACTION = 0.04

    /**
     * 从 summary.models（已按 tokens 降序）生成用量分布（v0.7 口径）：
     * - 占比 < 4% 的模型并入「其他」，不再单独成段；
     * - 头部模型最多 4 个 +「其他」；若「其他」不足 4% 则并入第一名，避免微小扇区；
     * - 仅剩一个模型/全部合并时返回单个 100% 扇区。
     */
    fun build(state: WidgetState, maxSlices: Int = 5): List<UsageSlice> {
        val limit = maxSlices.coerceAtLeast(1)
        val models = state.topModels.filter { it.tokens > 0 }
        if (models.isEmpty()) return emptyList()
        val total = maxOf(state.tokens, models.sumOf { it.tokens })
        if (total <= 0L) return emptyList()

        val modelSlices = models.mapIndexed { index, row ->
            UsageSlice(
                label = prettyModelLabel(row.label),
                tokens = row.tokens,
                fraction = row.tokens.toDouble() / total,
                colorRes = palette[index % palette.size],
            )
        }
        val major = modelSlices.filter { it.fraction >= MIN_SLICE_FRACTION }
        if (major.isEmpty()) {
            return listOf(
                UsageSlice("其他", total, 1.0, R.color.w_chart_other)
            )
        }

        val remainderAll = (total - major.sumOf { it.tokens }).coerceAtLeast(0L)
        val keepCount: Int
        val keepAll: Boolean
        if (major.size < limit) {
            keepCount = major.size
            keepAll = true
        } else if (remainderAll.toDouble() / total < 0.01) {
            keepCount = limit
            keepAll = true
        } else {
            keepCount = limit - 1
            keepAll = false
        }

        val out = major.take(keepCount.coerceAtLeast(1)).toMutableList()
        var rest = (total - out.sumOf { it.tokens }).coerceAtLeast(0L)
        if (!keepAll && limit > 1 && out.size > limit - 1) {
            out.removeAt(out.lastIndex)
            rest = (total - out.sumOf { it.tokens }).coerceAtLeast(0L)
        }
        // 其余（小模型 + 未归因差额）不足 4% 时并入第一名，保持单色阶完整、无微小扇区
        if (rest > 0L && rest.toDouble() / total < MIN_SLICE_FRACTION) {
            val first = out[0]
            val mergedTokens = first.tokens + rest
            out[0] = first.copy(tokens = mergedTokens, fraction = mergedTokens.toDouble() / total)
            rest = 0L
        }
        if (rest > 0L && out.size < limit) {
            out.add(
                UsageSlice(
                    label = "其他",
                    tokens = rest,
                    fraction = rest.toDouble() / total,
                    colorRes = R.color.w_chart_other,
                )
            )
        }
        return out
    }
}

/** 用 Android Canvas 在内存中绘制统一的圆头胶囊分段环形图，再交给 Glance Image 显示。 */
object DonutRenderer {
    private const val BITMAP_PX = 200

    fun render(context: Context, slices: List<UsageSlice>): Bitmap {
        val size = BITMAP_PX
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        // 环宽收窄到 9% 并留出更小的内外边距，让 4% 扇区也能画出完整圆头胶囊而不粘连
        val stroke = size * 0.09f
        val inset = stroke / 2f + size * 0.025f
        val rect = RectF(inset, inset, size - inset, size - inset)
        val cx = size / 2f
        val cy = size / 2f
        val radius = (size - 2f * inset) / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = stroke
            strokeCap = Paint.Cap.BUTT
        }

        // 低对比度底轨
        paint.color = context.getColor(R.color.w_ring_track)
        canvas.drawCircle(cx, cy, radius, paint)

        if (slices.isEmpty()) return bmp

        // 单扇区：画完整圆环，不留缺口
        if (slices.size == 1) {
            paint.color = context.getColor(slices[0].colorRes)
            paint.strokeCap = Paint.Cap.BUTT
            canvas.drawCircle(cx, cy, radius, paint)
            return bmp
        }

        // 多扇区：统一圆头 + 等宽环 + 相同角间距（圆头端帽外扩 capDeg，pad 预留端帽 + 半个 gap）
        val capDeg = Math.toDegrees((stroke / 2f / radius).toDouble()).toFloat()
        val gapDeg = 2.0f
        val pad = capDeg + gapDeg / 2f
        paint.strokeCap = Paint.Cap.ROUND
        var start = -90f
        slices.forEach { slice ->
            val sweep = (slice.fraction.coerceIn(0.0, 1.0) * 360.0).toFloat()
            val pathSweep = (sweep - 2f * pad).coerceAtLeast(0.08f)
            paint.color = context.getColor(slice.colorRes)
            canvas.drawArc(rect, start + pad, pathSweep, false, paint)
            start += sweep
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
