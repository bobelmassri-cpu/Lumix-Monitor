package com.patloch.lumixmonitor.ui

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

/**
 * Movable 1:1 sensor-pixel Focus Loupe (Magnifier Box):
 * Crops and magnifies the region around the active focus point at true 1:1 pixel scale
 * for critical eye focus verification without zooming the entire composition.
 */
class FocusLoupeView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var focusNormX = 0.5f
    var focusNormY = 0.5f
    var loupeZoom = 1.5f // 1.0x to 2.0x

    private var currentBitmap: Bitmap? = null

    private var dX = 0f
    private var dY = 0f
    private var isDragging = false

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(240, 0, 230, 118)
        strokeWidth = 3f
        style = Paint.Style.STROKE
    }
    private val crosshairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(160, 255, 255, 255)
        strokeWidth = 1f
    }
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 22f
        typeface = Typeface.MONOSPACE
        style = Paint.Style.FILL
    }
    private val clipPath = Path()
    private val srcRect = Rect()
    private val dstRect = Rect()

    init {
        visibility = GONE
    }

    fun updateFrame(bitmap: Bitmap) {
        currentBitmap = bitmap
        if (visibility == VISIBLE) {
            postInvalidate()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                dX = x - event.rawX
                dY = y - event.rawY
                isDragging = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val newX = event.rawX + dX
                val newY = event.rawY + dY
                val parentView = parent as? View
                if (parentView != null) {
                    x = newX.coerceIn(0f, (parentView.width - width).toFloat())
                    y = newY.coerceIn(0f, (parentView.height - height).toFloat())
                } else {
                    x = newX
                    y = newY
                }
                isDragging = true
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!isDragging) {
                    loupeZoom = if (loupeZoom == 1.5f) 2.5f else 1.5f
                    invalidate()
                    performClick()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = currentBitmap ?: return
        if (bmp.isRecycled) return

        val w = width.toFloat()
        val h = height.toFloat()
        val radius = minOf(w, h) / 2.0f

        // Circular clipping
        clipPath.reset()
        clipPath.addCircle(w / 2.0f, h / 2.0f, radius - 2f, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clipPath)

        // Draw magnified crop centered at (focusNormX, focusNormY)
        val cropW = (w / loupeZoom).toInt()
        val cropH = (h / loupeZoom).toInt()

        val centerX = (focusNormX * bmp.width).toInt()
        val centerY = (focusNormY * bmp.height).toInt()

        val left = (centerX - cropW / 2).coerceIn(0, bmp.width - cropW)
        val top = (centerY - cropH / 2).coerceIn(0, bmp.height - cropH)

        srcRect.set(left, top, (left + cropW).coerceAtMost(bmp.width), (top + cropH).coerceAtMost(bmp.height))
        dstRect.set(0, 0, width, height)

        canvas.drawBitmap(bmp, srcRect, dstRect, null)
        canvas.restore()

        // Circular Loupe border
        canvas.drawCircle(w / 2.0f, h / 2.0f, radius - 2f, borderPaint)

        // Center crosshair
        canvas.drawLine(w / 2.0f - 12f, h / 2.0f, w / 2.0f + 12f, h / 2.0f, crosshairPaint)
        canvas.drawLine(w / 2.0f, h / 2.0f - 12f, w / 2.0f, h / 2.0f + 12f, crosshairPaint)

        // Loupe badge
        val zoomText = "${loupeZoom}x"
        canvas.drawText(zoomText, w / 2.0f - 16f, h - 14f, badgePaint)
    }
}
