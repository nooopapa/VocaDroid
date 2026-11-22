package com.vocadroid.app

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

object SynthEngine {
    private var voicebankSamples: Map<String, File> = emptyMap()
    private var fallbackSample: File? = null

    fun setVoicebank(info: VoicebankInfo) {
        val map = mutableMapOf<String, File>()
        for (file in info.wavFiles) {
            val baseName = file.nameWithoutExtension.lowercase()
                .removePrefix("_")
                .trim()
            map[baseName] = file
        }
        voicebankSamples = map
        // Prioriza una vocal abierta ("a" o "あ") como muestra base si la sílaba exacta no existe
        fallbackSample = map["a"] ?: map["あ"] ?: info.wavFiles.firstOrNull()
    }

    fun playNoteTone(midiNote: Int, durationSec: Double, lyric: String = "a") {
        val cleanLyric = lyric.lowercase().trim()
        val sampleFile = voicebankSamples[cleanLyric] ?: fallbackSample

        if (sampleFile != null && sampleFile.exists()) {
            playWavSample(sampleFile, midiNote, durationSec)
        } else {
            playFallbackSynth(midiNote, durationSec)
        }
    }

    private fun playWavSample(wavFile: File, midiNote: Int, durationSec: Double) {
        Thread {
            try {
                val bytes = wavFile.readBytes()
                if (bytes.size <= 44) return@Thread

                val header = ByteBuffer.wrap(bytes, 0, 44).order(ByteOrder.LITTLE_ENDIAN)
                val channels = header.getShort(22).toInt().coerceAtLeast(1)
                val baseSampleRate = header.getInt(24).coerceIn(8000, 96000)
                val bitsPerSample = header.getShort(34).toInt()

                // Localiza el chunk "data" real dentro del WAV
                var dataOffset = 12
                var dataSize = 0
                while (dataOffset + 8 <= bytes.size) {
                    val chunkId = String(bytes, dataOffset, 4, Charsets.US_ASCII)
                    val chunkSize = ByteBuffer.wrap(bytes, dataOffset + 4, 4)
                        .order(ByteOrder.LITTLE_ENDIAN).int
                    if (chunkId == "data") {
                        dataOffset += 8
                        dataSize = chunkSize.coerceAtMost(bytes.size - dataOffset)
                        break
                    }
                    dataOffset += 8 + chunkSize
                }
                if (dataSize <= 0 || bitsPerSample != 16) {
                    playFallbackSynth(midiNote, durationSec)
                    return@Thread
                }

                // Convierte a mono PCM 16-bit y aplica envolvente suave para evitar clics
                val frameCount = dataSize / (2 * channels)
                val pcmBuffer = ByteBuffer.wrap(bytes, dataOffset, dataSize).order(ByteOrder.LITTLE_ENDIAN)
                val monoSamples = ShortArray(frameCount)
                for (i in 0 until frameCount) {
                    val sample = pcmBuffer.short
                    if (channels > 1) pcmBuffer.short // descarta canal derecho si es estéreo
                    monoSamples[i] = sample
                }

                // Afinación por semitonos respecto a C4 (MIDI 60)
                val pitchRatio = 2.0.pow((midiNote - 60) / 12.0)
                val targetRate = (baseSampleRate * pitchRatio).toInt().coerceIn(8000, 192000)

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
                            .setSampleRate(targetRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(monoSamples.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(monoSamples, 0, monoSamples.size)
                track.play()
                val sleepMs = (durationSec * 1000).toLong().coerceIn(140L, 2500L)
                Thread.sleep(sleepMs)
                track.stop()
                track.release()
            } catch (_: Exception) {
                playFallbackSynth(midiNote, durationSec)
            }
        }.start()
    }

    private fun playFallbackSynth(midiNote: Int, durationSec: Double) {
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
