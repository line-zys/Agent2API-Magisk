package com.linezys.ag2a.widget.ui

import androidx.glance.unit.ColorProvider
import com.linezys.ag2a.widget.R

/**
 * iOS 风格设计 token 映射（res/values/colors.xml + values-night）。
 * 深色为石墨玻璃 + 午夜蓝/青绿微光；浅色为珍珠白渐变 + 淡蓝/暖橙微光。
 */
object Theme {
    // 兼容旧调用
    val page = ColorProvider(R.color.w_page)
    val card = ColorProvider(R.color.w_card)
    val block = ColorProvider(R.color.w_block)
    val inset = ColorProvider(R.color.w_inset)

    val text = ColorProvider(R.color.w_text)
    val textSecondary = ColorProvider(R.color.w_text_secondary)
    val textTertiary = ColorProvider(R.color.w_text_tertiary)
    val divider = ColorProvider(R.color.w_divider)

    val primary = ColorProvider(R.color.w_primary)
    val accent = ColorProvider(R.color.w_primary)
    val onPrimary = ColorProvider(R.color.w_on_primary)
    val primarySoft = ColorProvider(R.color.w_primary_soft)

    val glass = ColorProvider(R.color.w_glass)
    val glassStrong = ColorProvider(R.color.w_glass_strong)
    val segmentActive = ColorProvider(R.color.w_segment_active)
    val segmentActiveText = ColorProvider(R.color.w_segment_active_text)

    val success = ColorProvider(R.color.w_success)
    val warning = ColorProvider(R.color.w_warning)
    val danger = ColorProvider(R.color.w_danger)
}
