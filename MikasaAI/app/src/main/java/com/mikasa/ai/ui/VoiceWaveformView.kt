package com.mikasa.ai.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

class VoiceWaveformView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var amplitude = 0f
    private var active = false
    private var phase = 0f

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00E5FF")
        strokeWidth = 8f
        strokeCap = Paint.Cap.ROUND
    }

    fun setActive(isActive: Boolean) {
        active = isActive
        if (!isActive) amplitude = 0f
        invalidate()
    }

    fun updateAmplitude(rmsDb: Float) {
        amplitude = ((rmsDb + 2f) / 12f).coerceIn(0.1f, 1.0f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val barCount = 24
        val spacing = width.toFloat() / (barCount + 1)
        val midY = height / 2f
        val maxBarHeight = height * 0.8f

        if (active) {
            phase += 0.2f
        }

        for (i in 1..barCount) {
            val x = i * spacing
            val factor = if (active) {
                val wave = kotlin.math.abs(kotlin.math.sin(phase + i * 0.4f))
                (0.2f + wave * 0.8f) * maxOf(amplitude, 0.35f)
            } else {
                0.08f
            }
            val halfH = (maxBarHeight * factor) / 2f
            canvas.drawLine(x, midY - halfH, x, midY + halfH, barPaint)
        }

        if (active) {
            postInvalidateDelayed(40)
        }
    }
}
