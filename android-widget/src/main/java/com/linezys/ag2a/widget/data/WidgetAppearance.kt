package com.linezys.ag2a.widget.data

/** 小组件两套外观风格：石墨玻璃（默认，沿用 v0.6 视觉）与液态玻璃（v0.7 新增）。 */
enum class WidgetLook(val key: String) {
    GRAPHITE("graphite"),
    LIQUID("liquid");

    companion object {
        fun fromKey(key: String?): WidgetLook =
            entries.firstOrNull { it.key == key } ?: GRAPHITE
    }
}

/**
 * 全局外观设置（持久化在 DataStore，App 内切换后立即同步到所有小组件）。
 * liquidOpacity 只作用于液态玻璃：60%–100%，数值越低越清透。
 */
data class WidgetAppearance(
    val look: WidgetLook = WidgetLook.GRAPHITE,
    val liquidOpacity: Int = DEFAULT_OPACITY,
) {
    fun normalized(): WidgetAppearance = copy(liquidOpacity = clampOpacity(liquidOpacity))

    companion object {
        const val MIN_OPACITY = 60
        const val MAX_OPACITY = 100
        const val DEFAULT_OPACITY = 85

        fun clampOpacity(value: Int): Int = value.coerceIn(MIN_OPACITY, MAX_OPACITY)
    }
}
