package com.lunardescent.game

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.max

/**
 * PC-speaker style sound: square-wave beeps and buzzy noise, synthesized
 * in real time. Nothing is loaded from disk or the network.
 */
class Sound {
    private val rate = 22050

    @Volatile var enabled = true
    @Volatile var thrust = false

    private val tunes = ConcurrentLinkedQueue<FloatArray>()
    @Volatile private var crashRequested = false
    @Volatile private var running = false
    private var thread: Thread? = null

    /** Queue a tune: pairs of (frequency Hz, duration s). Frequency 0 = rest. */
    fun play(vararg notes: Float) {
        if (enabled) tunes.add(notes)
    }

    fun crash() {
        if (enabled) crashRequested = true
    }

    fun start() {
        if (running) return
        running = true
        thread = Thread({ loop() }, "sound").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    fun stop() {
        running = false
        thread?.join(500)
        thread = null
        tunes.clear()
    }

    private fun loop() {
        val minBuf = AudioTrack.getMinBufferSize(
            rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(rate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(max(minBuf, 4096))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (e: Exception) {
            running = false
            return
        }
        track.play()

        val buf = ShortArray(256)
        val rnd = java.util.Random()
        var thrustSign = 1f
        var thrustEnv = 0f
        var tune: FloatArray? = null
        var noteIdx = -2
        var noteRemain = 0
        var noteFreq = 0f
        var phase = 0f
        var crashT = -1f
        var crashSign = 1f
        val dtSample = 1f / rate

        while (running) {
            if (crashRequested) {
                crashRequested = false
                crashT = 0f
            }
            val on = enabled
            for (i in buf.indices) {
                var v = 0f

                // Engine rumble: randomly toggled square wave (speaker "noise").
                val target = if (thrust && on) 1f else 0f
                thrustEnv += (target - thrustEnv) * 0.003f
                if (thrustEnv > 0.002f) {
                    if (rnd.nextFloat() < 0.018f) thrustSign = -thrustSign
                    v += thrustSign * 0.20f * thrustEnv
                }

                // Tunes / beeps.
                if (noteRemain <= 0) {
                    val t = tune
                    if (t != null && noteIdx + 3 < t.size) {
                        noteIdx += 2
                        noteFreq = t[noteIdx]
                        noteRemain = (t[noteIdx + 1] * rate).toInt()
                    } else {
                        tune = tunes.poll()
                        noteIdx = -2
                        noteFreq = 0f
                        if (tune != null && tune.size >= 2) {
                            noteIdx = 0
                            noteFreq = tune[0]
                            noteRemain = (tune[1] * rate).toInt()
                        }
                    }
                }
                if (noteRemain > 0) {
                    noteRemain--
                    if (noteFreq > 0f && on) {
                        phase += noteFreq * dtSample
                        if (phase >= 1f) phase -= 1f
                        v += if (phase < 0.5f) 0.16f else -0.16f
                    }
                }

                // Crash: noisy burst that decays.
                if (crashT >= 0f) {
                    val k = 1f - crashT / 1.3f
                    if (k <= 0f) {
                        crashT = -1f
                    } else {
                        if (rnd.nextFloat() < 0.01f + 0.25f * k * k) crashSign = -crashSign
                        if (on) v += crashSign * 0.35f * k
                        crashT += dtSample
                    }
                }

                buf[i] = (v.coerceIn(-1f, 1f) * 32000f).toInt().toShort()
            }
            track.write(buf, 0, buf.size)
        }
        try {
            track.stop()
        } catch (_: Exception) {
        }
        track.release()
    }
}
