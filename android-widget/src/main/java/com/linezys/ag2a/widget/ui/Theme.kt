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
    /** 液态玻璃选中区间胶囊用 drawable（半透明白 + 亮边）；石墨为 null 走纯色。 */
    val segmentActiveDrawable: Int? = null,
)

/** 石墨玻璃 / 液态玻璃的调色板工厂。 */
object WidgetPalettes {
    /**
     * @param blurred 壁纸模糊底图是否可用。可用时玻璃可以做得更透（模糊已经消除了
     *   高频细节，文字不会再忽明忽暗）；不可用时必须提高覆盖率兜住可读性。
     * @param seed 壁纸主色，用来把玻璃染成壁纸的色调，让玻璃「长在壁纸上」。
     */
    fun of(
        context: Context,
        appearance: WidgetAppearance,
        blurred: Boolean = false,
        seed: Int? = null,
    ): WidgetPalette = when (appearance.look) {
        WidgetLook.GRAPHITE -> graphite(context, appearance)
        WidgetLook.LIQUID -> liquid(context, appearance, blurred, seed)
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

    private fun liquid(
        context: Context,
        appearance: WidgetAppearance,
        blurred: Boolean,
        seed: Int?,
    ): WidgetPalette {
        val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val o = appearance.normalized().liquidOpacity / 100f
        return if (night) liquidDark(o, blurred, seed) else liquidLight(o, blurred, seed)
    }

    /**
     * 把壁纸主色整形成玻璃底色：保留色相、提饱和、把明度压到目标档。
     * 直接按 RGB 缩放会把色相洗掉（看起来永远是灰的），必须在 HSV 里做。
     */
    private fun shapeSeed(seed: Int, value: Float, satMul: Float): IntArray {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(seed, hsv)
        hsv[1] = (hsv[1] * satMul).coerceIn(0f, 1f)
        hsv[2] = value.coerceIn(0f, 1f)
        val c = android.graphics.Color.HSVToColor(hsv)
        return intArrayOf(
            android.graphics.Color.red(c),
            android.graphics.Color.green(c),
            android.graphics.Color.blue(c),
        )
    }

    /** 深色玻璃底：72% 壁纸色 + 28% 中性深灰，色相明显跟壁纸走。 */
    private fun darkTintRgb(seed: Int?): IntArray {
        val base = intArrayOf(46, 48, 54)
        if (seed == null) return base
        val s = shapeSeed(seed, value = 0.36f, satMul = 1.35f)
        return intArrayOf(
            (base[0] * 0.28f + s[0] * 0.72f).roundToInt().coerceIn(0, 255),
            (base[1] * 0.28f + s[1] * 0.72f).roundToInt().coerceIn(0, 255),
            (base[2] * 0.28f + s[2] * 0.72f).roundToInt().coerceIn(0, 255),
        )
    }

    /** 浅色玻璃底：淡壁纸色 + 近白，保证近黑文字始终可读。 */
    private fun lightTintRgb(seed: Int?): IntArray {
        val base = intArrayOf(250, 250, 252)
        if (seed == null) return base
        val s = shapeSeed(seed, value = 0.97f, satMul = 0.45f)
        return intArrayOf(
            (base[0] * 0.62f + s[0] * 0.38f).roundToInt().coerceIn(0, 255),
            (base[1] * 0.62f + s[1] * 0.38f).roundToInt().coerceIn(0, 255),
            (base[2] * 0.62f + s[2] * 0.38f).roundToInt().coerceIn(0, 255),
        )
    }

    private fun liquidDark(o: Float, blurred: Boolean, seed: Int?): WidgetPalette {
        val text = argb(1f, 255, 255, 255)
        // 底面变透之后，次要/三级文字必须自己提亮：原来 #C2C2C8 / #8E8E95 在
        // 未模糊的亮壁纸上对比不足 3:1。透明度是用户要的，可读性靠文字和局部卡片补。
        val text2 = argb(1f, 214, 214, 222)
        val text3 = argb(1f, 178, 178, 188)
        val accent = argb(1f, 90, 176, 255)
        val onPrimary = argb(1f, 8, 10, 14)
        val primarySoft = argb(0.22f, 90, 176, 255)
        // 目标观感：透明磨砂玻璃，而不是一块灰板。
        // 有壁纸模糊时细节已被抹平，底色可以非常淡，壁纸的颜色直接透上来。
        // 没有模糊时仍要兜住可读性，但不再拉到近全不透明（原来 100% → 95%，
        // 看起来就是一块实心灰亚克力）；现在最高 ~64%，配合颗粒做磨砂。
        val tintA = if (blurred) 0.10f + 0.16f * o else 0.34f + 0.30f * o
        // 内容区不再叠厚玻璃：三层同色半透明叠加会糊成一坨灰，改成极淡的分区暗示
        // 内容卡片局部加一点覆盖：数字/模型名所在的区域比整块玻璃更实，
        // 既保住整体透明感，又让文字有稳定的底。
        val glassA = 0.10f + 0.05f * o
        val glassStrongA = 0.14f + 0.06f * o
        val tint = darkTintRgb(seed)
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
            segmentActive = fixed(argb(0.30f, 255, 255, 255)),
            segmentActiveText = fixed(text),
            segmentActiveDrawable = R.drawable.liquid_segment_active,
            success = fixed(argb(1f, 48, 209, 88)),
            warning = fixed(argb(1f, 255, 214, 10)),
            danger = fixed(argb(1f, 255, 69, 58)),
            bgTop = argb(tintA, tint[0], tint[1], tint[2]),
            bgBottom = argb(tintA, tint[0], tint[1], tint[2]),
            glowA = argb(0.10f * o, 255, 255, 255),
            glowB = argb(0.06f * o, 180, 200, 225),
            scrim = argb(0.22f, 0, 0, 0),
            edge = argb(0.90f, 255, 255, 255),
            ringTrack = argb(0.16f, 255, 255, 255),
            textArgb = text,
            textSecondaryArgb = text2,
            accentArgb = accent,
            heatArgb = LIQUID_HEAT_DARK.map { it.toInt() }.toIntArray(),
            heatRes = HEAT_RES,
            glassTint = argb(tintA, tint[0], tint[1], tint[2]),
        )
    }

    private fun liquidLight(o: Float, blurred: Boolean, seed: Int?): WidgetPalette {
        val text = argb(1f, 17, 17, 20)
        // 同理：浅色底面变透后，次要文字要压深才扛得住暗壁纸。
        val text2 = argb(1f, 66, 66, 74)
        val text3 = argb(1f, 106, 106, 116)
        val accent = argb(1f, 10, 122, 255)
        val onPrimary = argb(1f, 255, 255, 255)
        val primarySoft = argb(0.14f, 10, 122, 255)
        // 浅色模式文字是近黑：底面必须够亮，覆盖率不能像深色那样压得很低，
        // 但同样整体下调一档，避免变成一张白纸贴在壁纸上。
        val tintA = if (blurred) 0.42f + 0.20f * o else 0.58f + 0.20f * o
        val glassA = 0.30f + 0.12f * o
        val glassStrongA = 0.40f + 0.12f * o
        val tint = lightTintRgb(seed)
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
            segmentActiveDrawable = R.drawable.liquid_segment_active,
            success = fixed(argb(1f, 36, 138, 61)),
            warning = fixed(argb(1f, 199, 119, 0)),
            danger = fixed(argb(1f, 217, 45, 32)),
            bgTop = argb(tintA, tint[0], tint[1], tint[2]),
            bgBottom = argb(tintA, tint[0], tint[1], tint[2]),
            glowA = argb(0.20f * o, 255, 255, 255),
            glowB = argb(0.08f * o, 170, 200, 235),
            scrim = argb(0.18f, 248, 248, 250),
            edge = argb(0.92f, 255, 255, 255),
            ringTrack = argb(0.14f, 60, 60, 67),
            textArgb = text,
            textSecondaryArgb = text2,
            accentArgb = accent,
            heatArgb = LIQUID_HEAT_LIGHT.map { it.toInt() }.toIntArray(),
            heatRes = HEAT_RES,
            glassTint = argb(tintA, tint[0], tint[1], tint[2]),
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
