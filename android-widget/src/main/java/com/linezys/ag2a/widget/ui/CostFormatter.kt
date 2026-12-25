package com.linezys.ag2a.widget.ui

import kotlin.math.floor

/** 费用/数字格式化，复刻上游报表前端口径。 */
object CostFormatter {

    /**
     * 预估费用：costUsd 为美元；currency=cny 且汇率>0 → ¥=costUsd×汇率，否则 $。
     * 精度分级与前端 be()/R() 一致：0→"¥0"；≥100→0位；≥1→2位；≥0.01→3位；else→4位。
     */
    fun cost(costUsd: Double, currency: String, exchangeRate: Double): String {
        if (!costUsd.isFinite() || costUsd < 0) return "—"
        val cny = currency == "cny" && exchangeRate > 0
        val v = if (cny) costUsd * exchangeRate else costUsd
        val sym = if (cny) "¥" else "$"
        return when {
            v == 0.0 -> "${sym}0"
            v >= 100 -> "$sym${floor(v).toLong()}"
            v >= 1 -> "$sym${"%.2f".format(v)}"
            v >= 0.01 -> "$sym${"%.3f".format(v)}"
            else -> "$sym${"%.4f".format(v)}"
        }
    }

    /** Token 数缩写：亿 / 万 / 原值。 */
    fun compact(n: Long): String = when {
        n >= 100_000_000 -> trim(n / 100_000_000.0) + "亿"
        n >= 10_000 -> trim(n / 10_000.0) + "万"
        else -> n.toString()
    }

    private fun trim(v: Double): String =
        if (v >= 100) v.toLong().toString() else "%.1f".format(v)

    fun percent(successful: Long, requests: Long): String =
        if (requests <= 0) "—" else "%.1f%%".format(successful.toDouble() / requests * 100)
}