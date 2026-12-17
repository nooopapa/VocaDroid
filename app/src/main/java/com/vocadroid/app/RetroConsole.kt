package com.vocadroid.app

import android.content.res.Resources
import android.graphics.*
import android.util.TypedValue

class RetroConsole(private val resources: Resources) {
    val heightPx = dpToPx(135f)
    val redWheelBounds = RectF()
    val rewindButtonBounds = RectF()
    val voicebankSlotBounds = RectF()

    var marqueeOffset = 0f
    var voicebankName = "VOCADROID // SIN VOICEBANK [TOCA ≡]"
    var voicebankBanner: Bitmap = createDefaultVoicebankArt()

    private val bgPaint = Paint().apply { color = Color.parseColor("#111117") }
    private val borderPaint = Paint().apply { color = Color.parseColor("#353545"); strokeWidth = 3f }
    private val wheelIconPaint = Paint().apply { color = Color.parseColor("#F5F7FA"); style = Paint.Style.FILL; isAntiAlias = true }
    private val slotFramePaint = Paint().apply { color = Color.parseColor("#3A3D48"); style = Paint.Style.STROKE; strokeWidth = 4f; isAntiAlias = true }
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
        voicebankBanner = info.banner ?: createDefaultVoicebankArt()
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

        val centerY = topY + heightPx / 2f

        // 1. Rueda roja estilo hardware 2000s (bisel gris metálico + vidrio rojo oscuro brillante)
        val wheelRadius = dpToPx(33f)
        val outerBezelRadius = wheelRadius + dpToPx(7f)
        val wheelCx = dpToPx(58f)

        redWheelBounds.set(
            wheelCx - outerBezelRadius - dpToPx(6f),
            centerY - outerBezelRadius - dpToPx(6f),
            wheelCx + outerBezelRadius + dpToPx(6f),
            centerY + outerBezelRadius + dpToPx(6f)
        )

        // Bisel exterior gris metálico con luz superior y sombra inferior
        val bezelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                wheelCx, centerY - outerBezelRadius,
                wheelCx, centerY + outerBezelRadius,
                intArrayOf(Color.parseColor("#C2C6D0"), Color.parseColor("#6E7380"), Color.parseColor("#2E3138")),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(wheelCx, centerY, outerBezelRadius, bezelPaint)

        // Ranura oscura interior entre el aro gris y el botón
        val innerWellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#141519") }
        canvas.drawCircle(wheelCx, centerY, wheelRadius + dpToPx(2f), innerWellPaint)

        // Cuerpo circular rojo oscuro profundo (degradado radial)
        val redBasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                wheelCx, centerY - wheelRadius * 0.25f,
                wheelRadius * 1.15f,
                if (isPlaying)
                    intArrayOf(Color.parseColor("#E62E3D"), Color.parseColor("#7A0A14"), Color.parseColor("#380207"))
                else
                    intArrayOf(Color.parseColor("#B81D2A"), Color.parseColor("#5E0710"), Color.parseColor("#290105")),
                floatArrayOf(0f, 0.65f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(wheelCx, centerY, wheelRadius, redBasePaint)

        // Reflejo curvo blanco superior tipo cristal/plástico 2000s
        canvas.save()
        val clipCircle = Path().apply { addCircle(wheelCx, centerY, wheelRadius - dpToPx(1.5f), Path.Direction.CW) }
        canvas.clipPath(clipCircle)

        val glossRect = RectF(
            wheelCx - wheelRadius * 0.85f,
            centerY - wheelRadius * 0.96f,
            wheelCx + wheelRadius * 0.85f,
            centerY + wheelRadius * 0.08f
        )
        val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                wheelCx, glossRect.top,
                wheelCx, glossRect.bottom,
                intArrayOf(Color.parseColor("#B3FFFFFF"), Color.parseColor("#14FFFFFF")),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawOval(glossRect, glossPaint)
        canvas.restore()

        // Icono blanco Play / Stop con sutil sombra
        val iconSize = dpToPx(11f)
        if (isPlaying) {
            canvas.drawRect(wheelCx - iconSize, centerY - iconSize, wheelCx + iconSize, centerY + iconSize, wheelIconPaint)
        } else {
            val tri = Path().apply {
                moveTo(wheelCx - iconSize * 0.65f, centerY - iconSize)
                lineTo(wheelCx + iconSize * 1.1f, centerY)
                lineTo(wheelCx - iconSize * 0.65f, centerY + iconSize)
                close()
            }
            canvas.drawPath(tri, wheelIconPaint)
        }

        // 2. Ranura horizontal (~3cm x 1cm) para imagen del Voicebank
        // 1.5 Botón circular de volver al inicio (|<)
        val rewRadius = dpToPx(19f)
        val rewOuter = rewRadius + dpToPx(4f)
        val rewCx = wheelCx + outerBezelRadius + dpToPx(14f) + rewOuter
        val rewCy = centerY + dpToPx(12f)

        rewindButtonBounds.set(
            rewCx - rewOuter - dpToPx(6f),
            rewCy - rewOuter - dpToPx(6f),
            rewCx + rewOuter + dpToPx(6f),
            rewCy + rewOuter + dpToPx(6f)
        )

        val rewBezelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                rewCx, rewCy - rewOuter,
                rewCx, rewCy + rewOuter,
                intArrayOf(Color.parseColor("#C2C6D0"), Color.parseColor("#6E7380"), Color.parseColor("#2E3138")),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(rewCx, rewCy, rewOuter, rewBezelPaint)
        canvas.drawCircle(rewCx, rewCy, rewRadius + dpToPx(1.5f), innerWellPaint)

        val rewBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                rewCx, rewCy - rewRadius * 0.25f,
                rewRadius * 1.15f,
                intArrayOf(Color.parseColor("#545B6B"), Color.parseColor("#2B2F38"), Color.parseColor("#181A20")),
                floatArrayOf(0f, 0.65f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(rewCx, rewCy, rewRadius, rewBodyPaint)

        // Icono |<
        val rIcon = dpToPx(6.5f)
        canvas.drawRect(rewCx - rIcon * 0.85f, rewCy - rIcon, rewCx - rIcon * 0.45f, rewCy + rIcon, wheelIconPaint)
        val rewTri = Path().apply {
            moveTo(rewCx + rIcon * 0.85f, rewCy - rIcon)
            lineTo(rewCx - rIcon * 0.35f, rewCy)
            lineTo(rewCx + rIcon * 0.85f, rewCy + rIcon)
            close()
        }
        canvas.drawPath(rewTri, wheelIconPaint)

        val slotLeft = rewCx + rewOuter + dpToPx(14f)
        val slotW = (viewWidth - slotLeft - dpToPx(18f)).coerceAtMost(dpToPx(210f))
        val slotH = dpToPx(58f)
        val lcdH = dpToPx(26f)
        val gapBetween = dpToPx(8f)

        val totalBlockH = slotH + gapBetween + lcdH
        val slotTop = topY + (heightPx - totalBlockH) / 2f
        val slotRect = RectF(slotLeft, slotTop, slotLeft + slotW, slotTop + slotH)

        canvas.save()
        val slotPath = Path().apply { addRoundRect(slotRect, dpToPx(8f), dpToPx(8f), Path.Direction.CW) }
        canvas.clipPath(slotPath)
        drawCenterCropBitmap(canvas, voicebankBanner, slotRect)
        canvas.restore()
        canvas.drawRoundRect(slotRect, dpToPx(8f), dpToPx(8f), slotFramePaint)

        // 3. Marquesina delimitada debajo de la ranura
        val lcdTop = slotRect.bottom + gapBetween
        val lcdRect = RectF(slotLeft, lcdTop, slotLeft + slotW, lcdTop + lcdH)
        voicebankSlotBounds.set(
            slotLeft - dpToPx(4f),
            slotTop - dpToPx(4f),
            slotLeft + slotW + dpToPx(4f),
            lcdRect.bottom + dpToPx(4f)
        )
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
