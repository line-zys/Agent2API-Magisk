package com.linezys.ag2a.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.lifecycle.lifecycleScope
import com.linezys.ag2a.widget.data.WidgetAppearance
import com.linezys.ag2a.widget.data.WidgetAppearanceSaver
import com.linezys.ag2a.widget.data.WidgetLook
import com.linezys.ag2a.widget.data.WidgetStateStore
import com.linezys.ag2a.widget.ui.AppWindow
import com.linezys.ag2a.widget.ui.StylePreviewView
import com.linezys.ag2a.widget.ui.WallpaperGlass
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 应用入口 / 控制中心：
 * - 网关状态卡（配置状态 + 打开配置 + 立即刷新）
 * - 三款小组件自动添加（优先 requestPinAppWidget，系统拦截时回退手动说明）
 * - 外观风格卡：石墨玻璃 / 液态玻璃双实时预览 + 全局切换 + 液态玻璃透明度滑杆与三档快捷值
 * - 可折叠的手动添加说明
 */
class AddToHomeActivity : ComponentActivity() {

    private lateinit var previewGraphite: StylePreviewView
    private lateinit var previewLiquid: StylePreviewView
    private lateinit var styleGraphite: View
    private lateinit var styleLiquid: View
    private lateinit var liquidPanel: View
    private lateinit var seek: SeekBar
    private lateinit var opacityValue: TextView
    private lateinit var presetClear: TextView
    private lateinit var presetBalanced: TextView
    private lateinit var presetThick: TextView
    private lateinit var gatewayDot: View
    private lateinit var enableWallpaper: TextView
    private var appearance = WidgetAppearance()
    private var appearanceTouched = false
    private var diagReport: Diagnostics.Report? = null
    private var diagAt: Long = 0L

    /**
     * 诊断只跑一份：onResume 与授权回调可能同时触发，不加锁会并发打两次 /api/panel/status。
     * 结果带 60 秒保鲜期：以前缓存只在点击/授权时失效，切了网络回来看到的还是旧结论。
     */
    private val diagMutex = kotlinx.coroutines.sync.Mutex()

    private suspend fun diagnosticsReport(): Diagnostics.Report = diagMutex.withLock {
        val now = android.os.SystemClock.elapsedRealtime()
        val cached = diagReport
        if (cached != null && now - diagAt < DIAG_TTL_MS) return@withLock cached
        Diagnostics.report(this).also {
            diagReport = it
            diagAt = android.os.SystemClock.elapsedRealtime()
        }
    }

    /** 授权是否已问过一次：必须持久化，否则进程重建后又回到「弹窗」分支，
     *  而系统可能已永久拒绝，用户会反复点无效。 */
    private val prefs by lazy { getSharedPreferences("ag2a_home", MODE_PRIVATE) }
    private var wallpaperAsked: Boolean
        get() = prefs.getBoolean("wallpaper_asked", false)
        set(value) = prefs.edit().putBoolean("wallpaper_asked", value).apply()

    private val wallpaperPerm = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        wallpaperAsked = true
        // 授权成功就把「已问过」清掉：系统日后自动撤销权限时还能再弹一次窗，
        // 否则标志永久为 true，用户只能自己去设置里翻。
        if (granted) wallpaperAsked = false
        WallpaperGlass.invalidate()
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                WallpaperGlass.probe(this@AddToHomeActivity, 200f, 200f, 24f)
            }
            if (!granted) {
                findViewById<TextView>(R.id.status).text =
                    getString(R.string.home_wallpaper_denied)
            }
            diagReport = null
            updateWallpaperButton()
            refreshConfigStatus(findViewById(R.id.configStatus))
            updateAllWidgets(this@AddToHomeActivity)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_add_to_home)
        AppWindow.setup(
            this,
            findViewById(R.id.root),
            findViewById(R.id.scroll),
        )
        WidgetInitializer.ensure(this)

        styleGraphite = findViewById(R.id.styleGraphite)
        styleLiquid = findViewById(R.id.styleLiquid)
        previewGraphite = findViewById(R.id.previewGraphite)
        previewLiquid = findViewById(R.id.previewLiquid)
        liquidPanel = findViewById(R.id.liquidOpacityPanel)
        seek = findViewById(R.id.liquidOpacity)
        opacityValue = findViewById(R.id.opacityValue)
        presetClear = findViewById(R.id.presetClear)
        presetBalanced = findViewById(R.id.presetBalanced)
        presetThick = findViewById(R.id.presetThick)
        gatewayDot = findViewById(R.id.gatewayDot)
        enableWallpaper = findViewById(R.id.enableWallpaper)
        enableWallpaper.setOnClickListener {
            val perm = WallpaperGlass.missingPermission(this)
            if (perm == null) {
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        WallpaperGlass.probe(this@AddToHomeActivity, 200f, 200f, 24f)
                    }
                    diagReport = null
                    updateWallpaperButton()
                    refreshConfigStatus(findViewById(R.id.configStatus))
                    updateAllWidgets(this@AddToHomeActivity)
                }
            } else if (!wallpaperAsked) {
                wallpaperPerm.launch(perm)
            } else {
                // HyperOS / MIUI 常直接拒掉弹窗，或用户勾了「不再询问」：
                // 这时唯一可行的路是系统设置里的应用权限页。
                startActivity(
                    Intent(
                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.fromParts("package", packageName, null),
                    )
                )
            }
        }
        updateWallpaperButton()

        val status = findViewById<TextView>(R.id.status)
        val configStatus = findViewById<TextView>(R.id.configStatus)

        findViewById<View>(R.id.auto).setOnClickListener {
            pinWidget(StatsWidgetReceiver::class.java, StatsWidget(), status, configStatus)
        }
        findViewById<View>(R.id.autoMini).setOnClickListener {
            pinWidget(MiniStatsWidgetReceiver::class.java, MiniStatsWidget(), status, configStatus)
        }
        findViewById<View>(R.id.autoWide).setOnClickListener {
            pinWidget(WideStatsWidgetReceiver::class.java, WideStatsWidget(), status, configStatus)
        }
        findViewById<View>(R.id.openConfig).setOnClickListener {
            startActivity(Intent(this, ConfigActivity::class.java))
        }
        findViewById<View>(R.id.refreshNow).setOnClickListener {
            WidgetInitializer.ensure(this)
            RefreshScheduler.requestImmediate(this)
            status.text = getString(R.string.home_refresh_queued)
        }

        setupAppearanceControls()
        setupManualToggle()
        renderAppearance()
        lifecycleScope.launch {
            val saved = WidgetStateStore.readAppearance(this@AddToHomeActivity).normalized()
            if (!appearanceTouched) {
                appearance = saved
                renderAppearance()
            }
        }
    }

    private fun updateWallpaperButton() {
        if (!::enableWallpaper.isInitialized) return
        val blocked = WallpaperGlass.missingPermission(this) != null
        enableWallpaper.text = when {
            !blocked -> getString(R.string.home_wallpaper_on)
            wallpaperAsked -> getString(R.string.home_wallpaper_settings)
            else -> getString(R.string.home_enable_wallpaper)
        }
    }

    private fun setupManualToggle() {
        val header = findViewById<View>(R.id.manualHeader)
        val arrow = findViewById<TextView>(R.id.manualArrow)
        val body = findViewById<TextView>(R.id.manualBody)
        header.setOnClickListener {
            val expand = body.visibility != View.VISIBLE
            body.visibility = if (expand) View.VISIBLE else View.GONE
            arrow.text = if (expand) "▾" else "▸"
            header.contentDescription = if (expand) {
                getString(R.string.home_manual_title) + " · 收起"
            } else {
                getString(R.string.home_manual_title) + " · 展开"
            }
        }
    }

    private fun setupAppearanceControls() {
        styleGraphite.setOnClickListener { selectLook(WidgetLook.GRAPHITE) }
        styleLiquid.setOnClickListener { selectLook(WidgetLook.LIQUID) }

        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val value = WidgetAppearance.clampOpacity(
                    WidgetAppearance.MIN_OPACITY + progress
                )
                appearanceTouched = true
                appearance = appearance.copy(liquidOpacity = value)
                renderAppearance()
                scheduleAppearanceSave(immediate = false)
            }

            override fun onStartTrackingTouch(bar: SeekBar?) {}
            override fun onStopTrackingTouch(bar: SeekBar?) {
                scheduleAppearanceSave(immediate = true)
            }
        })

        presetClear.setOnClickListener { applyPreset(70) }
        presetBalanced.setOnClickListener { applyPreset(85) }
        presetThick.setOnClickListener { applyPreset(100) }
    }

    private fun applyPreset(value: Int) {
        appearanceTouched = true
        val clamped = WidgetAppearance.clampOpacity(value)
        appearance = appearance.copy(look = WidgetLook.LIQUID, liquidOpacity = clamped)
        renderAppearance()
        scheduleAppearanceSave(immediate = true)
    }

    private fun selectLook(look: WidgetLook) {
        if (appearance.look == look) return
        appearanceTouched = true
        appearance = appearance.copy(look = look)
        renderAppearance()
        scheduleAppearanceSave(immediate = true)
    }

    /** 合并风格与透明度写入并防抖刷新所有小组件；使用应用级队列，退出页面也不会丢最后一次修改。 */
    private fun scheduleAppearanceSave(immediate: Boolean) {
        WidgetAppearanceSaver.schedule(applicationContext, appearance, immediate)
    }

    override fun onStop() {
        super.onStop()
        if (appearanceTouched) {
            WidgetAppearanceSaver.flush(applicationContext, appearance)
        }
    }

    /** 同步双预览、选中态、滑杆、数值与液态专属透明度面板。 */
    private fun renderAppearance() {
        val a = appearance.normalized()
        styleGraphite.isSelected = a.look == WidgetLook.GRAPHITE
        styleLiquid.isSelected = a.look == WidgetLook.LIQUID
        previewGraphite.setAppearance(WidgetLook.GRAPHITE, a.liquidOpacity)
        previewLiquid.setAppearance(WidgetLook.LIQUID, a.liquidOpacity)
        liquidPanel.visibility = if (a.look == WidgetLook.LIQUID) View.VISIBLE else View.GONE

        val progress = a.liquidOpacity - WidgetAppearance.MIN_OPACITY
        if (seek.progress != progress) seek.progress = progress
        opacityValue.text = "${a.liquidOpacity}%"
        presetClear.isSelected = a.liquidOpacity == 70
        presetBalanced.isSelected = a.liquidOpacity == 85
        presetThick.isSelected = a.liquidOpacity == 100
    }

    private fun <T : GlanceAppWidgetReceiver> pinWidget(
        receiver: Class<T>,
        widget: GlanceAppWidget,
        status: TextView,
        configStatus: TextView,
    ) {
        val awm = AppWidgetManager.getInstance(this)
        if (!awm.isRequestPinAppWidgetSupported) {
            status.text = getString(R.string.home_unsupported)
            return
        }
        lifecycleScope.launch {
            val ok = try {
                GlanceAppWidgetManager(this@AddToHomeActivity).requestPinGlanceAppWidget(
                    receiver,
                    widget,
                    null,
                    null,
                )
            } catch (_: Exception) {
                false
            }
            status.text = getString(if (ok) R.string.home_pinned else R.string.home_unsupported)
            refreshConfigStatus(configStatus)
        }
    }

    override fun onResume() {
        super.onResume()
        refreshConfigStatus(findViewById(R.id.configStatus))
    }

    private fun refreshConfigStatus(view: TextView) {
        lifecycleScope.launch {
            try {
                val configured = WidgetStateStore.isConfigured(this@AddToHomeActivity)
                if (!configured) {
                    view.text = getString(R.string.home_not_configured)
                    gatewayDot.backgroundTintList =
                        ContextCompat.getColorStateList(this@AddToHomeActivity, R.color.w_text_tertiary)
                    return@launch
                }
                val state = WidgetStateStore.readState(this@AddToHomeActivity)
                val port = WidgetStateStore.savedPort(this@AddToHomeActivity)
                    ?: WidgetStateStore.DEFAULT_PORT
                val user = WidgetStateStore.username(this@AddToHomeActivity)
                val updated = if (state.lastUpdated > 0) {
                    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(state.lastUpdated))
                } else {
                    "尚未同步"
                }
                view.text = getString(R.string.home_config_status, port, user, updated)
                if (state.needLogin) {
                    view.append("\n" + getString(R.string.home_need_relogin))
                }
                // 设备侧自诊断：前台直连 vs 后台 Worker 是区分「系统限制」与「代码/网关问题」的关键。
                // ⛔ 只在首次进入或用户主动点击时跑：以前每次 pinWidget 后都跑，
                //    连加三个组件会白发三次 /api/panel/status 并做三次模糊。
                val diag = diagnosticsReport()
                view.append("\n" + diag.text)
                // 预览卡按本机真实能力渲染：能取到壁纸才是低覆盖 + 染色，否则是高覆盖回退
                previewLiquid.blurAvailable = diag.blurAvailable
                previewLiquid.glassSeed = diag.seed
                view.setOnClickListener {
                    // 连点节流：以前每点一次就置空缓存并重跑，连点 N 次 = N 次网络请求。
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - diagAt >= DIAG_TAP_MIN_MS) {
                        diagReport = null
                        refreshConfigStatus(view)
                    }
                }
                updateWallpaperButton()
                val dotColor = when {
                    state.needLogin -> R.color.w_danger
                    state.error != null -> R.color.w_warning
                    else -> R.color.w_success
                }
                gatewayDot.backgroundTintList =
                    ContextCompat.getColorStateList(this@AddToHomeActivity, dotColor)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                view.text = getString(R.string.home_read_failed)
                gatewayDot.backgroundTintList =
                    ContextCompat.getColorStateList(this@AddToHomeActivity, R.color.w_text_tertiary)
            }
        }
    }

    private companion object {
        /** 诊断结果保鲜期：过期自动重跑，避免切网络后仍显示旧结论。 */
        const val DIAG_TTL_MS = 60_000L

        /** 点击重跑的最小间隔：挡住连点造成的重复请求。 */
        const val DIAG_TAP_MIN_MS = 3_000L
    }
}
