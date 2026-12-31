package com.openfit3.health

import android.content.Context
import android.content.Intent

/** Asks the app's home-screen health widgets to refresh from the latest persisted data. */
object HealthWidgetRefresh {
    const val ACTION = "com.openfit3.action.REFRESH_HEALTH_WIDGETS"

    fun request(context: Context) {
        runCatching {
            context.sendBroadcast(Intent(ACTION).setPackage(context.packageName))
        }
    }
}
