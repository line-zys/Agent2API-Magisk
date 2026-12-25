package com.linezys.ag2a.widget.data

import android.content.Context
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

    const val DEFAULT_PORT = 3065
    const val ALT_PORT = 52018

    fun baseUrlFor(port: Int): String = "http://127.0.0.1:$port"

    suspend fun readState(context: Context): WidgetState {
        val prefs = context.widgetDataStore.data.first()
        val state = WidgetState.fromJson(prefs[KEY_STATE])
        // 用持久化配置覆盖 baseUrl，保证点击主体打开的地址与配置一致
        val base = prefs[KEY_BASE_URL]
        return if (base.isNullOrBlank()) state else state.copy(baseUrl = base)
    }

    suspend fun writeState(context: Context, state: WidgetState) {
        context.widgetDataStore.edit { it[KEY_STATE] = state.toJson() }
    }

    suspend fun baseUrl(context: Context): String =
        context.widgetDataStore.data.first()[KEY_BASE_URL] ?: baseUrlFor(DEFAULT_PORT)

    suspend fun port(context: Context): Int =
        context.widgetDataStore.data.first()[KEY_PORT] ?: DEFAULT_PORT

    suspend fun username(context: Context): String =
        context.widgetDataStore.data.first()[KEY_USER] ?: ""

    suspend fun range(context: Context): String =
        context.widgetDataStore.data.first()[KEY_RANGE] ?: "today"

    suspend fun saveConfig(context: Context, baseUrl: String, port: Int, username: String) {
        context.widgetDataStore.edit {
            it[KEY_BASE_URL] = baseUrl
            it[KEY_PORT] = port
            it[KEY_USER] = username
        }
    }

    suspend fun setRange(context: Context, range: String) {
        context.widgetDataStore.edit { it[KEY_RANGE] = range }
    }
}