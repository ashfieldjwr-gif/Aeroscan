package com.aeroscan.android.gl

import android.media.Image
import android.opengl.GLES11Ext
import android.opengl.GLES20
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

data class DepthStats(
    val width: Int,
    val height: Int,
    val validPercent: Int,
    val hasConfidence: Boolean
)

/**
 * Renders the live ARCore rear camera feed (GL_TEXTURE_EXTERNAL_OES) and
 * optionally blends a Turbo-colormapped 16-bit Depth or Raw Depth preview.
 * Uses GL_RGBA8 packing for maximum compatibility across GLES 2.0 / 3.x GPUs.
 */
class BackgroundRenderer {

    var cameraTextureId: Int = -1
        private set
    private var depthTextureId: Int = -1

    private var program = 0
    private var attrPosition = 0
    private var attrTexCoord = 0
    private var unifCameraTex = 0
    private var unifDepthTex = 0
    private var unifDepthAlpha = 0
    private var unifShowDepth = 0

    private val quadCoords: FloatBuffer = allocateFloatBuffer(
        floatArrayOf(
            -1.0f, -1.0f,
            +1.0f, -1.0f,
            -1.0f, +1.0f,
            +1.0f, +1.0f
        )
    )
    private val quadTexCoords: FloatBuffer = allocateFloatBuffer(FloatArray(8))

    private var depthPixelBuffer: ByteBuffer? = null
    private var depthTexWidth = 0
    private var depthTexHeight = 0
    private var hasValidDepthTexture = false

    fun createOnGlThread() {
        val textures = IntArray(2)
        GLES20.glGenTextures(2, textures, 0)
        cameraTextureId = textures[0]
        depthTextureId = textures[1]

        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)

        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthTextureId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)

        val vs = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        program = GLES20.glCreateProgram().also {
            GLES20.glAttachShader(it, vs)
            GLES20.glAttachShader(it, fs)
            GLES20.glLinkProgram(it)
        }
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)

        attrPosition = GLES20.glGetAttribLocation(program, "aPosition")
        attrTexCoord = GLES20.glGetAttribLocation(program, "aTexCoord")
        unifCameraTex = GLES20.glGetUniformLocation(program, "uCameraTex")
        unifDepthTex = GLES20.glGetUniformLocation(program, "uDepthTex")
        unifDepthAlpha = GLES20.glGetUniformLocation(program, "uDepthAlpha")
        unifShowDepth = GLES20.glGetUniformLocation(program, "uShowDepth")
    }

    /**
     * Packs an ARCore DEPTH16 image (little-endian unsigned 16-bit millimetres)
     * and optional Raw Depth confidence image (8-bit unsigned 0..255) into an RGBA8 texture.
     * Channel layout: R = depthLowByte, G = depthHighByte, B = confidence, A = validMask (0 or 255).
     */
    fun uploadDepthImage(
        depthImage: Image,
        confidenceImage: Image?,
        minConfidence: Int = 120
    ): DepthStats {
        val width = depthImage.width
        val height = depthImage.height
        val requiredBytes = width * height * 4

        val buf = depthPixelBuffer?.takeIf { it.capacity() >= requiredBytes }
            ?: ByteBuffer.allocateDirect(requiredBytes).order(ByteOrder.nativeOrder()).also {
                depthPixelBuffer = it
            }
        buf.clear()

        val depthPlane = depthImage.planes[0]
        val depthBuf = depthPlane.buffer
        val depthRowStride = depthPlane.rowStride
        val depthPixelStride = depthPlane.pixelStride

        val confPlane = confidenceImage?.planes?.get(0)
        val confBuf = confPlane?.buffer
        val confRowStride = confPlane?.rowStride ?: 0
        val confPixelStride = confPlane?.pixelStride ?: 0
        val hasConf = confBuf != null &&
            confidenceImage.width == width &&
            confidenceImage.height == height

        var validCount = 0
        for (y in 0 until height) {
            val dRow = y * depthRowStride
            val cRow = y * confRowStride
            for (x in 0 until width) {
                val dIdx = dRow + x * depthPixelStride
                val lo = depthBuf.get(dIdx).toInt() and 0xFF
                val hi = depthBuf.get(dIdx + 1).toInt() and 0xFF
                val mm = (hi shl 8) or lo

                val conf = if (hasConf) {
                    confBuf!!.get(cRow + x * confPixelStride).toInt() and 0xFF
                } else {
                    255
                }

                val isValid = mm > 0 && (!hasConf || conf >= minConfidence)
                if (isValid) validCount++

                buf.put(lo.toByte())
                buf.put(hi.toByte())
                buf.put(conf.toByte())
                buf.put(if (isValid) 0xFF.toByte() else 0x00.toByte())
            }
        }
        buf.flip()

        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthTextureId)
        if (width != depthTexWidth || height != depthTexHeight) {
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D,
                0,
                GLES20.GL_RGBA,
                width,
                height,
                0,
                GLES20.GL_RGBA,
                GLES20.GL_UNSIGNED_BYTE,
                buf
            )
            depthTexWidth = width
            depthTexHeight = height
        } else {
            GLES20.glTexSubImage2D(
                GLES20.GL_TEXTURE_2D,
                0,
                0,
                0,
                width,
                height,
                GLES20.GL_RGBA,
                GLES20.GL_UNSIGNED_BYTE,
                buf
            )
        }
        hasValidDepthTexture = true

        val total = (width * height).coerceAtLeast(1)
        val pct = ((validCount.toLong() * 100L) / total.toLong()).toInt()
        return DepthStats(width = width, height = height, validPercent = pct, hasConfidence = hasConf)
    }

    fun clearDepthTexture() {
        hasValidDepthTexture = false
    }

    fun draw(frame: Frame, showDepthOverlay: Boolean, depthAlpha: Float = 0.72f) {
        if (program == 0 || cameraTextureId < 0) return

        // Always update texture coordinates on display geometry change (and safely on first frame).
        quadCoords.position(0)
        quadTexCoords.position(0)
        if (frame.hasDisplayGeometryChanged() || (quadTexCoords.get(0) == 0f && quadTexCoords.get(2) == 0f)) {
            frame.transformCoordinates2d(
                Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,
                quadCoords,
                Coordinates2d.TEXTURE_NORMALIZED,
                quadTexCoords
            )
        }
        quadCoords.position(0)
        quadTexCoords.position(0)

        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(false)

        GLES20.glUseProgram(program)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId)
        GLES20.glUniform1i(unifCameraTex, 0)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthTextureId)
        GLES20.glUniform1i(unifDepthTex, 1)

        GLES20.glUniform1i(unifShowDepth, if (showDepthOverlay && hasValidDepthTexture) 1 else 0)
        GLES20.glUniform1f(unifDepthAlpha, depthAlpha)

        GLES20.glVertexAttribPointer(attrPosition, 2, GLES20.GL_FLOAT, false, 0, quadCoords)
        GLES20.glVertexAttribPointer(attrTexCoord, 2, GLES20.GL_FLOAT, false, 0, quadTexCoords)
        GLES20.glEnableVertexAttribArray(attrPosition)
        GLES20.glEnableVertexAttribArray(attrTexCoord)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        GLES20.glDisableVertexAttribArray(attrPosition)
        GLES20.glDisableVertexAttribArray(attrTexCoord)

        GLES20.glDepthMask(true)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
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

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        return shader
    }

    companion object {
        private const val VERTEX_SHADER = """
            attribute vec2 aPosition;
            attribute vec2 aTexCoord;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = vec4(aPosition, 0.0, 1.0);
                vTexCoord = aTexCoord;
            }
        """

        // Samples camera feed and blends a Turbo-like depth colormap (0.2m = warm red, 5.0m = blue).
        private const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            uniform samplerExternalOES uCameraTex;
            uniform sampler2D uDepthTex;
            uniform float uDepthAlpha;
            uniform int uShowDepth;
            varying vec2 vTexCoord;

            vec3 turboColor(float x) {
                float t = clamp(x, 0.0, 1.0);
                // Invert so near is warm red/yellow and far is cool blue.
                t = 1.0 - t;
                vec4 kRedVec4 = vec4(0.13572138, 4.61539260, -42.66032258, 132.13108234);
                vec4 kGreenVec4 = vec4(0.09140261, 2.19418839, 4.84296658, -14.18503333);
                vec4 kBlueVec4 = vec4(0.10667330, 12.64194608, -60.58204836, 110.36276771);
                vec2 kRedVec2 = vec2(-152.94239396, 59.28637943);
                vec2 kGreenVec2 = vec2(4.27729857, 2.82956604);
                vec2 kBlueVec2 = vec2(-89.90310912, 27.34824973);

                vec4 v4 = vec4(1.0, t, t * t, t * t * t);
                vec2 v2 = v4.zw * v4.z;
                return clamp(vec3(
                    dot(v4, kRedVec4) + dot(v2, kRedVec2),
                    dot(v4, kGreenVec4) + dot(v2, kGreenVec2),
                    dot(v4, kBlueVec4) + dot(v2, kBlueVec2)
                ), 0.0, 1.0);
            }

            void main() {
                vec3 camColor = texture2D(uCameraTex, vTexCoord).rgb;
                if (uShowDepth == 0) {
                    gl_FragColor = vec4(camColor, 1.0);
                    return;
                }

                vec4 d = texture2D(uDepthTex, vTexCoord);
                if (d.a < 0.5) {
                    // Keep raw camera visible where depth is invalid or low-confidence.
                    gl_FragColor = vec4(camColor * 0.65, 1.0);
                    return;
                }

                float mm = (d.r * 255.0) + (d.g * 255.0 * 256.0);
                float meters = mm / 1000.0;
                float normalized = clamp((meters - 0.25) / 4.75, 0.0, 1.0);
                vec3 depthColor = turboColor(normalized);
                vec3 blended = mix(camColor, depthColor, uDepthAlpha);
                gl_FragColor = vec4(blended, 1.0);
            }
        """
    }
}
