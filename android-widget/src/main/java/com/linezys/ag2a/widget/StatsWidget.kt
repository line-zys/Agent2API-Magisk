package com.linezys.ag2a.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import com.linezys.ag2a.widget.data.WidgetStateStore
import com.linezys.ag2a.widget.ui.WidgetContent

/**
 * Glance 桌面 Widget。
 * SizeMode.Responsive 提供 2x2 / 4x2 / 4x4 三档；provideGlance 只读缓存，不联网。
 */
class StatsWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(
            DpSize(110.dp, 110.dp),  // 2x2
            DpSize(250.dp, 110.dp),  // 4x2
            DpSize(250.dp, 220.dp),  // 4x4
        )
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val state = WidgetStateStore.readState(context)
        provideContent {
            WidgetContent(state)
        }
    }
}
