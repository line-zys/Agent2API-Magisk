package com.linezys.ag2a.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/**
 * “添加到桌面”引导。
 * 优先 requestPinAppWidget（系统固定弹窗）；HyperOS / MIUI 等可能拦截或不支持，
 * 此时回退到手动添加说明（长按桌面 → 添加小部件 → Agent2API Widget）。
 */
class AddToHomeActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_add_to_home)

        val status = findViewById<TextView>(R.id.status)
        WidgetInitializer.ensure(this)

        findViewById<Button>(R.id.auto).setOnClickListener {
            val awm = AppWidgetManager.getInstance(this)
            if (!awm.isRequestPinAppWidgetSupported) {
                status.text = getString(R.string.home_unsupported)
                return@setOnClickListener
            }
            lifecycleScope.launch {
                val ok = try {
                    GlanceAppWidgetManager(this@AddToHomeActivity).requestPinGlanceAppWidget(
                        StatsWidgetReceiver::class.java,
                        StatsWidget(),
                        null,
                        null,
                    )
                } catch (_: Exception) {
                    false
                }
                status.text = getString(if (ok) R.string.home_pinned else R.string.home_unsupported)
            }
        }

        findViewById<Button>(R.id.openConfig).setOnClickListener {
            startActivity(Intent(this, ConfigActivity::class.java))
        }
    }
}