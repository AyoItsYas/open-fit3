package com.openfit3.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle
import com.openfit3.ui.format.HealthMetricType

/** The six health tiles that can be placed on the home screen as app widgets. */
enum class HealthWidgetType(
    val providerClass: Class<out AppWidgetProvider>,
    val metricType: HealthMetricType,
) {
    STEPS(StepsWidgetProvider::class.java, HealthMetricType.STEPS),
    DISTANCE(DistanceWidgetProvider::class.java, HealthMetricType.DISTANCE),
    WATER(WaterWidgetProvider::class.java, HealthMetricType.WATER),
    SLEEP(SleepWidgetProvider::class.java, HealthMetricType.SLEEP),
    HEART_RATE(HeartRateWidgetProvider::class.java, HealthMetricType.HEART_RATE),
    BLOOD_OXYGEN(BloodOxygenWidgetProvider::class.java, HealthMetricType.BLOOD_OXYGEN),
    ;

    val displayName: String get() = metricType.title
}

abstract class HealthWidgetProvider(
    private val type: HealthWidgetType,
) : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val pendingResult = goAsync()
        HealthWidgetUpdater.update(context, appWidgetIds, type, pendingResult)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        val pendingResult = goAsync()
        HealthWidgetUpdater.update(context, intArrayOf(appWidgetId), type, pendingResult)
    }
}

class StepsWidgetProvider : HealthWidgetProvider(HealthWidgetType.STEPS)

class DistanceWidgetProvider : HealthWidgetProvider(HealthWidgetType.DISTANCE)

class WaterWidgetProvider : HealthWidgetProvider(HealthWidgetType.WATER)

class SleepWidgetProvider : HealthWidgetProvider(HealthWidgetType.SLEEP)

class HeartRateWidgetProvider : HealthWidgetProvider(HealthWidgetType.HEART_RATE)

class BloodOxygenWidgetProvider : HealthWidgetProvider(HealthWidgetType.BLOOD_OXYGEN)

/** Single configurable widget that cycles through the selected health tiles. */
class MasterWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val pendingResult = goAsync()
        HealthWidgetUpdater.updateMaster(context, appWidgetIds, pendingResult)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        val pendingResult = goAsync()
        HealthWidgetUpdater.updateMaster(context, intArrayOf(appWidgetId), pendingResult)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        appWidgetIds.forEach { MasterWidgetPreferences.clear(context, it) }
    }
}
