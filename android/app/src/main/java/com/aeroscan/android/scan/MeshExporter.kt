package com.aeroscan.android.scan

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Serializes genuine MeshData to glTF 2.0 binary (.glb) and binary little-endian PLY,
 * and parses our .glb back for real 3D preview inside ScanReviewFragment.
 */
object MeshExporter {

    fun toGlb(mesh: MeshData, name: String = "AeroScanMesh"): ByteArray {
        val vCount = mesh.vertexCount
        val iCount = mesh.indices.size
        val hasIndices = iCount > 0

        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        var i = 0
        while (i + 2 < mesh.positions.size) {
            val x = mesh.positions[i]
            val y = mesh.positions[i + 1]
            val z = mesh.positions[i + 2]
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
            if (z < minZ) minZ = z; if (z > maxZ) maxZ = z
            i += 3
        }
        if (vCount == 0) {
            minX = 0f; minY = 0f; minZ = 0f
            maxX = 0f; maxY = 0f; maxZ = 0f
        }

        val posBytes = vCount * 12
        val normBytes = vCount * 12
        val idxBytes = if (hasIndices) iCount * 4 else 0
        val rawBinLen = posBytes + normBytes + idxBytes
        val paddedBinLen = (rawBinLen + 3) and 3.inv()

        val binBuf = ByteBuffer.allocate(paddedBinLen).order(ByteOrder.LITTLE_ENDIAN)
        for (p in mesh.positions) binBuf.putFloat(p)
        for (n in mesh.normals) binBuf.putFloat(n)
        if (hasIndices) {
            for (idx in mesh.indices) binBuf.putInt(idx)
        }
        while (binBuf.position() < paddedBinLen) binBuf.put(0)
        val binChunk = binBuf.array()

        val bufferViews = JSONArray().apply {
            put(JSONObject().put("buffer", 0).put("byteOffset", 0).put("byteLength", posBytes).put("target", 34962))
            put(JSONObject().put("buffer", 0).put("byteOffset", posBytes).put("byteLength", normBytes).put("target", 34962))
            if (hasIndices) {
                put(JSONObject().put("buffer", 0).put("byteOffset", posBytes + normBytes).put("byteLength", idxBytes).put("target", 34963))
            }
        }

        val accessors = JSONArray().apply {
            put(
                JSONObject()
                    .put("bufferView", 0)
                    .put("componentType", 5126) // FLOAT
                    .put("count", vCount)
                    .put("type", "VEC3")
                    .put("min", JSONArray().put(minX.toDouble()).put(minY.toDouble()).put(minZ.toDouble()))
                    .put("max", JSONArray().put(maxX.toDouble()).put(maxY.toDouble()).put(maxZ.toDouble()))
            )
            put(
                JSONObject()
                    .put("bufferView", 1)
                    .put("componentType", 5126) // FLOAT
                    .put("count", vCount)
                    .put("type", "VEC3")
            )
            if (hasIndices) {
                put(
                    JSONObject()
                        .put("bufferView", 2)
                        .put("componentType", 5125) // UNSIGNED_INT
                        .put("count", iCount)
                        .put("type", "SCALAR")
                )
            }
        }

        val primitive = JSONObject()
            .put("attributes", JSONObject().put("POSITION", 0).put("NORMAL", 1))
            .put("material", 0)
            .put("mode", if (hasIndices) 4 else 0) // TRIANGLES or POINTS
        if (hasIndices) {
            primitive.put("indices", 2)
        }

        val gltf = JSONObject()
            .put("asset", JSONObject().put("version", "2.0").put("generator", "AeroScan Android v0.1.0"))
            .put("scene", 0)
            .put("scenes", JSONArray().put(JSONObject().put("nodes", JSONArray().put(0))))
            .put("nodes", JSONArray().put(JSONObject().put("mesh", 0).put("name", name)))
            .put(
                "materials",
                JSONArray().put(
                    JSONObject()
                        .put("name", "AeroScanMatte")
                        .put("doubleSided", true)
                        .put(
                            "pbrMetallicRoughness",
                            JSONObject()
                                .put("baseColorFactor", JSONArray().put(0.42).put(0.68).put(0.95).put(1.0))
                                .put("metallicFactor", 0.08)
                                .put("roughnessFactor", 0.72)
                        )
                )
            )
            .put(
                "meshes",
                JSONArray().put(JSONObject().put("name", name).put("primitives", JSONArray().put(primitive)))
            )
            .put("bufferViews", bufferViews)
            .put("accessors", accessors)
            .put("buffers", JSONArray().put(JSONObject().put("byteLength", paddedBinLen)))

        val rawJson = gltf.toString().toByteArray(StandardCharsets.UTF_8)
        val paddedJsonLen = (rawJson.size + 3) and 3.inv()
        val jsonChunk = ByteArray(paddedJsonLen) { 0x20 } // pad with ASCII spaces per glTF spec
        System.arraycopy(rawJson, 0, jsonChunk, 0, rawJson.size)

        val totalLength = 12 + 8 + paddedJsonLen + 8 + paddedBinLen
        val out = ByteBuffer.allocate(totalLength).order(ByteOrder.LITTLE_ENDIAN)
        // GLB Header
        out.putInt(0x46546C67) // "glTF"
        out.putInt(2)
        out.putInt(totalLength)
        // JSON Chunk
        out.putInt(paddedJsonLen)
        out.putInt(0x4E4F534A) // "JSON"
        out.put(jsonChunk)
        // BIN Chunk
        out.putInt(paddedBinLen)
        out.putInt(0x004E4942) // "BIN\0"
        out.put(binChunk)
        return out.array()
    }

    fun toPly(mesh: MeshData): ByteArray {
        val vCount = mesh.vertexCount
        val header = buildString {
            append("ply\n")
            append("format binary_little_endian 1.0\n")
            append("comment AeroScan right_handed_y_up_neg_z_forward metres\n")
            append(String.format(Locale.US, "element vertex %d\n", vCount))
            append("property float x\n")
            append("property float y\n")
            append("property float z\n")
            append("property float nx\n")
            append("property float ny\n")
            append("property float nz\n")
            append("end_header\n")
        }.toByteArray(StandardCharsets.US_ASCII)

        val body = ByteBuffer.allocate(vCount * 24).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until vCount) {
            val off = i * 3
            body.putFloat(mesh.positions[off])
            body.putFloat(mesh.positions[off + 1])
            body.putFloat(mesh.positions[off + 2])
            body.putFloat(mesh.normals[off])
            body.putFloat(mesh.normals[off + 1])
            body.putFloat(mesh.normals[off + 2])
        }

        return ByteArrayOutputStream(header.size + body.capacity()).use { bos ->
            bos.write(header)
            bos.write(body.array())
            bos.toByteArray()
        }
    }

    /**
     * Parses a binary glTF 2.0 (.glb) written by AeroScan back into MeshData for live preview.
     */
    fun parseGlb(bytes: ByteArray): MeshData {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val magic = buf.getInt()
        require(magic == 0x46546C67) { "Not a valid GLB file" }
        buf.getInt() // version
        buf.getInt() // length

        val jsonLen = buf.getInt()
        val jsonType = buf.getInt()
        require(jsonType == 0x4E4F534A) { "Missing JSON chunk in GLB" }
        val jsonBytes = ByteArray(jsonLen)
        buf.get(jsonBytes)
        val gltf = JSONObject(String(jsonBytes, StandardCharsets.UTF_8))

        val binLen = buf.getInt()
        val binType = buf.getInt()
        require(binType == 0x004E4942) { "Missing BIN chunk in GLB" }
        val binStart = buf.position()
        require(binStart + binLen <= bytes.size) { "Truncated BIN chunk in GLB" }

        val accessors = gltf.getJSONArray("accessors")
        val bufferViews = gltf.getJSONArray("bufferViews")
        val primitive = gltf.getJSONArray("meshes").getJSONObject(0).getJSONArray("primitives").getJSONObject(0)
        val attrs = primitive.getJSONObject("attributes")

        val posAcc = accessors.getJSONObject(attrs.getInt("POSITION"))
        val posView = bufferViews.getJSONObject(posAcc.getInt("bufferView"))
        val vCount = posAcc.getInt("count")
        val posOffset = binStart + posView.optInt("byteOffset", 0) + posAcc.optInt("byteOffset", 0)

        val positions = FloatArray(vCount * 3)
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY

        buf.position(posOffset)
        for (i in 0 until vCount) {
            val x = buf.getFloat()
            val y = buf.getFloat()
            val z = buf.getFloat()
            positions[i * 3] = x
            positions[i * 3 + 1] = y
            positions[i * 3 + 2] = z
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
            if (z < minZ) minZ = z; if (z > maxZ) maxZ = z
        }

        val normals = if (attrs.has("NORMAL")) {
            val normAcc = accessors.getJSONObject(attrs.getInt("NORMAL"))
            val normView = bufferViews.getJSONObject(normAcc.getInt("bufferView"))
            val normOffset = binStart + normView.optInt("byteOffset", 0) + normAcc.optInt("byteOffset", 0)
            buf.position(normOffset)
            FloatArray(vCount * 3) { buf.getFloat() }
        } else {
            FloatArray(vCount * 3) { if (it % 3 == 1) 1f else 0f }
        }

        val indices = if (primitive.has("indices")) {
            val idxAcc = accessors.getJSONObject(primitive.getInt("indices"))
            val idxView = bufferViews.getJSONObject(idxAcc.getInt("bufferView"))
            val iCount = idxAcc.getInt("count")
            val idxOffset = binStart + idxView.optInt("byteOffset", 0) + idxAcc.optInt("byteOffset", 0)
            buf.position(idxOffset)
            IntArray(iCount) { buf.getInt() }
        } else {
            IntArray(0)
        }

        if (vCount == 0) {
            return MeshData(FloatArray(0), FloatArray(0), IntArray(0), 0f, 0f, 0f, 1f)
        }

        val cx = (minX + maxX) * 0.5f
        val cy = (minY + maxY) * 0.5f
        val cz = (minZ + maxZ) * 0.5f
        val dx = (maxX - minX) * 0.5f
        val dy = (maxY - minY) * 0.5f
        val dz = (maxZ - minZ) * 0.5f
        val radius = maxOf(0.25f, kotlin.math.sqrt(dx * dx + dy * dy + dz * dz))

        return MeshData(positions, normals, indices, cx, cy, cz, radius)
    }
}
