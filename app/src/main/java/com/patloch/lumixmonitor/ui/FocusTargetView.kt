package com.patloch.lumixmonitor.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

/**
 * Animated Touch Autofocus target reticle showing the active focus point.
 */
class FocusTargetView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val targetPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(240, 0, 230, 118) // Bright AF green
        strokeWidth = 3f
        style = Paint.Style.STROKE
    }

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(240, 0, 230, 118)
        style = Paint.Style.FILL
    }

    init {
        visibility = GONE
    }

    fun showAt(targetX: Float, targetY: Float) {
        val halfW = width / 2.0f
        val halfH = height / 2.0f
        x = targetX - halfW
        y = targetY - halfH

        alpha = 1.0f
        scaleX = 1.3f
        scaleY = 1.3f
        visibility = VISIBLE

        animate()
            .scaleX(1.0f)
            .scaleY(1.0f)
            .setDuration(120)
            .withEndAction {
                animate()
                    .alpha(0.0f)
                    .setStartDelay(1000)
                    .setDuration(400)
                    .withEndAction { visibility = GONE }
                    .start()
            }
            .start()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val corner = 14f

        // Top-Left corner bracket
        canvas.drawLine(0f, 0f, corner, 0f, targetPaint)
        canvas.drawLine(0f, 0f, 0f, corner, targetPaint)

        // Top-Right corner bracket
        canvas.drawLine(w, 0f, w - corner, 0f, targetPaint)
        canvas.drawLine(w, 0f, w, corner, targetPaint)

        // Bottom-Left corner bracket
        canvas.drawLine(0f, h, corner, h, targetPaint)
        canvas.drawLine(0f, h, 0f, h - corner, targetPaint)

        // Bottom-Right corner bracket
        canvas.drawLine(w, h, w - corner, h, targetPaint)
        canvas.drawLine(w, h, w, h - corner, targetPaint)

        // Center dot
        canvas.drawCircle(w / 2.0f, h / 2.0f, 3f, dotPaint)
    }
}
