package com.vocadroid.app

import kotlin.math.abs
import kotlin.math.roundToInt

sealed class TapAction {
    data class Created(val midiNote: Int, val lyric: String) : TapAction()
    data class EditNote(val note: NoteBlock) : TapAction()
    object None : TapAction()
}

class PianoRollEditor(
    private val notesCount: Int = 24,
    private val stepsCount: Int = 64
) {
    val placedNotes = mutableListOf<NoteBlock>()

    var resizingNote: NoteBlock? = null
        private set
    var movingNote: NoteBlock? = null
        private set
    private var moveGrabStepOffset: Float = 0f
    private var moveOrigPitch: Int = 0
    private var moveOrigStep: Int = 0
    var isOverlapWarning: Boolean = false
        private set
    var blockingNote: NoteBlock? = null
        private set

    private var flashWarningNote: NoteBlock? = null
    private var flashEndTime: Long = 0L

    fun updateTimers() {
        if (flashWarningNote != null && System.currentTimeMillis() > flashEndTime) {
            flashWarningNote = null
        }
    }

    fun isNoteInWarningState(note: NoteBlock): Boolean {
        val activeDragWarning = isOverlapWarning && (note === resizingNote || note === movingNote || note === blockingNote)
        val flashWarning = (note === flashWarningNote) && System.currentTimeMillis() <= flashEndTime
        return activeDragWarning || flashWarning
    }

    fun tryStartResize(row: Int, worldX: Float, cellWidth: Float, hitTolerancePx: Float): Boolean {
        val target = placedNotes.findLast { note ->
            val noteRightX = (note.step + note.length) * cellWidth
            note.pitchIndex == row && abs(worldX - noteRightX) <= hitTolerancePx
        } ?: return false

        resizingNote = target
        isOverlapWarning = false
        blockingNote = null
        return true
    }

    fun updateResize(worldX: Float, cellWidth: Float) {
        val current = resizingNote ?: return
        val noteStartX = current.step * cellWidth
        val desiredSteps = ((worldX - noteStartX) / cellWidth).roundToInt()
            .coerceIn(1, stepsCount - current.step)

        val nextNote = placedNotes
            .filter { it !== current && it.step > current.step }
            .minByOrNull { it.step }

        val maxAllowedSteps = if (nextNote != null) {
            (nextNote.step - current.step).coerceAtLeast(1)
        } else {
            stepsCount - current.step
        }

        if (desiredSteps > maxAllowedSteps) {
            current.length = maxAllowedSteps
            isOverlapWarning = true
            blockingNote = nextNote
        } else {
            current.length = desiredSteps
            isOverlapWarning = false
            blockingNote = null
        }
    }

    fun endResize() {
        resizingNote = null
        isOverlapWarning = false
        blockingNote = null
    }

    fun findNoteAt(row: Int, worldX: Float, cellWidth: Float): NoteBlock? {
        return placedNotes.findLast { note ->
            val leftX = note.step * cellWidth
            val rightX = (note.step + note.length) * cellWidth
            note.pitchIndex == row && worldX in leftX..rightX
        }
    }

    fun findVibratoLaneNoteAt(worldX: Float, worldY: Float, cellWidth: Float, cellHeight: Float): NoteBlock? {
        return placedNotes.findLast { note ->
            val leftX = note.step * cellWidth
            val rightX = (note.step + note.length) * cellWidth
            val laneTop = (note.pitchIndex + 1) * cellHeight - 4f
            val laneBottom = laneTop + (cellHeight * 0.44f).coerceIn(22f, 40f)
            worldX in leftX..rightX && worldY in laneTop..laneBottom
        }
    }

    fun startMove(note: NoteBlock, worldX: Float, cellWidth: Float) {
        movingNote = note
        moveGrabStepOffset = ((worldX / cellWidth) - note.step).coerceIn(0f, (note.length - 0.1f).coerceAtLeast(0f))
        moveOrigPitch = note.pitchIndex
        moveOrigStep = note.step
        isOverlapWarning = false
        blockingNote = null
    }

    fun updateMove(worldX: Float, worldY: Float, cellWidth: Float, cellHeight: Float): Boolean {
        val current = movingNote ?: return false
        val targetRow = (worldY / cellHeight).toInt().coerceIn(0, notesCount - 1)
        val targetStep = ((worldX / cellWidth) - moveGrabStepOffset).roundToInt()
            .coerceIn(0, (stepsCount - current.length).coerceAtLeast(0))

        val targetEnd = targetStep + current.length
        val colliding = placedNotes.find { other ->
            other !== current && targetStep < (other.step + other.length) && targetEnd > other.step
        }

        val pitchChanged = current.pitchIndex != targetRow
        current.pitchIndex = targetRow

        if (colliding != null) {
            isOverlapWarning = true
            blockingNote = colliding
        } else {
            current.step = targetStep
            isOverlapWarning = false
            blockingNote = null
        }
        return pitchChanged
    }

    fun endMove() {
        movingNote = null
        isOverlapWarning = false
        blockingNote = null
    }

    fun handleCellTap(row: Int, col: Int, defaultLen: Int = 2): TapAction {
        if (row !in 0 until notesCount || col !in 0 until stepsCount) return TapAction.None

        val exactNote = placedNotes.find {
            it.pitchIndex == row && col in it.step until (it.step + it.length)
        }
        if (exactNote != null) {
            return TapAction.EditNote(exactNote)
        }

        val newEnd = (col + defaultLen).coerceAtMost(stepsCount)
        val colliding = placedNotes.find { other ->
            val otherEnd = other.step + other.length
            col < otherEnd && newEnd > other.step
        }

        if (colliding != null) {
            flashWarningNote = colliding
            flashEndTime = System.currentTimeMillis() + 380L
            return TapAction.None
        }

        val note = NoteBlock(row, col, defaultLen, "ra")
        placedNotes.add(note)
        return TapAction.Created(72 - row, note.lyric)
    }

    fun removeNote(note: NoteBlock) {
        placedNotes.remove(note)
    }
}
