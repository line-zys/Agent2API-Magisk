package com.linezys.ag2a.widget.ui

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.glance.unit.ColorProvider
import com.linezys.ag2a.widget.R
import com.linezys.ag2a.widget.data.WidgetAppearance
import com.linezys.ag2a.widget.data.WidgetLook
import kotlin.math.roundToInt

/**
 * 单个小组件的渲染调色板：由全局外观（石墨玻璃 / 液态玻璃 + 不透明度）解析而来。
 * 颜色仍按系统浅色/深色解析（石墨直接用 values / values-night 资源，液态按当前模式计算）。
 */
data class WidgetPalette(
    val look: WidgetLook,
    val opacity: Float,
    val text: ColorProvider,
    val textSecondary: ColorProvider,
    val textTertiary: ColorProvider,
    val divider: ColorProvider,
    val primary: ColorProvider,
    val accent: ColorProvider,
    val onPrimary: ColorProvider,
    val primarySoft: ColorProvider,
    val glass: ColorProvider,
    val glassStrong: ColorProvider,
    val inset: ColorProvider,
    val segmentActive: ColorProvider,
    val segmentActiveText: ColorProvider,
    val success: ColorProvider,
    val warning: ColorProvider,
    val danger: ColorProvider,
    // Canvas 渲染使用的 ARGB 值
    val bgTop: Int,
    val bgBottom: Int,
    val glowA: Int,
    val glowB: Int,
    val scrim: Int,
    val edge: Int,
    val ringTrack: Int,
    val textArgb: Int,
    val textSecondaryArgb: Int,
    val accentArgb: Int,
    val heatArgb: IntArray,
    val heatRes: IntArray,
    /** 液态玻璃根背景色（透明玻璃底，原生圆角渲染保证锐利）。 */
    val glassTint: Int,
)

/** 石墨玻璃 / 液态玻璃的调色板工厂。 */
object WidgetPalettes {
    fun of(context: Context, appearance: WidgetAppearance): WidgetPalette = when (appearance.look) {
        WidgetLook.GRAPHITE -> graphite(context, appearance)
        WidgetLook.LIQUID -> liquid(context, appearance)
    }

    private fun graphite(context: Context, appearance: WidgetAppearance): WidgetPalette = WidgetPalette(
        look = WidgetLook.GRAPHITE,
        opacity = 1f,
        text = ColorProvider(R.color.w_text),
        textSecondary = ColorProvider(R.color.w_text_secondary),
        textTertiary = ColorProvider(R.color.w_text_tertiary),
        divider = ColorProvider(R.color.w_divider),
        primary = ColorProvider(R.color.w_primary),
        accent = ColorProvider(R.color.w_primary),
        onPrimary = ColorProvider(R.color.w_on_primary),
        primarySoft = ColorProvider(R.color.w_primary_soft),
        glass = ColorProvider(R.color.w_glass),
        glassStrong = ColorProvider(R.color.w_glass_strong),
        inset = ColorProvider(R.color.w_inset),
        segmentActive = ColorProvider(R.color.w_segment_active),
        segmentActiveText = ColorProvider(R.color.w_segment_active_text),
        success = ColorProvider(R.color.w_success),
        warning = ColorProvider(R.color.w_warning),
        danger = ColorProvider(R.color.w_danger),
        bgTop = context.getColor(R.color.w_bg_top),
        bgBottom = context.getColor(R.color.w_bg_bottom),
        glowA = context.getColor(R.color.w_bg_glow_a),
        glowB = context.getColor(R.color.w_bg_glow_b),
        scrim = context.getColor(R.color.w_bg_scrim),
        edge = context.getColor(R.color.w_bg_edge),
        ringTrack = context.getColor(R.color.w_ring_track),
        textArgb = context.getColor(R.color.w_text),
        textSecondaryArgb = context.getColor(R.color.w_text_secondary),
        accentArgb = context.getColor(R.color.w_primary),
        heatArgb = HEAT_RES.map { context.getColor(it) }.toIntArray(),
        heatRes = HEAT_RES,
        glassTint = context.getColor(R.color.w_bg_top),
    )

    private fun liquid(context: Context, appearance: WidgetAppearance): WidgetPalette {
        val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val o = appearance.normalized().liquidOpacity / 100f
        return if (night) liquidDark(o) else liquidLight(o)
    }

    private fun liquidDark(o: Float): WidgetPalette {
        val text = argb(1f, 255, 255, 255)
        val text2 = argb(1f, 194, 194, 200)
        val text3 = argb(1f, 142, 142, 149)
        val accent = argb(1f, 90, 176, 255)
        val onPrimary = argb(1f, 8, 10, 14)
        val primarySoft = argb(0.22f, 90, 176, 255)
        // 透明磨砂玻璃：低覆盖烟灰底 + 乳白磨砂雾面（drawable），壁纸清晰透出且细节柔化
        val tintA = 0.12f + 0.28f * o
        val glassA = 0.10f + 0.05f * o
        val glassStrongA = 0.15f + 0.06f * o
        return WidgetPalette(
            look = WidgetLook.LIQUID,
            opacity = o,
            text = fixed(text),
            textSecondary = fixed(text2),
            textTertiary = fixed(text3),
            divider = fixed(argb(0.12f, 235, 235, 245)),
            primary = fixed(accent),
            accent = fixed(accent),
            onPrimary = fixed(onPrimary),
            primarySoft = fixed(primarySoft),
            glass = fixed(argb(glassA, 255, 255, 255)),
            glassStrong = fixed(argb(glassStrongA, 255, 255, 255)),
            inset = fixed(argb(0.24f, 0, 0, 0)),
            segmentActive = fixed(argb(0.92f, 255, 255, 255)),
            segmentActiveText = fixed(argb(1f, 17, 17, 20)),
            success = fixed(argb(1f, 48, 209, 88)),
            warning = fixed(argb(1f, 255, 214, 10)),
            danger = fixed(argb(1f, 255, 69, 58)),
            bgTop = argb(tintA, 46, 48, 54),
            bgBottom = argb(tintA, 46, 48, 54),
            glowA = argb(0.10f * o, 255, 255, 255),
            glowB = argb(0.06f * o, 180, 200, 225),
            scrim = argb(0.16f, 0, 0, 0),
            edge = argb(0.90f, 255, 255, 255),
            ringTrack = argb(0.16f, 255, 255, 255),
            textArgb = text,
            textSecondaryArgb = text2,
            accentArgb = accent,
            heatArgb = LIQUID_HEAT_DARK.map { it.toInt() }.toIntArray(),
            heatRes = HEAT_RES,
            glassTint = argb(tintA, 46, 48, 54),
        )
    }

    private fun liquidLight(o: Float): WidgetPalette {
        val text = argb(1f, 17, 17, 20)
        val text2 = argb(1f, 85, 85, 92)
        val text3 = argb(1f, 138, 138, 146)
        val accent = argb(1f, 10, 122, 255)
        val onPrimary = argb(1f, 255, 255, 255)
        val primarySoft = argb(0.14f, 10, 122, 255)
        val tintA = 0.14f + 0.26f * o
        val glassA = 0.45f + 0.15f * o
        val glassStrongA = 0.58f + 0.15f * o
        return WidgetPalette(
            look = WidgetLook.LIQUID,
            opacity = o,
            text = fixed(text),
            textSecondary = fixed(text2),
            textTertiary = fixed(text3),
            divider = fixed(argb(0.14f, 60, 60, 67)),
            primary = fixed(accent),
            accent = fixed(accent),
            onPrimary = fixed(onPrimary),
            primarySoft = fixed(primarySoft),
            glass = fixed(argb(glassA, 255, 255, 255)),
            glassStrong = fixed(argb(glassStrongA, 255, 255, 255)),
            inset = fixed(argb(0.10f, 60, 60, 67)),
            segmentActive = fixed(argb(0.98f, 255, 255, 255)),
            segmentActiveText = fixed(argb(1f, 17, 17, 20)),
            success = fixed(argb(1f, 36, 138, 61)),
            warning = fixed(argb(1f, 199, 119, 0)),
            danger = fixed(argb(1f, 217, 45, 32)),
            bgTop = argb(tintA, 250, 250, 252),
            bgBottom = argb(tintA, 250, 250, 252),
            glowA = argb(0.20f * o, 255, 255, 255),
            glowB = argb(0.08f * o, 170, 200, 235),
            scrim = argb(0.12f, 248, 248, 250),
            edge = argb(0.92f, 255, 255, 255),
            ringTrack = argb(0.14f, 60, 60, 67),
            textArgb = text,
            textSecondaryArgb = text2,
            accentArgb = accent,
            heatArgb = LIQUID_HEAT_LIGHT.map { it.toInt() }.toIntArray(),
            heatRes = HEAT_RES,
            glassTint = argb(tintA, 250, 250, 252),
        )
    }

    private fun fixed(color: Int): ColorProvider = ColorProvider(ComposeColor(color))

    fun argb(alpha: Float, r: Int, g: Int, b: Int): Int {
        val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt()
        return (a shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
    }

    private val HEAT_RES = intArrayOf(
        R.color.w_heat_0,
        R.color.w_heat_1,
        R.color.w_heat_2,
        R.color.w_heat_3,
        R.color.w_heat_4,
        R.color.w_heat_5,
    )

    /** 液态玻璃色的热力阶（半透明底上更清透）。 */
    private val LIQUID_HEAT_DARK = longArrayOf(
        0xFF1A2A3E, 0xFF1F4A6B, 0xFF2C6E99, 0xFF4599C7, 0xFF74C9EA, 0xFFB6F1FF,
    )
    private val LIQUID_HEAT_LIGHT = longArrayOf(
        0xFFDCE9F8, 0xFFC2DFFF, 0xFF86C0FF, 0xFF4795F2, 0xFF1C6ED6, 0xFF0B4CA6,
    )
}

val LocalWidgetPalette = staticCompositionLocalOf<WidgetPalette> {
    error("WidgetPalette not provided")
}
