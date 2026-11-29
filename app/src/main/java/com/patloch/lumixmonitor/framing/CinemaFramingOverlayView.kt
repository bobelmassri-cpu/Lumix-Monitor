package com.patloch.lumixmonitor.framing

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

enum class CinemaAspectRatio(val label: String, val ratio: Float) {
    OFF("OFF", 0.0f),
    RATIO_2_39("2.39:1", 2.39f),
    RATIO_2_35("2.35:1", 2.35f),
    RATIO_1_85("1.85:1", 1.85f),
    RATIO_16_9("16:9", 16.0f / 9.0f),
    RATIO_9_16("9:16", 9.0f / 16.0f),
    RATIO_4_3("4:3", 4.0f / 3.0f),
    RATIO_1_1("1:1", 1.0f)
}

/**
 * Professional cinema framing guides, curtain masking, and composition grids:
 * - Aspect ratios: 2.39:1, 2.35:1, 1.85:1, 16:9, 9:16, 4:3, 1:1
 * - Curtain masking opacity: 0%, 50%, 75%, 100%
 * - Overlays: Rule of Thirds, Golden Ratio, Center Crosshair, 80% Title & 90% Action Safe Areas
 */
class CinemaFramingOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var activeRatio: CinemaAspectRatio = CinemaAspectRatio.OFF
        set(value) {
            field = value
            invalidate()
        }

    var maskOpacity: Float = 0.75f // 0.0f, 0.50f, 0.75f, 1.0f
        set(value) {
            field = value.coerceIn(0.0f, 1.0f)
            invalidate()
        }

    var showRuleOfThirds: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var showGoldenRatio: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var showCrosshair: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var showSafeAreas: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    // Pre-allocated rects and paints (Zero GC)
    private val frameRect = RectF()
    private val maskTopRect = RectF()
    private val maskBottomRect = RectF()
    private val maskLeftRect = RectF()
    private val maskRightRect = RectF()

    private val maskPaint = Paint().apply {
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeWidth = 2.0f
        style = Paint.Style.STROKE
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(120, 255, 255, 255)
        strokeWidth = 1.0f
        style = Paint.Style.STROKE
    }
    private val goldenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(140, 255, 204, 0) // Amber for golden ratio
        strokeWidth = 1.0f
        style = Paint.Style.STROKE
    }
    private val safePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(100, 0, 229, 255) // Cyan for safe areas
        strokeWidth = 1.0f
        style = Paint.Style.STROKE
    }
    private val crosshairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 255, 255, 255)
        strokeWidth = 2.0f
        style = Paint.Style.STROKE
    }

    /**
     * Calculates framing box coordinates based on [aspectRatio] within [viewW] x [viewH].
     */
    fun calculateFramingBox(aspectRatio: Float, viewW: Float, viewH: Float, outRect: RectF) {
        if (aspectRatio <= 0.0f) {
            outRect.set(0.0f, 0.0f, viewW, viewH)
            return
        }
        val viewAspect = viewW / viewH
        if (aspectRatio > viewAspect) {
            val boxH = viewW / aspectRatio
            val top = (viewH - boxH) / 2.0f
            outRect.set(0.0f, top, viewW, top + boxH)
        } else {
            val boxW = viewH * aspectRatio
            val left = (viewW - boxW) / 2.0f
            outRect.set(left, 0.0f, left + boxW, viewH)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return

        calculateFramingBox(activeRatio.ratio, w, h, frameRect)

        // 1. Draw Curtain Masking
        if (activeRatio != CinemaAspectRatio.OFF && maskOpacity > 0.0f) {
            maskPaint.color = Color.argb((maskOpacity * 255).toInt(), 0, 0, 0)

            // Letterbox (top & bottom)
            if (frameRect.top > 0.0f) {
                maskTopRect.set(0.0f, 0.0f, w, frameRect.top)
                maskBottomRect.set(0.0f, frameRect.bottom, w, h)
                canvas.drawRect(maskTopRect, maskPaint)
                canvas.drawRect(maskBottomRect, maskPaint)
            }
            // Pillarbox (left & right)
            if (frameRect.left > 0.0f) {
                maskLeftRect.set(0.0f, 0.0f, frameRect.left, h)
                maskRightRect.set(frameRect.right, 0.0f, w, h)
                canvas.drawRect(maskLeftRect, maskPaint)
                canvas.drawRect(maskRightRect, maskPaint)
            }
        }

        // 2. Draw Active Frame Border
        if (activeRatio != CinemaAspectRatio.OFF) {
            canvas.drawRect(frameRect, borderPaint)
        }

        val boxW = frameRect.width()
        val boxH = frameRect.height()

        // 3. Rule of Thirds Grid
        if (showRuleOfThirds) {
            val x1 = frameRect.left + boxW / 3.0f
            val x2 = frameRect.left + (boxW * 2.0f) / 3.0f
            val y1 = frameRect.top + boxH / 3.0f
            val y2 = frameRect.top + (boxH * 2.0f) / 3.0f

            canvas.drawLine(x1, frameRect.top, x1, frameRect.bottom, gridPaint)
            canvas.drawLine(x2, frameRect.top, x2, frameRect.bottom, gridPaint)
            canvas.drawLine(frameRect.left, y1, frameRect.right, y1, gridPaint)
            canvas.drawLine(frameRect.left, y2, frameRect.right, y2, gridPaint)
        }

        // 4. Golden Ratio Grid (phi = 1.618034, 1 - 1/phi = 0.381966)
        if (showGoldenRatio) {
            val gx1 = frameRect.left + boxW * 0.381966f
            val gx2 = frameRect.left + boxW * 0.618034f
            val gy1 = frameRect.top + boxH * 0.381966f
            val gy2 = frameRect.top + boxH * 0.618034f

            canvas.drawLine(gx1, frameRect.top, gx1, frameRect.bottom, goldenPaint)
            canvas.drawLine(gx2, frameRect.top, gx2, frameRect.bottom, goldenPaint)
            canvas.drawLine(frameRect.left, gy1, frameRect.right, gy1, goldenPaint)
            canvas.drawLine(frameRect.left, gy2, frameRect.right, gy2, goldenPaint)
        }

        // 5. Center Crosshair
        if (showCrosshair) {
            val cx = frameRect.centerX()
            val cy = frameRect.centerY()
            val arm = 24.0f
            canvas.drawLine(cx - arm, cy, cx + arm, cy, crosshairPaint)
            canvas.drawLine(cx, cy - arm, cx, cy + arm, crosshairPaint)
        }

        // 6. Action Safe (90%) and Title Safe (80%) Areas
        if (showSafeAreas) {
            // 90% Action Safe
            val actionInsetX = boxW * 0.05f
            val actionInsetY = boxH * 0.05f
            canvas.drawRect(
                frameRect.left + actionInsetX,
                frameRect.top + actionInsetY,
                frameRect.right - actionInsetX,
                frameRect.bottom - actionInsetY,
                safePaint
            )

            // 80% Title Safe
            val titleInsetX = boxW * 0.10f
            val titleInsetY = boxH * 0.10f
            canvas.drawRect(
                frameRect.left + titleInsetX,
                frameRect.top + titleInsetY,
                frameRect.right - titleInsetX,
                frameRect.bottom - titleInsetY,
                safePaint
            )
        }
    }
}
