package com.linezys.ag2a.widget.data

import android.content.Context
import com.linezys.ag2a.widget.updateAllWidgets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 应用级外观保存队列：
 * - 不绑定 Activity 生命周期，退出页面时已触发的保存仍会完成；
 * - 单任务串行 + 防抖，避免快速拖动时旧值覆盖新值；
 * - 保存后统一刷新所有已添加的小组件。
 */
object WidgetAppearanceSaver {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var saveJob: Job? = null

    fun schedule(context: Context, appearance: WidgetAppearance, immediate: Boolean) {
        val app = context.applicationContext
        val target = appearance.normalized()
        saveJob?.cancel()
        saveJob = scope.launch {
            if (!immediate) delay(140)
            WidgetStateStore.setAppearance(app, target.look, target.liquidOpacity)
            updateAllWidgets(app)
        }
    }

    /** 页面 onStop 时调用：只有仍有未完成任务才立即落盘，不产生额外写入。 */
    fun flush(context: Context, appearance: WidgetAppearance) {
        if (saveJob?.isActive == true) {
            schedule(context, appearance, immediate = true)
        }
    }
}
