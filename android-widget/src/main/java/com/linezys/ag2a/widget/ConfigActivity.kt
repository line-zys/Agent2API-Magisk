package com.linezys.ag2a.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.linezys.ag2a.widget.data.LoginResult
import com.linezys.ag2a.widget.data.PanelAuthManager
import com.linezys.ag2a.widget.data.SecureStore
import com.linezys.ag2a.widget.data.StatsRepository
import com.linezys.ag2a.widget.data.WidgetStateStore
import com.linezys.ag2a.widget.ui.AppWindow
import com.linezys.ag2a.widget.ui.WallpaperGlass
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 首次配置 / 重新登录 / 修改区间：端口（预填上次值或自动探测 3065/52018）、
 * 管理员账号、可选网关 Key、胶囊式统计区间选择。
 * 登录成功后加密保存双令牌（AES-GCM Keystore），不保存明文密码；
 * 注册周期刷新（幂等 KEEP）并触发一次即时刷新。
 */
class ConfigActivity : ComponentActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private var spinnerReady = false
    private var selectedRangeIndex = 0
    private var rangeChipsEnabled = true
    private var pendingRange: String? = null
    private var rangeJob: Job? = null
    private val rangeMutex = Mutex()
    private lateinit var rangeChips: List<Pair<String, TextView>>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_config)
        AppWindow.setup(
            this,
            findViewById(R.id.root),
            findViewById(R.id.scroll),
        )

        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (intent?.action == AppWidgetManager.ACTION_APPWIDGET_CONFIGURE) {
            setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
        }

        val portEt = findViewById<EditText>(R.id.port)
        val userEt = findViewById<EditText>(R.id.username)
        val passEt = findViewById<EditText>(R.id.password)
        val keyEt = findViewById<EditText>(R.id.gatewayKey)
        val rangeSpinner = findViewById<Spinner>(R.id.range)
        val rangeLabel = findViewById<TextView>(R.id.rangeLabel)
        val status = findViewById<TextView>(R.id.status)
        val loginBtn = findViewById<TextView>(R.id.login)
        val useSavedBtn = findViewById<TextView>(R.id.useSaved)

        rangeChips = listOf(
            "today" to findViewById(R.id.rangeToday),
            "yesterday" to findViewById(R.id.rangeYesterday),
            "7" to findViewById(R.id.range7),
            "month" to findViewById(R.id.rangeMonth),
            "all" to findViewById(R.id.rangeAll),
        )
        rangeChips.forEach { (range, chip) ->
            chip.setOnClickListener {
                if (!rangeChipsEnabled) return@setOnClickListener
                val index = WidgetStateStore.RANGES.indexOf(range)
                if (index >= 0 && index != selectedRangeIndex) {
                    updateRangeChips(index)
                    rangeSpinner.setSelection(index)
                }
            }
        }

        val adapter = ArrayAdapter.createFromResource(
            this,
            R.array.range_labels,
            android.R.layout.simple_spinner_item
        )
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        rangeSpinner.adapter = adapter
        val configuringWidget = appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID
        rangeLabel.text = getString(
            if (configuringWidget) R.string.cfg_range_label_widget else R.string.cfg_range_label_default
        )

        lifecycleScope.launch {
            try {
                WidgetStateStore.migrateLegacyIfNeeded(this@ConfigActivity)
                val savedPort = WidgetStateStore.savedPort(this@ConfigActivity)
                val savedUser = WidgetStateStore.username(this@ConfigActivity)
                val savedRange = if (configuringWidget) {
                    WidgetStateStore.ensureWidgetRange(this@ConfigActivity, appWidgetId)
                } else {
                    WidgetStateStore.defaultRange(this@ConfigActivity)
                }
                val savedKey = SecureStore.getGatewayKey(this@ConfigActivity)
                val configured = WidgetStateStore.isConfigured(this@ConfigActivity)
                val hasSession = SecureStore.getRefreshToken(this@ConfigActivity) != null

                savedUser.takeIf { it.isNotBlank() }?.let { userEt.setText(it) }
                savedKey?.takeIf { it.isNotBlank() }?.let { keyEt.setText(it) }
                val rangeIndex = WidgetStateStore.RANGES.indexOf(savedRange).coerceAtLeast(0)
                spinnerReady = true
                rangeSpinner.setSelection(rangeIndex, false)
                updateRangeChips(rangeIndex)
                if (configured && hasSession && appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    useSavedBtn.visibility = View.VISIBLE
                }

                if (savedPort != null) {
                    portEt.setText(savedPort.toString())
                } else {
                    portEt.setText(WidgetStateStore.DEFAULT_PORT.toString())
                    val detected = detectPort()
                    if (detected != null && !isFinishing) {
                        portEt.setText(detected.toString())
                        status.text = getString(R.string.cfg_port_detected, detected)
                    }
                }
                // 玻璃能力探测：桌面上到底是「真壁纸模糊」还是回退到取色，
                // 拿不到壁纸时（动态壁纸 / 厂商权限限制）要能一眼看出来。
                // ⛔ 必须切 IO：probe 会解码壁纸 + 三趟模糊，放主线程会 ANR。
                val glass = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    WallpaperGlass.probe(this@ConfigActivity, 200f, 200f, 24f).mode
                }
                status.text = if (status.text.isNullOrBlank()) glass else "${status.text} · $glass"
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                status.text = getString(R.string.cfg_read_failed)
            }
        }

        rangeSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (!spinnerReady) return
                updateRangeChips(position)
                val range = WidgetStateStore.RANGES.getOrElse(position) { WidgetStateStore.DEFAULT_RANGE }
                requestRangeChange(range)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        loginBtn.setOnClickListener {
            val port = portEt.text.toString().trim().toIntOrNull()
            if (port == null || port !in 1024..65535) {
                status.text = getString(R.string.cfg_port_invalid)
                return@setOnClickListener
            }
            val user = userEt.text.toString().trim()
            val pass = passEt.text.toString()
            if (user.isEmpty()) {
                status.text = getString(R.string.cfg_user_empty)
                return@setOnClickListener
            }
            if (pass.isEmpty()) {
                status.text = getString(R.string.cfg_pass_empty)
                return@setOnClickListener
            }
            val key = keyEt.text.toString().trim()
            val range = WidgetStateStore.RANGES.getOrElse(selectedRangeIndex) {
                WidgetStateStore.DEFAULT_RANGE
            }

            setActionEnabled(loginBtn, false)
            setActionEnabled(useSavedBtn, false)
            setRangeChipsEnabled(false)
            status.text = getString(R.string.cfg_logging)
            lifecycleScope.launch {
                when (val r = PanelAuthManager.login(this@ConfigActivity, port, user, pass, key)) {
                    is LoginResult.Success -> {
                        WidgetStateStore.saveConfig(
                            context = this@ConfigActivity,
                            baseUrl = WidgetStateStore.baseUrlFor(port),
                            port = port,
                            username = user,
                        )
                        RefreshScheduler.ensurePeriodic(this@ConfigActivity)
                        rangeMutex.withLock {
                            if (configuringWidget) {
                                WidgetInteraction.beginLoadingForWidget(
                                    this@ConfigActivity, appWidgetId, range
                                )
                            } else {
                                WidgetStateStore.setDefaultRange(this@ConfigActivity, range)
                                RefreshScheduler.requestImmediate(this@ConfigActivity)
                            }
                        }
                        status.text = getString(R.string.cfg_ok)
                        delay(450)
                        finishWithOk()
                    }
                    is LoginResult.Failure -> {
                        status.text = r.message
                        setActionEnabled(loginBtn, true)
                        setActionEnabled(useSavedBtn, true)
                        setRangeChipsEnabled(true)
                    }
                }
            }
        }

        useSavedBtn.setOnClickListener {
            if (!useSavedBtn.isEnabled) return@setOnClickListener
            val range = WidgetStateStore.RANGES.getOrElse(selectedRangeIndex) {
                WidgetStateStore.DEFAULT_RANGE
            }
            lifecycleScope.launch {
                RefreshScheduler.ensurePeriodic(this@ConfigActivity)
                rangeMutex.withLock {
                    if (configuringWidget) {
                        WidgetInteraction.beginLoadingForWidget(
                            this@ConfigActivity, appWidgetId, range
                        )
                    } else {
                        WidgetStateStore.setDefaultRange(this@ConfigActivity, range)
                        RefreshScheduler.requestImmediate(this@ConfigActivity)
                    }
                }
                finishWithOk()
            }
        }

        findViewById<View>(R.id.addHome).setOnClickListener {
            startActivity(Intent(this, AddToHomeActivity::class.java))
        }
    }

    private fun updateRangeChips(selectedIndex: Int) {
        selectedRangeIndex = selectedIndex
        rangeChips.forEachIndexed { index, (_, chip) ->
            chip.isSelected = index == selectedIndex
        }
    }

    /**
     * 区间切换串行化 + 合并：快速连续点击时只保留最新目标，
     * 在互斥锁内依次执行，避免多个协程乱序写入导致最终区间与 UI 不一致。
     */
    private fun requestRangeChange(range: String) {
        pendingRange = range
        if (rangeJob?.isActive == true) return
        rangeJob = lifecycleScope.launch {
            while (true) {
                val next = pendingRange ?: break
                pendingRange = null
                rangeMutex.withLock { applyRangeChange(next) }
            }
        }
    }

    private suspend fun applyRangeChange(range: String) {
        val ctx = this
        if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            val current = WidgetStateStore.rangeForWidget(ctx, appWidgetId)
            if (current == range) return
            if (WidgetStateStore.isConfigured(ctx) && SecureStore.getRefreshToken(ctx) != null) {
                RefreshScheduler.ensurePeriodic(ctx)
                // 只修改当前组件区间，并立即切到该组件目标区间的缓存与刷新。
                WidgetInteraction.beginLoadingForWidget(ctx, appWidgetId, range)
            } else {
                WidgetStateStore.setWidgetRange(ctx, appWidgetId, range)
            }
        } else {
            // 应用入口：只修改“新组件默认区间”，不改已添加组件的独立区间。
            val current = WidgetStateStore.defaultRange(ctx)
            if (current != range) WidgetStateStore.setDefaultRange(ctx, range)
        }
    }

    private fun setRangeChipsEnabled(enabled: Boolean) {
        rangeChipsEnabled = enabled
        rangeChips.forEach { (_, chip) ->
            chip.isEnabled = enabled
            chip.alpha = if (enabled) 1f else 0.55f
        }
    }

    private fun setActionEnabled(view: TextView, enabled: Boolean) {
        view.isEnabled = enabled
        view.alpha = if (enabled) 1f else 0.55f
    }

    private fun finishWithOk() {
        if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
        }
        finish()
    }

    /** 首次配置自动探测本机常见端口，先 3065 后 52018；均不可达返回 null。 */
    private suspend fun detectPort(): Int? {
        for (port in listOf(WidgetStateStore.DEFAULT_PORT, WidgetStateStore.ALT_PORT)) {
            try {
                StatsRepository.panelStatus(WidgetStateStore.baseUrlFor(port))
                return port
            } catch (_: Exception) {
                // 继续尝试下一个
            }
        }
        return null
    }
}
