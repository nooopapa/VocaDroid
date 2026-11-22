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
import android.view.ScaleGestureDetector
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.abs
import kotlin.math.max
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
    private val baseKeyWidth = 130f
    private val baseCellWidth = 100f
    private val baseCellHeight = 72f

    private var scaleFactor = 1.0f
    private val minScale = 0.55f
    private val maxScale = 2.4f

    private val cellWidth get() = baseCellWidth * scaleFactor
    private val cellHeight get() = baseCellHeight * scaleFactor

    private var scrollX = 0f
    private var scrollY = 0f
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var isDragging = false
    private var gestureLocked = false // Bloquea edición de notas durante zoom o multitouch

    private val placedNotes = mutableListOf<NoteBlock>()
    private val noteNames = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    private val bgPaint = Paint().apply { color = Color.parseColor("#181820") }
    private val gridPaint = Paint().apply { color = Color.parseColor("#2A2A35"); strokeWidth = 2f }
    private val whiteKeyPaint = Paint().apply { color = Color.parseColor("#E8E8F0") }
    private val blackKeyPaint = Paint().apply { color = Color.parseColor("#22222A") }
    private val notePaint = Paint().apply { color = Color.parseColor("#39C5BB") }
    private val textPaint = Paint().apply { color = Color.WHITE; textSize = 30f; isAntiAlias = true }
    private val keyTextPaint = Paint().apply { color = Color.BLACK; textSize = 26f; isAntiAlias = true }
    private val lockBadgePaint = Paint().apply { color = Color.parseColor("#CC39C5BB") }
    private val lockTextPaint = Paint().apply { color = Color.BLACK; textSize = 28f; isFakeBoldText = true; isAntiAlias = true }

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            gestureLocked = true
            isDragging = true
            return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val oldScale = scaleFactor
            scaleFactor = (scaleFactor * detector.scaleFactor).coerceIn(minScale, maxScale)
            val ratio = scaleFactor / oldScale

            // Mantener centrado el punto del pellizco al hacer zoom
            val focusX = detector.focusX - baseKeyWidth
            val focusY = detector.focusY
            scrollX = (scrollX + focusX) * ratio - focusX
            scrollY = (scrollY + focusY) * ratio - focusY
            clampScroll()
            invalidate()
            return true
        }
    })

    private fun clampScroll() {
        val maxScrollX = max(0f, stepsCount * cellWidth - (width - baseKeyWidth))
        val maxScrollY = max(0f, notesCount * cellHeight - height)
        scrollX = scrollX.coerceIn(0f, maxScrollX)
        scrollY = scrollY.coerceIn(0f, maxScrollY)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        canvas.save()
        canvas.translate(baseKeyWidth - scrollX, -scrollY)

        // Cuadrícula escalable
        for (row in 0 until notesCount) {
            val y = row * cellHeight
            canvas.drawLine(0f, y, stepsCount * cellWidth, y, gridPaint)
        }
        for (col in 0 until stepsCount) {
            val x = col * cellWidth
            canvas.drawLine(x, 0f, x, notesCount * cellHeight, gridPaint)
        }

        // Bloques de notas
        textPaint.textSize = (28f * scaleFactor).coerceIn(18f, 42f)
        for (note in placedNotes) {
            val left = note.step * cellWidth + 3f
            val top = note.pitchIndex * cellHeight + 3f
            val right = (note.step + note.length) * cellWidth - 3f
            val bottom = (note.pitchIndex + 1) * cellHeight - 3f
            canvas.drawRoundRect(left, top, right, bottom, 10f, 10f, notePaint)
            canvas.drawText(note.lyric, left + 12f, bottom - cellHeight * 0.28f, textPaint)
        }
        canvas.restore()

        // Teclado izquierdo fijo (acompaña el zoom vertical)
        canvas.save()
        canvas.translate(0f, -scrollY)
        keyTextPaint.textSize = (24f * scaleFactor).coerceIn(16f, 34f)
        for (row in 0 until notesCount) {
            val y = row * cellHeight
            val midiNote = 72 - row // C5 hacia abajo
            val name = noteNames[midiNote % 12]
            val isBlack = name.contains("#")
            canvas.drawRect(0f, y, baseKeyWidth, y + cellHeight - 2f, if (isBlack) blackKeyPaint else whiteKeyPaint)
            keyTextPaint.color = if (isBlack) Color.WHITE else Color.BLACK
            canvas.drawText("$name${midiNote / 12 - 1}", 16f, y + cellHeight * 0.65f, keyTextPaint)
        }
        canvas.restore()

        // Indicador visual cuando el toque de notas está bloqueado por zoom/multitouch
        if (gestureLocked) {
            val badgeW = 290f
            val badgeH = 56f
            val left = width - badgeW - 24f
            canvas.drawRoundRect(left, 24f, width - 24f, 24f + badgeH, 16f, 16f, lockBadgePaint)
            canvas.drawText("ZOOM (${String.format("%.1f", scaleFactor)}x)", left + 28f, 62f, lockTextPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)

        // Si hay 2 o más dedos en pantalla, bloqueamos toda edición de notas hasta soltar todos
        if (event.pointerCount >= 2) {
            gestureLocked = true
            isDragging = true
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchX = event.x
                lastTouchY = event.y
                isDragging = false
                gestureLocked = false
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                // Evita saltos bruscos de scroll cuando levantas un dedo antes que el otro
                val remainingIndex = if (event.actionIndex == 0) 1 else 0
                if (remainingIndex < event.pointerCount) {
                    lastTouchX = event.getX(remainingIndex)
                    lastTouchY = event.getY(remainingIndex)
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (scaleDetector.isInProgress || event.pointerCount >= 2) {
                    return true
                }
                val dx = event.x - lastTouchX
                val dy = event.y - lastTouchY
                if (abs(dx) > 12f || abs(dy) > 12f) {
                    isDragging = true
                    scrollX -= dx
                    scrollY -= dy
                    clampScroll()
                    lastTouchX = event.x
                    lastTouchY = event.y
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                // Solo permite poner/borrar nota si fue un toque limpio con 1 dedo sin arrastrar ni hacer zoom
                if (!isDragging && !gestureLocked && event.x > baseKeyWidth) {
                    val col = ((event.x - baseKeyWidth + scrollX) / cellWidth).toInt()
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
                isDragging = false
                gestureLocked = false
                invalidate()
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
                val env = 1.0 - (i.toDouble() / numSamples)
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
