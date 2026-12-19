package com.aeroscan.android.gl

import android.app.ActivityManager
import android.content.Context
import android.opengl.GLSurfaceView
import android.util.AttributeSet

/**
 * Lifecycle-aware OpenGL ES surface view requesting GLES 3.0 with automatic GLES 2.0 fallback.
 */
class ScanSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : GLSurfaceView(context, attrs) {

    val requestedGlVersion: Int

    init {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val supportsEs3 = activityManager.deviceConfigurationInfo.reqGlEsVersion >= 0x30000
        requestedGlVersion = if (supportsEs3) 3 else 2

        preserveEGLContextOnPause = true
        setEGLContextClientVersion(requestedGlVersion)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
    }

    fun attachRenderer(renderer: ScanPreviewRenderer) {
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }
}
