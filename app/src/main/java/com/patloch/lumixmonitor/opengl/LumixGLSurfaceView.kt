package com.patloch.lumixmonitor.opengl

import android.content.Context
import android.opengl.GLSurfaceView
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector

/**
 * Custom GLSurfaceView managing OpenGL ES 3.0 lifecycle and cinema touch gestures:
 * - 2-finger Pinch-to-Zoom (up to 4.0x) & Pan
 * - Double tap to reset zoom/pan
 * - Single tap to toggle HUD
 * - Long press to lock/unlock touch controls
 * - Split-screen wipe drag when active
 */
class LumixGLSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : GLSurfaceView(context, attrs) {

    val renderer = LumixRenderer()

    var onSingleTapListener: (() -> Unit)? = null
    var onLongPressListener: (() -> Unit)? = null
    var onTouchAfListener: ((rawX: Float, rawY: Float, normX: Float, normY: Float) -> Unit)? = null
    var touchAfEnabled: Boolean = false
    var isTouchLocked: Boolean = false

    private val scaleDetector: ScaleGestureDetector
    private val gestureDetector: GestureDetector

    init {
        // Request OpenGL ES 3.0 context
        setEGLContextClientVersion(3)
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
        preserveEGLContextOnPause = true

        val scaleListener = object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (isTouchLocked) return false
                val newScale = (renderer.zoomScale * detector.scaleFactor).coerceIn(1.0f, 4.0f)
                renderer.zoomScale = newScale
                clampPan()
                requestRender()
                return true
            }
        }
        scaleDetector = ScaleGestureDetector(context, scaleListener)

        val gestureListener = object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (isTouchLocked) return false
                if (touchAfEnabled) {
                    val normX = (e.x / width.toFloat()).coerceIn(0.0f, 1.0f)
                    val normY = (e.y / height.toFloat()).coerceIn(0.0f, 1.0f)
                    onTouchAfListener?.invoke(e.x, e.y, normX, normY)
                } else {
                    onSingleTapListener?.invoke()
                }
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (isTouchLocked) return false
                renderer.zoomScale = 1.0f
                renderer.panX = 0.0f
                renderer.panY = 0.0f
                requestRender()
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                onLongPressListener?.invoke()
            }

            override fun onScroll(
                e1: MotionEvent?,
                e2: MotionEvent,
                distanceX: Float,
                distanceY: Float
            ): Boolean {
                if (isTouchLocked) return false

                // If split-screen wipe is active with single finger, adjust wipe divider
                if (renderer.splitWipeEnabled && e2.pointerCount == 1 && renderer.zoomScale <= 1.05f) {
                    val newWipe = (e2.x / width.toFloat()).coerceIn(0.05f, 0.95f)
                    renderer.splitWipePosition = newWipe
                    requestRender()
                    return true
                }

                // If zoomed in, pan around the frame
                if (renderer.zoomScale > 1.0f) {
                    val panDeltaX = -(distanceX / width.toFloat()) * 2.0f
                    val panDeltaY = (distanceY / height.toFloat()) * 2.0f
                    renderer.panX += panDeltaX
                    renderer.panY += panDeltaY
                    clampPan()
                    requestRender()
                    return true
                }
                return false
            }
        }
        gestureDetector = GestureDetector(context, gestureListener)
    }

    private fun clampPan() {
        val maxPanX = (renderer.zoomScale - 1.0f)
        val maxPanY = (renderer.zoomScale - 1.0f)
        renderer.panX = renderer.panX.coerceIn(-maxPanX, maxPanX)
        renderer.panY = renderer.panY.coerceIn(-maxPanY, maxPanY)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        var handled = scaleDetector.onTouchEvent(event)
        handled = gestureDetector.onTouchEvent(event) || handled
        return handled || super.onTouchEvent(event)
    }
}
