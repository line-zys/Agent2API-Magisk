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
import com.linezys.ag2a.widget.updateAllWidgets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Collections
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 真·壁纸磨砂底图。
 *
 * RemoteViews / Glance 没有 backdrop blur，只能自己取壁纸、降采样后模糊再当底图画上去。
 * 组件拿不到自己的屏幕坐标，按中心裁切近似 —— 重度模糊后对不齐不可见。
 *
 * 三条硬约束（都是审查踩出来的）：
 * 1) **缓存像素而不是 Bitmap**：Bitmap 交给 RemoteViews 后宿主可能回收，复用同一实例会
 *    "trying to use a recycled bitmap" 崩溃。这里缓存 IntArray，每次调用新建 Bitmap。
 * 2) **composition 里绝不阻塞**：render() 命中缓存才同步返回；未命中一律异步算完再请求重绘，
 *    避免在 Glance composition（可能是主线程）里解码整张壁纸 + 三趟模糊。
 * 3) **不共享可变的诊断状态**：失败原因随 [Probe] 返回，调用方自己持有。
 */
object WallpaperGlass {
    private const val TAG = "Ag2aGlass"

    /** 与 WidgetBackdropRenderer 同上限：ARGB 70k 像素 ≈ 280KB，躲开 Binder 事务上限。 */
    private const val MAX_PIXELS = 70_000f

    /** 缓存模糊后的像素（不含 Bitmap），按字节淘汰，上限 1.5MB。 */
    private class Frost(val pixels: IntArray, val w: Int, val h: Int)

    // 2.5MB ≈ 9 份 70k 像素底图：够覆盖多种组件尺寸，避免工作集超容量时
    // 「算完→淘汰→重组又未命中」来回抖动
    private val cache = object : LruCache<String, Frost>(2_500_000) {
        override fun sizeOf(key: String, value: Frost): Int = value.pixels.size * 4
    }

    /**
     * 算过但失败的 key → 失败时刻。
     * ⛔ 必须带 TTL：以前是永久黑名单，只有 App 内授权按钮会 invalidate()。
     *    用户直接在系统设置里授权、或动态壁纸临时取不到图后来恢复，桌面会一直
     *    停在不透明回退态直到进程重启。现在过期自动重试。
     */
    private val failed: MutableMap<String, Long> =
        Collections.synchronizedMap(object : LinkedHashMap<String, Long>() {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean = size > 64
        })

    private const val FAILED_TTL_MS = 60_000L

    private fun isFailed(key: String): Boolean {
        val at = failed[key] ?: return false
        if (android.os.SystemClock.elapsedRealtime() - at < FAILED_TTL_MS) return true
        failed.remove(key)
        return false
    }

    /** 上限在**写入时**生效：以前把清理写在 compute() 里，持续失败根本进不去，清理是死逻辑。 */
    private fun markFailed(key: String) {
        failed[key] = android.os.SystemClock.elapsedRealtime()
    }

    /** 正在算的 key：避免同一 key 在算完前被多次重组重复触发。 */
    private val inFlight: MutableSet<String> = Collections.synchronizedSet(HashSet<String>())

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** id 与颜色必须**一起**发布：两个 volatile 字段分开写，别的线程会读到新 id 配旧颜色。 */
    private class Seed(val id: Int, val color: Int?)

    @Volatile
    private var seedCache: Seed? = null

    /** 壁纸 id 的短时缓存：composition 每次重组都发 Binder IPC 太浪费。 */
    private class IdAt(val id: Int, val at: Long)

    @Volatile
    private var idCache: IdAt? = null

    /** 上一次看到的授权状态；翻转时清缓存，让「在系统设置里授权」也能立刻生效。 */
    @Volatile
    private var lastPermGranted: Boolean? = null

    /**
     * 重绘通知节流：**按 key** 记账，同一 key 5 秒内只通知一次。
     * 单槽记账不够——多个尺寸轮流通知会互相把对方的槽冲掉，节流失效。
     */
    private val notifyAt: MutableMap<String, Long> =
        Collections.synchronizedMap(object : LinkedHashMap<String, Long>() {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean = size > 32
        })

    /**
     * 一次探测的结果，调用方自己持有，不依赖全局可变状态。
     * ⚠ 只报「有没有底图」，不回 Bitmap：三个调用方都只需要布尔值，
     *   回 Bitmap 等于每次探测白分配 280KB 再立刻扔掉。
     */
    data class Probe(val blurred: Boolean, val mode: String, val seed: Int?)

    /** 读取壁纸位图所需权限；已授予返回 null。 */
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

    private fun wallpaperId(wm: WallpaperManager): Int {
        val now = android.os.SystemClock.elapsedRealtime()
        idCache?.let { if (now - it.at < 2_000L) return it.id }
        val id = try {
            wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM)
        } catch (t: Throwable) {
            -1
        }
        idCache = IdAt(id, now)
        return id
    }

    /**
     * 壁纸主色（API 27+）。按壁纸 ID 缓存，避免每次 Glance 重组都发一次 Binder IPC。
     * 取不到时返回 null（调用方回退到中性底色）。
     */
    fun seedColor(context: Context): Int? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) return null
        val wm = try {
            WallpaperManager.getInstance(context)
        } catch (t: Throwable) {
            return null
        }
        val id = wallpaperId(wm)
        val cached = seedCache
        if (id >= 0 && cached != null && cached.id == id) return cached.color
        val color = try {
            wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)?.primaryColor?.toArgb()
        } catch (t: Throwable) {
            Log.i(TAG, "取壁纸主色失败：${t.javaClass.simpleName}")
            null
        }
        if (id >= 0) {
            seedCache = Seed(id, color)
        }
        return color
    }

    /** 尺寸栅格：把缓存 key 的基数压到个位数，避免工作集超过 LRU 容量后反复抖动。 */
    private fun bucketDp(v: Float): Float =
        (v.coerceAtLeast(1f) / 32f).roundToInt().coerceAtLeast(1) * 32f

    private fun targetSize(context: Context, wDp: Float, hDp: Float): Pair<Int, Int> {
        val density = context.resources.displayMetrics.density
        // 尺寸按 32dp 栅格归一：底图是重度模糊 + FillBounds 拉伸，差几十 dp 看不出来，
        // 但能把缓存 key 的基数压到个位数。否则桌面上摆十来个不同尺寸的组件时，
        // 工作集会超过 LRU 容量，陷入「算完→淘汰→重绘→又未命中」的抖动。
        val gw = bucketDp(wDp)
        val gh = bucketDp(hDp)
        var bw = (gw * density).roundToInt().coerceAtLeast(1)
        var bh = (gh * density).roundToInt().coerceAtLeast(1)
        val area = bw.toFloat() * bh.toFloat()
        if (area > MAX_PIXELS) {
            val k = sqrt(MAX_PIXELS / area)
            bw = (bw * k).roundToInt().coerceAtLeast(1)
            bh = (bh * k).roundToInt().coerceAtLeast(1)
        }
        return bw to bh
    }

    /**
     * composition 用：命中缓存立刻新建 Bitmap 返回；未命中返回 null 并异步预热，
     * 算完主动请求重绘。**任何线程都不会在这里阻塞。**
     */
    fun render(context: Context, wDp: Float, hDp: Float, radiusDp: Float): Bitmap? {
        val app = context.applicationContext
        // 授权状态翻转（用户去系统设置里给了权限 / 系统自动撤销）时清掉缓存与失败记录，
        // 否则 failed 的 TTL 内仍会回退，且旧的不透明底图会一直命中缓存。
        val granted = missingPermission(app) == null
        if (lastPermGranted != null && lastPermGranted != granted) invalidate()
        lastPermGranted = granted
        val (bw, bh) = targetSize(app, wDp, hDp)
        val wm = try {
            WallpaperManager.getInstance(app)
        } catch (t: Throwable) {
            return null
        }
        val id = wallpaperId(wm)
        // ⛔ id 取不到时**直接回退，绝不异步计算**：没有可缓存的 key，
        //    异步算完会 updateAllWidgets → 重组 → 又未命中 → 再异步…… 变成无限重绘循环。
        //    也不能用固定 key 缓存，否则换壁纸后永远命中旧底图。
        if (id < 0) return null
        val key = "$id:$bw:$bh:$radiusDp"
        cache.get(key)?.let { return Bitmap.createBitmap(it.pixels, it.w, it.h, Bitmap.Config.ARGB_8888) }
        if (isFailed(key)) return null
        if (!inFlight.add(key)) return null
        scope.launch {
            try {
                val probe = probe(app, wDp, hDp, radiusDp)
                if (probe.blurred) notifyRedraw(app, key)
            } finally {
                inFlight.remove(key)
            }
        }
        return null
    }

    /** 通知桌面重绘，同一 key 5 秒内只发一次（防缓存抖动变成重绘风暴）。 */
    private suspend fun notifyRedraw(context: Context, key: String) {
        val now = android.os.SystemClock.elapsedRealtime()
        val prev = notifyAt[key]
        if (prev != null && now - prev < 5_000L) return
        notifyAt[key] = now
        // 失败要留痕：以前 runCatching 静默吞掉，重绘不生效时无从排查。
        runCatching { updateAllWidgets(context) }.onFailure {
            Log.i(TAG, "请求重绘失败：${it.javaClass.simpleName}: ${it.message}")
        }
    }

    /** 同步探测，**只允许在 IO 线程调用**（Activity 诊断 / 预热用）。 */
    fun probe(context: Context, wDp: Float, hDp: Float, radiusDp: Float): Probe {
        val app = context.applicationContext
        val seed = seedColor(app)
        val (bw, bh) = targetSize(app, wDp, hDp)
        val wm = try {
            WallpaperManager.getInstance(app)
        } catch (t: Throwable) {
            return Probe(false, "回退：取色（WallpaperManager 不可用）", seed)
        }
        val id = wallpaperId(wm)
        val key = if (id >= 0) "$id:$bw:$bh:$radiusDp" else null
        if (key != null) {
            cache.get(key)?.let {
                return Probe(true, "壁纸模糊已启用", seed)
            }
        }
        val drawable: Drawable? = try {
            wm.drawable
        } catch (t: Throwable) {
            Log.i(TAG, "取壁纸位图失败：${t.javaClass.simpleName}: ${t.message}")
            if (key != null) markFailed(key)
            return Probe(false, "回退：取色（拿不到壁纸位图 · ${t.javaClass.simpleName}）", seed)
        }
        if (drawable == null) {
            if (key != null) markFailed(key)
            return Probe(false, "回退：取色（拿不到壁纸位图）", seed)
        }
        return try {
            // 底图最终被 FillBounds 拉到**真实**组件尺寸，所以圆角要按真实 dp 反算：
            // 想让显示出来的圆角是 radiusDp，位图里就得画 radiusDp * bw / wDp。
            // 用栅格化后的 gw 反算会让显示圆角随栅格误差放大，和光学边缘对不齐。
            val frost = compute(drawable, bw, bh, radiusDp * (bw / wDp.coerceAtLeast(1f)))
            if (key != null) {
                cache.put(key, frost)
                failed.remove(key)
            }
            Probe(true, "壁纸模糊已启用", seed)
        } catch (t: Throwable) {
            Log.i(TAG, "渲染壁纸底图失败：${t.javaClass.simpleName}: ${t.message}")
            if (key != null) markFailed(key)
            Probe(false, "回退：取色（渲染失败 · ${t.javaClass.simpleName}）", seed)
        }
    }

    /** 壁纸换了或授权状态变了：清掉缓存与失败记录，让下一次重新尝试。 */
    fun invalidate() {
        cache.evictAll()
        failed.clear()
        // ⚠ 不清 inFlight：正在跑的协程 finally 会 remove，这里清空反而会让
        //   它误删「新一代」的同名 key，导致重复计算。旧壁纸 id 的 key 与新 id 不同，
        //   算完写回缓存也只是多一条会被 LRU 淘汰的旧条目，无害。
        seedCache = null
        idCache = null
        notifyAt.clear()
    }

    private fun compute(d: Drawable, bw: Int, bh: Int, radiusPx: Float): Frost {
        val small = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        try {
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
            drawCenterCrop(canvas, d, RectF(0f, 0f, bw.toFloat(), bh.toFloat()), paint)

            val pixels = IntArray(bw * bh)
            small.getPixels(pixels, 0, bw, 0, 0, bw, bh)
            val r = max(2, min(bw, bh) / 12)
            val scratch = IntArray(pixels.size)
            // 三次盒式模糊 ≈ 高斯；复用同一块 scratch，避免每趟都新分配
            repeat(3) { boxBlur(pixels, scratch, bw, bh, r) }
            small.setPixels(pixels, 0, bw, 0, 0, bw, bh)
            roundCorners(small, radiusPx)
            small.getPixels(pixels, 0, bw, 0, 0, bw, bh)
            return Frost(pixels, bw, bh)
        } finally {
            small.recycle()
        }
    }

    private fun centerCrop(sw: Int, sh: Int, dw: Float, dh: Float): Rect {
        if (sw <= 0 || sh <= 0) return Rect(0, 0, max(1, sw), max(1, sh))
        val scale = max(dw / sw, dh / sh)
        val cw = min(sw.toFloat(), dw / scale).roundToInt().coerceIn(1, sw)
        val ch = min(sh.toFloat(), dh / scale).roundToInt().coerceIn(1, sh)
        val left = ((sw - cw) / 2f).roundToInt()
        val top = ((sh - ch) / 2f).roundToInt()
        return Rect(left, top, left + cw, top + ch)
    }

    private fun drawCenterCrop(canvas: Canvas, d: Drawable, dst: RectF, paint: Paint) {
        if (d is BitmapDrawable && d.bitmap != null && !d.bitmap.isRecycled) {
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

    /** 滑动窗口盒式模糊：横向 src→tmp，再纵向 tmp→src。边缘 clamp 取样。 */
    private fun boxBlur(px: IntArray, tmp: IntArray, w: Int, h: Int, r: Int) {
        if (r < 1 || w < 2 || h < 2) return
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
