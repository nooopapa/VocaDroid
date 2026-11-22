package com.vocadroid.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.pow
import kotlin.math.sin

data class NoteBlock(val pitchIndex: Int, val step: Int, var length: Int = 2, val lyric: String = "la")

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(PianoRollView(this))
    }
}

class PianoRollView(context: Context) : View(context) {
    private val notesCount = 24 // 2 octavas (C4 a B5)
    private val stepsCount = 64 // 64 tiempos en la rejilla
    private val keyWidth = 140f
    private val cellWidth = 110f
    private val cellHeight = 75f

    private var scrollX = 0f
    private var scrollY = 0f
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var isDragging = false

    private val placedNotes = mutableListOf<NoteBlock>()
    private val noteNames = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    private val bgPaint = Paint().apply { color = Color.parseColor("#181820") }
    private val gridPaint = Paint().apply { color = Color.parseColor("#2A2A35"); strokeWidth = 2f }
    private val whiteKeyPaint = Paint().apply { color = Color.parseColor("#E8E8F0") }
    private val blackKeyPaint = Paint().apply { color = Color.parseColor("#22222A") }
    private val notePaint = Paint().apply { color = Color.parseColor("#39C5BB") } // Color Miku ;)
    private val textPaint = Paint().apply { color = Color.WHITE; textSize = 32f; isAntiAlias = true }
    private val keyTextPaint = Paint().apply { color = Color.BLACK; textSize = 28f; isAntiAlias = true }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        canvas.save()
        canvas.translate(keyWidth - scrollX, -scrollY)

        // Dibujar cuadrícula
        for (row in 0 until notesCount) {
            val y = row * cellHeight
            canvas.drawLine(0f, y, stepsCount * cellWidth, y, gridPaint)
        }
        for (col in 0 until stepsCount) {
            val x = col * cellWidth
            canvas.drawLine(x, 0f, x, notesCount * cellHeight, gridPaint)
        }

        // Dibujar bloques de notas
        for (note in placedNotes) {
            val left = note.step * cellWidth + 4f
            val top = note.pitchIndex * cellHeight + 4f
            val right = (note.step + note.length) * cellWidth - 4f
            val bottom = (note.pitchIndex + 1) * cellHeight - 4f
            canvas.drawRoundRect(left, top, right, bottom, 12f, 12f, notePaint)
            canvas.drawText(note.lyric, left + 16f, bottom - 22f, textPaint)
        }
        canvas.restore()

        // Dibujar teclado izquierdo fijo
        canvas.save()
        canvas.translate(0f, -scrollY)
        for (row in 0 until notesCount) {
            val y = row * cellHeight
            val midiNote = 72 - row // C5 hacia abajo
            val name = noteNames[midiNote % 12]
            val isBlack = name.contains("#")
            canvas.drawRect(0f, y, keyWidth, y + cellHeight - 2f, if (isBlack) blackKeyPaint else whiteKeyPaint)
            keyTextPaint.color = if (isBlack) Color.WHITE else Color.BLACK
            canvas.drawText("$name${midiNote / 12 - 1}", 20f, y + cellHeight * 0.65f, keyTextPaint)
        }
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchX = event.x
                lastTouchY = event.y
                isDragging = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - lastTouchX
                val dy = event.y - lastTouchY
                if (kotlin.math.abs(dx) > 15f || kotlin.math.abs(dy) > 15f) {
                    isDragging = true
                    scrollX = (scrollX - dx).coerceIn(0f, stepsCount * cellWidth - width + keyWidth)
                    scrollY = (scrollY - dy).coerceIn(0f, notesCount * cellHeight - height)
                    lastTouchX = event.x
                    lastTouchY = event.y
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!isDragging && event.x > keyWidth) {
                    val col = ((event.x - keyWidth + scrollX) / cellWidth).toInt()
                    val row = ((event.y + scrollY) / cellHeight).toInt()
                    if (row in 0 until notesCount && col in 0 until stepsCount) {
                        val existing = placedNotes.find { it.pitchIndex == row && col in it.step until (it.step + it.length) }
                        if (existing != null) {
                            placedNotes.remove(existing)
                        } else {
                            placedNotes.add(NoteBlock(row, col))
                            playNoteTone(72 - row)
                        }
                        invalidate()
                    }
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun playNoteTone(midiNote: Int) {
        Thread {
            val sampleRate = 44100
            val durationSec = 0.25
            val numSamples = (sampleRate * durationSec).toInt()
            val buffer = ShortArray(numSamples)
            val freq = 440.0 * 2.0.pow((midiNote - 69) / 12.0)

            for (i in 0 until numSamples) {
                val env = 1.0 - (i.toDouble() / numSamples) // Fade out suave para evitar clics
                val sample = sin(2.0 * Math.PI * i * freq / sampleRate) * env
                buffer[i] = (sample * Short.MAX_VALUE * 0.4).toInt().toShort()
            }

            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build())
                .setAudioFormat(AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build())
                .setBufferSizeInBytes(buffer.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()

            track.write(buffer, 0, buffer.size)
            track.play()
            Thread.sleep(300)
            track.release()
        }.start()
    }
}
