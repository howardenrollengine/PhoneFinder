package com.example.phonefinder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService
import java.io.IOException

/**
 * Foreground service that keeps the mic open, runs an offline Vosk recognizer
 * restricted to the trigger phrase, and plays the jingle when it hears it.
 */
class ListenerService : Service(), RecognitionListener {

    companion object {
        private const val TAG = "PhoneFinder"
        private const val ACTION_START = "start"
        private const val ACTION_STOP = "stop"
        private const val ACTION_RELOAD = "reload"
        private const val ACTION_FOUND = "found"
        private const val CHANNEL_LISTENING = "listening"
        private const val CHANNEL_RINGING = "ringing"
        private const val NOTIF_ID = 1
        private const val SAMPLE_RATE = 16_000f

        fun start(ctx: Context) = ContextCompat.startForegroundService(ctx, intent(ctx, ACTION_START))
        fun stop(ctx: Context) { ctx.startService(intent(ctx, ACTION_STOP)) }
        fun reload(ctx: Context) {
            if (ListenerState.running.value) ctx.startService(intent(ctx, ACTION_RELOAD))
        }

        private fun intent(ctx: Context, action: String) =
            Intent(ctx, ListenerService::class.java).setAction(action)
    }

    private var model: Model? = null
    private var speech: SpeechService? = null
    private var phrase = ""
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                shutdown()
                return START_NOT_STICKY
            }
            ACTION_FOUND -> {
                Jingle.stop() // its onFinished callback resumes listening
                return START_STICKY
            }
            ACTION_RELOAD -> {
                startRecognizer()
                return START_STICKY
            }
        }

        // ACTION_START, or a sticky restart by the system (null intent).
        createChannels()
        try {
            ServiceCompat.startForeground(
                this, NOTIF_ID, listeningNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } catch (e: Exception) {
            // Android 14+ refuses to start a mic service while the app is in the
            // background (e.g. a sticky restart). The user has to open the app.
            Log.w(TAG, "Could not start foreground service", e)
            ListenerState.status.value = "Stopped — open the app to resume"
            stopSelf()
            return START_NOT_STICKY
        }
        ListenerState.running.value = true
        acquireWakeLock()
        if (model == null) loadModel() else if (speech == null) startRecognizer()
        return START_STICKY
    }

    private fun loadModel() {
        ListenerState.status.value = "Loading speech model…"
        StorageService.unpack(this, "model-en-us", "model",
            { m ->
                model = m
                startRecognizer()
            },
            { e ->
                Log.e(TAG, "Model unpack failed", e)
                ListenerState.status.value = "Model failed to load: ${e.message}"
            })
    }

    private fun startRecognizer() {
        val m = model ?: return
        speech?.let { it.stop(); it.shutdown() }
        speech = null

        phrase = Prefs.phrase(this)
        // "[unk]" soaks up everything that isn't the phrase, which keeps
        // ordinary conversation from being forced into a false match.
        val grammar = JSONArray(listOf(phrase, "[unk]")).toString()
        try {
            val rec = Recognizer(m, SAMPLE_RATE, grammar)
            speech = SpeechService(rec, SAMPLE_RATE).also { it.startListening(this) }
            ListenerState.status.value = "Listening for \"$phrase\""
        } catch (e: IOException) {
            Log.e(TAG, "Mic unavailable", e)
            ListenerState.status.value = "Microphone unavailable: ${e.message}"
        }
    }

    private fun shutdown() {
        Jingle.stop()
        speech?.let { it.stop(); it.shutdown() }
        speech = null
        model?.close()
        model = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        ListenerState.running.value = false
        ListenerState.status.value = "Not listening"
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (ListenerState.running.value) shutdown()
        super.onDestroy()
    }

    // ---- RecognitionListener (called on the main thread) ----

    override fun onResult(hypothesis: String) = handle(hypothesis)
    override fun onFinalResult(hypothesis: String) = handle(hypothesis)
    override fun onPartialResult(hypothesis: String) {
        // Partial results fire many times per second; we only act on
        // end-of-utterance results to cut down on false triggers.
    }

    override fun onError(e: Exception) {
        Log.e(TAG, "Recognizer error", e)
        ListenerState.status.value = "Recognizer error: ${e.message}"
    }

    override fun onTimeout() {}

    private fun handle(hypothesis: String) {
        val text = JSONObject(hypothesis).optString("text").trim()
        if (text.isEmpty() || text == "[unk]") return
        ListenerState.lastHeard.value = text
        Log.d(TAG, "Heard: $text")
        if (Prefs.normalize(text).contains(phrase)) ring()
    }

    private fun ring() {
        if (Jingle.isPlaying) return
        speech?.setPause(true) // don't listen to ourselves
        ListenerState.status.value = "Ringing!"
        notificationManager().notify(NOTIF_ID, ringingNotification())
        Jingle.play(this) {
            speech?.setPause(false)
            ListenerState.status.value = "Listening for \"$phrase\""
            notificationManager().notify(NOTIF_ID, listeningNotification())
        }
    }

    // ---- Notifications ----

    private fun notificationManager() = getSystemService(NotificationManager::class.java)

    private fun createChannels() {
        val nm = notificationManager()
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_LISTENING, "Listening", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "Shown while Phone Finder is listening for your phrase" }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_RINGING, "Ringing", NotificationManager.IMPORTANCE_HIGH)
                .apply {
                    description = "Shown while the phone is playing the find-me jingle"
                    setSound(null, null) // the jingle is the sound
                }
        )
    }

    private fun openAppIntent() = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun serviceIntent(action: String, requestCode: Int) = PendingIntent.getService(
        this, requestCode, intent(this, action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun listeningNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_LISTENING)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Listening for your phrase")
            .setContentText("Say \"${Prefs.phrase(this)}\" to make this phone sing")
            .setOngoing(true)
            .setContentIntent(openAppIntent())
            .addAction(0, "Stop listening", serviceIntent(ACTION_STOP, 1))
            .build()

    private fun ringingNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_RINGING)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Here I am!")
            .setContentText("Tap to stop the jingle")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setOngoing(true)
            .setContentIntent(serviceIntent(ACTION_FOUND, 2))
            .addAction(0, "Found it", serviceIntent(ACTION_FOUND, 3))
            .build()

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        // Keeps the CPU awake to process audio while the screen is off.
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PhoneFinder:listen")
            .apply { acquire() }
    }
}
