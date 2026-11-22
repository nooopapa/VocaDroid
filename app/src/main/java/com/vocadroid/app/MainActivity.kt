package com.vocadroid.app

import android.content.Context
import android.graphics.*
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.abs
import kotlin.math.max

class MainActivity : AppCompatActivity() {
    private lateinit var pianoRollView: PianoRollView

    private val pickZipLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            Toast.makeText(this, "Extrayendo voicebank...", Toast.LENGTH_SHORT).show()
            Thread {
                val (info, statusMsg) = VoicebankManager.importArchive(this, uri)
                runOnUiThread {
                    if (info != null) {
                        pianoRollView.setVoicebank(info)
                        Toast.makeText(this, "${info.name} ($statusMsg)", Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(this, statusMsg, Toast.LENGTH_LONG).show()
                    }
                }
            }.start()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pianoRollView = PianoRollView(this) {
            pickZipLauncher.launch(arrayOf("*/*"))
        }
        setContentView(pianoRollView)

        VoicebankManager.loadCurrentVoicebank(this)?.let {
            pianoRollView.setVoicebank(it)
        }
    }
}

class PianoRollView(
    context: Context,
    private val onImportVoicebankClick: () -> Unit
) : View(context) {
    private val notesCount = 24
    private val stepsCount = 64
    private val baseKeyWidth = 130f
    private val baseCellWidth = 100f
    private val baseCellHeight = 72f

    private var scaleFactor = 1.0f
    private val cellWidth get() = baseCellWidth * scaleFactor
    private val cellHeight get() = baseCellHeight * scaleFactor

    private val editor = PianoRollEditor(notesCount, stepsCount)
    private val retroConsole = RetroConsole(resources)
    private val pianoAreaHeight get() = max(200f, height - retroConsole.heightPx)

    private var isMenuExpanded = false
    private val menuButtonRect = RectF()
    private val menuPanelRect = RectF()
    private val importBtnRect = RectF()

    private var scrollX = 0f
    private var scrollY = 0f
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var isDragging = false
    private var gestureLocked = false

    private var isTouchingPianoKeys = false
    private var activeKeyRow = -1

    private var isPlaying = false
    private var playheadStep = 0f
    private var lastPlayedStepInt = -1
    private val bpm = 130f

    private val noteNames = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    private val bgPaint = Paint().apply { color = Color.parseColor("#181820") }
    private val gridPaint = Paint().apply { color = Color.parseColor("#2A2A35"); strokeWidth = 2f }
    private val whiteKeyPaint = Paint().apply { color = Color.parseColor("#E8E8F0") }
    private val blackKeyPaint = Paint().apply { color = Color.parseColor("#22222A") }
    private val activeKeyPaint = Paint().apply { color = Color.parseColor("#39C5BB") }

    private val notePaint = Paint().apply { color = Color.parseColor("#39C5BB"); isAntiAlias = true }
    private val noteResizingPaint = Paint().apply { color = Color.parseColor("#5EF2E8"); isAntiAlias = true }
    private val noteWarningPaint = Paint().apply { color = Color.parseColor("#D8FFFC"); isAntiAlias = true }
    private val noteWarningBorderPaint = Paint().apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 4f
        isAntiAlias = true
    }
    private val resizeHandlePaint = Paint().apply { color = Color.parseColor("#B3FFFFFF"); isAntiAlias = true }

    private val playheadPaint = Paint().apply { color = Color.parseColor("#FF4B5C"); strokeWidth = 4f }
    private val textPaint = Paint().apply { color = Color.WHITE; textSize = 30f; isAntiAlias = true }
    private val textDarkPaint = Paint().apply { color = Color.parseColor("#111117"); textSize = 30f; isFakeBoldText = true; isAntiAlias = true }
    private val keyTextPaint = Paint().apply { color = Color.BLACK; textSize = 26f; isAntiAlias = true }
    private val lockBadgePaint = Paint().apply { color = Color.parseColor("#CC39C5BB"); isAntiAlias = true }
    private val lockTextPaint = Paint().apply { color = Color.BLACK; textSize = 28f; isFakeBoldText = true; isAntiAlias = true }

    private val menuBgPaint = Paint().apply { color = Color.parseColor("#E616161F"); isAntiAlias = true }
    private val menuStrokePaint = Paint().apply { color = Color.parseColor("#39C5BB"); style = Paint.Style.STROKE; strokeWidth = 3f; isAntiAlias = true }
    private val menuLinePaint = Paint().apply { color = Color.WHITE; strokeWidth = 5f; strokeCap = Paint.Cap.ROUND; isAntiAlias = true }
    private val menuItemBgPaint = Paint().apply { color = Color.parseColor("#2639C5BB"); isAntiAlias = true }
    private val menuTitlePaint = Paint().apply { color = Color.parseColor("#48E5C2"); textSize = spToPx(13f); isFakeBoldText = true; isAntiAlias = true }
    private val menuSubPaint = Paint().apply { color = Color.parseColor("#B0B0C0"); textSize = spToPx(11f); isAntiAlias = true }

    private val frameHandler = Handler(Looper.getMainLooper())
    private var lastFrameTime = System.nanoTime()

    private val ticker = object : Runnable {
        override fun run() {
            val now = System.nanoTime()
            val dt = ((now - lastFrameTime) / 1_000_000_000f).coerceIn(0f, 0.1f)
            lastFrameTime = now

            retroConsole.updateAnimation(dt)
            editor.updateTimers()

            if (isPlaying) {
                val stepsPerSec = (bpm / 60f) * 4f
                playheadStep += stepsPerSec * dt
                val currentStepInt = playheadStep.toInt()
                if (currentStepInt != lastPlayedStepInt) {
                    lastPlayedStepInt = currentStepInt
                    val stepDurationSec = (60.0 / bpm) / 4.0
                    editor.placedNotes.filter { it.step == currentStepInt }.forEach { note ->
                        SynthEngine.playNoteTone(72 - note.pitchIndex, stepDurationSec * note.length, note.lyric)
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

    fun setVoicebank(info: VoicebankInfo) {
        retroConsole.applyVoicebank(info)
        SynthEngine.setVoicebank(info)
        invalidate()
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
            editor.endResize()
            isTouchingPianoKeys = false
            activeKeyRow = -1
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

        val currentTextSize = (28f * scaleFactor).coerceIn(18f, 42f)
        textPaint.textSize = currentTextSize
        textDarkPaint.textSize = currentTextSize

        for (note in editor.placedNotes) {
            val left = note.step * cellWidth + 3f
            val top = note.pitchIndex * cellHeight + 3f
            val right = (note.step + note.length) * cellWidth - 3f
            val bottom = (note.pitchIndex + 1) * cellHeight - 3f

            val isWarning = editor.isNoteInWarningState(note)
            val paint = when {
                isWarning -> noteWarningPaint
                note === editor.resizingNote -> noteResizingPaint
                else -> notePaint
            }
            canvas.drawRoundRect(left, top, right, bottom, 10f, 10f, paint)
            if (isWarning) {
                canvas.drawRoundRect(left, top, right, bottom, 10f, 10f, noteWarningBorderPaint)
            }

            val handleWidth = (12f * scaleFactor).coerceIn(8f, 18f)
            canvas.drawRoundRect(
                right - handleWidth - 4f,
                top + 8f,
                right - 4f,
                bottom - 8f,
                4f,
                4f,
                resizeHandlePaint
            )

            val labelPaint = if (isWarning) textDarkPaint else textPaint
            canvas.drawText(note.lyric, left + 12f, bottom - cellHeight * 0.28f, labelPaint)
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
            val isPressed = (row == activeKeyRow)
            val paintToUse = when {
                isPressed -> activeKeyPaint
                isBlack -> blackKeyPaint
                else -> whiteKeyPaint
            }
            canvas.drawRect(0f, y, baseKeyWidth, y + cellHeight - 2f, paintToUse)
            keyTextPaint.color = if (isBlack && !isPressed) Color.WHITE else Color.BLACK
            canvas.drawText("$name${midiNote / 12 - 1}", 16f, y + cellHeight * 0.65f, keyTextPaint)
        }
        canvas.restore()

        drawTopMenu(canvas)

        if (gestureLocked) {
            val badgeW = 250f
            val badgeH = 52f
            val left = menuButtonRect.left - badgeW - 16f
            canvas.drawRoundRect(left, 24f, menuButtonRect.left - 16f, 24f + badgeH, 16f, 16f, lockBadgePaint)
            canvas.drawText("ZOOM (${String.format("%.1f", scaleFactor)}x)", left + 22f, 58f, lockTextPaint)
        }
        canvas.restore()

        retroConsole.draw(canvas, pianoAreaHeight, width.toFloat(), height.toFloat(), isPlaying)
    }

    private fun drawTopMenu(canvas: Canvas) {
        val margin = dpToPx(12f)
        val btnSize = dpToPx(42f)
        menuButtonRect.set(width - margin - btnSize, margin, width - margin, margin + btnSize)

        canvas.drawRoundRect(menuButtonRect, dpToPx(10f), dpToPx(10f), menuBgPaint)
        canvas.drawRoundRect(menuButtonRect, dpToPx(10f), dpToPx(10f), menuStrokePaint)

        val cx = menuButtonRect.centerX()
        val cy = menuButtonRect.centerY()
        val halfW = dpToPx(10f)
        val offsetY = dpToPx(6f)
        canvas.drawLine(cx - halfW, cy - offsetY, cx + halfW, cy - offsetY, menuLinePaint)
        canvas.drawLine(cx - halfW, cy, cx + halfW, cy, menuLinePaint)
        canvas.drawLine(cx - halfW, cy + offsetY, cx + halfW, cy + offsetY, menuLinePaint)

        if (isMenuExpanded) {
            val panelW = dpToPx(240f)
            val panelH = dpToPx(125f)
            val panelTop = menuButtonRect.bottom + dpToPx(8f)
            menuPanelRect.set(width - margin - panelW, panelTop, width - margin, panelTop + panelH)

            canvas.drawRoundRect(menuPanelRect, dpToPx(12f), dpToPx(12f), menuBgPaint)
            canvas.drawRoundRect(menuPanelRect, dpToPx(12f), dpToPx(12f), menuStrokePaint)

            val pad = dpToPx(12f)
            canvas.drawText("PARÁMETROS", menuPanelRect.left + pad, menuPanelRect.top + dpToPx(24f), menuTitlePaint)

            importBtnRect.set(
                menuPanelRect.left + pad,
                menuPanelRect.top + dpToPx(36f),
                menuPanelRect.right - pad,
                menuPanelRect.bottom - pad
            )
            canvas.drawRoundRect(importBtnRect, dpToPx(8f), dpToPx(8f), menuItemBgPaint)
            canvas.drawRoundRect(importBtnRect, dpToPx(8f), dpToPx(8f), menuStrokePaint)

            canvas.drawText("+ Importar Voicebank (.zip/.rar)", importBtnRect.left + dpToPx(10f), importBtnRect.top + dpToPx(28f), menuTitlePaint)
            canvas.drawText("Extrae imagen y nombre al deck", importBtnRect.left + dpToPx(10f), importBtnRect.top + dpToPx(50f), menuSubPaint)
        }
    }

    private fun triggerPianoKeyAt(y: Float) {
        val row = ((y + scrollY) / cellHeight).toInt()
        if (row in 0 until notesCount && row != activeKeyRow) {
            activeKeyRow = row
            SynthEngine.playNoteTone(72 - row, 0.30)
            invalidate()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            if (menuButtonRect.contains(event.x, event.y)) {
                isMenuExpanded = !isMenuExpanded
                invalidate()
                return true
            }
            if (isMenuExpanded) {
                if (importBtnRect.contains(event.x, event.y)) {
                    isMenuExpanded = false
                    invalidate()
                    onImportVoicebankClick()
                    return true
                } else if (!menuPanelRect.contains(event.x, event.y)) {
                    isMenuExpanded = false
                    invalidate()
                    return true
                }
                return true
            }
            if (event.y >= pianoAreaHeight) {
                if (retroConsole.redWheelBounds.contains(event.x, event.y)) {
                    isPlaying = !isPlaying
                    if (isPlaying) lastPlayedStepInt = -1
                    invalidate()
                }
                return true
            }
            if (event.x <= baseKeyWidth && event.y < pianoAreaHeight) {
                isTouchingPianoKeys = true
                triggerPianoKeyAt(event.y)
                return true
            }
            if (event.x > baseKeyWidth && event.y < pianoAreaHeight) {
                val worldX = event.x - baseKeyWidth + scrollX
                val row = ((event.y + scrollY) / cellHeight).toInt()
                if (editor.tryStartResize(row, worldX, cellWidth, dpToPx(22f))) {
                    invalidate()
                    return true
                }
            }
        }

        if (editor.resizingNote != null) {
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    val worldX = event.x - baseKeyWidth + scrollX
                    editor.updateResize(worldX, cellWidth)
                    invalidate()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    editor.endResize()
                    invalidate()
                }
            }
            return true
        }

        if (isTouchingPianoKeys) {
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> if (event.y < pianoAreaHeight) triggerPianoKeyAt(event.y)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    isTouchingPianoKeys = false
                    activeKeyRow = -1
                    invalidate()
                }
            }
            return true
        }

        if (isMenuExpanded || (event.y >= pianoAreaHeight && !isDragging && !gestureLocked)) return true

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
                    editor.handleCellTap(row, col)?.let { midiNote ->
                        SynthEngine.playNoteTone(midiNote, 0.25)
                    }
                    invalidate()
                }
                isDragging = false
                gestureLocked = false
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun dpToPx(dp: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, resources.displayMetrics)

    private fun spToPx(sp: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, resources.displayMetrics)
}
