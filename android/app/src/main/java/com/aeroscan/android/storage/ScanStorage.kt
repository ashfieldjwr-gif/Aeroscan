package com.aeroscan.android.storage

import android.content.Context
import android.os.Build
import com.aeroscan.android.AeroScanApp
import com.aeroscan.android.scan.MeasurementEntry
import com.aeroscan.android.scan.MeshData
import com.aeroscan.android.scan.MeshExporter
import com.aeroscan.android.scan.QualityPreset
import com.aeroscan.android.scan.SavedScanSummary
import com.aeroscan.android.scan.ScanNotes
import com.aeroscan.android.scan.ScanStats
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Reads, writes, and atomically updates real .aeroscan v1 ZIP-compatible archives
 * matching docs/DATA_FORMAT.md with SHA-256 checksums for every packaged file.
 */
object ScanStorage {

    private const val SCANS_DIR = "scans"

    fun scansDir(context: Context): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        return File(base, SCANS_DIR).apply { mkdirs() }
    }

    fun isoNow(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date())
    }

    fun saveScan(
        context: Context,
        name: String,
        scanMode: String,
        preset: QualityPreset,
        stats: ScanStats,
        mesh: MeshData,
        initialNotes: String,
        initialMeasurements: List<MeasurementEntry>
    ): SavedScanSummary {
        val scanId = UUID.randomUUID().toString()
        val createdAt = isoNow()
        val cleanName = name.trim().ifEmpty { "Scan ${createdAt.substring(11, 16)}" }
        val slug = cleanName.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(36)
            .ifEmpty { "scan" }
        val archiveFile = File(scansDir(context), "${slug}-${scanId.take(8)}.aeroscan")
        val tmpFile = File(scansDir(context), "${archiveFile.name}.tmp")

        val glbBytes = MeshExporter.toGlb(mesh, cleanName)
        val plyBytes = MeshExporter.toPly(mesh)
        val notesObj = serializeNotes(
            ScanNotes(
                scanId = scanId,
                updatedAt = createdAt,
                measurements = initialMeasurements,
                freeformNotes = initialNotes
            )
        )
        val scanMetaObj = JSONObject()
            .put("scan_id", scanId)
            .put("captured_frames", stats.capturedFrames)
            .put("vertex_count", mesh.vertexCount)
            .put("face_count", mesh.faceCount)
            .put("quality_preset", preset.id)
            .put("voxel_size_m", preset.voxelSizeM)
            .put("pixel_step", preset.pixelStep)
            .put("min_confidence", preset.minConfidence)
            .put("max_edge_jump_m", preset.maxEdgeJumpM)
            .put("device_manufacturer", Build.MANUFACTURER)
            .put("device_model", Build.MODEL)
            .put("android_sdk", Build.VERSION.SDK_INT)
            .toString(2)
            .toByteArray(StandardCharsets.UTF_8)

        val entries = linkedMapOf(
            "model.glb" to glbBytes,
            "pointcloud.ply" to plyBytes,
            "notes.json" to notesObj,
            "metadata/scan.json" to scanMetaObj
        )

        val manifestBytes = buildManifest(
            scanId = scanId,
            name = cleanName,
            scanMode = scanMode,
            createdAt = createdAt,
            preset = preset,
            stats = stats,
            mesh = mesh,
            files = entries
        )

        ZipOutputStream(FileOutputStream(tmpFile)).use { zos ->
            writeZipEntry(zos, "manifest.json", manifestBytes)
            for ((path, data) in entries) {
                writeZipEntry(zos, path, data)
            }
        }

        if (archiveFile.exists()) archiveFile.delete()
        check(tmpFile.renameTo(archiveFile)) { "Failed to finalize .aeroscan archive" }

        return SavedScanSummary(
            scanId = scanId,
            name = cleanName,
            createdAt = createdAt,
            scanMode = scanMode,
            qualityPreset = preset.id,
            frames = stats.capturedFrames,
            vertices = mesh.vertexCount,
            faces = mesh.faceCount,
            fileSizeBytes = archiveFile.length(),
            measurementCount = initialMeasurements.size,
            archivePath = archiveFile.absolutePath
        )
    }

    fun listScans(context: Context): List<SavedScanSummary> {
        val files = scansDir(context).listFiles { f -> f.isFile && f.name.endsWith(".aeroscan") }
            ?: return emptyList()

        return files.mapNotNull { file ->
            try {
                ZipFile(file).use { zip ->
                    val manifestEntry = zip.getEntry("manifest.json") ?: return@use null
                    val manifest = JSONObject(
                        zip.getInputStream(manifestEntry).readBytes().toString(StandardCharsets.UTF_8)
                    )
                    val meshStats = manifest.optJSONObject("mesh_stats")
                    val measCount = zip.getEntry("notes.json")?.let { ne ->
                        val notesJson = JSONObject(
                            zip.getInputStream(ne).readBytes().toString(StandardCharsets.UTF_8)
                        )
                        notesJson.optJSONArray("measurements")?.length() ?: 0
                    } ?: 0

                    SavedScanSummary(
                        scanId = manifest.optString("scan_id"),
                        name = manifest.optString("name", file.nameWithoutExtension),
                        createdAt = manifest.optString("created_at", ""),
                        scanMode = manifest.optString("scan_mode", "live_depth"),
                        qualityPreset = manifest.optString("quality_preset", "standard"),
                        frames = meshStats?.optInt("frames", 0) ?: 0,
                        vertices = meshStats?.optInt("vertices", 0) ?: 0,
                        faces = meshStats?.optInt("faces", 0) ?: 0,
                        fileSizeBytes = file.length(),
                        measurementCount = measCount,
                        archivePath = file.absolutePath
                    )
                }
            } catch (_: Exception) {
                null
            }
        }.sortedByDescending { it.createdAt }
    }

    fun loadMesh(archivePath: String): MeshData {
        ZipFile(File(archivePath)).use { zip ->
            val glbEntry = zip.getEntry("model.glb") ?: error("model.glb missing from archive")
            val bytes = zip.getInputStream(glbEntry).readBytes()
            return MeshExporter.parseGlb(bytes)
        }
    }

    fun loadNotes(archivePath: String): ScanNotes {
        val file = File(archivePath)
        ZipFile(file).use { zip ->
            val manifest = zip.getEntry("manifest.json")?.let {
                JSONObject(zip.getInputStream(it).readBytes().toString(StandardCharsets.UTF_8))
            }
            val scanId = manifest?.optString("scan_id") ?: ""
            val notesEntry = zip.getEntry("notes.json") ?: return ScanNotes(
                scanId = scanId,
                updatedAt = isoNow(),
                measurements = emptyList(),
                freeformNotes = ""
            )
            val obj = JSONObject(zip.getInputStream(notesEntry).readBytes().toString(StandardCharsets.UTF_8))
            val arr = obj.optJSONArray("measurements") ?: JSONArray()
            val list = ArrayList<MeasurementEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val m = arr.getJSONObject(i)
                list.add(
                    MeasurementEntry(
                        id = m.optString("id", UUID.randomUUID().toString()),
                        label = m.optString("label", "Dimension"),
                        value = m.optDouble("value", 0.0),
                        unit = m.optString("unit", "cm")
                    )
                )
            }
            return ScanNotes(
                scanId = obj.optString("scan_id", scanId),
                updatedAt = obj.optString("updated_at", isoNow()),
                measurements = list,
                freeformNotes = obj.optString("freeform_notes", "")
            )
        }
    }

    /**
     * Atomically replaces notes.json inside the .aeroscan archive and updates its
     * SHA-256 entry and size in manifest.json so archive integrity stays valid.
     */
    fun updateNotes(archivePath: String, notes: ScanNotes): ScanNotes {
        val file = File(archivePath)
        val tmpFile = File(file.parentFile, "${file.name}.tmp")
        val updated = notes.copy(updatedAt = isoNow())
        val notesBytes = serializeNotes(updated)
        val notesSha = sha256Hex(notesBytes)

        val preservedEntries = LinkedHashMap<String, ByteArray>()
        var manifestJson: JSONObject? = null
        ZipFile(file).use { zip ->
            val en = zip.entries()
            while (en.hasMoreElements()) {
                val entry = en.nextElement()
                val bytes = zip.getInputStream(entry).readBytes()
                when (entry.name) {
                    "manifest.json" -> manifestJson = JSONObject(bytes.toString(StandardCharsets.UTF_8))
                    "notes.json" -> Unit
                    else -> preservedEntries[entry.name] = bytes
                }
            }
        }

        val manifest = manifestJson ?: error("manifest.json missing from archive")
        val filesArr = manifest.optJSONArray("files") ?: JSONArray()
        var foundNotes = false
        for (i in 0 until filesArr.length()) {
            val f = filesArr.getJSONObject(i)
            if (f.optString("path") == "notes.json") {
                f.put("size_bytes", notesBytes.size)
                f.put("sha256", notesSha)
                foundNotes = true
                break
            }
        }
        if (!foundNotes) {
            filesArr.put(
                JSONObject()
                    .put("path", "notes.json")
                    .put("size_bytes", notesBytes.size)
                    .put("sha256", notesSha)
            )
        }
        manifest.put("files", filesArr)

        ZipOutputStream(FileOutputStream(tmpFile)).use { zos ->
            writeZipEntry(zos, "manifest.json", manifest.toString(2).toByteArray(StandardCharsets.UTF_8))
            for ((path, data) in preservedEntries) {
                writeZipEntry(zos, path, data)
            }
            writeZipEntry(zos, "notes.json", notesBytes)
        }

        if (file.exists()) file.delete()
        check(tmpFile.renameTo(file)) { "Failed to update .aeroscan archive" }
        return updated
    }

    fun deleteScan(archivePath: String): Boolean {
        return File(archivePath).delete()
    }

    private fun buildManifest(
        scanId: String,
        name: String,
        scanMode: String,
        createdAt: String,
        preset: QualityPreset,
        stats: ScanStats,
        mesh: MeshData,
        files: Map<String, ByteArray>
    ): ByteArray {
        val fileInventory = JSONArray()
        for ((path, data) in files) {
            fileInventory.put(
                JSONObject()
                    .put("path", path)
                    .put("size_bytes", data.size)
                    .put("sha256", sha256Hex(data))
            )
        }

        return JSONObject()
            .put("schema_version", AeroScanApp.SCHEMA_VERSION)
            .put("scan_id", scanId)
            .put("name", name)
            .put("scan_mode", scanMode)
            .put("source_device", "${Build.MANUFACTURER} ${Build.MODEL}")
            .put("created_at", createdAt)
            .put("coordinate_system", AeroScanApp.COORDINATE_SYSTEM)
            .put("units", AeroScanApp.UNITS)
            .put("quality_preset", preset.id)
            .put(
                "mesh_stats",
                JSONObject()
                    .put("frames", stats.capturedFrames)
                    .put("vertices", mesh.vertexCount)
                    .put("faces", mesh.faceCount)
                    .put("voxel_size_m", preset.voxelSizeM)
            )
            .put(
                "reconstruction",
                JSONObject()
                    .put("status", "completed")
                    .put("engine", "arcore_live_depth")
                    .put("profile", preset.id)
                    .put("completed_at", createdAt)
            )
            .put("files", fileInventory)
            .toString(2)
            .toByteArray(StandardCharsets.UTF_8)
    }

    private fun serializeNotes(notes: ScanNotes): ByteArray {
        val measArr = JSONArray()
        for (m in notes.measurements) {
            measArr.put(
                JSONObject()
                    .put("id", m.id)
                    .put("label", m.label)
                    .put("value", m.value)
                    .put("unit", m.unit)
            )
        }
        return JSONObject()
            .put("schema_version", 1)
            .put("scan_id", notes.scanId)
            .put("updated_at", notes.updatedAt)
            .put("measurements", measArr)
            .put("freeform_notes", notes.freeformNotes)
            .toString(2)
            .toByteArray(StandardCharsets.UTF_8)
    }

    private fun writeZipEntry(zos: ZipOutputStream, path: String, data: ByteArray) {
        val entry = ZipEntry(path)
        zos.putNextEntry(entry)
        zos.write(data)
        zos.closeEntry()
    }

    private fun sha256Hex(data: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(data)
        val hex = StringBuilder(digest.size * 2)
        for (b in digest) {
            hex.append(String.format(Locale.US, "%02x", b.toInt() and 0xFF))
        }
        return hex.toString()
    }
}
