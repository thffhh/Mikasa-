package com.mikasa.ai.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

enum class AssistantState {
    IDLE, LISTENING, THINKING, SPEAKING
}

class AiCoreView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var state: AssistantState = AssistantState.IDLE
        set(value) {
            field = value
            invalidate()
        }

    private var pulsePhase = 0f

    private val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }

    private val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val baseRadius = (minOf(width, height) / 2f) * 0.72f

        val color = when (state) {
            AssistantState.IDLE -> Color.parseColor("#00B0FF")
            AssistantState.LISTENING -> Color.parseColor("#00E5FF")
            AssistantState.THINKING -> Color.parseColor("#AA00FF")
            AssistantState.SPEAKING -> Color.parseColor("#00E676")
        }

        pulsePhase = (pulsePhase + 0.08f) % (2f * Math.PI.toFloat())
        val pulse = if (state == AssistantState.IDLE) 0f else kotlin.math.sin(pulsePhase) * 12f

        outerPaint.color = color
        outerPaint.alpha = 180
        canvas.drawCircle(cx, cy, baseRadius + pulse, outerPaint)

        outerPaint.alpha = 90
        canvas.drawCircle(cx, cy, baseRadius * 1.18f - pulse * 0.5f, outerPaint)

        innerPaint.color = color
        innerPaint.alpha = 45
        canvas.drawCircle(cx, cy, baseRadius * 0.78f, innerPaint)

        if (state != AssistantState.IDLE) {
            postInvalidateDelayed(33)
        }
    }
}
