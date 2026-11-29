package com.patloch.lumixmonitor.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

/**
 * Cinema stereo audio VU meter displaying Left and Right channels with peak decay:
 * - Green: -40 dB to -12 dB (nominal dialog level)
 * - Yellow: -12 dB to -3 dB (hot level)
 * - Red: -3 dB to 0 dB (clipping warning)
 */
class AudioMeterView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var leftLevel = -40.0f
    private var rightLevel = -40.0f

    private var leftPeak = -40.0f
    private var rightPeak = -40.0f

    private val bgPaint = Paint().apply {
        color = Color.argb(180, 20, 20, 20)
    }
    private val greenPaint = Paint().apply {
        color = Color.argb(230, 0, 230, 118)
    }
    private val yellowPaint = Paint().apply {
        color = Color.argb(230, 255, 214, 0)
    }
    private val redPaint = Paint().apply {
        color = Color.argb(230, 255, 23, 68)
    }
    private val peakPaint = Paint().apply {
        color = Color.WHITE
        strokeWidth = 2.0f
    }

    fun setLevels(leftDb: Float, rightDb: Float) {
        leftLevel = leftDb.coerceIn(-40.0f, 0.0f)
        rightLevel = rightDb.coerceIn(-40.0f, 0.0f)

        if (leftLevel > leftPeak) leftPeak = leftLevel else leftPeak = (leftPeak - 0.4f).coerceAtLeast(-40.0f)
        if (rightLevel > rightPeak) rightPeak = rightLevel else rightPeak = (rightPeak - 0.4f).coerceAtLeast(-40.0f)

        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return

        val barH = (h - 3.0f) / 2.0f

        // Draw Left Channel
        drawChannel(canvas, 0.0f, w, barH, leftLevel, leftPeak)
        // Draw Right Channel
        drawChannel(canvas, barH + 3.0f, w, barH, rightLevel, rightPeak)
    }

    private fun drawChannel(canvas: Canvas, top: Float, totalW: Float, barH: Float, levelDb: Float, peakDb: Float) {
        // Background track
        canvas.drawRect(0.0f, top, totalW, top + barH, bgPaint)

        // Map -40dB..0dB to 0..totalW
        val norm = ((levelDb + 40.0f) / 40.0f).coerceIn(0.0f, 1.0f)
        val fillW = totalW * norm

        val greenEnd = totalW * (28.0f / 40.0f) // -12dB mark
        val yellowEnd = totalW * (37.0f / 40.0f) // -3dB mark

        // Green section
        if (fillW > 0) {
            val gW = minOf(fillW, greenEnd)
            canvas.drawRect(0.0f, top, gW, top + barH, greenPaint)
        }
        // Yellow section
        if (fillW > greenEnd) {
            val yW = minOf(fillW, yellowEnd)
            canvas.drawRect(greenEnd, top, yW, top + barH, yellowPaint)
        }
        // Red section
        if (fillW > yellowEnd) {
            canvas.drawRect(yellowEnd, top, fillW, top + barH, redPaint)
        }

        // Peak bar
        val peakX = totalW * (((peakDb + 40.0f) / 40.0f).coerceIn(0.0f, 1.0f))
        canvas.drawLine(peakX, top, peakX, top + barH, peakPaint)
    }
}
