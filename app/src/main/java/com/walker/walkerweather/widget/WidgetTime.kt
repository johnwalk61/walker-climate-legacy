package com.walker.walkerweather.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.glance.appwidget.GlanceAppWidgetManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Keeps the wide main widget's clock current: Glance widgets only repaint
 * when told to, so a per-minute inexact alarm updates just the main widget.
 * Only scheduled while a wide (>=300dp) main widget is placed; cancelled
 * when the last one is removed. In deep Doze the system may defer ticks.
 */
object WidgetTimeScheduler {
    const val ACTION_TICK = "com.walker.walkerclimate.WIDGET_TIME_TICK"
    private const val REQUEST_CODE = 9101

    private fun pendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, WidgetTimeReceiver::class.java).setAction(ACTION_TICK)
        return PendingIntent.getBroadcast(
            context, REQUEST_CODE, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** True when any placed main widget is wide enough to show the clock. */
    fun hasWideMainWidget(context: Context): Boolean {
        val awm = AppWidgetManager.getInstance(context)
        val ids = awm.getAppWidgetIds(ComponentName(context, WalkerWeatherWidgetReceiver::class.java))
        return ids.any { id ->
            val opts = awm.getAppWidgetOptions(id)
            val minW = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
            val maxW = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
            maxOf(minW, maxW) >= 300
        }
    }

    fun scheduleIfWide(context: Context) {
        val appContext = context.applicationContext
        if (!hasWideMainWidget(appContext)) {
            cancel(appContext)
            return
        }
        val am = appContext.getSystemService(AlarmManager::class.java) ?: return
        am.setInexactRepeating(
            AlarmManager.RTC_WAKEUP,
            System.currentTimeMillis() + 60_000L,
            60_000L,
            pendingIntent(appContext)
        )
    }

    fun cancel(context: Context) {
        val am = context.applicationContext.getSystemService(AlarmManager::class.java) ?: return
        am.cancel(pendingIntent(context.applicationContext))
    }
}

class WidgetTimeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            WidgetTimeScheduler.scheduleIfWide(context)
            return
        }
        val appContext = context.applicationContext
        val awm = AppWidgetManager.getInstance(appContext)
        val ids = awm.getAppWidgetIds(ComponentName(appContext, WalkerWeatherWidgetReceiver::class.java))
        if (ids.isEmpty()) {
            WidgetTimeScheduler.cancel(appContext)
            return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                val manager = GlanceAppWidgetManager(appContext)
                val widget = WalkerWeatherWidget()
                ids.forEach { widgetId ->
                    runCatching { widget.update(appContext, manager.getGlanceIdBy(widgetId)) }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
