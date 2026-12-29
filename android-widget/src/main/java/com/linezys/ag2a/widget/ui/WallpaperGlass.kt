package com.linezys.ag2a.widget.ui

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.Log
import android.util.LruCache
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 真·壁纸磨砂底图（方案 B）。
 *
 * RemoteViews / Glance 没有 backdrop blur，拿不到「模糊我背后的东西」这个能力，
 * 所以只能自己取壁纸位图、降采样后做模糊，再当作组件底图画上去。
 * 组件不知道自己在屏幕上的坐标，按中心裁切近似 —— 因为已经重度模糊，对不齐也看不出来。
 *
 * 取不到壁纸（动态壁纸 / 权限不足 / 厂商限制）时返回 null，调用方回退到
 * 「取色 + 高覆盖底色」的方案 A，绝不因为拿不到壁纸就变成一坨透明。
 */
object WallpaperGlass {
    private const val TAG = "Ag2aGlass"

    /** 与 WidgetBackdropRenderer 同一上限：ARGB 70k 像素 ≈ 280KB，躲开 Binder 事务上限。 */
    private const val MAX_PIXELS = 70_000f

    private val cache = LruCache<String, Bitmap>(4)

    @Volatile
    var lastMode: String = "未渲染"
        private set

    /** 取壁纸位图失败的原因（SecurityException = 需要授权）。 */
    @Volatile
    var lastDrawableError: String? = null
        private set

    /** 取壁纸主色失败的原因；getWallpaperColors 也可能被 ROM 拦。 */
    @Volatile
    var lastSeedError: String? = null
        private set

    /** 读取壁纸位图所需的权限；已授予时返回 null。 */
    fun missingPermission(context: Context): String? {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            android.Manifest.permission.READ_MEDIA_IMAGES
        } else {
            android.Manifest.permission.READ_EXTERNAL_STORAGE
        }
        val granted = androidx.core.content.ContextCompat.checkSelfPermission(context, perm) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        return if (granted) null else perm
    }

    /** 壁纸主色（API 27+，免权限）。用于把玻璃底色染成壁纸的色调。 */
    fun seedColor(context: Context): Int? = try {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) {
            null
        } else {
            WallpaperManager.getInstance(context)
                .getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
                ?.primaryColor?.toArgb()
        }
    } catch (t: Throwable) {
        Log.i(TAG, "取壁纸主色失败：${t.javaClass.simpleName}")
        lastSeedError = t.javaClass.simpleName
        null
    }

    fun render(context: Context, wDp: Float, hDp: Float, radiusDp: Float): Bitmap? {
        val density = context.resources.displayMetrics.density
        var bw = (wDp.coerceAtLeast(1f) * density).roundToInt().coerceAtLeast(1)
        var bh = (hDp.coerceAtLeast(1f) * density).roundToInt().coerceAtLeast(1)
        val area = bw.toFloat() * bh.toFloat()
        if (area > MAX_PIXELS) {
            val k = sqrt(MAX_PIXELS / area)
            bw = (bw * k).roundToInt().coerceAtLeast(1)
            bh = (bh * k).roundToInt().coerceAtLeast(1)
        }
        val wm = try {
            WallpaperManager.getInstance(context)
        } catch (t: Throwable) {
            lastMode = "回退：取色（WallpaperManager 不可用）"
            return null
        }
        val wallId = try {
            wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM)
        } catch (t: Throwable) {
            -1
        }
        val key = "$wallId:$bw:$bh:$radiusDp"
        cache.get(key)?.let { return it }

        val drawable: Drawable? = try {
            wm.drawable
        } catch (t: Throwable) {
            Log.i(TAG, "取壁纸位图失败：${t.javaClass.simpleName}: ${t.message}")
            lastDrawableError = t.javaClass.simpleName
            null
        }
        if (drawable == null) {
            lastMode = "回退：取色（拿不到壁纸位图" +
                (lastDrawableError?.let { " · $it" } ?: "") + "）"
            return null
        }

        return try {
            val small = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(small)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            // 玻璃会提饱和：模糊后颜色发灰，补一点饱和度才像透过玻璃看东西
            val cm = ColorMatrix().apply { setSaturation(1.35f) }
            cm.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        0.92f, 0f, 0f, 0f, 0f,
                        0f, 0.92f, 0f, 0f, 0f,
                        0f, 0f, 0.92f, 0f, 0f,
                        0f, 0f, 0f, 1f, 0f,
                    )
                )
            )
            paint.colorFilter = ColorMatrixColorFilter(cm)
            drawCenterCrop(canvas, drawable, RectF(0f, 0f, bw.toFloat(), bh.toFloat()), paint)

            val pixels = IntArray(bw * bh)
            small.getPixels(pixels, 0, bw, 0, 0, bw, bh)
            val radius = max(2, min(bw, bh) / 12)
            // 三次盒式模糊 ≈ 高斯，O(n) 每趟，70k 像素上开销可忽略
            repeat(3) { boxBlur(pixels, bw, bh, radius) }
            small.setPixels(pixels, 0, bw, 0, 0, bw, bh)

            roundCorners(small, radiusDp * (bw / wDp.coerceAtLeast(1f)))
            cache.put(key, small)
            lastMode = "壁纸模糊已启用"
            small
        } catch (t: Throwable) {
            Log.i(TAG, "渲染壁纸底图失败：${t.javaClass.simpleName}: ${t.message}")
            lastMode = "回退：取色（渲染失败）"
            null
        }
    }

    private fun centerCrop(sw: Int, sh: Int, dw: Float, dh: Float): Rect {
        if (sw <= 0 || sh <= 0) return Rect(0, 0, max(1, sw), max(1, sh))
        val scale = max(dw / sw, dh / sh)
        val cw = min(sw.toFloat(), dw / scale).roundToInt().coerceAtLeast(1)
        val ch = min(sh.toFloat(), dh / scale).roundToInt().coerceAtLeast(1)
        val left = ((sw - cw) / 2f).roundToInt()
        val top = ((sh - ch) / 2f).roundToInt()
        return Rect(left, top, left + cw, top + ch)
    }

    private fun drawCenterCrop(canvas: Canvas, d: Drawable, dst: RectF, paint: Paint) {
        if (d is BitmapDrawable && d.bitmap != null) {
            val b = d.bitmap
            canvas.drawBitmap(b, centerCrop(b.width, b.height, dst.width(), dst.height()), dst, paint)
            return
        }
        val iw = if (d.intrinsicWidth > 0) d.intrinsicWidth else canvas.width
        val ih = if (d.intrinsicHeight > 0) d.intrinsicHeight else canvas.height
        val src = centerCrop(iw, ih, dst.width(), dst.height())
        val sx = dst.width() / src.width()
        val sy = dst.height() / src.height()
        val save = canvas.save()
        canvas.clipRect(dst)
        canvas.translate(dst.left - src.left * sx, dst.top - src.top * sy)
        canvas.scale(sx, sy)
        d.setBounds(0, 0, iw, ih)
        d.draw(canvas)
        canvas.restoreToCount(save)
    }

    private fun roundCorners(bitmap: Bitmap, radius: Float) {
        val canvas = Canvas(bitmap)
        val path = Path().apply {
            addRoundRect(
                RectF(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat()),
                radius, radius, Path.Direction.CW,
            )
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        }
        canvas.drawPath(path, paint)
    }

    /** 滑动窗口盒式模糊：先横向 src→tmp，再纵向 tmp→src。边缘用 clamp 取样。 */
    private fun boxBlur(px: IntArray, w: Int, h: Int, r: Int) {
        if (r < 1 || w < 2 || h < 2) return
        val tmp = IntArray(px.size)
        val n = 2 * r + 1
        for (y in 0 until h) {
            val row = y * w
            var a = 0
            var rr = 0
            var gg = 0
            var bb = 0
            for (i in -r..r) {
                val c = px[row + i.coerceIn(0, w - 1)]
                a += c ushr 24
                rr += (c shr 16) and 0xFF
                gg += (c shr 8) and 0xFF
                bb += c and 0xFF
            }
            for (x in 0 until w) {
                tmp[row + x] = ((a / n) shl 24) or ((rr / n) shl 16) or ((gg / n) shl 8) or (bb / n)
                val co = px[row + (x - r).coerceIn(0, w - 1)]
                val ci = px[row + (x + r + 1).coerceIn(0, w - 1)]
                a += (ci ushr 24) - (co ushr 24)
                rr += ((ci shr 16) and 0xFF) - ((co shr 16) and 0xFF)
                gg += ((ci shr 8) and 0xFF) - ((co shr 8) and 0xFF)
                bb += (ci and 0xFF) - (co and 0xFF)
            }
        }
        for (x in 0 until w) {
            var a = 0
            var rr = 0
            var gg = 0
            var bb = 0
            for (i in -r..r) {
                val c = tmp[i.coerceIn(0, h - 1) * w + x]
                a += c ushr 24
                rr += (c shr 16) and 0xFF
                gg += (c shr 8) and 0xFF
                bb += c and 0xFF
            }
            for (y in 0 until h) {
                px[y * w + x] = ((a / n) shl 24) or ((rr / n) shl 16) or ((gg / n) shl 8) or (bb / n)
                val co = tmp[(y - r).coerceIn(0, h - 1) * w + x]
                val ci = tmp[(y + r + 1).coerceIn(0, h - 1) * w + x]
                a += (ci ushr 24) - (co ushr 24)
                rr += ((ci shr 16) and 0xFF) - ((co shr 16) and 0xFF)
                gg += ((ci shr 8) and 0xFF) - ((co shr 8) and 0xFF)
                bb += (ci and 0xFF) - (co and 0xFF)
            }
        }
    }
}
