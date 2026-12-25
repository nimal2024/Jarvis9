package com.nimal.jarvis.v9

import android.content.Context
import android.graphics.*
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

class HolographicFaceView(context: Context) : View(context) {

    private var isSpeaking = false
    private var animPhase = 0f
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        maskFilter = BlurMaskFilter(18f, BlurMaskFilter.Blur.NORMAL)
    }

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    fun setSpeaking(speaking: Boolean) {
        isSpeaking = speaking
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) * 0.36f

        animPhase += if (isSpeaking) 0.18f else 0.05f

        val baseColor = if (isSpeaking) Color.parseColor("#00E5FF") else Color.parseColor("#0099FF")
        dotPaint.color = baseColor
        glowPaint.color = Color.argb(if (isSpeaking) 130 else 65, 0, 229, 255)

        // Face outline dots
        val points = 42
        for (i in 0 until points) {
            val angle = (2 * Math.PI * i) / points
            val px = cx + r * 0.85f * cos(angle).toFloat()
            val py = cy + r * 1.05f * sin(angle).toFloat()
            dotPaint.alpha = 180
            canvas.drawCircle(px, py, 4.5f, dotPaint)
        }

        // Inner dotted mesh
        for (row in -4..4) {
            val yOff = row * (r * 0.18f)
            val cols = 5 - kotlin.math.abs(row) / 2
            for (col in -cols..cols) {
                val xOff = col * (r * 0.2f)
                val pulse = 2.8f + sin(animPhase + row * 0.5f + col * 0.5f).toFloat() * 1.2f
                dotPaint.alpha = 110
                canvas.drawCircle(cx + xOff, cy + yOff, pulse, dotPaint)
            }
        }

        // Eyes
        val eyeY = cy - r * 0.2f
        val eyeOffsetX = r * 0.32f
        dotPaint.alpha = 255
        canvas.drawCircle(cx - eyeOffsetX, eyeY, 10f, glowPaint)
        canvas.drawCircle(cx + eyeOffsetX, eyeY, 10f, glowPaint)
        canvas.drawCircle(cx - eyeOffsetX, eyeY, 6f, dotPaint)
        canvas.drawCircle(cx + eyeOffsetX, eyeY, 6f, dotPaint)

        // Speaking mouth glow (controlled spread)
        val mouthY = cy + r * 0.42f
        val mouthOpen = if (isSpeaking) (6f + kotlin.math.abs(sin(animPhase * 1.4f)).toFloat() * 14f) else 3f
        val mouthWidth = r * 0.32f
        val mouthRect = RectF(cx - mouthWidth, mouthY - mouthOpen, cx + mouthWidth, mouthY + mouthOpen)
        canvas.drawOval(mouthRect, glowPaint)
        dotPaint.alpha = 240
        canvas.drawOval(
            RectF(cx - mouthWidth * 0.7f, mouthY - mouthOpen * 0.6f, cx + mouthWidth * 0.7f, mouthY + mouthOpen * 0.6f),
            dotPaint
        )

        postInvalidateDelayed(35)
    }
}
