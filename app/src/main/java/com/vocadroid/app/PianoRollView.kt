package com.vocadroid.app

import android.content.Context
import android.graphics.*
import android.util.TypedValue
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.abs
import kotlin.math.max

class PianoRollView(
    context: Context,
    private val onImportVoicebankClick: () -> Unit
) : View(context) {

    companion object {
        private const val TOP_MIDI_NOTE = 84
        private const val NOTES_COUNT = 37
        private const val STEPS_COUNT = 64
        private const val DEFAULT_BPM = 130f
        private const val MIN_ZOOM = 0.55f
        private const val MAX_ZOOM = 2.4f
        private const val TOUCH_SLOP_DP = 5f
    }

    private enum class TouchMode {
        IDLE,
        PLAYING_PIANO,
        DRAGGING_PLAYHEAD,
        RESIZING_NOTE,
        MOVING_NOTE,
        PANNING,
        ZOOM_LOCKED
    }

    private val baseKeyWidth = dpToPx(52f)
    private val baseCellWidth = dpToPx(40f)
    private val baseCellHeight = dpToPx(29f)
    private val touchSlopPx = dpToPx(TOUCH_SLOP_DP)

    private var scaleFactor = 1.0f
    private var lastDragPreviewMs = 0L
    private var hasCenteredInitialScroll = false
    private val cellWidth get() = baseCellWidth * scaleFactor
    private val cellHeight get() = baseCellHeight * scaleFactor

    private val editor = PianoRollEditor(NOTES_COUNT, STEPS_COUNT)
    private val retroConsole = RetroConsole(resources)
    private val pianoAreaHeight get() = max(dpToPx(80f), height - retroConsole.heightPx)

    private var isMenuExpanded = false
    private var isVbBlocksOpen = false
    private var vbCarouselScrollX = 0f
    private var vbCarouselDownX = 0f
    private var vbCarouselStartScrollX = 0f
    private var vbCarouselDragging = false
    private var vbCarouselMoved = false
    private val vbCarouselCardRects = mutableListOf<Pair<android.graphics.RectF, VoicebankInfo>>()
    private var cachedVoicebanks: List<VoicebankInfo> = emptyList()
    private var activeVbFolderPath: String? = null
    private val vbBlocksPanelRect = android.graphics.RectF()
    private val vbBlockHitList = mutableListOf<Pair<android.graphics.RectF, VoicebankInfo>>()
    private val vbImportBlockRect = android.graphics.RectF()
    private val menuButtonRect = RectF()
    private val menuPanelRect = RectF()
    private val importBtnRect = RectF()

    private var scrollX = 0f
    private var scrollY = 0f
    private var lastTouchX = 0f
    private var lastTouchY = 0f

    private var touchMode = TouchMode.IDLE
    private var hasPannedBeyondSlop = false
    private var activeKeyRow = -1

    private var isPlaying = false
    private var isTickerRunning = false
    private var animGraceFrames = 0
    private var pendingMoveNote: NoteBlock? = null
    private var pendingMoveDownX = 0f
    private var pendingMoveDownY = 0f
    private var playheadStep = 0f
    private var lastPlayedStepInt = -1
    private val bpm = DEFAULT_BPM

    private val noteNames = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    private val reusableWavePath = Path()
    private val reusableHeadPath = Path()

    private val bgPaint = Paint().apply { color = Color.parseColor("#181820") }
    private val gridPaint = Paint().apply { color = Color.parseColor("#2A2A35"); strokeWidth = dpToPx(1f) }
    private val whiteKeyPaint = Paint().apply { color = Color.parseColor("#E8E8F0") }
    private val blackKeyPaint = Paint().apply { color = Color.parseColor("#22222A") }
    private val activeKeyPaint = Paint().apply { color = Color.parseColor("#39C5BB") }

    private val notePaint = Paint().apply { color = Color.parseColor("#39C5BB"); isAntiAlias = true }
    private val noteResizingPaint = Paint().apply { color = Color.parseColor("#5EF2E8"); isAntiAlias = true }
    private val noteWarningPaint = Paint().apply { color = Color.parseColor("#D8FFFC"); isAntiAlias = true }
    private val noteWarningBorderPaint = Paint().apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = dpToPx(1.5f)
        isAntiAlias = true
    }
    private val resizeHandlePaint = Paint().apply { color = Color.parseColor("#B3FFFFFF"); isAntiAlias = true }
    private val vibratoActivePaint = Paint().apply {
        color = Color.parseColor("#FFD166")
        style = Paint.Style.STROKE
        strokeWidth = dpToPx(1.5f)
        strokeCap = Paint.Cap.ROUND
        isAntiAlias = true
    }
    private val vibratoInactivePaint = Paint().apply {
        color = Color.parseColor("#66FFD166")
        style = Paint.Style.STROKE
        strokeWidth = dpToPx(1f)
        pathEffect = DashPathEffect(floatArrayOf(dpToPx(3f), dpToPx(3f)), 0f)
        isAntiAlias = true
    }
    private val vibratoLaneBgPaint = Paint().apply {
        color = Color.parseColor("#26FFD166")
        isAntiAlias = true
    }

    private val playheadPaint = Paint().apply { color = Color.parseColor("#FF4B5C"); strokeWidth = dpToPx(1.8f) }
    private val textPaint = Paint().apply { color = Color.WHITE; textSize = spToPx(12f); isAntiAlias = true }
    private val textDarkPaint = Paint().apply { color = Color.parseColor("#111117"); textSize = spToPx(12f); isFakeBoldText = true; isAntiAlias = true }
    private val keyTextPaint = Paint().apply { color = Color.BLACK; textSize = spToPx(10f); isAntiAlias = true }
    private val lockBadgePaint = Paint().apply { color = Color.parseColor("#CC39C5BB"); isAntiAlias = true }
    private val lockTextPaint = Paint().apply { color = Color.BLACK; textSize = spToPx(11f); isFakeBoldText = true; isAntiAlias = true }

    private val menuBgPaint = Paint().apply { color = Color.parseColor("#E616161F"); isAntiAlias = true }
    private val menuStrokePaint = Paint().apply { color = Color.parseColor("#39C5BB"); style = Paint.Style.STROKE; strokeWidth = dpToPx(1.2f); isAntiAlias = true }
    private val menuLinePaint = Paint().apply { color = Color.WHITE; strokeWidth = dpToPx(2f); strokeCap = Paint.Cap.ROUND; isAntiAlias = true }
    private val menuItemBgPaint = Paint().apply { color = Color.parseColor("#2639C5BB"); isAntiAlias = true }
    private val menuTitlePaint = Paint().apply { color = Color.parseColor("#48E5C2"); textSize = spToPx(13f); isFakeBoldText = true; isAntiAlias = true }
    private val menuSubPaint = Paint().apply { color = Color.parseColor("#B0B0C0"); textSize = spToPx(11f); isAntiAlias = true }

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
                        val prevNote = if (note.legatoEnabled) editor.placedNotes.firstOrNull { (it.step + it.length) == note.step } else null
                        val nextNote = if (note.legatoEnabled) editor.placedNotes.firstOrNull { it.step == (note.step + note.length) && it.legatoEnabled } else null
                        val prevMidi = prevNote?.let { TOP_MIDI_NOTE - it.pitchIndex } ?: -1
                        val prevLyric = prevNote?.lyric ?: ""
                        val overlapMs = if (note.legatoEnabled) note.legatoOverlapMs else 0f
                        val portaMs = if (note.legatoEnabled && prevNote != null) note.portamentoMs else 0f
                        val extraOverlapSec = if (nextNote != null) (nextNote.legatoOverlapMs / 1000.0) else 0.0
                        SynthEngine.playNoteTone(
                            TOP_MIDI_NOTE - note.pitchIndex,
                            (stepDurationSec * note.length) + extraOverlapSec,
                            note.lyric,
                            note.vibratoEnabled,
                            note.vibratoDepthCents,
                            note.vibratoRateHz,
                            note.vibratoStartRatio,
                            prevMidi,
                            prevLyric,
                            nextNote != null,
                            portaMs,
                            overlapMs
                        )
                    }
                }
                if (playheadStep >= STEPS_COUNT) {
                    playheadStep = 0f
                    lastPlayedStepInt = -1
                }
            }

            if (animGraceFrames > 0) animGraceFrames--

            val shouldKeepRunning = isPlaying ||
                animGraceFrames > 0 ||
                editor.placedNotes.any { editor.isNoteInWarningState(it) }

            invalidate()
            if (shouldKeepRunning) {
                postOnAnimation(this)
            } else {
                isTickerRunning = false
            }
        }
    }

    private fun wakeAnimationLoop(extraFrames: Int = 45) {
        animGraceFrames = max(animGraceFrames, extraFrames)
        if (!isTickerRunning) {
            isTickerRunning = true
            lastFrameTime = System.nanoTime()
            postOnAnimation(ticker)
        }
    }

    fun showDebugStatus(msg: String) {
        retroConsole.applyVoicebank(VoicebankInfo(msg.take(38), null, java.io.File(""), emptyList()))
        wakeAnimationLoop(60)
    }

    fun refreshVoicebankList() { cachedVoicebanks = VoicebankManager.listSavedVoicebanks(context) }
    fun setVoicebank(info: VoicebankInfo) {
        activeVbFolderPath = info.folder.absolutePath
        retroConsole.applyVoicebank(info)
        SynthEngine.setVoicebank(info)
        wakeAnimationLoop(90)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        SynthEngine.onStatusChanged = { msg -> post { showDebugStatus(msg) } }
        wakeAnimationLoop(60)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(ticker)
        isTickerRunning = false
    }

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            touchMode = TouchMode.ZOOM_LOCKED
            hasPannedBeyondSlop = true
            editor.endResize()
            activeKeyRow = -1
            return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val oldScale = scaleFactor
            scaleFactor = (scaleFactor * detector.scaleFactor).coerceIn(MIN_ZOOM, MAX_ZOOM)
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
        val maxScrollX = max(0f, STEPS_COUNT * cellWidth - (width - baseKeyWidth))
        val maxScrollY = max(0f, NOTES_COUNT * cellHeight - pianoAreaHeight)
        scrollX = scrollX.coerceIn(0f, maxScrollX)
        scrollY = scrollY.coerceIn(0f, maxScrollY)
    }

    override fun onDraw(canvas: Canvas) {
        if (!hasCenteredInitialScroll && pianoAreaHeight > 0f) {
            hasCenteredInitialScroll = true
            val c5Row = TOP_MIDI_NOTE - 72
            scrollY = (c5Row * cellHeight) - (pianoAreaHeight * 0.45f)
            clampScroll()
        }
        canvas.save()
        canvas.clipRect(0f, 0f, width.toFloat(), pianoAreaHeight)
        canvas.drawRect(0f, 0f, width.toFloat(), pianoAreaHeight, bgPaint)

        canvas.save()
        canvas.translate(baseKeyWidth - scrollX, -scrollY)

        for (row in 0 until NOTES_COUNT) {
            val y = row * cellHeight
            canvas.drawLine(0f, y, STEPS_COUNT * cellWidth, y, gridPaint)
        }
        for (col in 0 until STEPS_COUNT) {
            val x = col * cellWidth
            canvas.drawLine(x, 0f, x, NOTES_COUNT * cellHeight, gridPaint)
        }

        val currentTextSize = (spToPx(11.5f) * scaleFactor).coerceIn(spToPx(8f), spToPx(18f))
        textPaint.textSize = currentTextSize
        textDarkPaint.textSize = currentTextSize

        val noteInset = dpToPx(1.5f)
        val cornerR = dpToPx(4f)

        for (note in editor.placedNotes) {
            val left = note.step * cellWidth + noteInset
            val top = note.pitchIndex * cellHeight + noteInset
            val right = (note.step + note.length) * cellWidth - noteInset
            val bottom = (note.pitchIndex + 1) * cellHeight - noteInset

            val isWarning = editor.isNoteInWarningState(note)
            val paint = when {
                isWarning -> noteWarningPaint
                (note === editor.resizingNote || note === editor.movingNote) -> noteResizingPaint
                else -> notePaint
            }
            canvas.drawRoundRect(left, top, right, bottom, cornerR, cornerR, paint)
            if (isWarning) {
                canvas.drawRoundRect(left, top, right, bottom, cornerR, cornerR, noteWarningBorderPaint)
            }

            val handleWidth = (dpToPx(5f) * scaleFactor).coerceIn(dpToPx(3.5f), dpToPx(8f))
            val handleMargin = dpToPx(2f)
            canvas.drawRoundRect(
                right - handleWidth - handleMargin,
                top + dpToPx(3f),
                right - handleMargin,
                bottom - dpToPx(3f),
                dpToPx(2f),
                dpToPx(2f),
                resizeHandlePaint
            )

            val labelPaint = if (isWarning) textDarkPaint else textPaint
            canvas.drawText(note.lyric, left + dpToPx(5f), bottom - cellHeight * 0.28f, labelPaint)

            val laneTop = bottom + dpToPx(1f)
            val laneHeight = (cellHeight * 0.36f).coerceIn(dpToPx(7f), dpToPx(14f))
            val laneMidY = laneTop + laneHeight * 0.5f
            val waveLeft = left + dpToPx(2f)
            val waveRight = right - dpToPx(2f)
            val waveWidth = (waveRight - waveLeft).coerceAtLeast(dpToPx(3f))

            reusableWavePath.reset()
            if (note.vibratoEnabled) {
                canvas.drawRoundRect(waveLeft, laneTop, waveRight, laneTop + laneHeight, dpToPx(2.5f), dpToPx(2.5f), vibratoLaneBgPaint)
                val startX = waveLeft + waveWidth * note.vibratoStartRatio.coerceIn(0f, 0.85f)
                reusableWavePath.moveTo(waveLeft, laneMidY)
                reusableWavePath.lineTo(startX, laneMidY)

                val activeW = (waveRight - startX).coerceAtLeast(1f)
                val noteSec = ((60f / bpm) / 4f) * note.length
                val totalCycles = (note.vibratoRateHz * noteSec).coerceIn(1.5f, 18f)
                val ampPx = ((note.vibratoDepthCents / 100f) * (laneHeight * 0.44f)).coerceIn(dpToPx(1f), laneHeight * 0.46f)
                val samples = (activeW / dpToPx(1.5f)).toInt().coerceIn(12, 160)

                for (s in 0..samples) {
                    val t = s.toFloat() / samples
                    val env = (t * 4f).coerceIn(0f, 1f)
                    val x = startX + t * activeW
                    val y = laneMidY - kotlin.math.sin(t * totalCycles * 2.0 * Math.PI).toFloat() * ampPx * env
                    reusableWavePath.lineTo(x, y)
                }
                canvas.drawPath(reusableWavePath, vibratoActivePaint)
            } else {
                val cycles = (note.length * 1.5f).coerceAtLeast(2f)
                val samples = (waveWidth / dpToPx(2f)).toInt().coerceIn(8, 80)
                for (s in 0..samples) {
                    val t = s.toFloat() / samples
                    val x = waveLeft + t * waveWidth
                    val y = laneMidY - kotlin.math.sin(t * cycles * 2.0 * Math.PI).toFloat() * dpToPx(1.2f)
                    if (s == 0) reusableWavePath.moveTo(x, y) else reusableWavePath.lineTo(x, y)
                }
                canvas.drawPath(reusableWavePath, vibratoInactivePaint)
            }
        }

        val px = playheadStep * cellWidth
        canvas.drawLine(px, 0f, px, NOTES_COUNT * cellHeight, playheadPaint)
        val headR = dpToPx(9f)
        reusableHeadPath.reset()
        reusableHeadPath.moveTo(px - headR, scrollY)
        reusableHeadPath.lineTo(px + headR, scrollY)
        reusableHeadPath.lineTo(px, scrollY + headR * 1.4f)
        reusableHeadPath.close()
        canvas.drawPath(reusableHeadPath, playheadPaint)
        canvas.restore()

        canvas.save()
        canvas.translate(0f, -scrollY)
        keyTextPaint.textSize = (spToPx(10f) * scaleFactor).coerceIn(spToPx(7f), spToPx(15f))
        val keyDivider = dpToPx(1f)
        for (row in 0 until NOTES_COUNT) {
            val y = row * cellHeight
            val midiNote = TOP_MIDI_NOTE - row
            val name = noteNames[midiNote % 12]
            val isBlack = name.contains("#")
            val isPressed = (row == activeKeyRow)
            val paintToUse = when {
                isPressed -> activeKeyPaint
                isBlack -> blackKeyPaint
                else -> whiteKeyPaint
            }
            canvas.drawRect(0f, y, baseKeyWidth, y + cellHeight - keyDivider, paintToUse)
            keyTextPaint.color = if (isBlack && !isPressed) Color.WHITE else Color.BLACK
            canvas.drawText("$name${midiNote / 12 - 1}", dpToPx(6f), y + cellHeight * 0.65f, keyTextPaint)
        }
        canvas.restore()

        drawTopMenu(canvas)

        if (touchMode == TouchMode.ZOOM_LOCKED) {
            val badgeW = dpToPx(102f)
            val badgeH = dpToPx(24f)
            val gap = dpToPx(8f)
            val topBadge = dpToPx(12f)
            val left = menuButtonRect.left - badgeW - gap
            canvas.drawRoundRect(left, topBadge, menuButtonRect.left - gap, topBadge + badgeH, dpToPx(8f), dpToPx(8f), lockBadgePaint)
            canvas.drawText("ZOOM (${String.format("%.1f", scaleFactor)}x)", left + dpToPx(10f), topBadge + dpToPx(16f), lockTextPaint)
        }
        canvas.restore()

        retroConsole.draw(canvas, pianoAreaHeight, width.toFloat(), height.toFloat(), isPlaying)
        if (isVbBlocksOpen) drawVoicebankBlocksCanvas(canvas)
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
        if (row in 0 until NOTES_COUNT && row != activeKeyRow) {
            activeKeyRow = row
            SynthEngine.playReferenceTone(TOP_MIDI_NOTE - row, 0.30)
            invalidate()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (isVbBlocksOpen) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (vbImportBlockRect.contains(event.x, event.y)) {
                        isVbBlocksOpen = false
                        vbCarouselDragging = false
                        vbCarouselMoved = false
                        invalidate()
                        onImportVoicebankClick()
                        return true
                    }
                    if (!vbBlocksPanelRect.contains(event.x, event.y)) {
                        isVbBlocksOpen = false
                        vbCarouselDragging = false
                        vbCarouselMoved = false
                        invalidate()
                        return true
                    }
                    vbCarouselDragging = true
                    vbCarouselMoved = false
                    vbCarouselDownX = event.x
                    vbCarouselStartScrollX = vbCarouselScrollX
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (vbCarouselDragging) {
                        val dx = event.x - vbCarouselDownX
                        if (abs(dx) > touchSlopPx) vbCarouselMoved = true
                        vbCarouselScrollX = vbCarouselStartScrollX - dx
                        clampVbCarouselScroll()
                        invalidate()
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    val slop = dpToPx(22f)
                    val wasTap = vbCarouselDragging && (abs(event.x - vbCarouselDownX) <= slop)
                    vbCarouselDragging = false
                    vbCarouselMoved = false
                    if (wasTap) {
                        val cardsTop = vbBlocksPanelRect.top + dpToPx(32f)
                        val cardsBottom = vbBlocksPanelRect.bottom - dpToPx(52f)
                        val inCardsBand = event.y in cardsTop..cardsBottom &&
                            event.x in (vbBlocksPanelRect.left + dpToPx(6f))..(vbBlocksPanelRect.right - dpToPx(6f))
                        val tapped = if (inCardsBand) {
                            vbCarouselCardRects.asReversed().firstOrNull { (rect, _) ->
                                event.x in rect.left..rect.right && event.y in rect.top..rect.bottom
                            }
                        } else null
                        if (tapped != null) {
                            val (_, vb) = tapped
                            val switched = VoicebankManager.switchVoicebank(context, vb.folder)
                            if (switched != null) {
                                activeVbFolderPath = switched.folder.absolutePath
                                setVoicebank(switched)
                                android.widget.Toast.makeText(context, "Voicebank activo: ${switched.name}", android.widget.Toast.LENGTH_SHORT).show()
                            } else {
                                android.widget.Toast.makeText(context, "No se pudo cargar el voicebank", android.widget.Toast.LENGTH_SHORT).show()
                            }
                            isVbBlocksOpen = false
                            invalidate()
                            return true
                        }
                    }
                    snapVbCarouselToCenter()
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    vbCarouselDragging = false
                    vbCarouselMoved = false
                    snapVbCarouselToCenter()
                    invalidate()
                    return true
                }
            }
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            if (isVbBlocksOpen) {
                for ((rect, vb) in vbBlockHitList) {
                    if (rect.contains(event.x, event.y)) {
                        VoicebankManager.switchVoicebank(context, vb.folder)?.let { switched ->
                            activeVbFolderPath = switched.folder.absolutePath
                                setVoicebank(switched)
                        }
                        isVbBlocksOpen = false
                        isMenuExpanded = false
                        invalidate()
                        return true
                    }
                }
                if (vbImportBlockRect.contains(event.x, event.y)) {
                    isVbBlocksOpen = false
                    isMenuExpanded = false
                    invalidate()
                    onImportVoicebankClick()
                    return true
                }
                if (!vbBlocksPanelRect.contains(event.x, event.y)) {
                    isVbBlocksOpen = false
                    invalidate()
                }
                return true
            }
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
                } else if (!menuPanelRect.contains(event.x, event.y)) {
                    isMenuExpanded = false
                    invalidate()
                }
                return true
            }
            if (event.y >= pianoAreaHeight) {
                if (retroConsole.redWheelBounds.contains(event.x, event.y)) {
                    isPlaying = !isPlaying
                    if (isPlaying) {
                        lastPlayedStepInt = -1
                        wakeAnimationLoop()
                    }
                    invalidate()
                } else if (retroConsole.rewindButtonBounds.contains(event.x, event.y)) {
                    playheadStep = 0f
                    lastPlayedStepInt = -1
                    invalidate()
                } else if (retroConsole.voicebankSlotBounds.contains(event.x, event.y)) {
                    vbCarouselDragging = false
                    vbCarouselMoved = false
                    if (!isVbBlocksOpen) refreshVoicebankList()
                    isVbBlocksOpen = !isVbBlocksOpen
                    invalidate()
                }
                return true
            }
            if (event.x <= baseKeyWidth) {
                touchMode = TouchMode.PLAYING_PIANO
                triggerPianoKeyAt(event.y)
                return true
            }

            val worldX = event.x - baseKeyWidth + scrollX
            val playheadWorldX = playheadStep * cellWidth
            if (abs(worldX - playheadWorldX) <= dpToPx(24f)) {
                touchMode = TouchMode.DRAGGING_PLAYHEAD
                invalidate()
                return true
            }

            val row = ((event.y + scrollY) / cellHeight).toInt()
            if (editor.tryStartResize(row, worldX, cellWidth, dpToPx(22f))) {
                touchMode = TouchMode.RESIZING_NOTE
                invalidate()
                return true
            }

            val hitNote = editor.findNoteAt(row, worldX, cellWidth)
            if (hitNote != null) {
                touchMode = TouchMode.MOVING_NOTE
                pendingMoveNote = hitNote
                pendingMoveDownX = event.x
                pendingMoveDownY = event.y
                return true
            }

            touchMode = TouchMode.PANNING
            lastTouchX = event.x
            lastTouchY = event.y
            hasPannedBeyondSlop = false
        }

        when (touchMode) {
            TouchMode.DRAGGING_PLAYHEAD -> {
                when (event.actionMasked) {
                    MotionEvent.ACTION_MOVE -> {
                        val worldX = event.x - baseKeyWidth + scrollX
                        playheadStep = (worldX / cellWidth).coerceIn(0f, (STEPS_COUNT - 1).toFloat())
                        lastPlayedStepInt = playheadStep.toInt() - 1
                        invalidate()
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        touchMode = TouchMode.IDLE
                        invalidate()
                    }
                }
                return true
            }

            TouchMode.RESIZING_NOTE -> {
                when (event.actionMasked) {
                    MotionEvent.ACTION_MOVE -> {
                        val worldX = event.x - baseKeyWidth + scrollX
                        editor.updateResize(worldX, cellWidth)
                        invalidate()
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        editor.endResize()
                        touchMode = TouchMode.IDLE
                        wakeAnimationLoop(45)
                        invalidate()
                    }
                }
                return true
            }

            TouchMode.MOVING_NOTE -> {
                when (event.actionMasked) {
                    MotionEvent.ACTION_MOVE -> {
                        val worldX = event.x - baseKeyWidth + scrollX
                        val worldY = event.y + scrollY
                        if (editor.movingNote == null && pendingMoveNote != null) {
                            if (abs(event.x - pendingMoveDownX) > touchSlopPx || abs(event.y - pendingMoveDownY) > touchSlopPx) {
                                editor.startMove(pendingMoveNote!!, worldX, cellWidth)
                                pendingMoveNote = null
                            }
                        }
                        editor.movingNote?.let { moving ->
                            val pitchChanged = editor.updateMove(worldX, worldY, cellWidth, cellHeight)
                            if (pitchChanged) {
                                if (touchMode != TouchMode.MOVING_NOTE && System.currentTimeMillis() - lastDragPreviewMs > 95L) { lastDragPreviewMs = System.currentTimeMillis(); SynthEngine.playNoteTone(TOP_MIDI_NOTE - moving.pitchIndex, 0.14, moving.lyric) }
                            }
                            invalidate()
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        val tappedNote = pendingMoveNote
                        pendingMoveNote = null
                        if (editor.movingNote != null) {
                            editor.endMove()
                            wakeAnimationLoop(45)
                        } else if (tappedNote != null && event.actionMasked == MotionEvent.ACTION_UP) {
                            showLyricEditorDialog(tappedNote)
                        }
                        touchMode = TouchMode.IDLE
                        invalidate()
                    }
                }
                return true
            }

            TouchMode.PLAYING_PIANO -> {
                when (event.actionMasked) {
                    MotionEvent.ACTION_MOVE -> if (event.y < pianoAreaHeight) triggerPianoKeyAt(event.y)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        touchMode = TouchMode.IDLE
                        activeKeyRow = -1
                        invalidate()
                    }
                }
                return true
            }

            TouchMode.PANNING, TouchMode.ZOOM_LOCKED -> {
                scaleDetector.onTouchEvent(event)
                if (event.pointerCount >= 2) {
                    touchMode = TouchMode.ZOOM_LOCKED
                    hasPannedBeyondSlop = true
                }

                when (event.actionMasked) {
                    MotionEvent.ACTION_POINTER_UP -> {
                        val remainingIndex = if (event.actionIndex == 0) 1 else 0
                        if (remainingIndex < event.pointerCount) {
                            lastTouchX = event.getX(remainingIndex)
                            lastTouchY = event.getY(remainingIndex)
                        }
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (!scaleDetector.isInProgress && event.pointerCount < 2) {
                            val dx = event.x - lastTouchX
                            val dy = event.y - lastTouchY
                            if (abs(dx) > touchSlopPx || abs(dy) > touchSlopPx) {
                                hasPannedBeyondSlop = true
                                scrollX -= dx
                                scrollY -= dy
                                clampScroll()
                                lastTouchX = event.x
                                lastTouchY = event.y
                                invalidate()
                            }
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (touchMode == TouchMode.PANNING && !hasPannedBeyondSlop && event.x > baseKeyWidth && event.y < pianoAreaHeight) {
                            val worldX = event.x - baseKeyWidth + scrollX
                            val worldY = event.y + scrollY
                            val vibNote = editor.findVibratoLaneNoteAt(worldX, worldY, cellWidth, cellHeight)
                            if (vibNote != null) {
                                showVibratoEditorDialog(vibNote)
                            } else {
                                val col = (worldX / cellWidth).toInt()
                                val row = (worldY / cellHeight).toInt()
                                when (val action = editor.handleCellTap(row, col)) {
                                    is TapAction.Created -> {
                                        if (touchMode != TouchMode.MOVING_NOTE && System.currentTimeMillis() - lastDragPreviewMs > 95L) { lastDragPreviewMs = System.currentTimeMillis(); val exactMidi = TOP_MIDI_NOTE - row.coerceIn(0, NOTES_COUNT - 1)
                                        SynthEngine.playNoteTone(exactMidi, 0.26, action.lyric) }
                                        postDelayed({ showDebugStatus(SynthEngine.lastDebugStatus) }, 120)
                                    }
                                    is TapAction.EditNote -> {
                                        showLyricEditorDialog(action.note)
                                    }
                                    TapAction.None -> {}
                                }
                                wakeAnimationLoop(45)
                            }
                        }
                        touchMode = TouchMode.IDLE
                        hasPannedBeyondSlop = false
                        invalidate()
                    }
                }
                return true
            }

            TouchMode.IDLE -> return super.onTouchEvent(event)
        }
    }

    private fun showVibratoEditorDialog(note: NoteBlock) {
        val ctx = context
        val pad = dpToPx(16f).toInt()
        val root = android.widget.LinearLayout(ctx).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        val toggleSwitch = android.widget.Switch(ctx).apply {
            text = "Activar Vibrato (Ondulación)"
            isChecked = note.vibratoEnabled
            textSize = 16f
        }
        root.addView(toggleSwitch)

        val depthLabel = android.widget.TextView(ctx).apply {
            text = "Profundidad (Amplitud): ${note.vibratoDepthCents.toInt()} cents"
            setPadding(0, dpToPx(12f).toInt(), 0, dpToPx(4f).toInt())
        }
        val depthSeek = android.widget.SeekBar(ctx).apply {
            max = 120
            progress = note.vibratoDepthCents.toInt().coerceIn(10, 120)
        }
        root.addView(depthLabel)
        root.addView(depthSeek)

        val rateLabel = android.widget.TextView(ctx).apply {
            text = "Velocidad (Frecuencia): ${"%.1f".format(note.vibratoRateHz)} Hz"
            setPadding(0, dpToPx(12f).toInt(), 0, dpToPx(4f).toInt())
        }
        val rateSeek = android.widget.SeekBar(ctx).apply {
            max = 70
            progress = ((note.vibratoRateHz - 2.0f) * 10f).toInt().coerceIn(0, 70)
        }
        root.addView(rateLabel)
        root.addView(rateSeek)

        val startLabel = android.widget.TextView(ctx).apply {
            text = "Inicio en la nota: ${(note.vibratoStartRatio * 100).toInt()}%"
            setPadding(0, dpToPx(12f).toInt(), 0, dpToPx(4f).toInt())
        }
        val startSeek = android.widget.SeekBar(ctx).apply {
            max = 80
            progress = (note.vibratoStartRatio * 100f).toInt().coerceIn(0, 80)
        }
        root.addView(startLabel)
        root.addView(startSeek)

        val legatoSwitch = android.widget.Switch(ctx).apply {
            text = "Unión Legato V4 (Transición continua)"
            isChecked = note.legatoEnabled
            textSize = 15f
            setPadding(0, dpToPx(16f).toInt(), 0, dpToPx(4f).toInt())
        }
        root.addView(legatoSwitch)

        val portaLabel = android.widget.TextView(ctx).apply {
            text = "Portamento (Deslizamiento): ${note.portamentoMs.toInt()} ms"
            setPadding(0, dpToPx(8f).toInt(), 0, dpToPx(4f).toInt())
        }
        val portaSeek = android.widget.SeekBar(ctx).apply { max = 150; progress = note.portamentoMs.toInt().coerceIn(0, 150) }
        root.addView(portaLabel); root.addView(portaSeek)

        val overlapLabel = android.widget.TextView(ctx).apply {
            text = "Solapamiento (Overlap): ${note.legatoOverlapMs.toInt()} ms"
            setPadding(0, dpToPx(8f).toInt(), 0, dpToPx(4f).toInt())
        }
        val overlapSeek = android.widget.SeekBar(ctx).apply { max = 90; progress = note.legatoOverlapMs.toInt().coerceIn(0, 90) }
        root.addView(overlapLabel); root.addView(overlapSeek)

        fun syncAndRedraw() {
            note.vibratoEnabled = toggleSwitch.isChecked
            note.vibratoDepthCents = depthSeek.progress.coerceAtLeast(10).toFloat()
            note.vibratoRateHz = 2.0f + (rateSeek.progress / 10f)
            note.vibratoStartRatio = startSeek.progress / 100f
            note.legatoEnabled = legatoSwitch.isChecked
            note.portamentoMs = portaSeek.progress.toFloat()
            note.legatoOverlapMs = overlapSeek.progress.toFloat()
            depthLabel.text = "Profundidad (Amplitud): ${note.vibratoDepthCents.toInt()} cents"
            rateLabel.text = "Velocidad (Frecuencia): ${"%.1f".format(note.vibratoRateHz)} Hz"
            startLabel.text = "Inicio en la nota: ${(note.vibratoStartRatio * 100).toInt()}%"
            portaLabel.text = "Portamento (Deslizamiento): ${note.portamentoMs.toInt()} ms"
            overlapLabel.text = "Solapamiento (Overlap): ${note.legatoOverlapMs.toInt()} ms"
            invalidate()
        }

        toggleSwitch.setOnCheckedChangeListener { _, _ -> syncAndRedraw() }
        legatoSwitch.setOnCheckedChangeListener { _, _ -> syncAndRedraw() }
        val seekListener = object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser && !toggleSwitch.isChecked) toggleSwitch.isChecked = true
                syncAndRedraw()
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        }
        val legatoSeekListener = object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser && !legatoSwitch.isChecked) legatoSwitch.isChecked = true
                syncAndRedraw()
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        }
        depthSeek.setOnSeekBarChangeListener(seekListener)
        rateSeek.setOnSeekBarChangeListener(seekListener)
        startSeek.setOnSeekBarChangeListener(seekListener)
        portaSeek.setOnSeekBarChangeListener(legatoSeekListener)
        overlapSeek.setOnSeekBarChangeListener(legatoSeekListener)

        android.app.AlertDialog.Builder(ctx)
            .setTitle("Expresión V4 — '${note.lyric}'")
            .setView(root)
            .setNeutralButton("Escuchar") { _, _ ->
                syncAndRedraw()
                val stepSec = (60.0 / bpm) / 4.0
                if (touchMode != TouchMode.MOVING_NOTE && System.currentTimeMillis() - lastDragPreviewMs > 95L) { lastDragPreviewMs = System.currentTimeMillis(); SynthEngine.playNoteTone(
                    TOP_MIDI_NOTE - note.pitchIndex,
                    (stepSec * note.length).coerceAtLeast(0.55),
                    note.lyric,
                    note.vibratoEnabled,
                    note.vibratoDepthCents,
                    note.vibratoRateHz,
                    note.vibratoStartRatio,
                    isPreview = true
                ) }
            }
            .setPositiveButton("Listo") { _, _ ->
                syncAndRedraw()
            }
            .show()
    }

    private fun showLyricEditorDialog(note: NoteBlock) {
        val ctx = context
        val phonemes = SynthEngine.getAvailableRomajiPhonemes()
        val rootLayout = android.widget.LinearLayout(ctx).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            val pad = dpToPx(14f).toInt()
            setPadding(pad, pad, pad, pad)
        }
        val input = android.widget.EditText(ctx).apply {
            setText(note.lyric)
            hint = "Ej: ra, shi, a, ka, ru, nya..."
            setSingleLine(true)
        }
        rootLayout.addView(input)

        val scroll = android.widget.ScrollView(ctx).apply {
            layoutParams = android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                dpToPx(240f).toInt()
            )
        }
        val gridContainer = android.widget.LinearLayout(ctx).apply {
            orientation = android.widget.LinearLayout.VERTICAL
        }
        scroll.addView(gridContainer)
        rootLayout.addView(scroll)

        val dialog = android.app.AlertDialog.Builder(ctx)
            .setTitle("Fonemas disponibles (${phonemes.size})")
            .setView(rootLayout)
            .setPositiveButton("Aplicar") { _, _ ->
                val clean = input.text.toString().trim().ifEmpty { "ra" }
                note.lyric = clean
                if (touchMode != TouchMode.MOVING_NOTE && System.currentTimeMillis() - lastDragPreviewMs > 95L) { lastDragPreviewMs = System.currentTimeMillis(); SynthEngine.playNoteTone(TOP_MIDI_NOTE - note.pitchIndex, 0.24, clean) }
                invalidate()
            }
            .setNeutralButton("Eliminar") { _, _ ->
                editor.removeNote(note)
                invalidate()
            }
            .setNegativeButton("Cancelar", null)
            .create()

        phonemes.chunked(5).forEach { rowItems ->
            val row = android.widget.LinearLayout(ctx).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
            }
            rowItems.forEach { syl ->
                val btn = android.widget.Button(ctx).apply {
                    text = syl
                    textSize = 11f
                    setPadding(2, 2, 2, 2)
                    layoutParams = android.widget.LinearLayout.LayoutParams(
                        0,
                        android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                        1f
                    )
                    setOnClickListener {
                        note.lyric = syl
                        if (touchMode != TouchMode.MOVING_NOTE && System.currentTimeMillis() - lastDragPreviewMs > 95L) { lastDragPreviewMs = System.currentTimeMillis(); SynthEngine.playNoteTone(TOP_MIDI_NOTE - note.pitchIndex, 0.24, syl) }
                        invalidate()
                        dialog.dismiss()
                    }
                }
                row.addView(btn)
            }
            gridContainer.addView(row)
        }

        dialog.show()
    }

    private fun dpToPx(dp: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, resources.displayMetrics)

    private fun spToPx(sp: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, resources.displayMetrics)

    private fun vbCardWidth(): Float = dpToPx(156f)
    private fun vbCardGap(): Float = dpToPx(12f)

    private fun clampVbCarouselScroll() {
        if (cachedVoicebanks.isEmpty()) cachedVoicebanks = VoicebankManager.listSavedVoicebanks(context)
        val count = cachedVoicebanks.size
        if (count <= 1) {
            vbCarouselScrollX = 0f
            return
        }
        val step = vbCardWidth() + vbCardGap()
        val maxScroll = (count - 1) * step
        vbCarouselScrollX = vbCarouselScrollX.coerceIn(0f, maxScroll)
    }

    private fun snapVbCarouselToCenter() {
        if (cachedVoicebanks.isEmpty()) cachedVoicebanks = VoicebankManager.listSavedVoicebanks(context)
        val count = cachedVoicebanks.size
        if (count <= 0) {
            vbCarouselScrollX = 0f
            return
        }
        val step = vbCardWidth() + vbCardGap()
        val nearestIdx = kotlin.math.round(vbCarouselScrollX / step).toInt().coerceIn(0, count - 1)
        vbCarouselScrollX = nearestIdx * step
    }

    private fun drawVoicebankBlocksCanvas(canvas: android.graphics.Canvas) {
        if (cachedVoicebanks.isEmpty()) cachedVoicebanks = VoicebankManager.listSavedVoicebanks(context)
        val saved = cachedVoicebanks
        clampVbCarouselScroll()

        val margin = dpToPx(14f)
        val importH = dpToPx(42f)
        val headerH = dpToPx(32f)
        val cardW = vbCardWidth()
        val cardH = dpToPx(86f)
        val gap = vbCardGap()

        val panelH = (headerH + cardH + importH + dpToPx(26f)).coerceAtMost(pianoAreaHeight - margin * 2f)
        val panelBottom = pianoAreaHeight - dpToPx(6f)
        val panelTop = (panelBottom - panelH).coerceAtLeast(margin)

        vbBlocksPanelRect.set(margin, panelTop, width - margin, panelBottom)

        val panelBg = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.parseColor("#F5111117")
        }
        val panelBorder = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.parseColor("#48E5C2")
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = dpToPx(1.8f)
        }
        canvas.drawRoundRect(vbBlocksPanelRect, dpToPx(12f), dpToPx(12f), panelBg)
        canvas.drawRoundRect(vbBlocksPanelRect, dpToPx(12f), dpToPx(12f), panelBorder)

        val titlePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.parseColor("#48E5C2")
            textSize = dpToPx(12f)
            typeface = android.graphics.Typeface.MONOSPACE
            isFakeBoldText = true
        }
        val activeFolderPath = activeVbFolderPath ?: VoicebankManager.loadCurrentVoicebank(context)?.folder?.absolutePath
        canvas.drawText("VOICEBANKS (${saved.size}) · DESLIZA Y TOCA", vbBlocksPanelRect.left + dpToPx(14f), panelTop + dpToPx(22f), titlePaint)

        vbCarouselCardRects.clear()
        val centerX = vbBlocksPanelRect.centerX()
        val cardTop = panelTop + headerH + dpToPx(4f)
        val cardBottom = (cardTop + cardH).coerceAtMost(panelBottom - importH - dpToPx(14f))

        val namePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.parseColor("#F5F7FA")
            textSize = dpToPx(12f)
            isFakeBoldText = true
        }
        val subPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = dpToPx(10f)
            typeface = android.graphics.Typeface.MONOSPACE
        }

        canvas.save()
        canvas.clipRect(vbBlocksPanelRect.left + dpToPx(6f), panelTop + headerH, vbBlocksPanelRect.right - dpToPx(6f), panelBottom - importH - dpToPx(10f))

        saved.forEachIndexed { idx, vb ->
            val itemCenterX = centerX + (idx * (cardW + gap)) - vbCarouselScrollX
            val left = itemCenterX - cardW / 2f
            val right = itemCenterX + cardW / 2f
            val rect = android.graphics.RectF(left, cardTop, right, cardBottom)
            vbCarouselCardRects.add(rect to vb)

            val distRatio = (abs(itemCenterX - centerX) / (cardW + gap)).coerceIn(0f, 1f)
            val isCentered = distRatio < 0.35f
            val isCurrent = vb.folder.absolutePath == activeFolderPath

            val cardBg = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.parseColor(if (isCurrent) "#182C32" else if (isCentered) "#222634" else "#181A22")
            }
            val cardStroke = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.parseColor(if (isCurrent || isCentered) "#48E5C2" else "#353545")
                style = android.graphics.Paint.Style.STROKE
                strokeWidth = dpToPx(if (isCurrent || isCentered) 2f else 1f)
            }
            canvas.drawRoundRect(rect, dpToPx(9f), dpToPx(9f), cardBg)
            canvas.drawRoundRect(rect, dpToPx(9f), dpToPx(9f), cardStroke)

            val thumbRect = android.graphics.RectF(rect.left + dpToPx(8f), rect.top + dpToPx(8f), rect.right - dpToPx(8f), rect.top + dpToPx(44f))
            val bmp = vb.banner ?: retroConsole.voicebankBanner
            canvas.save()
            val clip = android.graphics.Path().apply { addRoundRect(thumbRect, dpToPx(6f), dpToPx(6f), android.graphics.Path.Direction.CW) }
            canvas.clipPath(clip)
            canvas.drawBitmap(bmp, null, thumbRect, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
            canvas.restore()

            val cleanName = vb.name.removePrefix("VOICEBANK // ").trim()
            canvas.drawText(cleanName.take(18), rect.left + dpToPx(8f), thumbRect.bottom + dpToPx(15f), namePaint)
            subPaint.color = android.graphics.Color.parseColor(if (isCurrent) "#48E5C2" else "#9BA1B0")
            val statusTxt = if (isCurrent) "● ACTIVO (${vb.wavFiles.size})" else "${vb.wavFiles.size} WAV"
            canvas.drawText(statusTxt, rect.left + dpToPx(8f), thumbRect.bottom + dpToPx(29f), subPaint)
        }

        canvas.restore()

        val impTop = panelBottom - importH - dpToPx(8f)
        vbImportBlockRect.set(vbBlocksPanelRect.left + dpToPx(10f), impTop, vbBlocksPanelRect.right - dpToPx(10f), panelBottom - dpToPx(8f))
        val impBg = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.parseColor("#0B1618") }
        canvas.drawRoundRect(vbImportBlockRect, dpToPx(8f), dpToPx(8f), impBg)
        canvas.drawRoundRect(vbImportBlockRect, dpToPx(8f), dpToPx(8f), panelBorder)
        titlePaint.textAlign = android.graphics.Paint.Align.CENTER
        canvas.drawText("+ IMPORTAR CARPETA O ARCHIVO DE VOZ", vbImportBlockRect.centerX(), vbImportBlockRect.centerY() + dpToPx(4f), titlePaint)
        titlePaint.textAlign = android.graphics.Paint.Align.LEFT
    }
}
