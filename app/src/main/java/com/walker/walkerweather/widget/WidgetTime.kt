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

    /** True when any animated widget is placed (its effect background is
     *  seeded by the minute, so it ticks with the clock). */
    fun hasAnimatedWidget(context: Context): Boolean {
        val awm = AppWidgetManager.getInstance(context)
        return awm.getAppWidgetIds(ComponentName(context, WalkerWeatherAnimatedWidgetReceiver::class.java)).isNotEmpty()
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
        if (!hasWideMainWidget(appContext) && !hasAnimatedWidget(appContext)) {
            cancel(appContext)
            return
        }
        scheduleNext(appContext)
    }

    /**
     * Schedule the next tick aligned to just after the next minute boundary.
     * A self-rescheduling chain (rather than setInexactRepeating, whose
     * batches drift minutes behind) keeps the widget clock within a minute
     * of the phone clock; each tick re-anchors to the coming boundary.
     */
    fun scheduleNext(context: Context) {
        val appContext = context.applicationContext
        val am = appContext.getSystemService(AlarmManager::class.java) ?: return
        val now = System.currentTimeMillis()
        val trigger = now - (now % 60_000L) + 60_000L + 250L
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pendingIntent(appContext))
        } catch (e: SecurityException) {
            // Exact-alarm permission not granted: one-shot inexact fallback,
            // re-anchored at the next minute by the receiver.
            am.set(AlarmManager.RTC_WAKEUP, trigger, pendingIntent(appContext))
        }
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
            com.walker.walkerweather.FlipAnnounceService.update(context)
            return
        }
        val appContext = context.applicationContext
        val awm = AppWidgetManager.getInstance(appContext)
        val ids = awm.getAppWidgetIds(ComponentName(appContext, WalkerWeatherWidgetReceiver::class.java))
        val animatedIds = awm.getAppWidgetIds(ComponentName(appContext, WalkerWeatherAnimatedWidgetReceiver::class.java))
        if (ids.isEmpty() && animatedIds.isEmpty()) {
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
                val animatedWidget = WalkerWeatherAnimatedWidget()
                animatedIds.forEach { widgetId ->
                    runCatching { animatedWidget.update(appContext, manager.getGlanceIdBy(widgetId)) }
                }
            } finally {
                // Chain the next minute-boundary tick (stops while no wide
                // main widget is placed).
                WidgetTimeScheduler.scheduleIfWide(appContext)
                pending.finish()
            }
        }
    }
}
