package com.aeroscan.android.gl

import android.media.Image
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.aeroscan.android.scan.DepthFramePayload
import com.aeroscan.android.scan.MeshData
import com.google.ar.core.Frame
import com.google.ar.core.Session
import com.google.ar.core.TrackingFailureReason
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.NotYetAvailableException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.Locale
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin

enum class LiveViewMode {
    CAMERA,
    DEPTH,
    RAW_DEPTH,
    GRID
}

data class LiveTelemetry(
    val mode: LiveViewMode,
    val glVersion: String,
    val trackingState: TrackingState?,
    val trackingFailureReason: TrackingFailureReason?,
    val depthResolution: String?,
    val validDepthPercent: Int?,
    val poseSummary: String?,
    val statusMessage: String?
)

/**
 * Coordinates live ARCore camera + Depth/Raw Depth preview rendering,
 * fast depth-frame extraction for background voxel/mesh accumulation,
 * live accumulated mesh rendering (Solid / Wireframe / Points), and
 * interactive orbitable 3D metric grid.
 */
class ScanPreviewRenderer(
    private val onTelemetry: (LiveTelemetry) -> Unit,
    private val onDepthFrameForScan: (DepthFramePayload) -> Unit
) : GLSurfaceView.Renderer {

    private val backgroundRenderer = BackgroundRenderer()
    private val meshRenderer = MeshRenderer()

    private var gridProgram = 0
    private var positionHandle = 0
    private var colorHandle = 0
    private var mvpHandle = 0

    private lateinit var gridBuffer: FloatBuffer
    private var gridVertexCount = 0
    private lateinit var axesBuffer: FloatBuffer

    private val projectionMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    private var viewportWidth = 1
    private var viewportHeight = 1
    private var displayRotation = 0
    private var displayGeometryDirty = true

    private val sessionLock = Any()
    @Volatile
    private var arSession: Session? = null
    @Volatile
    private var activeMode: LiveViewMode = LiveViewMode.CAMERA
    @Volatile
    private var meshDisplayMode: MeshDisplayMode = MeshDisplayMode.WIREFRAME
    @Volatile
    private var showLiveMesh: Boolean = true
    @Volatile
    private var captureActive: Boolean = false
    @Volatile
    private var preferRawDepthForScan: Boolean = false
    @Volatile
    private var cameraTextureAttached = false
    @Volatile
    private var meshCenter: FloatArray = floatArrayOf(0f, 0f, 0f)
    @Volatile
    private var meshRadius: Float = 1f

    // Orbit camera state for GRID mode
    @Volatile
    private var orbitYawRad = 0.72f
    @Volatile
    private var orbitPitchRad = 0.48f
    @Volatile
    private var orbitDistance = 3.6f

    @Volatile
    var glVersionString: String = "Initializing..."
        private set

    private var lastTelemetryMs = 0L
    private var lastCaptureDispatchMs = 0L

    fun setSession(session: Session?) {
        synchronized(sessionLock) {
            arSession = session
            cameraTextureAttached = false
            displayGeometryDirty = true
            backgroundRenderer.clearDepthTexture()
        }
    }

    fun setMode(mode: LiveViewMode) {
        activeMode = mode
        if (mode == LiveViewMode.CAMERA || mode == LiveViewMode.GRID) {
            backgroundRenderer.clearDepthTexture()
        }
    }

    fun setMeshDisplayMode(mode: MeshDisplayMode) {
        meshDisplayMode = mode
    }

    fun setShowLiveMesh(show: Boolean) {
        showLiveMesh = show
    }

    fun setCaptureActive(active: Boolean, useRawDepth: Boolean) {
        captureActive = active
        preferRawDepthForScan = useRawDepth
    }

    fun submitLiveMesh(mesh: MeshData?) {
        meshRenderer.submitMesh(mesh)
        if (mesh != null && !mesh.isEmpty) {
            meshCenter = floatArrayOf(mesh.centerX, mesh.centerY, mesh.centerZ)
            meshRadius = mesh.radius.coerceAtLeast(0.4f)
        } else {
            meshCenter = floatArrayOf(0f, 0f, 0f)
            meshRadius = 1f
        }
    }

    fun updateDisplayRotation(rotation: Int) {
        synchronized(sessionLock) {
            if (displayRotation != rotation) {
                displayRotation = rotation
                displayGeometryDirty = true
            }
        }
    }

    fun orbitBy(deltaYawRad: Float, deltaPitchRad: Float) {
        orbitYawRad += deltaYawRad
        orbitPitchRad = (orbitPitchRad + deltaPitchRad).coerceIn(-0.4f, 1.48f)
    }

    fun zoomBy(scaleFactor: Float) {
        if (scaleFactor <= 0f) return
        orbitDistance = (orbitDistance / scaleFactor).coerceIn(0.6f, 14.0f)
    }

    fun resetOrbit() {
        orbitYawRad = 0.72f
        orbitPitchRad = 0.48f
        orbitDistance = (meshRadius * 2.8f).coerceIn(1.6f, 8.0f)
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.043f, 0.051f, 0.063f, 1.0f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)

        glVersionString = GLES20.glGetString(GLES20.GL_VERSION) ?: "OpenGL ES"
        backgroundRenderer.createOnGlThread()
        meshRenderer.createOnGlThread()
        synchronized(sessionLock) {
            cameraTextureAttached = false
        }

        val vs = compileShader(GLES20.GL_VERTEX_SHADER, GRID_VERTEX_SHADER)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, GRID_FRAGMENT_SHADER)
        gridProgram = GLES20.glCreateProgram().also {
            GLES20.glAttachShader(it, vs)
            GLES20.glAttachShader(it, fs)
            GLES20.glLinkProgram(it)
        }
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)

        positionHandle = GLES20.glGetAttribLocation(gridProgram, "aPosition")
        colorHandle = GLES20.glGetUniformLocation(gridProgram, "uColor")
        mvpHandle = GLES20.glGetUniformLocation(gridProgram, "uMvpMatrix")

        buildGridGeometry()
        buildAxesGeometry()
        emitTelemetry(true, null, null, null, null, null)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportWidth = width.coerceAtLeast(1)
        viewportHeight = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, viewportWidth, viewportHeight)
        synchronized(sessionLock) {
            displayGeometryDirty = true
        }
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        val mode = activeMode
        if (mode == LiveViewMode.GRID) {
            drawOrbitGridAndMesh()
            emitTelemetry(false, null, null, null, null, "Touch to orbit · pinch to zoom accumulated mesh")
            return
        }

        val session = synchronized(sessionLock) { arSession }
        if (session == null) {
            drawOrbitGridAndMesh()
            emitTelemetry(false, null, null, null, null, "Waiting for active ARCore session — drag to orbit grid.")
            return
        }

        var frame: Frame?
        var depthStats: DepthStats? = null
        var statusMsg: String? = null
        try {
            synchronized(sessionLock) {
                if (!cameraTextureAttached && backgroundRenderer.cameraTextureId >= 0) {
                    session.setCameraTextureName(backgroundRenderer.cameraTextureId)
                    cameraTextureAttached = true
                }
                if (displayGeometryDirty) {
                    session.setDisplayGeometry(displayRotation, viewportWidth, viewportHeight)
                    displayGeometryDirty = false
                }
            }

            frame = session.update()
            val camera = frame.camera

            val needDepthOverlay = mode == LiveViewMode.DEPTH || mode == LiveViewMode.RAW_DEPTH
            val nowMs = System.currentTimeMillis()
            val shouldSampleForScan =
                captureActive &&
                    camera.trackingState == TrackingState.TRACKING &&
                    (nowMs - lastCaptureDispatchMs >= 180L)

            if (needDepthOverlay || shouldSampleForScan) {
                val useRaw = if (needDepthOverlay) {
                    mode == LiveViewMode.RAW_DEPTH
                } else {
                    preferRawDepthForScan
                }

                var depthImg: Image? = null
                var confImg: Image? = null
                try {
                    depthImg = if (useRaw) {
                        frame.acquireRawDepthImage16Bits()
                    } else {
                        frame.acquireDepthImage16Bits()
                    }
                    if (useRaw) {
                        confImg = try {
                            frame.acquireRawDepthConfidenceImage()
                        } catch (_: NotYetAvailableException) {
                            null
                        }
                    }

                    if (needDepthOverlay) {
                        depthStats = backgroundRenderer.uploadDepthImage(
                            depthImg,
                            confImg,
                            minConfidence = 120
                        )
                    }

                    if (shouldSampleForScan) {
                        lastCaptureDispatchMs = nowMs
                        val payload = copyDepthPayload(camera, depthImg, confImg, useRaw)
                        onDepthFrameForScan(payload)
                    }
                } catch (_: NotYetAvailableException) {
                    if (needDepthOverlay) {
                        statusMsg = if (useRaw) {
                            "Raw Depth warming up — move phone slightly."
                        } else {
                            "Depth frame warming up — move phone slightly."
                        }
                    }
                } catch (e: Exception) {
                    statusMsg = "Depth error: ${e.javaClass.simpleName}"
                } finally {
                    confImg?.close()
                    depthImg?.close()
                }
            }

            backgroundRenderer.draw(frame, showDepthOverlay = needDepthOverlay, depthAlpha = 0.68f)

            // Draw real accumulated 3D mesh aligned in ARCore world space over the live camera feed.
            if (showLiveMesh && camera.trackingState == TrackingState.TRACKING) {
                camera.getProjectionMatrix(projectionMatrix, 0, 0.08f, 30f)
                camera.getViewMatrix(viewMatrix, 0)
                Matrix.multiplyMM(mvpMatrix, 0, projectionMatrix, 0, viewMatrix, 0)
                GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT)
                val alpha = if (meshDisplayMode == MeshDisplayMode.SOLID) 0.55f else 0.85f
                meshRenderer.draw(mvpMatrix, meshDisplayMode, alpha = alpha, overlayWireframe = false)
            }

            val poseText = if (camera.trackingState == TrackingState.TRACKING) {
                val t = camera.pose.translation
                String.format(Locale.US, "%.2f, %.2f, %.2f m", t[0], t[1], t[2])
            } else {
                null
            }

            emitTelemetry(false, camera.trackingState, camera.trackingFailureReason, depthStats, poseText, statusMsg)
        } catch (e: Exception) {
            emitTelemetry(false, null, null, null, null, "ARCore frame error: ${e.javaClass.simpleName}")
        }
    }

    private fun copyDepthPayload(
        camera: com.google.ar.core.Camera,
        depthImg: Image,
        confImg: Image?,
        useRaw: Boolean
    ): DepthFramePayload {
        val w = depthImg.width
        val h = depthImg.height
        val dPlane = depthImg.planes[0]
        val dBuf = dPlane.buffer
        val dRowStride = dPlane.rowStride
        val dPixelStride = dPlane.pixelStride
        val depthMm = ShortArray(w * h)
        for (y in 0 until h) {
            val rowOff = y * dRowStride
            val outOff = y * w
            for (x in 0 until w) {
                val idx = rowOff + x * dPixelStride
                val lo = dBuf.get(idx).toInt() and 0xFF
                val hi = dBuf.get(idx + 1).toInt() and 0xFF
                depthMm[outOff + x] = ((hi shl 8) or lo).toShort()
            }
        }

        val confBytes: ByteArray? = if (confImg != null && confImg.width == w && confImg.height == h) {
            val cPlane = confImg.planes[0]
            val cBuf = cPlane.buffer
            val cRowStride = cPlane.rowStride
            val cPixelStride = cPlane.pixelStride
            ByteArray(w * h).also { arr ->
                for (y in 0 until h) {
                    val rowOff = y * cRowStride
                    val outOff = y * w
                    for (x in 0 until w) {
                        arr[outOff + x] = cBuf.get(rowOff + x * cPixelStride)
                    }
                }
            }
        } else {
            null
        }

        // Scale ARCore CPU image intrinsics cleanly to the acquired depth image dimensions.
        val intr = camera.imageIntrinsics
        val dims = intr.imageDimensions
        val sx = w.toFloat() / dims[0].coerceAtLeast(1).toFloat()
        val sy = h.toFloat() / dims[1].coerceAtLeast(1).toFloat()
        val focal = intr.focalLength
        val principal = intr.principalPoint

        val poseMat = FloatArray(16)
        camera.pose.toMatrix(poseMat, 0)
        val t = camera.pose.translation

        return DepthFramePayload(
            width = w,
            height = h,
            depthMm = depthMm,
            confidence = confBytes,
            fx = (focal[0] * sx).coerceAtLeast(1f),
            fy = (focal[1] * sy).coerceAtLeast(1f),
            cx = principal[0] * sx,
            cy = principal[1] * sy,
            poseMatrix = poseMat,
            camPosX = t[0],
            camPosY = t[1],
            camPosZ = t[2],
            useRawDepth = useRaw
        )
    }

    private fun drawOrbitGridAndMesh() {
        val aspect = viewportWidth.toFloat() / viewportHeight.coerceAtLeast(1).toFloat()
        Matrix.perspectiveM(projectionMatrix, 0, 45f, aspect, 0.05f, 50f)

        val c = meshCenter
        val dist = orbitDistance
        val cosP = cos(orbitPitchRad.toDouble()).toFloat()
        val sinP = sin(orbitPitchRad.toDouble()).toFloat()
        val eyeX = c[0] + dist * cosP * sin(orbitYawRad.toDouble()).toFloat()
        val eyeY = c[1] + dist * sinP
        val eyeZ = c[2] + dist * cosP * cos(orbitYawRad.toDouble()).toFloat()

        Matrix.setLookAtM(viewMatrix, 0, eyeX, eyeY, eyeZ, c[0], c[1], c[2], 0f, 1f, 0f)
        Matrix.multiplyMM(mvpMatrix, 0, projectionMatrix, 0, viewMatrix, 0)

        if (gridProgram != 0) {
            GLES20.glUseProgram(gridProgram)
            GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvpMatrix, 0)
            GLES20.glEnableVertexAttribArray(positionHandle)

            GLES20.glLineWidth(1.5f)
            GLES20.glUniform4f(colorHandle, 0.20f, 0.25f, 0.32f, 1.0f)
            GLES20.glVertexAttribPointer(positionHandle, 3, GLES20.GL_FLOAT, false, 0, gridBuffer)
            GLES20.glDrawArrays(GLES20.GL_LINES, 0, gridVertexCount)

            GLES20.glLineWidth(3.5f)
            GLES20.glVertexAttribPointer(positionHandle, 3, GLES20.GL_FLOAT, false, 0, axesBuffer)
            GLES20.glUniform4f(colorHandle, 0.97f, 0.44f, 0.44f, 1.0f)
            GLES20.glDrawArrays(GLES20.GL_LINES, 0, 2)
            GLES20.glUniform4f(colorHandle, 0.29f, 0.87f, 0.50f, 1.0f)
            GLES20.glDrawArrays(GLES20.GL_LINES, 2, 2)
            GLES20.glUniform4f(colorHandle, 0.38f, 0.65f, 0.98f, 1.0f)
            GLES20.glDrawArrays(GLES20.GL_LINES, 4, 2)

            GLES20.glDisableVertexAttribArray(positionHandle)
        }

        meshRenderer.draw(
            mvpMatrix,
            meshDisplayMode,
            alpha = 1.0f,
            overlayWireframe = (meshDisplayMode == MeshDisplayMode.SOLID)
        )
    }

    private fun emitTelemetry(
        force: Boolean,
        trackingState: TrackingState?,
        reason: TrackingFailureReason?,
        depthStats: DepthStats?,
        pose: String?,
        msg: String?
    ) {
        val now = System.currentTimeMillis()
        if (!force && now - lastTelemetryMs < 140L) return
        lastTelemetryMs = now

        onTelemetry(
            LiveTelemetry(
                mode = activeMode,
                glVersion = glVersionString,
                trackingState = trackingState,
                trackingFailureReason = reason,
                depthResolution = depthStats?.let { "${it.width}x${it.height}" },
                validDepthPercent = depthStats?.validPercent,
                poseSummary = pose,
                statusMessage = msg
            )
        )
    }

    private fun buildGridGeometry() {
        val halfSpan = 2.0f
        val step = 0.5f
        val coords = ArrayList<Float>()
        var v = -halfSpan
        while (v <= halfSpan + 0.001f) {
            coords.add(v); coords.add(0f); coords.add(-halfSpan)
            coords.add(v); coords.add(0f); coords.add(halfSpan)
            coords.add(-halfSpan); coords.add(0f); coords.add(v)
            coords.add(halfSpan); coords.add(0f); coords.add(v)
            v += step
        }
        gridVertexCount = coords.size / 3
        gridBuffer = allocateFloatBuffer(coords.toFloatArray())
    }

    private fun buildAxesGeometry() {
        val len = 0.8f
        axesBuffer = allocateFloatBuffer(
            floatArrayOf(
                0f, 0.002f, 0f, len, 0.002f, 0f,
                0f, 0.002f, 0f, 0f, len, 0f,
                0f, 0.002f, 0f, 0f, 0.002f, len
            )
        )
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
        private const val GRID_VERTEX_SHADER = """
            uniform mat4 uMvpMatrix;
            attribute vec4 aPosition;
            void main() {
                gl_Position = uMvpMatrix * aPosition;
            }
        """

        private const val GRID_FRAGMENT_SHADER = """
            precision mediump float;
            uniform vec4 uColor;
            void main() {
                gl_FragColor = uColor;
            }
        """
    }
}
