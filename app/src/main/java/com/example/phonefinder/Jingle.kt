package com.example.phonefinder

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * Synthesizes a short looping arpeggio and plays it on the ALARM stream at max
 * volume, so it is audible even when the phone is on silent/vibrate.
 */
object Jingle {
    private const val SAMPLE_RATE = 44_100
    private const val PLAY_FOR_MS = 30_000L

    private val handler = Handler(Looper.getMainLooper())
    private var track: AudioTrack? = null
    private var savedVolume: Int? = null
    private var onDone: (() -> Unit)? = null
    private val autoStop = Runnable { stop() }

    val isPlaying get() = track != null

    fun play(context: Context, onFinished: () -> Unit = {}) {
        if (isPlaying) return
        val audio = context.getSystemService(AudioManager::class.java)
        try {
            savedVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            audio.setStreamVolume(
                AudioManager.STREAM_ALARM,
                audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0
            )
        } catch (_: SecurityException) {
            savedVolume = null
        }

        val pcm = buildMelody()
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.size * 2)
            .build()
        t.write(pcm, 0, pcm.size)
        t.setLoopPoints(0, pcm.size, -1)
        t.play()
        track = t
        onDone = onFinished
        handler.postDelayed(autoStop, PLAY_FOR_MS)
        restoreTarget = audio
    }

    private var restoreTarget: AudioManager? = null

    fun stop() {
        handler.removeCallbacks(autoStop)
        track?.run {
            try { stop() } catch (_: IllegalStateException) {}
            release()
        }
        track = null
        savedVolume?.let { v ->
            try { restoreTarget?.setStreamVolume(AudioManager.STREAM_ALARM, v, 0) } catch (_: SecurityException) {}
        }
        savedVolume = null
        val cb = onDone
        onDone = null
        cb?.invoke()
    }

    /** C5 E5 G5 C6 G5 E5 C6 — then a rest. Bright enough to cut through a room. */
    private fun buildMelody(): ShortArray {
        val notes = listOf(523.25, 659.25, 783.99, 1046.5, 783.99, 659.25, 1046.5)
        val noteMs = 140
        val gapMs = 30
        val restMs = 450
        val out = ArrayList<Short>()
        for (freq in notes) {
            val n = SAMPLE_RATE * noteMs / 1000
            val fade = SAMPLE_RATE * 10 / 1000
            for (i in 0 until n) {
                val env = min(1.0, min(i, n - i).toDouble() / fade)
                // Fundamental + a bit of 2nd harmonic so small speakers project it.
                val s = sin(2 * PI * freq * i / SAMPLE_RATE) * 0.75 +
                        sin(4 * PI * freq * i / SAMPLE_RATE) * 0.2
                out.add((s * env * Short.MAX_VALUE * 0.9).toInt().toShort())
            }
            repeat(SAMPLE_RATE * gapMs / 1000) { out.add(0) }
        }
        repeat(SAMPLE_RATE * restMs / 1000) { out.add(0) }
        return out.toShortArray()
    }
}
