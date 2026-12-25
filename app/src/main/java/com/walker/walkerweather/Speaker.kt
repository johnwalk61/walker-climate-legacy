package com.walker.walkerweather

import android.app.NotificationManager
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Bundle
import android.util.Log
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/** Speaks [text] with the system TTS voice, suspending until the utterance
 *  finishes (or fails/times out). Fails silently if no voice is available.
 *  Unless [userInitiated], speech is suppressed while Do Not Disturb is on
 *  or the phone is face down, when the Respect Do Not Disturb preference
 *  is enabled. */
object Speaker {
    fun isDndOn(context: Context): Boolean {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return false
        // Interruption filter only: vibrate/silent ringer mode is a normal
        // ring setting for many people, not DND — treating it as quiet time
        // suppressed all speech. (v1.26's ringer-mode fallback caused that.)
        return runCatching { nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL }.getOrDefault(false)
    }

    fun honorDndEnabled(context: Context): Boolean =
        context.getSharedPreferences(AutoRefresh.PREFS, Context.MODE_PRIVATE).getBoolean("honor_dnd", true)

    /** True when the device is lying face down (gravity along -Z, sampled
     *  briefly via the accelerometer). Fails open (false) on timeout. */
    suspend fun isFaceDown(context: Context): Boolean {
        val sm = context.getSystemService(SensorManager::class.java) ?: return false
        val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return false
        return withTimeoutOrNull(900) {
            suspendCancellableCoroutine { cont ->
                val listener = object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent) {
                        sm.unregisterListener(this)
                        if (cont.isActive) cont.resume(event.values[2] < -6.5f)
                    }
                    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
                }
                sm.registerListener(listener, accel, SensorManager.SENSOR_DELAY_NORMAL)
                cont.invokeOnCancellation { sm.unregisterListener(listener) }
            }
        } ?: false
    }

    suspend fun speak(context: Context, text: String, userInitiated: Boolean = false, alarmStream: Boolean = false) {
        if (text.isBlank()) return
        if (!userInitiated && honorDndEnabled(context) && (isDndOn(context) || isFaceDown(context))) return
        // Alarm-stream volume can be startlingly loud; cap it for this
        // utterance (restored afterwards) so the confirmation stays modest.
        val audioManager = if (alarmStream) context.getSystemService(AudioManager::class.java) else null
        var savedAlarmVolume = -1
        var alarmCapped = false
        if (alarmStream && audioManager != null) {
            savedAlarmVolume = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
            val cap = (audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM) * 0.5f)
                .roundToInt().coerceAtLeast(1)
            if (savedAlarmVolume > cap) {
                runCatching { audioManager.setStreamVolume(AudioManager.STREAM_ALARM, cap, 0) }
                alarmCapped = true
            }
        }
        fun restoreAlarmVolume() {
            if (alarmCapped && savedAlarmVolume >= 0) {
                runCatching { audioManager?.setStreamVolume(AudioManager.STREAM_ALARM, savedAlarmVolume, 0) }
                alarmCapped = false
            }
        }
        withTimeoutOrNull(25_000) {
            suspendCancellableCoroutine<Unit> { cont ->
                var tts: TextToSpeech? = null
                var finished = false
                fun finish() {
                    if (finished) return
                    finished = true
                    runCatching { tts?.stop() }
                    runCatching { tts?.shutdown() }
                    restoreAlarmVolume()
                    if (cont.isActive) cont.resume(Unit)
                }
                tts = TextToSpeech(context.applicationContext) { status ->
                    if (finished) return@TextToSpeech
                    if (status != TextToSpeech.SUCCESS) {
                        finish()
                        return@TextToSpeech
                    }
                    val langResult = tts?.setLanguage(Locale.getDefault())
                    if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                        finish()
                        return@TextToSpeech
                    }
                    if (alarmStream) {
                        // Alarm-stream audio bypasses Zen/DND media muting, so
                        // the confirmation is audible even with Flip to Shhh on
                        // (plain TTS is classified as media and gets silenced).
                        runCatching {
                            tts?.setAudioAttributes(
                                AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_ALARM)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                    .build()
                            )
                        }
                    }
                    val params = Bundle().apply {
                        putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, "walker-weather-alert")
                        if (alarmStream) {
                            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_ALARM)
                            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 0.7f)
                        }
                    }
                    val res = tts?.speak(text, TextToSpeech.QUEUE_FLUSH, params, "walker-weather-alert")
                    if (res != TextToSpeech.SUCCESS) finish()
                }
                tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        Log.d("Speaker", "utterance started: $text")
                    }
                    override fun onDone(utteranceId: String?) {
                        Log.d("Speaker", "utterance done: $text")
                        finish()
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        Log.w("Speaker", "utterance error (legacy): $text")
                        finish()
                    }
                    override fun onError(utteranceId: String?, errorCode: Int) {
                        Log.w("Speaker", "utterance error $errorCode: $text")
                        finish()
                    }
                })
                cont.invokeOnCancellation {
                    runCatching { tts?.stop() }
                    runCatching { tts?.shutdown() }
                    restoreAlarmVolume()
                }
            }
        }
    }
}
