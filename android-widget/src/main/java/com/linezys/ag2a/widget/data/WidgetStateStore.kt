package com.linezys.ag2a.widget.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first

/** 非敏感配置 + 最近一次报表缓存（DataStore）。敏感凭据见 SecureStore。 */
private val Context.widgetDataStore by preferencesDataStore(name = "ag2a_widget")

object WidgetStateStore {
    private val KEY_STATE = stringPreferencesKey("state_json")
    private val KEY_BASE_URL = stringPreferencesKey("base_url")
    private val KEY_PORT = intPreferencesKey("port")
    private val KEY_USER = stringPreferencesKey("username")
    private val KEY_RANGE = stringPreferencesKey("range")
    private val KEY_CONFIGURED = booleanPreferencesKey("configured")

    const val DEFAULT_PORT = 3065
    const val ALT_PORT = 52018
    const val DEFAULT_RANGE = "today"

    /** 与上游 /api/stats/summary 的 range 白名单一致（不含需要起止日期的 custom）。 */
    val RANGES = listOf("today", "yesterday", "7", "30", "month", "all")

    fun baseUrlFor(port: Int): String = "http://127.0.0.1:$port"

    fun rangeLabel(range: String): String = when (range) {
        "today" -> "今天"
        "yesterday" -> "昨天"
        "7" -> "近 7 天"
        "30" -> "近 30 天"
        "month" -> "本月"
        "all" -> "全部"
        else -> range
    }

    fun nextRange(current: String): String {
        val idx = RANGES.indexOf(current)
        return RANGES[(idx + 1).mod(RANGES.size)]
    }

    suspend fun readState(context: Context): WidgetState {
        val prefs = context.widgetDataStore.data.first()
        val saved = WidgetState.fromJson(prefs[KEY_STATE])
        val legacyConfigured = prefs[KEY_BASE_URL] != null && prefs[KEY_USER] != null
        val configured = prefs[KEY_CONFIGURED] ?: (saved.configured || legacyConfigured)
        val base = prefs[KEY_BASE_URL] ?: saved.baseUrl
        val range = prefs[KEY_RANGE] ?: saved.rangeKey
        return saved.copy(
            configured = configured,
            baseUrl = base,
            rangeKey = range,
            rangeLabel = rangeLabel(range),
        )
    }

    suspend fun writeState(context: Context, state: WidgetState) {
        context.widgetDataStore.edit { it[KEY_STATE] = state.toJson() }
    }

    suspend fun baseUrl(context: Context): String {
        val prefs = context.widgetDataStore.data.first()
        return prefs[KEY_BASE_URL] ?: baseUrlFor(prefs[KEY_PORT] ?: DEFAULT_PORT)
    }

    suspend fun range(context: Context): String =
        context.widgetDataStore.data.first()[KEY_RANGE] ?: DEFAULT_RANGE

    /** 已保存的端口；从未配置过返回 null（用于首次自动探测）。 */
    suspend fun savedPort(context: Context): Int? =
        context.widgetDataStore.data.first()[KEY_PORT]

    suspend fun username(context: Context): String =
        context.widgetDataStore.data.first()[KEY_USER] ?: ""

    suspend fun isConfigured(context: Context): Boolean {
        val prefs = context.widgetDataStore.data.first()
        return prefs[KEY_CONFIGURED]
            ?: (prefs[KEY_BASE_URL] != null && prefs[KEY_USER] != null)
    }

    suspend fun saveConfig(
        context: Context,
        baseUrl: String,
        port: Int,
        username: String,
        range: String,
    ) {
        context.widgetDataStore.edit {
            it[KEY_BASE_URL] = baseUrl
            it[KEY_PORT] = port
            it[KEY_USER] = username
            it[KEY_RANGE] = range
            it[KEY_CONFIGURED] = true
        }
    }

    suspend fun setRange(context: Context, range: String) {
        context.widgetDataStore.edit { it[KEY_RANGE] = range }
    }

    /** 清除配置（保留已缓存数据？不：标记未配置并清空状态）。 */
    suspend fun clearConfig(context: Context) {
        context.widgetDataStore.edit {
            it.remove(KEY_BASE_URL)
            it.remove(KEY_PORT)
            it.remove(KEY_USER)
            it.remove(KEY_CONFIGURED)
            it.remove(KEY_STATE)
        }
    }
}
