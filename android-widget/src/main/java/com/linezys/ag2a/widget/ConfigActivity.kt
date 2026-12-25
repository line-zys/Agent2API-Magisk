package com.linezys.ag2a.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.linezys.ag2a.widget.data.LoginResult
import com.linezys.ag2a.widget.data.PanelAuthManager
import com.linezys.ag2a.widget.data.WidgetStateStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 首次配置 / 重新登录：端口（预填 3065，支持 52018/自定义）+ 管理员账号。
 * 登录成功后仅加密保存 refreshToken，注册周期刷新（幂等 KEEP），并触发一次即时刷新。
 * 不长期明文存储密码。验证码（ALTCHA）由 PanelAuthManager 按需自动求解。
 */
class ConfigActivity : ComponentActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_config)

        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))

        val portEt = findViewById<EditText>(R.id.port)
        val userEt = findViewById<EditText>(R.id.username)
        val passEt = findViewById<EditText>(R.id.password)
        val keyEt = findViewById<EditText>(R.id.gatewayKey)
        val status = findViewById<TextView>(R.id.status)
        val loginBtn = findViewById<Button>(R.id.login)

        lifecycleScope.launch {
            portEt.setText(WidgetStateStore.port(this@ConfigActivity).toString())
            userEt.setText(WidgetStateStore.username(this@ConfigActivity))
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

            loginBtn.isEnabled = false
            status.text = getString(R.string.cfg_logging)
            lifecycleScope.launch {
                when (val r = PanelAuthManager.login(this@ConfigActivity, port, user, pass, key)) {
                    is LoginResult.Success -> {
                        RefreshScheduler.ensurePeriodic(this@ConfigActivity)
                        RefreshScheduler.requestImmediate(this@ConfigActivity)
                        status.text = getString(R.string.cfg_ok)
                        setResult(
                            RESULT_OK,
                            Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                        )
                        delay(600)
                        finish()
                    }
                    is LoginResult.Failure -> {
                        status.text = r.message
                        loginBtn.isEnabled = true
                    }
                }
            }
        }

        findViewById<Button>(R.id.addHome).setOnClickListener {
            startActivity(Intent(this, AddToHomeActivity::class.java))
        }
    }
}