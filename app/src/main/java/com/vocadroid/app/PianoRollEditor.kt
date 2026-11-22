package com.vocadroid.app

import kotlin.math.abs
import kotlin.math.roundToInt

class PianoRollEditor(
    private val notesCount: Int = 24,
    private val stepsCount: Int = 64
) {
    val placedNotes = mutableListOf<NoteBlock>()

    var resizingNote: NoteBlock? = null
        private set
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
        val activeDragWarning = isOverlapWarning && (note === resizingNote || note === blockingNote)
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

    /**
     * Toca una celda:
     * - Si toca una nota existente en esa fila/paso, la elimina.
     * - Si el tiempo ya está ocupado en otra fila, activa destello claro de advertencia.
     * - Si está libre, crea la nota y devuelve su nota MIDI para sonarla.
     */
    fun handleCellTap(row: Int, col: Int, defaultLen: Int = 2): Int? {
        if (row !in 0 until notesCount || col !in 0 until stepsCount) return null

        val exactNote = placedNotes.find {
            it.pitchIndex == row && col in it.step until (it.step + it.length)
        }
        if (exactNote != null) {
            placedNotes.remove(exactNote)
            return null
        }

        val newEnd = (col + defaultLen).coerceAtMost(stepsCount)
        val colliding = placedNotes.find { other ->
            val otherEnd = other.step + other.length
            col < otherEnd && newEnd > other.step
        }

        if (colliding != null) {
            flashWarningNote = colliding
            flashEndTime = System.currentTimeMillis() + 380L
            return null
        }

        placedNotes.add(NoteBlock(row, col, defaultLen))
        return 72 - row
    }
}
