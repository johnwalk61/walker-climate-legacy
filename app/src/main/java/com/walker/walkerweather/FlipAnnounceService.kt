package com.walker.walkerweather

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Flip-to-Shhh announcer: when the phone is flipped face down, wait for
 *  the system Flip-to-Shhh DND to engage (a few seconds), then — if DND
 *  really is on — speak "Going dark." once per flip. Runs only while the
 *  user has the setting enabled (Settings → Announce going dark, requires
 *  Speak alerts aloud).
 *
 *  This is a foreground service (low-importance ongoing notification)
 *  because Android stops plain background started services "due to app
 *  idle" within about a minute on this device — which killed the first
 *  version ~1s after a flip, before its delayed DND check could run.
 *
 *  Laying the phone face down also turns the screen (and suspends the CPU)
 *  via the proximity sensor almost immediately, which would starve both
 *  the sensor stream and the delayed check. So the first face-down event
 *  takes a short partial wake lock (30s hard cap) that keeps the CPU
 *  awake until the check — and any announcement — has completed. */
class FlipAnnounceService : Service(), SensorEventListener {
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var downSinceMs = 0L
    private var lastEventMs = 0L
    private var lastDown = false
    private var announcedThisFlip = false
    private var checkPending = false
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundified()
        Log.d(TAG, "service started")
        val sm = getSystemService(SensorManager::class.java)
        val accel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (accel != null) {
            sm.unregisterListener(this)
            sm.registerListener(this, accel, SensorManager.SENSOR_DELAY_NORMAL)
        } else {
            Log.w(TAG, "no accelerometer available")
        }
        return START_STICKY
    }

    override fun onDestroy() {
        getSystemService(SensorManager::class.java)?.unregisterListener(this)
        handler.removeCallbacksAndMessages(null)
        releaseWakeLock()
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
            if (downSinceMs == 0L) {
                downSinceMs = now
                acquireWakeLock()
                Log.d(TAG, "face-down detected, wake lock held")
            }
            if (!announcedThisFlip && !checkPending && now - downSinceMs >= 800L) {
                // Face down sustained: give Flip to Shhh a few seconds to
                // engage DND before checking (CPU stays awake via the lock).
                checkPending = true
                handler.postDelayed({ checkAndAnnounce(attempt = 0) }, 3_000L)
            }
        } else {
            downSinceMs = 0L
            announcedThisFlip = false
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun checkAndAnnounce(attempt: Int) {
        checkPending = false
        val pm = getSystemService(PowerManager::class.java)
        val screenOff = pm?.isInteractive == false
        val stillDown = lastDown && (System.currentTimeMillis() - lastEventMs < 2_500L || screenOff)
        val flipOn = AutoRefresh.flipAnnounceEnabled(this)
        val speakOn = AutoRefresh.speakEnabled(this)
        val dndOn = Speaker.isDndOn(this)
        Log.d(
            TAG,
            "check attempt=$attempt stillDown=$stillDown screenOff=$screenOff " +
                "flipOn=$flipOn speakOn=$speakOn dndOn=$dndOn announced=$announcedThisFlip"
        )
        if (!stillDown || announcedThisFlip) {
            releaseWakeLock()
            return
        }
        if (!flipOn || !speakOn) {
            releaseWakeLock()
            return
        }
        if (dndOn) {
            announcedThisFlip = true
            val ctx = applicationContext
            scope.launch {
                try {
                    // userInitiated bypasses the DND/face-down speech
                    // suppression — hearing this confirmation is the point.
                    Speaker.speak(ctx, "Going dark.", userInitiated = true, alarmStream = true)
                } finally {
                    releaseWakeLock()
                }
            }
        } else if (attempt == 0) {
            // Flip to Shhh may be slower than our first wait; re-check once.
            checkPending = true
            handler.postDelayed({ checkAndAnnounce(attempt = 1) }, 2_500L)
        } else {
            releaseWakeLock()
        }
    }

    /** Promotes to a foreground service so the system won't stop us for
     *  app idle while the toggle is on. Low-importance notification. */
    private fun startForegroundified() {
        runCatching {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Flip to Shhh announcer", NotificationManager.IMPORTANCE_LOW)
                        .apply { description = "Listening for a face-down flip to announce going dark" }
                )
            }
            val notification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Going dark announcer on")
                .setContentText("Listening for Flip to Shhh…")
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build()
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIF_ID, notification)
            }
        }.onFailure { Log.w(TAG, "startForeground failed: ${it.message}") }
    }

    private fun acquireWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) return
            val pm = getSystemService(PowerManager::class.java) ?: return
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WalkerClimate:flip-announce").apply {
                setReferenceCounted(false)
                acquire(30_000L)
            }
        }.onFailure { Log.w(TAG, "wake lock failed: ${it.message}") }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    companion object {
        private const val TAG = "FlipAnnounce"
        private const val CHANNEL_ID = "flip_announce"
        private const val NOTIF_ID = 9401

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
