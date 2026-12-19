package com.aeroscan.android.gl

import android.app.ActivityManager
import android.content.Context
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import com.aeroscan.android.scan.MeshData
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin

/**
 * Reusable interactive 3D OpenGL ES mesh preview widget used by ScanReviewFragment
 * to orbit/zoom/inspect real saved .glb meshes in Solid, Wireframe, or Points mode.
 */
class MeshPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : GLSurfaceView(context, attrs) {

    private val renderer = PreviewRenderer()
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                renderer.zoomBy(detector.scaleFactor)
                return true
            }
        }
    )

    init {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val esVersion = if (am.deviceConfigurationInfo.reqGlEsVersion >= 0x30000) 3 else 2
        preserveEGLContextOnPause = true
        setEGLContextClientVersion(esVersion)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    fun setMesh(mesh: MeshData?) {
        renderer.setMesh(mesh)
    }

    fun setDisplayMode(mode: MeshDisplayMode) {
        renderer.displayMode = mode
    }

    fun resetCamera() {
        renderer.resetOrbit()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                lastY = event.y
                dragging = true
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragging && !scaleDetector.isInProgress && event.pointerCount == 1) {
                    val dx = event.x - lastX
                    val dy = event.y - lastY
                    renderer.orbitBy(dx * -0.009f, dy * 0.009f)
                    lastX = event.x
                    lastY = event.y
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private class PreviewRenderer : Renderer {
        private val meshRenderer = MeshRenderer()
        private var gridProgram = 0
        private var posHandle = 0
        private var colorHandle = 0
        private var mvpHandle = 0
        private lateinit var gridBuffer: FloatBuffer
        private var gridVertCount = 0

        private val proj = FloatArray(16)
        private val view = FloatArray(16)
        private val mvp = FloatArray(16)

        private var vw = 1
        private var vh = 1

        @Volatile
        var displayMode: MeshDisplayMode = MeshDisplayMode.SOLID
        @Volatile
        private var yaw = 0.65f
        @Volatile
        private var pitch = 0.35f
        @Volatile
        private var dist = 2.6f
        @Volatile
        private var targetX = 0f
        @Volatile
        private var targetY = 0f
        @Volatile
        private var targetZ = 0f
        @Volatile
        private var baseRadius = 1f

        fun setMesh(mesh: MeshData?) {
            meshRenderer.submitMesh(mesh)
            if (mesh != null && !mesh.isEmpty) {
                targetX = mesh.centerX
                targetY = mesh.centerY
                targetZ = mesh.centerZ
                baseRadius = mesh.radius.coerceAtLeast(0.25f)
                dist = baseRadius * 2.7f
            } else {
                targetX = 0f; targetY = 0f; targetZ = 0f
                baseRadius = 1f
                dist = 2.6f
            }
        }

        fun orbitBy(dyaw: Float, dpitch: Float) {
            yaw += dyaw
            pitch = (pitch + dpitch).coerceIn(-1.45f, 1.48f)
        }

        fun zoomBy(scale: Float) {
            if (scale > 0f) {
                dist = (dist / scale).coerceIn(baseRadius * 0.4f, baseRadius * 12f)
            }
        }

        fun resetOrbit() {
            yaw = 0.65f
            pitch = 0.35f
            dist = baseRadius * 2.7f
        }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            GLES20.glClearColor(0.043f, 0.051f, 0.063f, 1f)
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            meshRenderer.createOnGlThread()

            val vs = compile(GLES20.GL_VERTEX_SHADER, "uniform mat4 uMvp; attribute vec3 aPos; void main(){ gl_Position = uMvp * vec4(aPos, 1.0); }")
            val fs = compile(GLES20.GL_FRAGMENT_SHADER, "precision mediump float; uniform vec4 uColor; void main(){ gl_FragColor = uColor; }")
            gridProgram = GLES20.glCreateProgram().also {
                GLES20.glAttachShader(it, vs)
                GLES20.glAttachShader(it, fs)
                GLES20.glLinkProgram(it)
            }
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)
            posHandle = GLES20.glGetAttribLocation(gridProgram, "aPos")
            colorHandle = GLES20.glGetUniformLocation(gridProgram, "uColor")
            mvpHandle = GLES20.glGetUniformLocation(gridProgram, "uMvp")

            val coords = ArrayList<Float>()
            var v = -2f
            while (v <= 2.001f) {
                coords.add(v); coords.add(0f); coords.add(-2f)
                coords.add(v); coords.add(0f); coords.add(2f)
                coords.add(-2f); coords.add(0f); coords.add(v)
                coords.add(2f); coords.add(0f); coords.add(v)
                v += 0.5f
            }
            gridVertCount = coords.size / 3
            gridBuffer = ByteBuffer.allocateDirect(coords.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(coords.toFloatArray())
                position(0)
            }
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            vw = width.coerceAtLeast(1)
            vh = height.coerceAtLeast(1)
            GLES20.glViewport(0, 0, vw, vh)
        }

        override fun onDrawFrame(gl: GL10?) {
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            val aspect = vw.toFloat() / vh.toFloat()
            Matrix.perspectiveM(proj, 0, 45f, aspect, 0.02f, 60f)

            val cp = cos(pitch.toDouble()).toFloat()
            val sp = sin(pitch.toDouble()).toFloat()
            val ex = targetX + dist * cp * sin(yaw.toDouble()).toFloat()
            val ey = targetY + dist * sp
            val ez = targetZ + dist * cp * cos(yaw.toDouble()).toFloat()

            Matrix.setLookAtM(view, 0, ex, ey, ez, targetX, targetY, targetZ, 0f, 1f, 0f)
            Matrix.multiplyMM(mvp, 0, proj, 0, view, 0)

            // Draw reference grid under mesh center Y
            if (gridProgram != 0) {
                GLES20.glUseProgram(gridProgram)
                GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvp, 0)
                GLES20.glUniform4f(colorHandle, 0.16f, 0.20f, 0.26f, 1f)
                gridBuffer.position(0)
                GLES20.glVertexAttribPointer(posHandle, 3, GLES20.GL_FLOAT, false, 0, gridBuffer)
                GLES20.glEnableVertexAttribArray(posHandle)
                GLES20.glDrawArrays(GLES20.GL_LINES, 0, gridVertCount)
                GLES20.glDisableVertexAttribArray(posHandle)
            }

            meshRenderer.draw(mvp, displayMode, alpha = 1.0f, overlayWireframe = (displayMode == MeshDisplayMode.SOLID))
        }

        private fun compile(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)
            return s
        }
    }
}
