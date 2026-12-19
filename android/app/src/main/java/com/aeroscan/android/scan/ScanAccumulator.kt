package com.aeroscan.android.scan

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Accumulates real ARCore depth / raw-depth frames in ARCore world space
 * (right-handed +Y up, -Z forward, metres) using a spatial voxel hash for vertex
 * averaging/welding and depth-grid quad triangulation with edge-jump rejection.
 */
class ScanAccumulator(private var preset: QualityPreset = QualityPreset.STANDARD) {

    private class VoxelCell(
        var sumX: Double,
        var sumY: Double,
        var sumZ: Double,
        var weight: Float,
        val index: Int
    ) {
        fun x(): Float = (sumX / weight).toFloat()
        fun y(): Float = (sumY / weight).toFloat()
        fun z(): Float = (sumZ / weight).toFloat()
    }

    private val lock = Any()
    private val voxels = HashMap<Long, VoxelCell>(8192)
    private val voxelList = ArrayList<VoxelCell>(8192)
    private val triSet = HashSet<TriKey>(16384)
    private val triList = ArrayList<Int>(49152) // flat triples (a, b, c)

    private var capturedFrames = 0
    private var lastCamX = Float.NaN
    private var lastCamY = Float.NaN
    private var lastCamZ = Float.NaN
    private var dirtyVersion = 0L
    private var hitLimit = false

    private data class TriKey(val a: Int, val b: Int, val c: Int)

    fun setPreset(newPreset: QualityPreset) {
        synchronized(lock) {
            preset = newPreset
        }
    }

    fun getPreset(): QualityPreset = synchronized(lock) { preset }

    fun reset() {
        synchronized(lock) {
            voxels.clear()
            voxelList.clear()
            triSet.clear()
            triList.clear()
            capturedFrames = 0
            lastCamX = Float.NaN
            lastCamY = Float.NaN
            lastCamZ = Float.NaN
            hitLimit = false
            dirtyVersion++
        }
    }

    fun getDirtyVersion(): Long = synchronized(lock) { dirtyVersion }

    /**
     * Integrates one real depth frame if the camera moved enough or this is the first frame.
     * Returns current live stats.
     */
    fun integrateFrame(frame: DepthFramePayload, forceIntegrate: Boolean = false): ScanStats {
        synchronized(lock) {
            val p = preset
            if (!forceIntegrate && !lastCamX.isNaN()) {
                val dx = frame.camPosX - lastCamX
                val dy = frame.camPosY - lastCamY
                val dz = frame.camPosZ - lastCamZ
                val movedSq = dx * dx + dy * dy + dz * dz
                val minMove = (p.voxelSizeM * 0.65f).coerceAtLeast(0.015f)
                if (movedSq < minMove * minMove && capturedFrames >= 2) {
                    return currentStatsLocked()
                }
            }

            val w = frame.width
            val h = frame.height
            val step = p.pixelStep.coerceAtLeast(1)
            val cols = (w - 1) / step + 1
            val rows = (h - 1) / step + 1
            val gridVertIdx = IntArray(cols * rows) { -1 }
            val gridWx = FloatArray(cols * rows)
            val gridWy = FloatArray(cols * rows)
            val gridWz = FloatArray(cols * rows)

            val m = frame.poseMatrix
            val invFx = 1f / frame.fx
            val invFy = 1f / frame.fy
            val cx = frame.cx
            val cy = frame.cy
            val invVoxel = 1f / p.voxelSizeM
            val minD = p.minDepthM
            val maxD = p.maxDepthM
            val minConf = p.minConfidence
            val confArr = frame.confidence
            val useConf = frame.useRawDepth && confArr != null

            var addedAny = false
            var r = 0
            while (r < rows) {
                val v = r * step
                if (v >= h) break
                val rowOff = v * w
                var c = 0
                while (c < cols) {
                    val u = c * step
                    if (u >= w) break
                    val imgIdx = rowOff + u
                    val rawMm = frame.depthMm[imgIdx].toInt() and 0xFFFF
                    if (rawMm > 0) {
                        val conf = if (useConf) (confArr!![imgIdx].toInt() and 0xFF) else 255
                        if (!useConf || conf >= minConf) {
                            val d = rawMm * 0.001f
                            if (d in minD..maxD) {
                                // Back-project into ARCore camera space (+X right, +Y up, -Z forward)
                                val xCam = (u - cx) * d * invFx
                                val yCam = (cy - v) * d * invFy
                                val zCam = -d

                                // Transform to ARCore world space via camera.pose matrix
                                val wx = m[0] * xCam + m[4] * yCam + m[8] * zCam + m[12]
                                val wy = m[1] * xCam + m[5] * yCam + m[9] * zCam + m[13]
                                val wz = m[2] * xCam + m[6] * yCam + m[10] * zCam + m[14]

                                val weight = if (useConf) (conf / 255f).coerceAtLeast(0.25f) else 1f
                                val key = packVoxelKey(
                                    floor(wx * invVoxel).toInt(),
                                    floor(wy * invVoxel).toInt(),
                                    floor(wz * invVoxel).toInt()
                                )

                                val cell = voxels[key]
                                val vIdx = if (cell != null) {
                                    cell.sumX += wx * weight
                                    cell.sumY += wy * weight
                                    cell.sumZ += wz * weight
                                    cell.weight += weight
                                    cell.index
                                } else if (voxelList.size < p.maxVoxels) {
                                    val newIdx = voxelList.size
                                    val created = VoxelCell(
                                        sumX = (wx * weight).toDouble(),
                                        sumY = (wy * weight).toDouble(),
                                        sumZ = (wz * weight).toDouble(),
                                        weight = weight,
                                        index = newIdx
                                    )
                                    voxels[key] = created
                                    voxelList.add(created)
                                    addedAny = true
                                    newIdx
                                } else {
                                    hitLimit = true
                                    -1
                                }

                                if (vIdx >= 0) {
                                    val gIdx = r * cols + c
                                    gridVertIdx[gIdx] = vIdx
                                    gridWx[gIdx] = wx
                                    gridWy[gIdx] = wy
                                    gridWz[gIdx] = wz
                                }
                            }
                        }
                    }
                    c++
                }
                r++
            }

            // Depth-grid quad triangulation with edge-jump rejection to avoid floating curtains.
            val maxEdgeSq = p.maxEdgeJumpM * p.maxEdgeJumpM
            var r2 = 0
            while (r2 < rows - 1 && triSet.size < p.maxTriangles) {
                var c2 = 0
                while (c2 < cols - 1 && triSet.size < p.maxTriangles) {
                    val i00 = r2 * cols + c2
                    val i10 = i00 + 1
                    val i01 = i00 + cols
                    val i11 = i01 + 1

                    val v00 = gridVertIdx[i00]
                    val v10 = gridVertIdx[i10]
                    val v01 = gridVertIdx[i01]
                    val v11 = gridVertIdx[i11]

                    // Triangle 1: (p00, p01, p10) -> CCW facing camera (+Z in camera space)
                    if (v00 >= 0 && v01 >= 0 && v10 >= 0 &&
                        v00 != v01 && v01 != v10 && v00 != v10 &&
                        edgeOk(gridWx, gridWy, gridWz, i00, i01, maxEdgeSq) &&
                        edgeOk(gridWx, gridWy, gridWz, i01, i10, maxEdgeSq) &&
                        edgeOk(gridWx, gridWy, gridWz, i10, i00, maxEdgeSq)
                    ) {
                        addTriangleLocked(v00, v01, v10)
                        addedAny = true
                    }

                    // Triangle 2: (p10, p01, p11)
                    if (triSet.size < p.maxTriangles &&
                        v10 >= 0 && v01 >= 0 && v11 >= 0 &&
                        v10 != v01 && v01 != v11 && v10 != v11 &&
                        edgeOk(gridWx, gridWy, gridWz, i10, i01, maxEdgeSq) &&
                        edgeOk(gridWx, gridWy, gridWz, i01, i11, maxEdgeSq) &&
                        edgeOk(gridWx, gridWy, gridWz, i11, i10, maxEdgeSq)
                    ) {
                        addTriangleLocked(v10, v01, v11)
                        addedAny = true
                    }
                    c2++
                }
                r2++
            }
            if (triSet.size >= p.maxTriangles) hitLimit = true

            capturedFrames++
            lastCamX = frame.camPosX
            lastCamY = frame.camPosY
            lastCamZ = frame.camPosZ
            if (addedAny) dirtyVersion++

            return currentStatsLocked()
        }
    }

    fun getStats(): ScanStats = synchronized(lock) { currentStatsLocked() }

    /**
     * Builds an immutable MeshData snapshot with smooth vertex normals and bounding sphere.
     */
    fun buildSnapshot(): MeshData {
        synchronized(lock) {
            val vCount = voxelList.size
            if (vCount == 0) {
                return MeshData(FloatArray(0), FloatArray(0), IntArray(0), 0f, 0f, 0f, 1f)
            }

            val positions = FloatArray(vCount * 3)
            var minX = Float.POSITIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var minZ = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            var maxZ = Float.NEGATIVE_INFINITY

            for (i in 0 until vCount) {
                val cell = voxelList[i]
                val x = cell.x()
                val y = cell.y()
                val z = cell.z()
                val off = i * 3
                positions[off] = x
                positions[off + 1] = y
                positions[off + 2] = z
                if (x < minX) minX = x; if (x > maxX) maxX = x
                if (y < minY) minY = y; if (y > maxY) maxY = y
                if (z < minZ) minZ = z; if (z > maxZ) maxZ = z
            }

            val indices = IntArray(triList.size)
            for (i in triList.indices) {
                indices[i] = triList[i]
            }

            val normals = computeVertexNormals(positions, indices)
            val cx = (minX + maxX) * 0.5f
            val cy = (minY + maxY) * 0.5f
            val cz = (minZ + maxZ) * 0.5f
            val dx = (maxX - minX) * 0.5f
            val dy = (maxY - minY) * 0.5f
            val dz = (maxZ - minZ) * 0.5f
            val radius = max(0.25f, sqrt(dx * dx + dy * dy + dz * dz))

            return MeshData(positions, normals, indices, cx, cy, cz, radius)
        }
    }

    private fun currentStatsLocked(): ScanStats {
        val rt = Runtime.getRuntime()
        val usedMb = (rt.totalMemory() - rt.freeMemory()).toFloat() / (1024f * 1024f)
        return ScanStats(
            capturedFrames = capturedFrames,
            vertexCount = voxelList.size,
            faceCount = triList.size / 3,
            usedMemoryMb = usedMb,
            hitLimit = hitLimit
        )
    }

    private fun addTriangleLocked(a: Int, b: Int, c: Int) {
        // Canonicalize rotation order for deduplication while preserving original winding.
        val key = when {
            a <= b && a <= c -> TriKey(a, b, c)
            b <= a && b <= c -> TriKey(b, c, a)
            else -> TriKey(c, a, b)
        }
        if (triSet.add(key)) {
            triList.add(a)
            triList.add(b)
            triList.add(c)
        }
    }

    private fun edgeOk(
        wx: FloatArray,
        wy: FloatArray,
        wz: FloatArray,
        i1: Int,
        i2: Int,
        maxEdgeSq: Float
    ): Boolean {
        val dx = wx[i1] - wx[i2]
        val dy = wy[i1] - wy[i2]
        val dz = wz[i1] - wz[i2]
        return dx * dx + dy * dy + dz * dz <= maxEdgeSq
    }

    private fun packVoxelKey(ix: Int, iy: Int, iz: Int): Long {
        val mask = 0x1FFFFFL // 21 signed bits per axis (~±1,000,000 voxels per axis)
        val lx = (ix.toLong() + 0x100000L) and mask
        val ly = (iy.toLong() + 0x100000L) and mask
        val lz = (iz.toLong() + 0x100000L) and mask
        return (lx shl 42) or (ly shl 21) or lz
    }

    companion object {
        fun computeVertexNormals(positions: FloatArray, indices: IntArray): FloatArray {
            val normals = FloatArray(positions.size)
            var i = 0
            while (i + 2 < indices.size) {
                val a = indices[i] * 3
                val b = indices[i + 1] * 3
                val c = indices[i + 2] * 3

                val abx = positions[b] - positions[a]
                val aby = positions[b + 1] - positions[a + 1]
                val abz = positions[b + 2] - positions[a + 2]

                val acx = positions[c] - positions[a]
                val acy = positions[c + 1] - positions[a + 1]
                val acz = positions[c + 2] - positions[a + 2]

                val nx = aby * acz - abz * acy
                val ny = abz * acx - abx * acz
                val nz = abx * acy - aby * acx

                normals[a] += nx; normals[a + 1] += ny; normals[a + 2] += nz
                normals[b] += nx; normals[b + 1] += ny; normals[b + 2] += nz
                normals[c] += nx; normals[c + 1] += ny; normals[c + 2] += nz
                i += 3
            }

            var v = 0
            while (v + 2 < normals.size) {
                val nx = normals[v]
                val ny = normals[v + 1]
                val nz = normals[v + 2]
                val len = sqrt(nx * nx + ny * ny + nz * nz)
                if (len > 1e-6f) {
                    val inv = 1f / len
                    normals[v] = nx * inv
                    normals[v + 1] = ny * inv
                    normals[v + 2] = nz * inv
                } else {
                    normals[v] = 0f
                    normals[v + 1] = 1f
                    normals[v + 2] = 0f
                }
                v += 3
            }
            return normals
        }
    }
}
