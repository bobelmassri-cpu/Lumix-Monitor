package com.patloch.lumixmonitor.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

/**
 * Renders an instant, hardware-level Red Tally Light Border around the screen perimeter
 * when camera recording is active (triggered by UDP payload offset switching to 238).
 */
class TallyBorderView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val borderPaint = Paint().apply {
        color = Color.argb(230, 255, 0, 0) // Vivid cinema red
        style = Paint.Style.STROKE
        strokeWidth = 10f // 5dp-equivalent
    }

    init {
        visibility = GONE
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val half = borderPaint.strokeWidth / 2.0f
        canvas.drawRect(half, half, width.toFloat() - half, height.toFloat() - half, borderPaint)
    }
}
