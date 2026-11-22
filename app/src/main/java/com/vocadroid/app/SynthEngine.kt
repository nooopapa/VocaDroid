package com.vocadroid.app

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

object SynthEngine {
    fun playNoteTone(midiNote: Int, durationSec: Double) {
        Thread {
            val sampleRate = 44100
            val numSamples = (sampleRate * durationSec).toInt().coerceAtLeast(1800)
            val buffer = ShortArray(numSamples)
            val freq = 440.0 * 2.0.pow((midiNote - 69) / 12.0)

            val attackSamples = (sampleRate * 0.012).toInt()
            val releaseSamples = (sampleRate * 0.07).toInt()

            for (i in 0 until numSamples) {
                val t = i.toDouble() / sampleRate

                val attackEnv = if (i < attackSamples) i.toDouble() / attackSamples else 1.0
                val decayEnv = exp(-1.3 * t)
                val releaseEnv = if (i > numSamples - releaseSamples) {
                    (numSamples - i).toDouble() / releaseSamples
                } else {
                    1.0
                }
                val env = attackEnv * (0.48 + 0.52 * decayEnv) * releaseEnv

                val w = 2.0 * Math.PI * freq * t
                val sample = (
                    1.00 * sin(w) +
                    0.55 * sin(2.0 * w) +
                    0.30 * sin(3.0 * w) +
                    0.14 * sin(4.0 * w)
                ) / 1.99

                // Ganancia aumentada al 82% con límite seguro para evitar saturación
                val scaled = (sample * env * Short.MAX_VALUE * 0.82).toInt()
                buffer[i] = scaled.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(buffer.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()

            track.write(buffer, 0, buffer.size)
            track.play()
            Thread.sleep((durationSec * 1000).toLong() + 90L)
            track.release()
        }.start()
    }
}
