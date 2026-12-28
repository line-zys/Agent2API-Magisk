package com.linezys.ag2a.widget.ui

import java.util.Locale
import kotlin.math.floor

/** 费用/数字格式化（对齐上游报表前端口径）。 */
object CostFormatter {

    /**
     * 预估费用：costUsd 为美元；currency=cny 且汇率>0 → ¥=costUsd×汇率，否则 $。
     * 精度分级：0→"¥0"；≥100→0位；≥1→2位；≥0.01→3位；else→4位。
     */
    fun cost(costUsd: Double, currency: String, exchangeRate: Double): String {
        if (!costUsd.isFinite() || costUsd < 0) return "—"
        val cny = currency.equals("cny", ignoreCase = true) && exchangeRate > 0
        val v = if (cny) costUsd * exchangeRate else costUsd
        val sym = if (cny) "¥" else "$"
        return when {
            v == 0.0 -> "${sym}0"
            v >= 100 -> "$sym${floor(v).toLong()}"
            v >= 1 -> "$sym" + String.format(Locale.US, "%.2f", v)
            v >= 0.01 -> "$sym" + String.format(Locale.US, "%.3f", v)
            else -> "$sym" + String.format(Locale.US, "%.4f", v)
        }
    }

    /** Token 数缩写：亿 / 万 / 原值，去掉多余的 .0。 */
    fun compact(n: Long): String = when {
        n >= 100_000_000 -> trim(n / 100_000_000.0) + "亿"
        n >= 10_000 -> trim(n / 10_000.0) + "万"
        else -> n.toString()
    }

    private fun trim(v: Double): String {
        if (v >= 100) return v.toLong().toString()
        val s = String.format(Locale.US, "%.1f", v)
        return if (s.endsWith(".0")) s.dropLast(2) else s
    }

    fun percent(successful: Long, requests: Long): String =
        if (requests <= 0) "—" else String.format(Locale.US, "%.1f%%", successful.toDouble() / requests * 100)

    fun percentRatio(ratio: Double): String =
        if (!ratio.isFinite() || ratio <= 0.0) "—" else String.format(Locale.US, "%.1f%%", ratio * 100)

    fun truncate(s: String, max: Int): String =
        if (s.length <= max) s else s.take((max - 1).coerceAtLeast(0)) + "…"
}
