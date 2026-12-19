package com.aeroscan.android.gl

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Minimal OpenGL ES renderer ready for Phase 2 ARCore camera + point-cloud overlay.
 * Currently renders a metric ground grid and right-handed Y-up coordinate axes
 * matching AeroScan's locked convention (+X right, +Y up, -Z forward, metres).
 */
class ScanPreviewRenderer(
    private val onGlReady: (String) -> Unit
) : GLSurfaceView.Renderer {

    private var programHandle = 0
    private var positionHandle = 0
    private var colorHandle = 0
    private var mvpHandle = 0

    private lateinit var gridBuffer: FloatBuffer
    private var gridVertexCount = 0

    private lateinit var axesBuffer: FloatBuffer
    private var axesVertexCount = 0

    private val projectionMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    @Volatile
    var glVersionString: String = "Initializing..."
        private set

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        // Dark neutral viewport matching AeroScan desktop theme (#0b0d10)
        GLES20.glClearColor(0.043f, 0.051f, 0.063f, 1.0f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)

        val version = GLES20.glGetString(GLES20.GL_VERSION) ?: "OpenGL ES"
        glVersionString = version
        onGlReady(version)

        val vertexShader = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fragmentShader = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)

        programHandle = GLES20.glCreateProgram().also { program ->
            GLES20.glAttachShader(program, vertexShader)
            GLES20.glAttachShader(program, fragmentShader)
            GLES20.glLinkProgram(program)
        }

        positionHandle = GLES20.glGetAttribLocation(programHandle, "aPosition")
        colorHandle = GLES20.glGetUniformLocation(programHandle, "uColor")
        mvpHandle = GLES20.glGetUniformLocation(programHandle, "uMvpMatrix")

        buildGridGeometry()
        buildAxesGeometry()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        val safeHeight = if (height <= 0) 1 else height
        GLES20.glViewport(0, 0, width, safeHeight)
        val aspect = width.toFloat() / safeHeight.toFloat()
        Matrix.perspectiveM(projectionMatrix, 0, 45f, aspect, 0.05f, 50f)
        // Right-handed Y-up camera looking toward origin
        Matrix.setLookAtM(
            viewMatrix, 0,
            2.2f, 1.6f, 2.6f,
            0.0f, 0.0f, 0.0f,
            0.0f, 1.0f, 0.0f
        )
        Matrix.multiplyMM(mvpMatrix, 0, projectionMatrix, 0, viewMatrix, 0)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        if (programHandle == 0) return

        GLES20.glUseProgram(programHandle)
        GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvpMatrix, 0)
        GLES20.glEnableVertexAttribArray(positionHandle)

        // Draw metric grid (0.5m cells, 4m span)
        GLES20.glLineWidth(1.5f)
        GLES20.glUniform4f(colorHandle, 0.17f, 0.21f, 0.27f, 1.0f)
        GLES20.glVertexAttribPointer(positionHandle, 3, GLES20.GL_FLOAT, false, 0, gridBuffer)
        GLES20.glDrawArrays(GLES20.GL_LINES, 0, gridVertexCount)

        // Draw X (red), Y (green), Z (blue) origin axes (0.8m each)
        GLES20.glLineWidth(3.5f)
        GLES20.glVertexAttribPointer(positionHandle, 3, GLES20.GL_FLOAT, false, 0, axesBuffer)
        // +X
        GLES20.glUniform4f(colorHandle, 0.97f, 0.44f, 0.44f, 1.0f)
        GLES20.glDrawArrays(GLES20.GL_LINES, 0, 2)
        // +Y (up)
        GLES20.glUniform4f(colorHandle, 0.29f, 0.87f, 0.50f, 1.0f)
        GLES20.glDrawArrays(GLES20.GL_LINES, 2, 2)
        // +Z
        GLES20.glUniform4f(colorHandle, 0.38f, 0.65f, 0.98f, 1.0f)
        GLES20.glDrawArrays(GLES20.GL_LINES, 4, 2)

        GLES20.glDisableVertexAttribArray(positionHandle)
    }

    private fun buildGridGeometry() {
        val halfSpan = 2.0f
        val step = 0.5f
        val coords = ArrayList<Float>()
        var v = -halfSpan
        while (v <= halfSpan + 0.001f) {
            // Line parallel to Z
            coords.add(v); coords.add(0f); coords.add(-halfSpan)
            coords.add(v); coords.add(0f); coords.add(halfSpan)
            // Line parallel to X
            coords.add(-halfSpan); coords.add(0f); coords.add(v)
            coords.add(halfSpan); coords.add(0f); coords.add(v)
            v += step
        }
        gridVertexCount = coords.size / 3
        gridBuffer = allocateFloatBuffer(coords.toFloatArray())
    }

    private fun buildAxesGeometry() {
        val len = 0.8f
        val verts = floatArrayOf(
            0f, 0.002f, 0f, len, 0.002f, 0f, // +X
            0f, 0.002f, 0f, 0f, len, 0f,     // +Y
            0f, 0.002f, 0f, 0f, 0.002f, len  // +Z
        )
        axesVertexCount = verts.size / 3
        axesBuffer = allocateFloatBuffer(verts)
    }

    private fun allocateFloatBuffer(data: FloatArray): FloatBuffer {
        return ByteBuffer.allocateDirect(data.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(data)
                position(0)
            }
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        return shader
    }

    companion object {
        private const val VERTEX_SHADER = """
            uniform mat4 uMvpMatrix;
            attribute vec4 aPosition;
            void main() {
                gl_Position = uMvpMatrix * aPosition;
            }
        """

        private const val FRAGMENT_SHADER = """
            precision mediump float;
            uniform vec4 uColor;
            void main() {
                gl_FragColor = uColor;
            }
        """
    }
}
