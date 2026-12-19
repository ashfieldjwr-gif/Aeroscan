package com.aeroscan.android.gl

import android.opengl.GLES20
import com.aeroscan.android.scan.MeshData
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer

enum class MeshDisplayMode {
    SOLID,
    WIREFRAME,
    POINTS
}

/**
 * Renders real MeshData in OpenGL ES with Solid (normal-lit), Wireframe (edge lines),
 * or Points mode. Safely manages direct native buffers and handles empty meshes cleanly.
 */
class MeshRenderer {

    private var solidProgram = 0
    private var attrPos = 0
    private var attrNorm = 0
    private var unifMvp = 0
    private var unifBaseColor = 0
    private var unifUseLighting = 0
    private var unifPointSize = 0

    @Volatile
    private var pendingMesh: MeshData? = null
    @Volatile
    private var meshDirty = false

    private var posBuffer: FloatBuffer? = null
    private var normBuffer: FloatBuffer? = null
    private var triIndexBuffer: IntBuffer? = null
    private var wireIndexBuffer: IntBuffer? = null
    private var vertexCount = 0
    private var triIndexCount = 0
    private var wireIndexCount = 0

    private var supportsUintIndices = true

    fun createOnGlThread() {
        val version = GLES20.glGetString(GLES20.GL_VERSION) ?: ""
        val extensions = GLES20.glGetString(GLES20.GL_EXTENSIONS) ?: ""
        supportsUintIndices = version.contains("OpenGL ES 3.") ||
            extensions.contains("GL_OES_element_index_uint")

        val vs = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        solidProgram = GLES20.glCreateProgram().also {
            GLES20.glAttachShader(it, vs)
            GLES20.glAttachShader(it, fs)
            GLES20.glLinkProgram(it)
        }
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)

        attrPos = GLES20.glGetAttribLocation(solidProgram, "aPosition")
        attrNorm = GLES20.glGetAttribLocation(solidProgram, "aNormal")
        unifMvp = GLES20.glGetUniformLocation(solidProgram, "uMvpMatrix")
        unifBaseColor = GLES20.glGetUniformLocation(solidProgram, "uBaseColor")
        unifUseLighting = GLES20.glGetUniformLocation(solidProgram, "uUseLighting")
        unifPointSize = GLES20.glGetUniformLocation(solidProgram, "uPointSize")
    }

    fun submitMesh(mesh: MeshData?) {
        pendingMesh = mesh
        meshDirty = true
    }

    private fun uploadIfDirty() {
        if (!meshDirty) return
        meshDirty = false
        val mesh = pendingMesh
        if (mesh == null || mesh.isEmpty) {
            posBuffer = null
            normBuffer = null
            triIndexBuffer = null
            wireIndexBuffer = null
            vertexCount = 0
            triIndexCount = 0
            wireIndexCount = 0
            return
        }

        vertexCount = mesh.vertexCount
        posBuffer = toDirectFloatBuffer(mesh.positions)
        normBuffer = toDirectFloatBuffer(mesh.normals)

        if (mesh.indices.isNotEmpty() && supportsUintIndices) {
            triIndexCount = mesh.indices.size
            triIndexBuffer = toDirectIntBuffer(mesh.indices)

            // Cap wireframe edges at ~120k lines to keep live preview responsive on Detailed scans.
            val maxTrisForWire = minOf(mesh.indices.size / 3, 40_000)
            val wire = IntArray(maxTrisForWire * 6)
            var out = 0
            for (t in 0 until maxTrisForWire) {
                val a = mesh.indices[t * 3]
                val b = mesh.indices[t * 3 + 1]
                val c = mesh.indices[t * 3 + 2]
                wire[out++] = a; wire[out++] = b
                wire[out++] = b; wire[out++] = c
                wire[out++] = c; wire[out++] = a
            }
            wireIndexCount = out
            wireIndexBuffer = toDirectIntBuffer(wire)
        } else {
            triIndexCount = 0
            triIndexBuffer = null
            wireIndexCount = 0
            wireIndexBuffer = null
        }
    }

    fun draw(
        mvpMatrix: FloatArray,
        displayMode: MeshDisplayMode,
        alpha: Float = 1.0f,
        overlayWireframe: Boolean = false
    ) {
        uploadIfDirty()
        val pBuf = posBuffer ?: return
        val nBuf = normBuffer ?: return
        if (solidProgram == 0 || vertexCount == 0) return

        GLES20.glUseProgram(solidProgram)
        GLES20.glUniformMatrix4fv(unifMvp, 1, false, mvpMatrix, 0)

        pBuf.position(0)
        nBuf.position(0)
        GLES20.glVertexAttribPointer(attrPos, 3, GLES20.GL_FLOAT, false, 0, pBuf)
        GLES20.glEnableVertexAttribArray(attrPos)
        GLES20.glVertexAttribPointer(attrNorm, 3, GLES20.GL_FLOAT, false, 0, nBuf)
        GLES20.glEnableVertexAttribArray(attrNorm)

        if (alpha < 0.99f) {
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        } else {
            GLES20.glDisable(GLES20.GL_BLEND)
        }

        val triBuf = triIndexBuffer
        val wireBuf = wireIndexBuffer

        when {
            displayMode == MeshDisplayMode.POINTS || triBuf == null || triIndexCount == 0 -> {
                GLES20.glUniform1i(unifUseLighting, 0)
                GLES20.glUniform1f(unifPointSize, 5.5f)
                GLES20.glUniform4f(unifBaseColor, 0.36f, 0.72f, 1.0f, alpha)
                GLES20.glDrawArrays(GLES20.GL_POINTS, 0, vertexCount)
            }

            displayMode == MeshDisplayMode.WIREFRAME -> {
                if (wireBuf != null && wireIndexCount > 0) {
                    wireBuf.position(0)
                    GLES20.glLineWidth(1.5f)
                    GLES20.glUniform1i(unifUseLighting, 0)
                    GLES20.glUniform4f(unifBaseColor, 0.38f, 0.74f, 1.0f, alpha)
                    GLES20.glDrawElements(GLES20.GL_LINES, wireIndexCount, GLES20.GL_UNSIGNED_INT, wireBuf)
                }
            }

            else -> {
                // Solid normal-lit faces
                triBuf.position(0)
                GLES20.glUniform1i(unifUseLighting, 1)
                GLES20.glUniform4f(unifBaseColor, 0.35f, 0.63f, 0.90f, alpha)
                GLES20.glDrawElements(GLES20.GL_TRIANGLES, triIndexCount, GLES20.GL_UNSIGNED_INT, triBuf)

                if (overlayWireframe && wireBuf != null && wireIndexCount > 0) {
                    wireBuf.position(0)
                    GLES20.glEnable(GLES20.GL_BLEND)
                    GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
                    GLES20.glLineWidth(1.0f)
                    GLES20.glUniform1i(unifUseLighting, 0)
                    GLES20.glUniform4f(unifBaseColor, 0.76f, 0.90f, 1.0f, 0.25f)
                    GLES20.glDrawElements(GLES20.GL_LINES, wireIndexCount, GLES20.GL_UNSIGNED_INT, wireBuf)
                }
            }
        }

        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glDisableVertexAttribArray(attrPos)
        GLES20.glDisableVertexAttribArray(attrNorm)
    }

    private fun toDirectFloatBuffer(data: FloatArray): FloatBuffer {
        return ByteBuffer.allocateDirect(data.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(data)
                position(0)
            }
    }

    private fun toDirectIntBuffer(data: IntArray): IntBuffer {
        return ByteBuffer.allocateDirect(data.size * 4)
            .order(ByteOrder.nativeOrder())
            .asIntBuffer()
            .apply {
                put(data)
                position(0)
            }
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        return shader
    }

    companion object {
        private const val VERTEX_SHADER = """
            uniform mat4 uMvpMatrix;
            uniform float uPointSize;
            attribute vec3 aPosition;
            attribute vec3 aNormal;
            varying vec3 vNormal;
            void main() {
                gl_Position = uMvpMatrix * vec4(aPosition, 1.0);
                gl_PointSize = uPointSize;
                vNormal = aNormal;
            }
        """

        private const val FRAGMENT_SHADER = """
            precision mediump float;
            uniform vec4 uBaseColor;
            uniform int uUseLighting;
            varying vec3 vNormal;
            void main() {
                if (uUseLighting == 0) {
                    gl_FragColor = uBaseColor;
                    return;
                }
                vec3 n = normalize(vNormal);
                vec3 keyDir = normalize(vec3(0.45, 0.80, 0.40));
                vec3 fillDir = normalize(vec3(-0.6, -0.2, -0.5));
                // Two-sided shading so both front/back surfaces read cleanly.
                float key = abs(dot(n, keyDir));
                float fill = abs(dot(n, fillDir)) * 0.35;
                float ambient = 0.28;
                vec3 lit = uBaseColor.rgb * clamp(ambient + key * 0.72 + fill, 0.0, 1.2);
                gl_FragColor = vec4(lit, uBaseColor.a);
            }
        """
    }
}
