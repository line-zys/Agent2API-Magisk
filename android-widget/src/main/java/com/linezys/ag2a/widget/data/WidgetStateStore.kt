package com.linezys.ag2a.widget.data

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.linezys.ag2a.widget.MiniStatsWidgetReceiver
import com.linezys.ag2a.widget.StatsWidgetReceiver
import com.linezys.ag2a.widget.WideStatsWidgetReceiver
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

/** 非敏感配置 + 按统计区间分别缓存的小组件数据（DataStore）。敏感凭据见 SecureStore。 */
private val Context.widgetDataStore by preferencesDataStore(name = "ag2a_widget")

object WidgetStateStore {
    /** v0.5 及以前的单份缓存（仅用于迁移到按区间缓存）。 */
    private val KEY_STATE = stringPreferencesKey("state_json")
    private const val STATE_PREFIX = "state_"

    private val KEY_BASE_URL = stringPreferencesKey("base_url")
    private val KEY_PORT = intPreferencesKey("port")
    private val KEY_USER = stringPreferencesKey("username")
    /** 新添加组件的默认统计区间；已添加组件各自固定在自己的映射上。 */
    private val KEY_RANGE = stringPreferencesKey("range")
    private val KEY_CONFIGURED = booleanPreferencesKey("configured")
    /** appWidgetId -> range 的 JSON 映射（每个桌面组件独立统计区间）。 */
    private val KEY_WIDGET_RANGES = stringPreferencesKey("widget_ranges_json")
    private val KEY_MIGRATED_V6 = booleanPreferencesKey("migrated_v6")
    private val KEY_MIGRATED_V7 = booleanPreferencesKey("migrated_v7")
    /** 当前自然月每日 Token 用量（全局唯一一份，独立于各组件统计区间）。 */
    private val KEY_MONTH_DAYS = stringPreferencesKey("month_days_json")
    /** v0.7 全局外观：石墨玻璃 / 液态玻璃 + 液态玻璃不透明度（60–100）。 */
    private val KEY_WIDGET_LOOK = stringPreferencesKey("widget_look")
    private val KEY_LIQUID_OPACITY = intPreferencesKey("liquid_opacity")

    const val DEFAULT_PORT = 3065
    const val ALT_PORT = 52018
    const val DEFAULT_RANGE = "today"

    /** 乐观 loading 的最长有效期：Worker 被系统杀掉时不至于让组件永久转圈。 */
    private const val LOADING_STALE_MS = 90_000L

    /** 兜底扫描清掉过期 loading 时给的文案：必须可重试，不能让用户对着一屏 0 猜。 */
    private const val STALE_ERROR = "刷新超时，点按组件重试"

    /** 与上游 /api/stats/summary 的 range 白名单一致（不含需要起止日期的 custom）。 */
    val RANGES = listOf("today", "yesterday", "7", "month", "all")

    fun baseUrlFor(port: Int): String = "http://127.0.0.1:$port"

    fun rangeLabel(range: String): String = when (range) {
        "today" -> "今天"
        "yesterday" -> "昨天"
        "7" -> "近 7 天"
        "month" -> "本月"
        "all" -> "全部"
        else -> range
    }

    fun nextRange(current: String): String {
        val idx = RANGES.indexOf(current)
        return RANGES[(idx + 1).mod(RANGES.size)]
    }

    /** v0.7 移除 30 天区间：历史保存的 "30" 迁移到最接近的「本月」。 */
    private fun normalizeRange(range: String): String = when (range) {
        "30" -> "month"
        in RANGES -> range
        else -> DEFAULT_RANGE
    }

    private fun isKnownRangeOrLegacy(range: String): Boolean =
        range in RANGES || range == "30"

    private fun stateKey(range: String) = stringPreferencesKey(STATE_PREFIX + range)

    private fun parseWidgetRangeMap(raw: String?): Map<Int, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            val o = JSONObject(raw)
            val out = LinkedHashMap<Int, String>()
            val keys = o.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val id = k.toIntOrNull() ?: continue
                val range = o.optString(k)
                if (isKnownRangeOrLegacy(range)) out[id] = normalizeRange(range)
            }
            out
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun encodeWidgetRangeMap(map: Map<Int, String>): String {
        val o = JSONObject()
        map.forEach { (id, range) -> o.put(id.toString(), range) }
        return o.toString()
    }

    private fun legacyState(prefs: androidx.datastore.preferences.core.Preferences): WidgetState? {
        val raw = prefs[KEY_STATE] ?: return null
        return WidgetState.fromJson(raw)
    }

    private fun defaultRange(prefs: androidx.datastore.preferences.core.Preferences): String {
        prefs[KEY_RANGE]?.takeIf { isKnownRangeOrLegacy(it) }?.let { return normalizeRange(it) }
        if (prefs[KEY_MIGRATED_V6] != true) {
            val legacy = legacyState(prefs)
            if (legacy != null && isKnownRangeOrLegacy(legacy.rangeKey)) {
                return normalizeRange(legacy.rangeKey)
            }
        }
        return DEFAULT_RANGE
    }

    private fun widgetRange(
        prefs: androidx.datastore.preferences.core.Preferences,
        appWidgetId: Int,
    ): String {
        if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            parseWidgetRangeMap(prefs[KEY_WIDGET_RANGES])[appWidgetId]
                ?.takeIf { it in RANGES }
                ?.let { return it }
        }
        return defaultRange(prefs)
    }

    private fun stateForRange(
        prefs: androidx.datastore.preferences.core.Preferences,
        range: String,
    ): WidgetState? {
        prefs[stateKey(range)]?.let { return WidgetState.fromJson(it) }
        if (prefs[KEY_MIGRATED_V6] != true) {
            val legacy = legacyState(prefs) ?: return null
            val legacyRange = prefs[KEY_RANGE]?.takeIf { isKnownRangeOrLegacy(it) }
                ?: legacy.rangeKey.takeIf { isKnownRangeOrLegacy(it) }
            if (legacyRange != null && normalizeRange(legacyRange) == range) return legacy
        }
        return null
    }

    private fun resolveState(
        prefs: androidx.datastore.preferences.core.Preferences,
        range: String,
    ): WidgetState {
        val saved = stateForRange(prefs, range)
        val legacyConfigured = prefs[KEY_BASE_URL] != null && prefs[KEY_USER] != null
        val configured = prefs[KEY_CONFIGURED] ?: (saved?.configured == true || legacyConfigured)
        val base = prefs[KEY_BASE_URL] ?: saved?.baseUrl ?: baseUrlFor(DEFAULT_PORT)
        val baseState = saved ?: WidgetState()
        // 已配置但该区间尚未缓存任何数据时，先显示加载态，避免闪一屏 0。
        val loading = if (saved != null) {
            saved.loading && saved.loadingAt > 0L &&
                System.currentTimeMillis() - saved.loadingAt <= LOADING_STALE_MS
        } else {
            configured && baseState.error == null && !baseState.needLogin
        }
        return baseState.copy(
            configured = configured,
            baseUrl = base,
            loading = loading,
            rangeKey = range,
            rangeLabel = rangeLabel(range),
        )
    }

    /**
     * 在 Glance composition 中观察当前组件（含其独立区间）的状态。
     * DataStore 一有写入，活跃的 Glance session 会立即重组，不再等到 45 秒会话过期。
     */
    fun observeWidgetState(context: Context, appWidgetId: Int): Flow<WidgetState> =
        context.widgetDataStore.data
            .catch { emit(emptyPreferences()) }
            .map { prefs -> resolveState(prefs, widgetRange(prefs, appWidgetId)) }
            .distinctUntilChanged()

    private fun resolveAppearance(prefs: androidx.datastore.preferences.core.Preferences): WidgetAppearance {
        val look = WidgetLook.fromKey(prefs[KEY_WIDGET_LOOK])
        val opacity = WidgetAppearance.clampOpacity(
            prefs[KEY_LIQUID_OPACITY] ?: WidgetAppearance.DEFAULT_OPACITY
        )
        return WidgetAppearance(look, opacity)
    }

    /** 观察全局外观设置；切换风格 / 拖动透明度时活跃的 Glance session 会立即重组。 */
    fun observeAppearance(context: Context): Flow<WidgetAppearance> =
        context.widgetDataStore.data
            .catch { emit(emptyPreferences()) }
            .map { prefs -> resolveAppearance(prefs) }
            .distinctUntilChanged()

    suspend fun readAppearance(context: Context): WidgetAppearance {
        val prefs = runCatching { context.widgetDataStore.data.first() }.getOrNull()
        return if (prefs != null) resolveAppearance(prefs) else WidgetAppearance()
    }

    private fun encodeMonthDays(days: List<MonthDay>): String {
        val arr = JSONArray()
        days.forEach { d -> arr.put(JSONObject().put("date", d.date).put("tokens", d.tokens)) }
        return arr.toString()
    }

    private fun decodeMonthDays(raw: String?): List<MonthDay> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<MonthDay>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val date = o.optString("date")
                if (date.isNotBlank()) out.add(MonthDay(date, o.optLong("tokens", 0L)))
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** 观察全局当前月每日用量（独立于组件统计区间，避免不同区间组件显示不同热力图）。 */
    fun observeMonthDays(context: Context): Flow<List<MonthDay>> =
        context.widgetDataStore.data
            .catch { emit(emptyPreferences()) }
            .map { prefs -> decodeMonthDays(prefs[KEY_MONTH_DAYS]) }
            .distinctUntilChanged()

    suspend fun readMonthDays(context: Context): List<MonthDay> {
        val prefs = runCatching { context.widgetDataStore.data.first() }.getOrNull() ?: return emptyList()
        return decodeMonthDays(prefs[KEY_MONTH_DAYS])
    }

    suspend fun setLook(context: Context, look: WidgetLook) {
        context.widgetDataStore.edit { prefs ->
            if (prefs[KEY_WIDGET_LOOK] != look.key) prefs[KEY_WIDGET_LOOK] = look.key
        }
    }

    suspend fun setLiquidOpacity(context: Context, opacity: Int) {
        val clamped = WidgetAppearance.clampOpacity(opacity)
        context.widgetDataStore.edit { prefs ->
            if (prefs[KEY_LIQUID_OPACITY] != clamped) prefs[KEY_LIQUID_OPACITY] = clamped
        }
    }

    suspend fun setAppearance(context: Context, look: WidgetLook, liquidOpacity: Int) {
        val clamped = WidgetAppearance.clampOpacity(liquidOpacity)
        context.widgetDataStore.edit { prefs ->
            if (prefs[KEY_WIDGET_LOOK] != look.key) prefs[KEY_WIDGET_LOOK] = look.key
            if (prefs[KEY_LIQUID_OPACITY] != clamped) prefs[KEY_LIQUID_OPACITY] = clamped
        }
    }

    suspend fun readWidgetState(context: Context, appWidgetId: Int): WidgetState {
        val prefs = runCatching { context.widgetDataStore.data.first() }.getOrNull()
            ?: return WidgetState(rangeKey = DEFAULT_RANGE, rangeLabel = rangeLabel(DEFAULT_RANGE))
        return resolveState(prefs, widgetRange(prefs, appWidgetId))
    }

    suspend fun readResolvedState(context: Context, range: String): WidgetState {
        val prefs = context.widgetDataStore.data.first()
        return resolveState(prefs, normalizeRange(range))
    }

    suspend fun readDefaultState(context: Context): WidgetState {
        val prefs = context.widgetDataStore.data.first()
        return resolveState(prefs, defaultRange(prefs))
    }

    /** 兼容旧入口（应用首页状态展示）：读取所有活跃区间里最近更新的一份。 */
    suspend fun readState(context: Context): WidgetState = readLatestState(context)

    suspend fun readLatestState(context: Context): WidgetState {
        val ranges = activeRanges(context)
        val states = ranges.map { range -> readResolvedState(context, range) }
        return states.maxByOrNull { it.lastUpdated } ?: readDefaultState(context)
    }

    suspend fun readRangeStateOrNull(context: Context, range: String): WidgetState? {
        val prefs = context.widgetDataStore.data.first()
        return stateForRange(prefs, normalizeRange(range))
    }

    /** 写入某个统计区间的缓存（不会改动默认区间或其它区间）。 */
    suspend fun writeRangeState(context: Context, state: WidgetState) {
        val range = normalizeRange(state.rangeKey)
        val cleaned = state.copy(
            rangeKey = range,
            rangeLabel = rangeLabel(range),
            loadingAt = if (state.loading) System.currentTimeMillis() else 0L,
        )
        context.widgetDataStore.edit { it[stateKey(range)] = cleaned.toJson() }
    }

    suspend fun removeRangeState(context: Context, range: String) {
        context.widgetDataStore.edit { it.remove(stateKey(normalizeRange(range))) }
    }

    /**
     * 区间数据与月热力图**一次 edit 落盘**。
     * 分两次写会出现「新区间数字 + 旧热力图」的中间态（DataStore 每次 edit 各自原子，
     * 两次之间并不原子）。monthDays 为空时不动全局键。
     */
    suspend fun writeRangeStateWithMonth(context: Context, state: WidgetState) {
        val range = normalizeRange(state.rangeKey)
        val cleaned = state.copy(
            rangeKey = range,
            rangeLabel = rangeLabel(range),
            loadingAt = if (state.loading) System.currentTimeMillis() else 0L,
        )
        val encodedMonth = if (state.monthDays.isEmpty()) null else encodeMonthDays(state.monthDays)
        context.widgetDataStore.edit { prefs ->
            prefs[stateKey(range)] = cleaned.toJson()
            if (encodedMonth != null && prefs[KEY_MONTH_DAYS] != encodedMonth) {
                prefs[KEY_MONTH_DAYS] = encodedMonth
            }
        }
    }

    /**
     * 清掉过期的乐观 loading，返回是否有改动。
     * ⛔ resolveState 里的时间判定只在 DataStore 有写入时重新求值，不会自触发；
     *    Worker 被系统杀掉后必须有人主动扫一次，否则转圈会挂到下一次周期刷新。
     */
    suspend fun clearStaleLoading(context: Context): Boolean {
        val now = System.currentTimeMillis()
        // 桌面绑定关系来自 AppWidgetManager，不属于 DataStore 事务，先取一次。
        val ids = boundWidgetIds(context)
        var changed = false
        context.widgetDataStore.edit { prefs ->
            // ⛔ configured / active 必须在**同一个 edit 快照**里算：
            //    以前先 isConfigured() 再 activeRanges()（各自独立读、后者还会自己 edit），
            //    三步之间配置一变就会用过期快照决定给哪个区间写错误态。
            //    顺带省掉 2 次 DataStore 读和一次可能的额外写入。
            val configured = prefs[KEY_CONFIGURED]
                ?: (prefs[KEY_BASE_URL] != null && prefs[KEY_USER] != null)
            val stored = parseWidgetRangeMap(prefs[KEY_WIDGET_RANGES])
            val def = defaultRange(prefs)
            val active = if (ids.isEmpty()) setOf(def) else ids.map { stored[it] ?: def }.toSet()
            RANGES.forEach { range ->
                val key = stateKey(range)
                val raw = prefs[key]
                if (raw == null) {
                    // 已配置、桌面上确实摆着这个区间、却从没落过任何缓存：
                    // resolveState 对 saved==null 一律判 loading，且没有 loadingAt 可过期，
                    // 不在这里兜底就是永久转圈。
                    if (configured && range in active) {
                        prefs[key] = WidgetState(
                            configured = true,
                            baseUrl = prefs[KEY_BASE_URL] ?: baseUrlFor(prefs[KEY_PORT] ?: DEFAULT_PORT),
                            rangeKey = range,
                            rangeLabel = rangeLabel(range),
                            error = STALE_ERROR,
                        ).toJson()
                        changed = true
                    }
                    return@forEach
                }
                val saved = WidgetState.fromJson(raw)
                if (saved.loading &&
                    (saved.loadingAt <= 0L || now - saved.loadingAt > LOADING_STALE_MS)
                ) {
                    // ⛔ 不能只清 loading：从未成功过的区间（lastUpdated==0）会掉进
                    //    「全 0 面板」，用户会以为真的没用量的。必须留一条可重试的错误。
                    //    已有旧数据的区间则静默回到旧数据 + 旧时间戳，不打扰。
                    prefs[key] = saved.copy(
                        loading = false,
                        loadingAt = 0L,
                        error = saved.error
                            ?: STALE_ERROR.takeIf { saved.lastUpdated == 0L && !saved.needLogin },
                    ).toJson()
                    changed = true
                }
            }
        }
        return changed
    }

    suspend fun baseUrl(context: Context): String {
        val prefs = context.widgetDataStore.data.first()
        return prefs[KEY_BASE_URL] ?: baseUrlFor(prefs[KEY_PORT] ?: DEFAULT_PORT)
    }

    /** 新组件默认区间。 */
    suspend fun defaultRange(context: Context): String =
        defaultRange(context.widgetDataStore.data.first())

    suspend fun setDefaultRange(context: Context, range: String) {
        val r = normalizeRange(range)
        context.widgetDataStore.edit {
            if (it[KEY_RANGE] != r) it[KEY_RANGE] = r
        }
    }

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
    ) {
        context.widgetDataStore.edit {
            it[KEY_BASE_URL] = baseUrl
            it[KEY_PORT] = port
            it[KEY_USER] = username
            it[KEY_CONFIGURED] = true
        }
    }

    /**
     * 确保指定桌面组件已固定到某个区间（默认取当前新组件默认值）。
     * 这样之后在应用入口修改默认区间，不会影响已添加的旧组件。
     */
    suspend fun ensureWidgetRange(context: Context, appWidgetId: Int): String {
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return defaultRange(context)
        migrateLegacyIfNeeded(context)
        val prefs = context.widgetDataStore.data.first()
        parseWidgetRangeMap(prefs[KEY_WIDGET_RANGES])[appWidgetId]
            ?.takeIf { it in RANGES }
            ?.let { return it }
        var resolved = defaultRange(prefs)
        context.widgetDataStore.edit { p ->
            val map = parseWidgetRangeMap(p[KEY_WIDGET_RANGES]).toMutableMap()
            val existing = map[appWidgetId]
            if (existing != null && existing in RANGES) {
                resolved = existing
            } else {
                val def = defaultRange(p)
                map[appWidgetId] = def
                p[KEY_WIDGET_RANGES] = encodeWidgetRangeMap(map)
                resolved = def
            }
        }
        return resolved
    }

    /** 读取组件当前区间（不主动写入；配置页/回调前通常会先 ensureWidgetRange）。 */
    suspend fun rangeForWidget(context: Context, appWidgetId: Int): String {
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return defaultRange(context)
        migrateLegacyIfNeeded(context)
        val prefs = context.widgetDataStore.data.first()
        return widgetRange(prefs, appWidgetId)
    }

    suspend fun setWidgetRange(context: Context, appWidgetId: Int, range: String) {
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
        val r = normalizeRange(range)
        val prefs = context.widgetDataStore.data.first()
        if (parseWidgetRangeMap(prefs[KEY_WIDGET_RANGES])[appWidgetId] == r) return
        context.widgetDataStore.edit { p ->
            val map = parseWidgetRangeMap(p[KEY_WIDGET_RANGES]).toMutableMap()
            if (map[appWidgetId] != r) {
                map[appWidgetId] = r
                p[KEY_WIDGET_RANGES] = encodeWidgetRangeMap(map)
            }
        }
    }

    suspend fun removeWidgetRanges(context: Context, appWidgetIds: Collection<Int>) {
        if (appWidgetIds.isEmpty()) return
        context.widgetDataStore.edit { p ->
            val map = parseWidgetRangeMap(p[KEY_WIDGET_RANGES]).toMutableMap()
            var changed = false
            appWidgetIds.forEach { id ->
                if (map.remove(id) != null) changed = true
            }
            if (changed) p[KEY_WIDGET_RANGES] = encodeWidgetRangeMap(map)
        }
    }

    /**
     * 当前桌面所有活跃组件的去重统计区间（保序，用于周期/即时刷新）。
     * 若桌面暂无组件（例如仅从应用入口配置），退回默认区间。
     */
    suspend fun activeRanges(context: Context): List<String> {
        migrateLegacyIfNeeded(context)
        val prefs = context.widgetDataStore.data.first()
        val ids = boundWidgetIds(context)
        val def = defaultRange(prefs)
        val stored = parseWidgetRangeMap(prefs[KEY_WIDGET_RANGES])
        val missing = ids.any { id ->
            val current = stored[id]
            current == null || current !in RANGES
        }
        // 只给缺失映射的已绑定组件补默认值；不删除尚未出现在 AppWidgetManager 里的新配置映射。
        val effectivePrefs = if (missing) {
            context.widgetDataStore.edit { p ->
                val current = parseWidgetRangeMap(p[KEY_WIDGET_RANGES]).toMutableMap()
                ids.forEach { id ->
                    val existing = current[id]
                    if (existing == null || existing !in RANGES) current[id] = def
                }
                p[KEY_WIDGET_RANGES] = encodeWidgetRangeMap(current)
            }
        } else {
            prefs
        }
        val map = parseWidgetRangeMap(effectivePrefs[KEY_WIDGET_RANGES])
        val ranges = ids.mapNotNull { id -> (map[id] ?: def).takeIf { it in RANGES } }.distinct()
        return ranges.ifEmpty { listOf(def) }
    }

    private fun boundWidgetIds(context: Context): List<Int> {
        val awm = AppWidgetManager.getInstance(context)
        val ids = LinkedHashSet<Int>()
        listOf(
            StatsWidgetReceiver::class.java,
            MiniStatsWidgetReceiver::class.java,
            WideStatsWidgetReceiver::class.java,
        ).forEach { cls ->
            val component = ComponentName(context, cls)
            val bound = awm.getAppWidgetIds(component)
            if (bound.isNotEmpty()) ids.addAll(bound.toList())
        }
        return ids.toList()
    }

    /**
     * v0.5 → v0.6 一次性迁移：
     * - 旧全局区间成为“新组件默认区间”；
     * - 旧单份缓存复制到对应区间的缓存；
     * - 已存在的桌面组件全部固定到旧全局区间，之后改默认不影响它们。
     */
    suspend fun migrateLegacyIfNeeded(context: Context) {
        val prefs = context.widgetDataStore.data.first()
        if (prefs[KEY_MIGRATED_V6] == true && prefs[KEY_MIGRATED_V7] == true) return
        val ids = boundWidgetIds(context)
        context.widgetDataStore.edit { p ->
            if (p[KEY_MIGRATED_V6] != true) {
                val legacy = p[KEY_STATE]?.let { WidgetState.fromJson(it) }
                val legacyRange = p[KEY_RANGE]?.takeIf { isKnownRangeOrLegacy(it) }
                    ?: legacy?.rangeKey?.takeIf { isKnownRangeOrLegacy(it) }
                val def = legacyRange?.let { normalizeRange(it) } ?: DEFAULT_RANGE
                p[KEY_RANGE] = def
                if (legacy != null && p[stateKey(def)] == null) {
                    p[stateKey(def)] = legacy.copy(
                        rangeKey = def,
                        rangeLabel = rangeLabel(def),
                    ).toJson()
                }
                val map = parseWidgetRangeMap(p[KEY_WIDGET_RANGES]).toMutableMap()
                ids.forEach { id -> if (id !in map) map[id] = def }
                p[KEY_WIDGET_RANGES] = encodeWidgetRangeMap(map)
                p[KEY_MIGRATED_V6] = true
            }
            if (p[KEY_MIGRATED_V7] != true) {
                // 移除 30 天区间：默认区间/组件映射里的 "30" 已由 normalizeRange 映射为 month；
                // 同时迁移旧缓存 state_30 到 state_month 并删除旧键。
                if (p[KEY_RANGE] == "30") p[KEY_RANGE] = "month"
                p[KEY_WIDGET_RANGES]?.let { raw ->
                    p[KEY_WIDGET_RANGES] = encodeWidgetRangeMap(parseWidgetRangeMap(raw))
                }
                val old30 = p[stateKey("30")]
                if (old30 != null) {
                    if (p[stateKey("month")] == null) p[stateKey("month")] = old30
                    p.remove(stateKey("30"))
                }
                p[KEY_MIGRATED_V7] = true
            }
        }
    }

    /** 清除配置（保留每个组件的区间映射，清空已缓存数据）。 */
    suspend fun clearConfig(context: Context) {
        context.widgetDataStore.edit {
            it.remove(KEY_BASE_URL)
            it.remove(KEY_PORT)
            it.remove(KEY_USER)
            it.remove(KEY_CONFIGURED)
            it.remove(KEY_STATE)
            it.remove(KEY_MONTH_DAYS)
            RANGES.forEach { range -> it.remove(stateKey(range)) }
            it.remove(stateKey("30"))
        }
    }
}
