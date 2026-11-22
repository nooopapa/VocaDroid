package com.vocadroid.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.abs
import kotlin.math.max

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(PianoRollView(this))
    }
}

class PianoRollView(context: Context) : View(context) {
    private val notesCount = 24
    private val stepsCount = 64
    private val baseKeyWidth = 130f
    private val baseCellWidth = 100f
    private val baseCellHeight = 72f

    private var scaleFactor = 1.0f
    private val cellWidth get() = baseCellWidth * scaleFactor
    private val cellHeight get() = baseCellHeight * scaleFactor

    private val retroConsole = RetroConsole(resources)
    private val pianoAreaHeight get() = max(200f, height - retroConsole.heightPx)

    private var scrollX = 0f
    private var scrollY = 0f
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var isDragging = false
    private var gestureLocked = false

    private var isPlaying = false
    private var playheadStep = 0f
    private var lastPlayedStepInt = -1
    private val bpm = 130f

    private val placedNotes = mutableListOf<NoteBlock>()
    private val noteNames = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    private val bgPaint = Paint().apply { color = Color.parseColor("#181820") }
    private val gridPaint = Paint().apply { color = Color.parseColor("#2A2A35"); strokeWidth = 2f }
    private val whiteKeyPaint = Paint().apply { color = Color.parseColor("#E8E8F0") }
    private val blackKeyPaint = Paint().apply { color = Color.parseColor("#22222A") }
    private val notePaint = Paint().apply { color = Color.parseColor("#39C5BB"); isAntiAlias = true }
    private val playheadPaint = Paint().apply { color = Color.parseColor("#FF4B5C"); strokeWidth = 4f }
    private val textPaint = Paint().apply { color = Color.WHITE; textSize = 30f; isAntiAlias = true }
    private val keyTextPaint = Paint().apply { color = Color.BLACK; textSize = 26f; isAntiAlias = true }
    private val lockBadgePaint = Paint().apply { color = Color.parseColor("#CC39C5BB"); isAntiAlias = true }
    private val lockTextPaint = Paint().apply { color = Color.BLACK; textSize = 28f; isFakeBoldText = true; isAntiAlias = true }

    private val frameHandler = Handler(Looper.getMainLooper())
    private var lastFrameTime = System.nanoTime()

    private val ticker = object : Runnable {
        override fun run() {
            val now = System.nanoTime()
            val dt = ((now - lastFrameTime) / 1_000_000_000f).coerceIn(0f, 0.1f)
            lastFrameTime = now

            retroConsole.updateAnimation(dt)

            if (isPlaying) {
                val stepsPerSec = (bpm / 60f) * 4f
                playheadStep += stepsPerSec * dt
                val currentStepInt = playheadStep.toInt()
                if (currentStepInt != lastPlayedStepInt) {
                    lastPlayedStepInt = currentStepInt
                    val stepDurationSec = (60.0 / bpm) / 4.0
                    placedNotes.filter { it.step == currentStepInt }.forEach { note ->
                        SynthEngine.playNoteTone(72 - note.pitchIndex, stepDurationSec * note.length)
                    }
                }
                if (playheadStep >= stepsCount) {
                    playheadStep = 0f
                    lastPlayedStepInt = -1
                }
            }

            invalidate()
            frameHandler.postDelayed(this, 16L)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        lastFrameTime = System.nanoTime()
        frameHandler.post(ticker)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        frameHandler.removeCallbacks(ticker)
    }

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            gestureLocked = true
            isDragging = true
            return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val oldScale = scaleFactor
            scaleFactor = (scaleFactor * detector.scaleFactor).coerceIn(0.55f, 2.4f)
            val ratio = scaleFactor / oldScale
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
        val maxScrollY = max(0f, notesCount * cellHeight - pianoAreaHeight)
        scrollX = scrollX.coerceIn(0f, maxScrollX)
        scrollY = scrollY.coerceIn(0f, maxScrollY)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.save()
        canvas.clipRect(0f, 0f, width.toFloat(), pianoAreaHeight)
        canvas.drawRect(0f, 0f, width.toFloat(), pianoAreaHeight, bgPaint)

        canvas.save()
        canvas.translate(baseKeyWidth - scrollX, -scrollY)

        for (row in 0 until notesCount) {
            val y = row * cellHeight
            canvas.drawLine(0f, y, stepsCount * cellWidth, y, gridPaint)
        }
        for (col in 0 until stepsCount) {
            val x = col * cellWidth
            canvas.drawLine(x, 0f, x, notesCount * cellHeight, gridPaint)
        }

        textPaint.textSize = (28f * scaleFactor).coerceIn(18f, 42f)
        for (note in placedNotes) {
            val left = note.step * cellWidth + 3f
            val top = note.pitchIndex * cellHeight + 3f
            val right = (note.step + note.length) * cellWidth - 3f
            val bottom = (note.pitchIndex + 1) * cellHeight - 3f
            canvas.drawRoundRect(left, top, right, bottom, 10f, 10f, notePaint)
            canvas.drawText(note.lyric, left + 12f, bottom - cellHeight * 0.28f, textPaint)
        }

        if (isPlaying || playheadStep > 0f) {
            val px = playheadStep * cellWidth
            canvas.drawLine(px, 0f, px, notesCount * cellHeight, playheadPaint)
        }
        canvas.restore()

        canvas.save()
        canvas.translate(0f, -scrollY)
        keyTextPaint.textSize = (24f * scaleFactor).coerceIn(16f, 34f)
        for (row in 0 until notesCount) {
            val y = row * cellHeight
            val midiNote = 72 - row
            val name = noteNames[midiNote % 12]
            val isBlack = name.contains("#")
            canvas.drawRect(0f, y, baseKeyWidth, y + cellHeight - 2f, if (isBlack) blackKeyPaint else whiteKeyPaint)
            keyTextPaint.color = if (isBlack) Color.WHITE else Color.BLACK
            canvas.drawText("$name${midiNote / 12 - 1}", 16f, y + cellHeight * 0.65f, keyTextPaint)
        }
        canvas.restore()

        if (gestureLocked) {
            val badgeW = 290f
            val badgeH = 56f
            val left = width - badgeW - 24f
            canvas.drawRoundRect(left, 24f, width - 24f, 24f + badgeH, 16f, 16f, lockBadgePaint)
            canvas.drawText("ZOOM (${String.format("%.1f", scaleFactor)}x)", left + 28f, 62f, lockTextPaint)
        }
        canvas.restore()

        retroConsole.draw(canvas, pianoAreaHeight, width.toFloat(), height.toFloat(), isPlaying)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && event.y >= pianoAreaHeight) {
            if (retroConsole.redWheelBounds.contains(event.x, event.y)) {
                isPlaying = !isPlaying
                if (isPlaying) lastPlayedStepInt = -1
                invalidate()
            }
            return true
        }

        if (event.y >= pianoAreaHeight && !isDragging && !gestureLocked) {
            return true
        }

        scaleDetector.onTouchEvent(event)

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
                val remainingIndex = if (event.actionIndex == 0) 1 else 0
                if (remainingIndex < event.pointerCount) {
                    lastTouchX = event.getX(remainingIndex)
                    lastTouchY = event.getY(remainingIndex)
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (scaleDetector.isInProgress || event.pointerCount >= 2) return true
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
                if (!isDragging && !gestureLocked && event.x > baseKeyWidth && event.y < pianoAreaHeight) {
                    val col = ((event.x - baseKeyWidth + scrollX) / cellWidth).toInt()
                    val row = ((event.y + scrollY) / cellHeight).toInt()
                    if (row in 0 until notesCount && col in 0 until stepsCount) {
                        val existing = placedNotes.find { it.pitchIndex == row && col in it.step until (it.step + it.length) }
                        if (existing != null) {
                            placedNotes.remove(existing)
                        } else {
                            placedNotes.add(NoteBlock(row, col))
                            SynthEngine.playNoteTone(72 - row, 0.25)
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
}
