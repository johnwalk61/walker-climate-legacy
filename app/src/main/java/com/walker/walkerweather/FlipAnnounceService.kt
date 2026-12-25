package com.walker.walkerweather

import android.app.Service
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Flip-to-Shhh announcer: when the phone is flipped face down, wait for
 *  the system Flip-to-Shhh DND to engage (a few seconds), then — if DND
 *  really is on — speak "Going dark." once per flip. Runs only while the
 *  user has the setting enabled (Settings → Announce going dark, requires
 *  Speak alerts aloud). Best-effort background listening: Android may stop
 *  the process under battery pressure, in which case it restarts on the
 *  next app launch or boot. */
class FlipAnnounceService : Service(), SensorEventListener {
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var downSinceMs = 0L
    private var lastEventMs = 0L
    private var lastDown = false
    private var announcedThisFlip = false
    private var checkPending = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val sm = getSystemService(SensorManager::class.java)
        val accel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (accel != null) {
            sm.unregisterListener(this)
            sm.registerListener(this, accel, SensorManager.SENSOR_DELAY_NORMAL)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        getSystemService(SensorManager::class.java)?.unregisterListener(this)
        handler.removeCallbacksAndMessages(null)
        scope.cancel()
        super.onDestroy()
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val now = System.currentTimeMillis()
        lastEventMs = now
        val down = event.values[2] < -6.5f
        lastDown = down
        if (down) {
            if (downSinceMs == 0L) downSinceMs = now
            if (!announcedThisFlip && !checkPending && now - downSinceMs >= 1_500L) {
                // Face down sustained: give Flip to Shhh a few seconds to
                // engage DND before checking, per the user's request.
                checkPending = true
                handler.postDelayed({ checkAndAnnounce() }, 3_000L)
            }
        } else {
            downSinceMs = 0L
            announcedThisFlip = false
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun checkAndAnnounce() {
        checkPending = false
        val stillDown = lastDown && System.currentTimeMillis() - lastEventMs < 1_500L
        if (!stillDown || announcedThisFlip) return
        if (!AutoRefresh.flipAnnounceEnabled(this) || !AutoRefresh.speakEnabled(this)) return
        if (!Speaker.isDndOn(this)) return
        announcedThisFlip = true
        val ctx = applicationContext
        scope.launch {
            // userInitiated bypasses the DND/face-down speech suppression —
            // hearing this confirmation is the whole point of it.
            Speaker.speak(ctx, "Going dark.", userInitiated = true)
        }
    }

    companion object {
        /** Starts or stops the listener to match the user's setting. */
        fun update(context: Context) {
            val app = context.applicationContext
            val intent = Intent(app, FlipAnnounceService::class.java)
            if (AutoRefresh.flipAnnounceEnabled(app)) {
                runCatching { app.startService(intent) }
            } else {
                runCatching { app.stopService(intent) }
            }
        }
    }
}
