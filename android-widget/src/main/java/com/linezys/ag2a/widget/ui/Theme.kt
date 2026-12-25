package com.linezys.ag2a.widget.ui

import androidx.glance.unit.ColorProvider
import com.linezys.ag2a.widget.R

/** 设计 token 映射（res/values/colors.xml + values-night，取自手机面板 --fc-*）。 */
object Theme {
    val page = ColorProvider(R.color.w_page)
    val card = ColorProvider(R.color.w_card)
    val block = ColorProvider(R.color.w_block)
    val inset = ColorProvider(R.color.w_inset)
    val text = ColorProvider(R.color.w_text)
    val textSecondary = ColorProvider(R.color.w_text_secondary)
    val textTertiary = ColorProvider(R.color.w_text_tertiary)
    val primary = ColorProvider(R.color.w_primary)
    val onPrimary = ColorProvider(R.color.w_on_primary)
    val primarySoft = ColorProvider(R.color.w_primary_soft)
    val success = ColorProvider(R.color.w_success)
    val warning = ColorProvider(R.color.w_warning)
    val danger = ColorProvider(R.color.w_danger)
}