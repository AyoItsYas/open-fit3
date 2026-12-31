package com.openfit3.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.view.View
import android.widget.RemoteViews
import com.openfit3.R
import com.openfit3.database.initOpenFitDatabase
import com.openfit3.ui.format.HealthMetricFormat
import com.openfit3.health.HealthRepository
import com.openfit3.health.HealthSummary
import com.openfit3.health.HealthWidgetRefresh
import com.openfit3.ui.format.formatTimeOfDay
import com.openfit3.ui.format.initTimeFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val PROGRESS_SCALE = 1000

object HealthWidgetUpdater {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun update(
        context: Context,
        appWidgetIds: IntArray,
        type: HealthWidgetType,
        pendingResult: BroadcastReceiver.PendingResult? = null,
    ) {
        if (appWidgetIds.isEmpty()) {
            pendingResult?.finish()
            return
        }
        val appContext = context.applicationContext
        scope.launch {
            try {
                val summary = loadSummary(appContext)
                val manager = AppWidgetManager.getInstance(appContext)
                appWidgetIds.forEach { widgetId ->
                    updateWidget(appContext, manager, widgetId, type, summary)
                }
            } finally {
                pendingResult?.finish()
            }
        }
    }

    fun updateMaster(
        context: Context,
        appWidgetIds: IntArray,
        pendingResult: BroadcastReceiver.PendingResult? = null,
    ) {
        if (appWidgetIds.isEmpty()) {
            pendingResult?.finish()
            return
        }
        val appContext = context.applicationContext
        scope.launch {
            try {
                val summary = loadSummary(appContext)
                val manager = AppWidgetManager.getInstance(appContext)
                appWidgetIds.forEach { widgetId ->
                    updateMasterWidget(appContext, manager, widgetId, summary)
                }
            } finally {
                pendingResult?.finish()
            }
        }
    }

    fun updateAll(
        context: Context,
        pendingResult: BroadcastReceiver.PendingResult? = null,
    ) {
        val appContext = context.applicationContext
        val manager = AppWidgetManager.getInstance(appContext)
        val activeWidgets = HealthWidgetType.entries.mapNotNull { type ->
            val ids = manager.getAppWidgetIds(ComponentName(appContext, type.providerClass))
            if (ids.isEmpty()) null else type to ids
        }
        val masterIds = manager.getAppWidgetIds(
            ComponentName(appContext, MasterWidgetProvider::class.java),
        )
        if (activeWidgets.isEmpty() && masterIds.isEmpty()) {
            pendingResult?.finish()
            return
        }
        scope.launch {
            try {
                val summary = loadSummary(appContext)
                activeWidgets.forEach { (type, ids) ->
                    ids.forEach { widgetId ->
                        updateWidget(appContext, manager, widgetId, type, summary)
                    }
                }
                masterIds.forEach { widgetId ->
                    updateMasterWidget(appContext, manager, widgetId, summary)
                }
            } finally {
                pendingResult?.finish()
            }
        }
    }

    private suspend fun loadSummary(context: Context): HealthSummary {
        initOpenFitDatabase(context)
        initTimeFormat(context)
        return runCatching { HealthRepository.loadToday(timeFormatter = ::formatTimeOfDay) }.getOrNull() ?: HealthSummary()
    }

    private fun updateWidget(
        context: Context,
        manager: AppWidgetManager,
        widgetId: Int,
        type: HealthWidgetType,
        summary: HealthSummary,
    ) {
        manager.updateAppWidget(widgetId, buildViews(context, type, summary))
    }

    private fun updateMasterWidget(
        context: Context,
        manager: AppWidgetManager,
        widgetId: Int,
        summary: HealthSummary,
    ) {
        val selectedTypes = MasterWidgetPreferences.selectedTypes(context, widgetId)
        val cycleMillis = MasterWidgetPreferences.cycleMinutes(context, widgetId) * 60_000
        val views = RemoteViews(context.packageName, R.layout.widget_master_flipper)
        views.setInt(R.id.widget_flipper, "setFlipInterval", cycleMillis)
        views.removeAllViews(R.id.widget_flipper)
        selectedTypes.forEach { type ->
            views.addView(R.id.widget_flipper, buildViews(context, type, summary))
        }
        manager.updateAppWidget(widgetId, views)
    }

    private fun buildViews(
        context: Context,
        type: HealthWidgetType,
        summary: HealthSummary,
    ): RemoteViews {
        val content = HealthMetricFormat.formatMetric(type.metricType, summary)
        val accent = content.accentArgb.toInt()
        val progress = ((content.progress ?: 0f).coerceIn(0f, 1f) * PROGRESS_SCALE).roundToInt()
        val views = RemoteViews(context.packageName, R.layout.widget_health_tile)
        views.setViewVisibility(R.id.widget_title, View.GONE)
        views.setProgressBar(R.id.widget_progress, PROGRESS_SCALE, progress, false)
        views.setColorStateList(
            R.id.widget_progress,
            "setProgressTintList",
            ColorStateList.valueOf(accent),
        )
        views.setColorStateList(
            R.id.widget_progress,
            "setProgressBackgroundTintList",
            ColorStateList.valueOf((accent and 0x00FFFFFF) or (51 shl 24)),
        )
        views.setTextViewText(R.id.widget_value, content.value)
        views.setTextViewText(R.id.widget_supporting, content.widgetSupportingText)
        views.setContentDescription(
            R.id.widget_root,
            "${content.title}: ${content.value}, ${content.widgetSupportingText}",
        )
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        if (launchIntent != null) {
            val pendingIntent = PendingIntent.getActivity(
                context,
                type.ordinal,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_root, pendingIntent)
        }
        return views
    }
}

class HealthWidgetRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != HealthWidgetRefresh.ACTION) return
        val pendingResult = goAsync()
        HealthWidgetUpdater.updateAll(context, pendingResult)
    }
}
