package com.patloch.lumixmonitor.scopes

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/**
 * Floating, draggable, dockable cinema video scope view:
 * - Luma Waveform (0, 20, 40, 60, 80, 100 IRE)
 * - RGB Parade (Side-by-side R, G, B with IRE graticules)
 * - Vectorscope (Circular plot, color targets, I-Line skin tone indicator, 1x/2x/5x zoom)
 * - RGB + Luma Histogram
 * - Drag anywhere, snap-dock to corners, adjustable opacity (20%-90%) and sizes (S/M/L)
 */
class ScopeDockView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var scopeType: ScopeType = ScopeType.OFF
        set(value) {
            field = value
            visibility = if (value == ScopeType.OFF) GONE else VISIBLE
            invalidate()
        }

    var vectorscopeZoom: Float = 1.0f // 1.0x, 2.0x, 5.0x
    var scopeOpacity: Float = 0.75f // 0.20 to 0.90
        set(value) {
            field = value.coerceIn(0.20f, 0.90f)
            invalidate()
        }

    var scopeSize: ScopeSize = ScopeSize.MEDIUM

    // Reference to compute pipeline
    var pipeline: ScopeComputePipeline? = null

    // Touch dragging & docking state
    private var dX = 0f
    private var dY = 0f
    private var startClickTime = 0L
    private var isDragging = false

    // Paints
    private val bgPaint = Paint()
    private val graticulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(100, 200, 200, 200)
        strokeWidth = 1f
        style = Paint.Style.STROKE
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(180, 255, 255, 255)
        textSize = 18f
        typeface = Typeface.MONOSPACE
    }
    private val waveformPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(190, 0, 230, 118) // Cinema green trace
        strokeWidth = 2f
    }
    private val paradeRedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 255, 82, 82)
        strokeWidth = 2f
    }
    private val paradeGreenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 105, 240, 174)
        strokeWidth = 2f
    }
    private val paradeBluePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 68, 138, 255)
        strokeWidth = 2f
    }
    private val vectorscopeTracePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(160, 0, 255, 200)
        strokeWidth = 2f
    }
    private val skinToneLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(220, 255, 171, 0) // Amber skin-tone I-line
        strokeWidth = 2f
        pathEffect = DashPathEffect(floatArrayOf(10f, 6f), 0f)
    }
    private val targetBoxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1.5f
        style = Paint.Style.STROKE
    }

    private val skinPath = Path()

    init {
        visibility = GONE
    }

    fun updateScopeData() {
        postInvalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                dX = x - event.rawX
                dY = y - event.rawY
                startClickTime = System.currentTimeMillis()
                isDragging = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val newX = event.rawX + dX
                val newY = event.rawY + dY
                val parentView = parent as? View
                if (parentView != null) {
                    val maxX = (parentView.width - width).toFloat()
                    val maxY = (parentView.height - height).toFloat()
                    x = newX.coerceIn(0f, maxX)
                    y = newY.coerceIn(0f, maxY)
                } else {
                    x = newX
                    y = newY
                }
                isDragging = true
                return true
            }
            MotionEvent.ACTION_UP -> {
                val clickDuration = System.currentTimeMillis() - startClickTime
                if (!isDragging || clickDuration < 150) {
                    // Tap on scope: cycle zoom (if vectorscope) or cycle opacity
                    if (scopeType == ScopeType.VECTORSCOPE) {
                        vectorscopeZoom = when (vectorscopeZoom) {
                            1.0f -> 2.0f
                            2.0f -> 5.0f
                            else -> 1.0f
                        }
                    } else {
                        scopeOpacity = when (scopeOpacity) {
                            0.75f -> 0.90f
                            0.90f -> 0.35f
                            0.35f -> 0.55f
                            else -> 0.75f
                        }
                    }
                    invalidate()
                    performClick()
                } else {
                    // Snap to nearest corner if close to edges
                    snapToNearestEdge()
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

    private fun snapToNearestEdge() {
        val parentView = parent as? View ?: return
        val parentW = parentView.width.toFloat()
        val parentH = parentView.height.toFloat()

        val snapMargin = 60f
        var targetX = x
        var targetY = y

        if (x < snapMargin) targetX = 16f
        if (x > parentW - width - snapMargin) targetX = parentW - width - 16f
        if (y < snapMargin) targetY = 16f
        if (y > parentH - height - snapMargin) targetY = parentH - height - 16f

        animate().x(targetX).y(targetY).setDuration(150).start()
    }

    fun dockToCorner(corner: Int) {
        val parentView = parent as? View ?: return
        val parentW = parentView.width.toFloat()
        val parentH = parentView.height.toFloat()
        val margin = 16f

        val targetX = when (corner) {
            0, 2 -> margin // Top-Left or Bottom-Left
            else -> parentW - width - margin // Top-Right or Bottom-Right
        }
        val targetY = when (corner) {
            0, 1 -> margin // Top-Left or Top-Right
            else -> parentH - height - margin // Bottom-Left or Bottom-Right
        }

        animate().x(targetX).y(targetY).setDuration(200).start()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (scopeType == ScopeType.OFF || pipeline == null) return

        val w = width.toFloat()
        val h = height.toFloat()

        // Background with configurable opacity (Task 3.4)
        bgPaint.color = Color.argb((scopeOpacity * 255).toInt(), 12, 12, 12)
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // Draw scope content
        when (scopeType) {
            ScopeType.WAVEFORM -> drawWaveform(canvas, w, h)
            ScopeType.RGB_PARADE -> drawParade(canvas, w, h)
            ScopeType.VECTORSCOPE -> drawVectorscope(canvas, w, h)
            ScopeType.HISTOGRAM -> drawHistogram(canvas, w, h)
            ScopeType.OFF -> {}
        }
    }

    // -------------------------------------------------------------------------
    // Luma Waveform (Task 3.2)
    // -------------------------------------------------------------------------

    private fun drawWaveform(canvas: Canvas, w: Float, h: Float) {
        val padLeft = 42f
        val padRight = 10f
        val padTop = 14f
        val padBottom = 16f

        val plotW = w - padLeft - padRight
        val plotH = h - padTop - padBottom

        // Graticule lines at 0, 20, 40, 60, 80, 100 IRE
        val ires = intArrayOf(0, 20, 40, 60, 80, 100)
        for (ire in ires) {
            val y = padTop + plotH * (1.0f - ire / 100.0f)
            canvas.drawLine(padLeft, y, padLeft + plotW, y, graticulePaint)
            canvas.drawText("$ire", 4f, y + 6f, textPaint)
        }

        val bins = pipeline!!.waveformBins
        val colScale = plotW / 256.0f

        for (x in 0 until 256) {
            val screenX = padLeft + x * colScale
            for (ire in 0 until 100) {
                val count = bins[x * 100 + ire]
                if (count > 0) {
                    val screenY = padTop + plotH * (1.0f - ire / 100.0f)
                    val alpha = (count * 35).coerceIn(40, 240)
                    waveformPaint.alpha = alpha
                    canvas.drawPoint(screenX, screenY, waveformPaint)
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // RGB Parade (Task 3.2)
    // -------------------------------------------------------------------------

    private fun drawParade(canvas: Canvas, w: Float, h: Float) {
        val padLeft = 36f
        val padRight = 8f
        val padTop = 14f
        val padBottom = 16f

        val totalPlotW = w - padLeft - padRight
        val plotH = h - padTop - padBottom
        val channelW = totalPlotW / 3.0f

        // Graticules
        val ires = intArrayOf(0, 50, 100)
        for (ire in ires) {
            val y = padTop + plotH * (1.0f - ire / 100.0f)
            canvas.drawLine(padLeft, y, padLeft + totalPlotW, y, graticulePaint)
            canvas.drawText("$ire", 4f, y + 6f, textPaint)
        }

        // Channel dividers
        canvas.drawLine(padLeft + channelW, padTop, padLeft + channelW, padTop + plotH, graticulePaint)
        canvas.drawLine(padLeft + 2 * channelW, padTop, padLeft + 2 * channelW, padTop + plotH, graticulePaint)

        val binsR = pipeline!!.paradeBinsR
        val binsG = pipeline!!.paradeBinsG
        val binsB = pipeline!!.paradeBinsB

        val colScale = channelW / ScopeComputePipeline.PARADE_WIDTH

        // Red channel
        for (x in 0 until ScopeComputePipeline.PARADE_WIDTH) {
            val screenX = padLeft + x * colScale
            for (ire in 0 until 100) {
                val count = binsR[x * 100 + ire]
                if (count > 0) {
                    paradeRedPaint.alpha = (count * 45).coerceIn(40, 240)
                    canvas.drawPoint(screenX, padTop + plotH * (1.0f - ire / 100.0f), paradeRedPaint)
                }
            }
        }

        // Green channel
        for (x in 0 until ScopeComputePipeline.PARADE_WIDTH) {
            val screenX = padLeft + channelW + x * colScale
            for (ire in 0 until 100) {
                val count = binsG[x * 100 + ire]
                if (count > 0) {
                    paradeGreenPaint.alpha = (count * 45).coerceIn(40, 240)
                    canvas.drawPoint(screenX, padTop + plotH * (1.0f - ire / 100.0f), paradeGreenPaint)
                }
            }
        }

        // Blue channel
        for (x in 0 until ScopeComputePipeline.PARADE_WIDTH) {
            val screenX = padLeft + 2 * channelW + x * colScale
            for (ire in 0 until 100) {
                val count = binsB[x * 100 + ire]
                if (count > 0) {
                    paradeBluePaint.alpha = (count * 45).coerceIn(40, 240)
                    canvas.drawPoint(screenX, padTop + plotH * (1.0f - ire / 100.0f), paradeBluePaint)
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Vectorscope & Skin Tone Line (Task 3.3)
    // -------------------------------------------------------------------------

    private fun drawVectorscope(canvas: Canvas, w: Float, h: Float) {
        val cx = w / 2.0f
        val cy = h / 2.0f
        val radius = minOf(w, h) * 0.42f

        // Graticule circle
        canvas.drawCircle(cx, cy, radius, graticulePaint)
        canvas.drawCircle(cx, cy, radius * 0.75f, graticulePaint) // 75% target circle
        canvas.drawLine(cx - radius, cy, cx + radius, cy, graticulePaint)
        canvas.drawLine(cx, cy - radius, cx, cy + radius, graticulePaint)

        // I-Line (Skin Tone indicator) at ~123 degrees
        val skinAngleRad = Math.toRadians(123.0).toFloat()
        val skinEndX = cx - cos(skinAngleRad) * radius * 0.95f
        val skinEndY = cy - sin(skinAngleRad) * radius * 0.95f
        skinPath.reset()
        skinPath.moveTo(cx, cy)
        skinPath.lineTo(skinEndX, skinEndY)
        canvas.drawPath(skinPath, skinToneLinePaint)
        canvas.drawText("SKIN", skinEndX - 18f, skinEndY - 8f, textPaint)

        // Standard 75% Color Targets: R, M, B, Cy, G, Yl
        val targets = arrayOf(
            Pair("R", Math.toRadians(103.5)),
            Pair("M", Math.toRadians(60.7)),
            Pair("B", Math.toRadians(347.1)),
            Pair("Cy", Math.toRadians(283.5)),
            Pair("G", Math.toRadians(240.7)),
            Pair("Yl", Math.toRadians(167.1))
        )
        for ((label, angle) in targets) {
            val tx = cx + (cos(angle) * radius * 0.75f).toFloat()
            val ty = cy - (sin(angle) * radius * 0.75f).toFloat()
            targetBoxPaint.color = Color.argb(180, 255, 255, 255)
            canvas.drawRect(tx - 6f, ty - 6f, tx + 6f, ty + 6f, targetBoxPaint)
            canvas.drawText(label, tx + 8f, ty + 6f, textPaint)
        }

        // Plot UV trace points
        val bins = pipeline!!.vectorscopeBins
        val scale = (radius * 2.0f) / ScopeComputePipeline.VECTORSCOPE_SIZE
        val startX = cx - radius
        val startY = cy - radius

        for (vy in 0 until ScopeComputePipeline.VECTORSCOPE_SIZE) {
            val py = startY + vy * scale
            for (vx in 0 until ScopeComputePipeline.VECTORSCOPE_SIZE) {
                val count = bins[vy * ScopeComputePipeline.VECTORSCOPE_SIZE + vx]
                if (count > 0) {
                    val px = startX + vx * scale
                    vectorscopeTracePaint.alpha = (count * 30).coerceIn(40, 255)
                    canvas.drawPoint(px, py, vectorscopeTracePaint)
                }
            }
        }

        // Display current zoom level badge
        canvas.drawText("${vectorscopeZoom.toInt()}x", cx - radius + 10f, cy - radius + 20f, textPaint)
    }

    // -------------------------------------------------------------------------
    // Histogram
    // -------------------------------------------------------------------------

    private fun drawHistogram(canvas: Canvas, w: Float, h: Float) {
        val pad = 12f
        val plotW = w - 2 * pad
        val plotH = h - 2 * pad

        val histR = pipeline!!.histR
        val histG = pipeline!!.histG
        val histB = pipeline!!.histB
        val maxVal = pipeline!!.maxHistCount.toFloat()

        val step = plotW / 256.0f

        for (i in 0 until 256) {
            val x = pad + i * step

            val rH = (histR[i] / maxVal) * plotH
            val gH = (histG[i] / maxVal) * plotH
            val bH = (histB[i] / maxVal) * plotH

            canvas.drawLine(x, pad + plotH, x, pad + plotH - rH, paradeRedPaint)
            canvas.drawLine(x, pad + plotH, x, pad + plotH - gH, paradeGreenPaint)
            canvas.drawLine(x, pad + plotH, x, pad + plotH - bH, paradeBluePaint)
        }
    }
}
