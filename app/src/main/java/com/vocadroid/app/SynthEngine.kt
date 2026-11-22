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
            val numSamples = (sampleRate * durationSec).toInt().coerceAtLeast(1500)
            val buffer = ShortArray(numSamples)
            val freq = 440.0 * 2.0.pow((midiNote - 69) / 12.0)

            val attackSamples = (sampleRate * 0.015).toInt() // Ataque suave de 15ms (sin clics)
            val releaseSamples = (sampleRate * 0.08).toInt() // Cola suave de 80ms

            for (i in 0 until numSamples) {
                val t = i.toDouble() / sampleRate

                // Envolvente ADSR natural tipo piano eléctrico / sinte vocal
                val attackEnv = if (i < attackSamples) i.toDouble() / attackSamples else 1.0
                val decayEnv = exp(-1.8 * t)
                val releaseEnv = if (i > numSamples - releaseSamples) {
                    (numSamples - i).toDouble() / releaseSamples
                } else {
                    1.0
                }
                val env = attackEnv * (0.35 + 0.65 * decayEnv) * releaseEnv

                // Suma de armónicos para timbre cálido (fundamental + octava + quinta + brillo suave)
                val w = 2.0 * Math.PI * freq * t
                val sample = (
                    1.00 * sin(w) +
                    0.45 * sin(2.0 * w) +
                    0.22 * sin(3.0 * w) +
                    0.10 * sin(4.0 * w)
                ) / 1.77

                buffer[i] = (sample * env * Short.MAX_VALUE * 0.42).toInt().toShort()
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
