package com.walker.walkerweather.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.util.Log
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Fire-and-forget widget updates on a detached scope (survives the caller
 *  finishing, e.g. closing the app right after tapping Update).
 *
 *  Updates are routed explicitly by receiver component (AppWidgetManager
 *  widget IDs per receiver, updated with that receiver's widget class)
 *  rather than via Glance's class->receiver mapping, whose cached datastore
 *  can go stale/confuse classes when several Glance widget classes coexist —
 *  that made the hourly/daily widgets occasionally refresh with the main
 *  widget's big-temperature layout. */
object WalkerWeatherWidgetProvider {
    fun updateAll(context: Context) {
        CoroutineScope(Dispatchers.Default).launch {
            val appContext = context.applicationContext
            val awm = AppWidgetManager.getInstance(appContext)
            val manager = GlanceAppWidgetManager(appContext)
            suspend fun updateReceiver(receiver: Class<*>, widget: GlanceAppWidget, label: String) {
                runCatching {
                    val ids = awm.getAppWidgetIds(ComponentName(appContext, receiver))
                    ids.forEach { widgetId ->
                        widget.update(appContext, manager.getGlanceIdBy(widgetId))
                    }
                }.onFailure { Log.e("WalkerWeatherWidget", "$label widget update failed", it) }
            }
            updateReceiver(WalkerWeatherWidgetReceiver::class.java, WalkerWeatherWidget(), "Main")
            updateReceiver(WalkerWeatherHourlyWidgetReceiver::class.java, WalkerWeatherHourlyWidget(), "Hourly")
            updateReceiver(WalkerWeatherDailyWidgetReceiver::class.java, WalkerWeatherDailyWidget(), "Daily")
            updateReceiver(WalkerWeatherLockscreenReceiver::class.java, WalkerWeatherLockscreenWidget(), "Lock-screen")
            updateReceiver(WalkerWeatherCardWidgetReceiver::class.java, WalkerWeatherCardWidget(), "Card")
            updateReceiver(WalkerWeatherPillWidgetReceiver::class.java, WalkerWeatherPillWidget(), "Pill")
            updateReceiver(WalkerWeatherNowcastWidgetReceiver::class.java, WalkerWeatherNowcastWidget(), "Nowcast")
            updateReceiver(WalkerWeatherAqiWidgetReceiver::class.java, WalkerWeatherAqiWidget(), "AQI")
            updateReceiver(WalkerWeatherAnimatedWidgetReceiver::class.java, WalkerWeatherAnimatedWidget(), "Animated")
        }
    }
}
