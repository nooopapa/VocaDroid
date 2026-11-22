package com.vocadroid.app

import android.content.res.Resources
import android.graphics.*
import android.util.TypedValue

class RetroConsole(private val resources: Resources) {
    val heightPx = dpToPx(135f)
    val redWheelBounds = RectF()

    var marqueeOffset = 0f
    var voicebankName = "VOCADROID // SIN VOICEBANK [TOCA ≡]"
    var voicebankBanner: Bitmap = createDefaultVoicebankArt()

    private val bgPaint = Paint().apply { color = Color.parseColor("#111117") }
    private val borderPaint = Paint().apply { color = Color.parseColor("#30303E"); strokeWidth = 3f }
    private val wheelRingPaint = Paint().apply { color = Color.parseColor("#2C2C36"); isAntiAlias = true }
    private val wheelRedPaint = Paint().apply { color = Color.parseColor("#E63946"); isAntiAlias = true }
    private val wheelRedActivePaint = Paint().apply { color = Color.parseColor("#FF5964"); isAntiAlias = true }
    private val wheelIconPaint = Paint().apply { color = Color.WHITE; style = Paint.Style.FILL; isAntiAlias = true }
    private val slotFramePaint = Paint().apply { color = Color.parseColor("#262632"); style = Paint.Style.STROKE; strokeWidth = 4f; isAntiAlias = true }
    private val lcdBgPaint = Paint().apply { color = Color.parseColor("#0B1618"); isAntiAlias = true }
    private val lcdTextPaint = Paint().apply {
        color = Color.parseColor("#48E5C2")
        textSize = spToPx(13f)
        typeface = Typeface.MONOSPACE
        isFakeBoldText = true
        isAntiAlias = true
    }

    fun applyVoicebank(info: VoicebankInfo) {
        voicebankName = info.name
        marqueeOffset = 0f
        if (info.banner != null) {
            voicebankBanner = info.banner
        }
    }

    fun updateAnimation(dt: Float) {
        marqueeOffset -= dpToPx(28f) * dt
        val singleWidth = lcdTextPaint.measureText(voicebankName)
        val gapText = dpToPx(36f)
        if (marqueeOffset <= -(singleWidth + gapText)) {
            marqueeOffset = 0f
        }
    }

    fun draw(canvas: Canvas, topY: Float, viewWidth: Float, viewHeight: Float, isPlaying: Boolean) {
        canvas.drawRect(0f, topY, viewWidth, viewHeight, bgPaint)
        canvas.drawLine(0f, topY, viewWidth, topY, borderPaint)

        val padding = dpToPx(16f)
        val centerY = topY + heightPx / 2f

        // 1. Rueda roja Play/Stop
        val wheelRadius = dpToPx(34f)
        val wheelCx = padding + wheelRadius + dpToPx(6f)
        redWheelBounds.set(
            wheelCx - wheelRadius - dpToPx(8f),
            centerY - wheelRadius - dpToPx(8f),
            wheelCx + wheelRadius + dpToPx(8f),
            centerY + wheelRadius + dpToPx(8f)
        )

        canvas.drawCircle(wheelCx, centerY, wheelRadius + dpToPx(5f), wheelRingPaint)
        canvas.drawCircle(wheelCx, centerY, wheelRadius, if (isPlaying) wheelRedActivePaint else wheelRedPaint)

        val iconSize = dpToPx(12f)
        if (isPlaying) {
            canvas.drawRect(wheelCx - iconSize, centerY - iconSize, wheelCx + iconSize, centerY + iconSize, wheelIconPaint)
        } else {
            val tri = Path().apply {
                moveTo(wheelCx - iconSize * 0.7f, centerY - iconSize)
                lineTo(wheelCx + iconSize * 1.1f, centerY)
                lineTo(wheelCx - iconSize * 0.7f, centerY + iconSize)
                close()
            }
            canvas.drawPath(tri, wheelIconPaint)
        }

        // 2. Ranura horizontal (~3cm x 1cm) para imagen del Voicebank
        val slotW = dpToPx(185f)
        val slotH = dpToPx(58f)
        val lcdH = dpToPx(26f)
        val gapBetween = dpToPx(8f)

        val totalBlockH = slotH + gapBetween + lcdH
        val slotLeft = wheelCx + wheelRadius + dpToPx(24f)
        val slotTop = topY + (heightPx - totalBlockH) / 2f
        val slotRect = RectF(slotLeft, slotTop, slotLeft + slotW, slotTop + slotH)

        canvas.save()
        val slotPath = Path().apply { addRoundRect(slotRect, dpToPx(8f), dpToPx(8f), Path.Direction.CW) }
        canvas.clipPath(slotPath)
        // Recorte centrado estilo "centerCrop" para que el retrato no se deforme
        drawCenterCropBitmap(canvas, voicebankBanner, slotRect)
        canvas.restore()
        canvas.drawRoundRect(slotRect, dpToPx(8f), dpToPx(8f), slotFramePaint)

        // 3. Marquesina delimitada debajo de la ranura
        val lcdTop = slotRect.bottom + gapBetween
        val lcdRect = RectF(slotLeft, lcdTop, slotLeft + slotW, lcdTop + lcdH)
        canvas.drawRoundRect(lcdRect, dpToPx(5f), dpToPx(5f), lcdBgPaint)
        canvas.drawRoundRect(lcdRect, dpToPx(5f), dpToPx(5f), slotFramePaint)

        canvas.save()
        canvas.clipRect(lcdRect.left + dpToPx(6f), lcdRect.top, lcdRect.right - dpToPx(6f), lcdRect.bottom)
        val textY = lcdRect.centerY() - (lcdTextPaint.descent() + lcdTextPaint.ascent()) / 2f
        val singleWidth = lcdTextPaint.measureText(voicebankName)
        val gapText = dpToPx(36f)
        val startX = lcdRect.left + dpToPx(8f) + marqueeOffset

        canvas.drawText(voicebankName, startX, textY, lcdTextPaint)
        canvas.drawText(voicebankName, startX + singleWidth + gapText, textY, lcdTextPaint)
        canvas.restore()
    }

    private fun drawCenterCropBitmap(canvas: Canvas, bmp: Bitmap, dst: RectF) {
        val scale = maxOf(dst.width() / bmp.width, dst.height() / bmp.height)
        val w = bmp.width * scale
        val h = bmp.height * scale
        val left = dst.centerX() - w / 2f
        val top = dst.centerY() - h / 2f
        canvas.drawBitmap(bmp, null, RectF(left, top, left + w, top + h), Paint(Paint.FILTER_BITMAP_FLAG))
    }

    private fun createDefaultVoicebankArt(): Bitmap {
        val w = 400
        val h = 130
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val grad = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            intArrayOf(Color.parseColor("#132A3E"), Color.parseColor("#39C5BB"), Color.parseColor("#FF4B5C")),
            floatArrayOf(0f, 0.65f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = grad })
        return bmp
    }

    private fun dpToPx(dp: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, resources.displayMetrics)

    private fun spToPx(sp: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, resources.displayMetrics)
}
