package com.walker.walkerweather.widget

import android.content.Context
import android.util.Log
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Fire-and-forget widget updates on a detached scope (survives the caller
 *  finishing, e.g. closing the app right after tapping Update). Updates every
 *  widget class: main, hourly, daily and lock-screen. */
object WalkerWeatherWidgetProvider {
    fun updateAll(context: Context) {
        CoroutineScope(Dispatchers.Default).launch {
            runCatching { WalkerWeatherWidget.updateAllWidgets(context) }
                .onFailure { Log.e("WalkerWeatherWidget", "Widget update failed", it) }
            runCatching { WalkerWeatherHourlyWidget.updateAllWidgets(context) }
                .onFailure { Log.e("WalkerWeatherWidget", "Hourly widget update failed", it) }
            runCatching { WalkerWeatherDailyWidget.updateAllWidgets(context) }
                .onFailure { Log.e("WalkerWeatherWidget", "Daily widget update failed", it) }
            runCatching { WalkerWeatherLockscreenWidget().updateAll(context) }
                .onFailure { Log.e("WalkerWeatherWidget", "Lock-screen widget update failed", it) }
        }
    }
}
