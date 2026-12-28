package com.linezys.ag2a.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.lifecycle.lifecycleScope
import com.linezys.ag2a.widget.data.WidgetStateStore
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 应用入口 / “添加到桌面”引导。
 * 优先 requestPinAppWidget（系统固定弹窗）；HyperOS / MIUI 等可能拦截或不支持，
 * 此时回退到手动添加说明（长按桌面 → 添加小部件 → Agent2API Widget）。
 */
class AddToHomeActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_add_to_home)
        WidgetInitializer.ensure(this)

        val status = findViewById<TextView>(R.id.status)
        val configStatus = findViewById<TextView>(R.id.configStatus)

        findViewById<Button>(R.id.auto).setOnClickListener {
            pinWidget(StatsWidgetReceiver::class.java, StatsWidget(), status, configStatus)
        }
        findViewById<Button>(R.id.autoMini).setOnClickListener {
            pinWidget(MiniStatsWidgetReceiver::class.java, MiniStatsWidget(), status, configStatus)
        }
        findViewById<Button>(R.id.autoWide).setOnClickListener {
            pinWidget(WideStatsWidgetReceiver::class.java, WideStatsWidget(), status, configStatus)
        }

        findViewById<Button>(R.id.openConfig).setOnClickListener {
            startActivity(Intent(this, ConfigActivity::class.java))
        }

        findViewById<Button>(R.id.refreshNow).setOnClickListener {
            WidgetInitializer.ensure(this)
            RefreshScheduler.requestImmediate(this)
            status.text = getString(R.string.home_refresh_queued)
        }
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
            val configured = WidgetStateStore.isConfigured(this@AddToHomeActivity)
            if (!configured) {
                view.text = getString(R.string.home_not_configured)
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
        }
    }
}
