package com.vocadroid.app

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.pow
import kotlin.math.sin

object SynthEngine {
    fun playNoteTone(midiNote: Int, durationSec: Double) {
        Thread {
            val sampleRate = 44100
            val numSamples = (sampleRate * durationSec).toInt().coerceAtLeast(1000)
            val buffer = ShortArray(numSamples)
            val freq = 440.0 * 2.0.pow((midiNote - 69) / 12.0)

            for (i in 0 until numSamples) {
                val env = 1.0 - (i.toDouble() / numSamples)
                val sample = sin(2.0 * Math.PI * i * freq / sampleRate) * env
                buffer[i] = (sample * Short.MAX_VALUE * 0.35).toInt().toShort()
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
            Thread.sleep((durationSec * 1000).toLong() + 50L)
            track.release()
        }.start()
    }
}
