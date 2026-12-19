package com.aeroscan.android.gl

import android.app.ActivityManager
import android.content.Context
import android.opengl.GLSurfaceView
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector

/**
 * Lifecycle-aware OpenGL ES surface view requesting GLES 3.0 with automatic GLES 2.0 fallback,
 * plus touch-orbit and pinch-zoom gesture forwarding for the 3D metric grid.
 */
class ScanSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : GLSurfaceView(context, attrs) {

    val requestedGlVersion: Int
    private var rendererRef: ScanPreviewRenderer? = null

    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var isDragging = false

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                rendererRef?.zoomBy(detector.scaleFactor)
                return true
            }
        }
    )

    init {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val supportsEs3 = activityManager.deviceConfigurationInfo.reqGlEsVersion >= 0x30000
        requestedGlVersion = if (supportsEs3) 3 else 2

        preserveEGLContextOnPause = true
        setEGLContextClientVersion(requestedGlVersion)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
    }

    fun attachRenderer(renderer: ScanPreviewRenderer) {
        rendererRef = renderer
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchX = event.x
                lastTouchY = event.y
                isDragging = true
            }
            MotionEvent.ACTION_MOVE -> {
                if (isDragging && !scaleDetector.isInProgress && event.pointerCount == 1) {
                    val dx = event.x - lastTouchX
                    val dy = event.y - lastTouchY
                    rendererRef?.orbitBy(dx * -0.008f, dy * 0.008f)
                    lastTouchX = event.x
                    lastTouchY = event.y
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isDragging = false
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
