package com.aeroscan.android.scan

/**
 * Resolution presets directly controlling spatial voxel size, depth-map sampling step,
 * Raw Depth confidence cutoff, and maximum triangle edge length for face generation.
 */
enum class QualityPreset(
    val id: String,
    val label: String,
    val voxelSizeM: Float,
    val pixelStep: Int,
    val minConfidence: Int,
    val maxEdgeJumpM: Float,
    val minDepthM: Float,
    val maxDepthM: Float,
    val maxVoxels: Int,
    val maxTriangles: Int
) {
    LOW(
        id = "low",
        label = "Low Res",
        voxelSizeM = 0.035f,
        pixelStep = 6,
        minConfidence = 80,
        maxEdgeJumpM = 0.14f,
        minDepthM = 0.20f,
        maxDepthM = 4.5f,
        maxVoxels = 25_000,
        maxTriangles = 60_000
    ),
    STANDARD(
        id = "standard",
        label = "Standard",
        voxelSizeM = 0.018f,
        pixelStep = 4,
        minConfidence = 120,
        maxEdgeJumpM = 0.09f,
        minDepthM = 0.18f,
        maxDepthM = 3.5f,
        maxVoxels = 60_000,
        maxTriangles = 150_000
    ),
    DETAILED(
        id = "detailed",
        label = "Detailed",
        voxelSizeM = 0.008f,
        pixelStep = 2,
        minConfidence = 175,
        maxEdgeJumpM = 0.045f,
        minDepthM = 0.15f,
        maxDepthM = 2.5f,
        maxVoxels = 120_000,
        maxTriangles = 300_000
    );

    companion object {
        fun fromId(id: String?): QualityPreset = entries.firstOrNull { it.id == id } ?: STANDARD
    }
}

enum class CaptureState {
    IDLE,
    SCANNING,
    PAUSED
}

data class ScanStats(
    val capturedFrames: Int = 0,
    val vertexCount: Int = 0,
    val faceCount: Int = 0,
    val usedMemoryMb: Float = 0f,
    val hitLimit: Boolean = false
)

/**
 * Immutable mesh snapshot passed to OpenGL ES rendering and .aeroscan export.
 * Positions & normals use AeroScan canonical space: right-handed +Y up, -Z forward, metres.
 */
class MeshData(
    val positions: FloatArray,
    val normals: FloatArray,
    val indices: IntArray,
    val centerX: Float,
    val centerY: Float,
    val centerZ: Float,
    val radius: Float
) {
    val vertexCount: Int get() = positions.size / 3
    val faceCount: Int get() = indices.size / 3
    val isEmpty: Boolean get() = vertexCount == 0
}

/**
 * Lightweight frame payload copied off the GL thread so ARCore Images can be closed immediately.
 */
class DepthFramePayload(
    val width: Int,
    val height: Int,
    val depthMm: ShortArray,
    val confidence: ByteArray?,
    val fx: Float,
    val fy: Float,
    val cx: Float,
    val cy: Float,
    val poseMatrix: FloatArray,
    val camPosX: Float,
    val camPosY: Float,
    val camPosZ: Float,
    val useRawDepth: Boolean
)

data class MeasurementEntry(
    val id: String,
    val label: String,
    val value: Double,
    val unit: String // "mm", "cm", or "m"
)

data class ScanNotes(
    val scanId: String,
    val updatedAt: String,
    val measurements: List<MeasurementEntry>,
    val freeformNotes: String
)

data class SavedScanSummary(
    val scanId: String,
    val name: String,
    val createdAt: String,
    val scanMode: String,
    val qualityPreset: String,
    val frames: Int,
    val vertices: Int,
    val faces: Int,
    val fileSizeBytes: Long,
    val measurementCount: Int,
    val archivePath: String
)
